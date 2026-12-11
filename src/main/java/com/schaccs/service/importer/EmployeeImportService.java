package com.schaccs.service.importer;

import com.schaccs.config.CurrencyConfig;
import com.schaccs.model.payroll.Employee;
import com.schaccs.model.payroll.SalaryStructure;
import com.schaccs.repository.PersistenceService;
import com.schaccs.service.export.SpreadsheetExportService;
import com.schaccs.service.payroll.EmployeeService;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.DataFormatter;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;

import java.io.BufferedReader;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;

public class EmployeeImportService {

    public record RowError(int rowNumber, String employeeNumber, String message) {}

    public record ImportSummary(
            int created,
            int updated,
            int salaryStructuresAssigned,
            int skipped,
            List<RowError> errors
    ) {}

    public static final List<String> TEMPLATE_HEADERS = List.of(
            "employee_number",
            "first_name",
            "last_name",
            "national_id",
            "department",
            "position",
            "employment_date",
            "employment_status",
            "phone",
            "email",
            "kra_pin",
            "nssf_number",
            "shif_number",
            "bank_name",
            "bank_branch",
            "bank_account",
            "basic_salary",
            "house_allowance",
            "responsibility_allowance",
            "transport_allowance",
            "other_earnings",
            "staff_loan_repayment",
            "salary_advance_recovery",
            "welfare_contribution"
    );

    private static final List<DateTimeFormatter> DATE_FORMATS = List.of(
            DateTimeFormatter.ISO_LOCAL_DATE,
            DateTimeFormatter.ofPattern("d/M/yyyy"),
            DateTimeFormatter.ofPattern("dd/MM/yyyy"),
            DateTimeFormatter.ofPattern("d-M-yyyy"),
            DateTimeFormatter.ofPattern("dd-MM-yyyy"),
            DateTimeFormatter.ofPattern("M/d/yyyy")
    );

    private final EmployeeService employeeService;

    public EmployeeImportService(EmployeeService employeeService) {
        this.employeeService = employeeService;
    }

    public void exportTemplate(Path destination) throws IOException {
        List<List<String>> sampleRows = List.of(
                List.of(
                        "EMP001", "Jane", "Wanjiku", "29481022", "Teaching", "Senior Teacher",
                        "2024-01-15", "ACTIVE", "0712345678", "jane.wanjiku@school.ac.ke",
                        "A001234567Z", "102938475", "SHIF998877", "KCB Bank", "Bungoma", "1102938475",
                        "45000", "10000", "3000", "2500", "0", "0", "0", "500"
                ),
                List.of(
                        "EMP002", "Peter", "Ochieng", "31029384", "Administration", "Bursar",
                        "2023-05-01", "ACTIVE", "0722987654", "bursar@school.ac.ke",
                        "A009876543B", "564738291", "SHIF112233", "Equity Bank", "Chwele", "0450192837465",
                        "55000", "12000", "5000", "3000", "0", "2000", "0", "500"
                )
        );
        new SpreadsheetExportService().export(destination, "Employees", TEMPLATE_HEADERS, sampleRows);
    }

    public ImportSummary importFile(Path file, boolean updateExisting) throws IOException {
        com.schaccs.util.RoleGuard.requireDataEntry();
        String lower = file.getFileName().toString().toLowerCase(Locale.ROOT);
        List<Map<String, String>> rawRows;
        if (lower.endsWith(".csv")) {
            rawRows = readCsv(file);
        } else if (lower.endsWith(".xlsx")) {
            rawRows = readXlsx(file);
        } else {
            throw new IOException("Unsupported file format. Please select a .csv or .xlsx file.");
        }

        int created = 0;
        int updated = 0;
        int salariesAssigned = 0;
        int skipped = 0;
        List<RowError> errors = new ArrayList<>();
        Set<String> seenInBatch = new HashSet<>();

        for (int i = 0; i < rawRows.size(); i++) {
            int rowNum = i + 2;
            Map<String, String> row = rawRows.get(i);
            if (isRowBlank(row)) {
                continue;
            }

            String empNo = get(row, "employee_number", "emp_no", "staff_no", "payroll_no");
            String firstName = get(row, "first_name", "firstname", "given_name");
            String lastName = get(row, "last_name", "lastname", "surname");

            if ((firstName.isBlank() || lastName.isBlank()) && !get(row, "full_name", "name").isBlank()) {
                String[] parts = get(row, "full_name", "name").trim().split("\\s+", 2);
                if (firstName.isBlank()) firstName = parts[0];
                if (lastName.isBlank()) lastName = parts.length > 1 ? parts[1] : "-";
            }

            if (empNo.isBlank()) {
                errors.add(new RowError(rowNum, "", "Missing employee_number."));
                skipped++;
                continue;
            }
            if (firstName.isBlank() || lastName.isBlank()) {
                errors.add(new RowError(rowNum, empNo, "First name and last name are required."));
                skipped++;
                continue;
            }

            String normalizedEmpNo = empNo.trim().toUpperCase(Locale.ROOT);
            if (!seenInBatch.add(normalizedEmpNo)) {
                errors.add(new RowError(rowNum, empNo, "Duplicate employee_number within import file."));
                skipped++;
                continue;
            }

            try {
                Optional<Employee> existingOpt = updateExisting
                        ? employeeService.findByEmployeeNumber(empNo.trim())
                        : Optional.empty();

                Employee emp = existingOpt.orElseGet(Employee::new);
                emp.setEmployeeNumber(empNo.trim());
                emp.setFirstName(firstName);
                emp.setLastName(lastName);
                applyIfPresent(get(row, "national_id", "id_no", "id_number"), emp::setNationalId);
                applyIfPresent(get(row, "department", "dept"), emp::setDepartment);
                applyIfPresent(get(row, "position", "job_title", "role", "designation"), emp::setPosition);
                applyIfPresent(get(row, "phone", "phone_number", "mobile"), emp::setPhone);
                applyIfPresent(get(row, "email", "email_address"), emp::setEmail);
                applyIfPresent(get(row, "address"), emp::setAddress);
                applyIfPresent(get(row, "kra_pin", "kra", "pin"), emp::setKraPin);
                applyIfPresent(get(row, "nssf_number", "nssf", "nssf_no"), emp::setNssfNumber);
                applyIfPresent(get(row, "shif_number", "shif", "nhif", "sha_number"), emp::setShifNumber);
                applyIfPresent(get(row, "bank_name", "bank"), emp::setBankName);
                applyIfPresent(get(row, "bank_branch", "branch"), emp::setBankBranch);
                applyIfPresent(get(row, "bank_account", "account_number", "bank_acc"), emp::setBankAccountNumber);

                String rawDate = get(row, "employment_date", "hire_date", "date_employed");
                if (!rawDate.isBlank()) {
                    emp.setEmploymentDate(parseDate(rawDate));
                } else if (emp.getEmploymentDate() == null) {
                    emp.setEmploymentDate(LocalDate.now());
                }

                String rawStatus = get(row, "employment_status", "status");
                if (!rawStatus.isBlank()) {
                    emp.setEmploymentStatus(parseStatus(rawStatus));
                }

                if (existingOpt.isPresent()) {
                    employeeService.updateEmployee(emp);
                    updated++;
                } else {
                    employeeService.createEmployee(emp);
                    created++;
                }

                if (hasSalaryColumns(row)) {
                    SalaryStructure structure = buildSalaryStructure(emp, row);
                    employeeService.assignSalaryStructure(structure);
                    salariesAssigned++;
                }
            } catch (Exception ex) {
                errors.add(new RowError(rowNum, empNo, ex.getMessage()));
                skipped++;
            }
        }

        PersistenceService.getInstance().saveAll();
        return new ImportSummary(created, updated, salariesAssigned, skipped, errors);
    }

    private boolean hasSalaryColumns(Map<String, String> row) {
        return !get(row, "basic_salary", "basic", "salary").isBlank()
                || !get(row, "house_allowance").isBlank()
                || !get(row, "responsibility_allowance").isBlank()
                || !get(row, "transport_allowance").isBlank()
                || !get(row, "other_earnings").isBlank();
    }

    private SalaryStructure buildSalaryStructure(Employee emp, Map<String, String> row) {
        SalaryStructure ss = employeeService.getActiveSalaryStructure(emp.getId())
                .map(existing -> {
                    SalaryStructure copy = new SalaryStructure();
                    copy.setEmployeeId(emp.getId());
                    copy.setBasicSalary(existing.getBasicSalary());
                    copy.setHouseAllowance(existing.getHouseAllowance());
                    copy.setResponsibilityAllowance(existing.getResponsibilityAllowance());
                    copy.setTransportAllowance(existing.getTransportAllowance());
                    copy.setOtherEarnings(existing.getOtherEarnings());
                    copy.setStaffLoanRepayment(existing.getStaffLoanRepayment());
                    copy.setSalaryAdvanceRecovery(existing.getSalaryAdvanceRecovery());
                    copy.setWelfareContribution(existing.getWelfareContribution());
                    return copy;
                })
                .orElseGet(() -> {
                    SalaryStructure fresh = new SalaryStructure();
                    fresh.setEmployeeId(emp.getId());
                    return fresh;
                });

        ss.setEffectiveDate(LocalDate.now());
        ss.setActive(true);

        parseMoney(get(row, "basic_salary", "basic", "salary")).ifPresent(ss::setBasicSalary);
        parseMoney(get(row, "house_allowance", "house")).ifPresent(ss::setHouseAllowance);
        parseMoney(get(row, "responsibility_allowance", "responsibility")).ifPresent(ss::setResponsibilityAllowance);
        parseMoney(get(row, "transport_allowance", "transport")).ifPresent(ss::setTransportAllowance);
        parseMoney(get(row, "other_earnings", "other_allowances")).ifPresent(ss::setOtherEarnings);
        parseMoney(get(row, "staff_loan_repayment", "loan_repayment", "staff_loan")).ifPresent(ss::setStaffLoanRepayment);
        parseMoney(get(row, "salary_advance_recovery", "advance_recovery", "salary_advance")).ifPresent(ss::setSalaryAdvanceRecovery);
        parseMoney(get(row, "welfare_contribution", "welfare")).ifPresent(ss::setWelfareContribution);

        return ss;
    }

    private Optional<BigDecimal> parseMoney(String raw) {
        if (raw == null || raw.isBlank()) {
            return Optional.empty();
        }
        String cleaned = raw.replace(",", "").replace("KES", "").replace("Ksh", "").trim();
        if (cleaned.isEmpty()) {
            return Optional.empty();
        }
        BigDecimal val = new BigDecimal(cleaned);
        if (val.compareTo(BigDecimal.ZERO) < 0) {
            throw new IllegalArgumentException("Amount cannot be negative: " + raw);
        }
        return Optional.of(CurrencyConfig.money(val));
    }

    private LocalDate parseDate(String raw) {
        String trimmed = raw.trim();
        for (DateTimeFormatter fmt : DATE_FORMATS) {
            try {
                return LocalDate.parse(trimmed, fmt);
            } catch (DateTimeParseException ignored) {
            }
        }
        throw new IllegalArgumentException("Invalid date '" + raw + "'");
    }

    private Employee.EmploymentStatus parseStatus(String raw) {
        String norm = raw.trim().toUpperCase(Locale.ROOT).replace(' ', '_');
        try {
            return Employee.EmploymentStatus.valueOf(norm);
        } catch (IllegalArgumentException e) {
            for (Employee.EmploymentStatus st : Employee.EmploymentStatus.values()) {
                if (st.getDisplayName().equalsIgnoreCase(raw.trim())) {
                    return st;
                }
            }
            throw new IllegalArgumentException("Invalid employment status: '" + raw + "'");
        }
    }

    private void applyIfPresent(String val, Consumer<String> setter) {
        if (val != null && !val.isBlank()) {
            setter.accept(val.trim());
        }
    }

    private String get(Map<String, String> row, String... aliases) {
        for (String alias : aliases) {
            String v = row.get(normalizeHeader(alias));
            if (v != null && !v.isBlank()) {
                return v.trim();
            }
        }
        return "";
    }

    private boolean isRowBlank(Map<String, String> row) {
        return row.values().stream().allMatch(v -> v == null || v.isBlank());
    }

    private static String normalizeHeader(String header) {
        if (header == null) return "";
        return header.trim()
                .toLowerCase(Locale.ROOT)
                .replaceAll("[^a-z0-9]+", "_")
                .replaceAll("^_+|_+$", "");
    }

    private List<Map<String, String>> readCsv(Path file) throws IOException {
        List<Map<String, String>> rows = new ArrayList<>();
        try (BufferedReader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            String headerLine = reader.readLine();
            if (headerLine == null) {
                return rows;
            }
            if (headerLine.startsWith("\uFEFF")) {
                headerLine = headerLine.substring(1);
            }
            List<String> headers = parseCsvLine(headerLine).stream()
                    .map(EmployeeImportService::normalizeHeader)
                    .toList();

            String line;
            while ((line = reader.readLine()) != null) {
                if (line.isBlank()) continue;
                List<String> cells = parseCsvLine(line);
                Map<String, String> map = new LinkedHashMap<>();
                for (int i = 0; i < headers.size(); i++) {
                    if (!headers.get(i).isEmpty()) {
                        map.put(headers.get(i), i < cells.size() ? cells.get(i) : "");
                    }
                }
                rows.add(map);
            }
        }
        return rows;
    }

    private List<String> parseCsvLine(String line) {
        List<String> result = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        boolean inQuotes = false;
        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);
            if (inQuotes) {
                if (c == '"') {
                    if (i + 1 < line.length() && line.charAt(i + 1) == '"') {
                        current.append('"');
                        i++;
                    } else {
                        inQuotes = false;
                    }
                } else {
                    current.append(c);
                }
            } else {
                if (c == '"') {
                    inQuotes = true;
                } else if (c == ',') {
                    result.add(current.toString());
                    current.setLength(0);
                } else {
                    current.append(c);
                }
            }
        }
        result.add(current.toString());
        return result;
    }

    private List<Map<String, String>> readXlsx(Path file) throws IOException {
        List<Map<String, String>> rows = new ArrayList<>();
        DataFormatter formatter = new DataFormatter();
        try (Workbook wb = new XSSFWorkbook(Files.newInputStream(file))) {
            Sheet sheet = wb.getSheetAt(0);
            Iterator<Row> rowIterator = sheet.rowIterator();
            if (!rowIterator.hasNext()) {
                return rows;
            }
            Row headerRow = rowIterator.next();
            List<String> headers = new ArrayList<>();
            int maxCols = headerRow.getLastCellNum();
            for (int c = 0; c < maxCols; c++) {
                Cell cell = headerRow.getCell(c);
                headers.add(normalizeHeader(cell == null ? "" : formatter.formatCellValue(cell)));
            }

            while (rowIterator.hasNext()) {
                Row r = rowIterator.next();
                Map<String, String> map = new LinkedHashMap<>();
                for (int c = 0; c < headers.size(); c++) {
                    String h = headers.get(c);
                    if (h.isEmpty()) continue;
                    Cell cell = r.getCell(c);
                    map.put(h, cell == null ? "" : formatter.formatCellValue(cell).trim());
                }
                rows.add(map);
            }
        }
        return rows;
    }
}
