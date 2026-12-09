#!/usr/bin/env bash
set -euo pipefail

# ==============================================================================
# HesabuDeskPro Patch:
#   1. Runtime Statutory Rates Editor Card in SettingsView
#   2. Bulk Employee + SalaryStructure CSV/XLSX Import Service & EmployeeView UI
# ==============================================================================

REPO_ROOT="$(pwd)"
SRC_MAIN="$REPO_ROOT/src/main/java/com/schaccs"

if [[ ! -d "$SRC_MAIN" ]]; then
  echo "ERROR: Run this script from the HesabuDeskPro repository root (missing $SRC_MAIN)."
  exit 1
fi

BACKUP_DIR="$REPO_ROOT/.patch_backups/payroll_upgrades_$(date +%Y%m%d_%H%M%S)"
mkdir -p "$BACKUP_DIR"

cp "$SRC_MAIN/ui/settings/SettingsView.java" "$BACKUP_DIR/SettingsView.java.bak"
cp "$SRC_MAIN/ui/payroll/EmployeeView.java" "$BACKUP_DIR/EmployeeView.java.bak"

echo "[1/4] Creating EmployeeImportService.java..."
mkdir -p "$SRC_MAIN/service/importer"

cat <<'EOF' > "$SRC_MAIN/service/importer/EmployeeImportService.java"
package com.schaccs.service.importer;

import com.schaccs.config.CurrencyConfig;
import com.schaccs.model.payroll.Employee;
import com.schaccs.model.payroll.SalaryStructure;
import com.schaccs.repository.PersistenceService;
import com.schaccs.service.export.SpreadsheetExportService;
import com.schaccs.service.payroll.EmployeeService;
import org.apache.poi.ss.usermodel.*;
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
import java.util.*;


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
    public record RowError(int rowNumber, String employeeNumber, String message) {}

    public record ImportSummary(
    );

    private final EmployeeService employeeService;
/**
 * Bulk CSV/XLSX importer for Employees and their initial SalaryStructure.
 */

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
        String lower = file.getFileName().toString().toLowerCase(Locale.ROOT);
        List> rawRows;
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
            int rowNum = i + 2; // 1-indexed + header row
            Map<String, String> row = rawRows.get(i);
            if (isRowBlank(row)) {

                continue;
            }

            String empNo = get(row, "employee_number", "emp_no", "staff_no", "payroll_no");
            String firstName = get(row, "first_name", "firstname", "given_name");
            String lastName = get(row, "last_name", "lastname", "surname");


            // Allow single "full_name" / "name" fallback if first/last are omitted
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

            Optional<Employee> existingOpt = employeeService.findByEmployeeNumber(empNo.trim());
            if (existingOpt.isPresent() && !updateExisting) {
                errors.add(new RowError(rowNum, empNo, "Employee number already exists (enable 'Update existing' to overwrite)."));
                skipped++;
                continue;
            }

            try {
                Employee emp = existingOpt.orElseGet(Employee::new);
                emp.setEmployeeNumber(empNo.trim());
                emp.setFirstName(firstName.trim());
                emp.setLastName(lastName.trim());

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
        try {
            BigDecimal val = new BigDecimal(cleaned);
            if (val.compareTo(BigDecimal.ZERO) < 0) {
                throw new IllegalArgumentException("Monetary amount cannot be negative: " + raw);
            }
            return Optional.of(CurrencyConfig.money(val));
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("Invalid numeric amount: '" + raw + "'");
        }
    }

    private LocalDate parseDate(String raw) {
        String trimmed = raw.trim();
        for (DateTimeFormatter fmt : DATE_FORMATS) {
            try {
                return LocalDate.parse(trimmed, fmt);
            } catch (DateTimeParseException ignored) {
            }
        }
        throw new IllegalArgumentException("Invalid date format '" + raw + "' (expected YYYY-MM-DD or DD/MM/YYYY)");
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

    private void applyIfPresent(String val, java.util.function.Consumer<String> setter) {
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

    private List> readCsv(Path file) throws IOException {
        List> rows = new ArrayList<>();
        try (BufferedReader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            String headerLine = reader.readLine();
            if (headerLine == null) {
                return rows;
            }
            // Strip UTF-8 BOM if present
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

    private List> readXlsx(Path file) throws IOException {
        List> rows = new ArrayList<>();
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
EOF

echo "[2/4] Updating EmployeeView.java with Bulk Import & Template Download..."
python3 - <<'PY'
from pathlib import Path

path = Path("src/main/java/com/schaccs/ui/payroll/EmployeeView.java")
src = path.read_text(encoding="utf-8")

# 1. Add required imports
import_anchor = "import javafx.stage.*;"
extra_imports = """import com.schaccs.service.importer.EmployeeImportService;
import com.schaccs.util.FileDialogMemory;
import com.schaccs.util.FileNamingUtil;
import javafx.stage.FileChooser;
import java.io.File;
import java.math.BigDecimal;
import java.util.stream.Collectors;"""

if "EmployeeImportService" not in src:
    src = src.replace(
        "import javafx.geometry.Pos;",
        "import javafx.geometry.Pos;\n" + extra_imports
    )

# 2. Add Import & Template buttons to toolbar in buildListTab()
old_toolbar = """        Button addBtn = new Button("Add Employee");
        addBtn.getStyleClass().add("primary-button");
        addBtn.setOnAction(e -> { clearForm(); switchToForm(); });

        HBox toolbar = new HBox(12, searchField, addBtn);"""

new_toolbar = """        Button addBtn = new Button("Add Employee");
        addBtn.getStyleClass().add("primary-button");
        addBtn.setOnAction(e -> { clearForm(); switchToForm(); });

        Button importBtn = new Button("Import CSV / Excel");
        importBtn.getStyleClass().add("secondary-button");
        importBtn.setOnAction(e -> openImportDialog());

        Button templateBtn = new Button("Download Template");
        templateBtn.getStyleClass().add("secondary-button");
        templateBtn.setOnAction(e -> downloadImportTemplate());

        HBox toolbar = new HBox(10, searchField, templateBtn, importBtn, addBtn);"""

assert old_toolbar in src, "Could not locate toolbar block in EmployeeView.java"
src = src.replace(old_toolbar, new_toolbar, 1)

# 3. Append helper methods before the final class brace
import_methods = """
    private void downloadImportTemplate() {
        FileChooser chooser = new FileChooser();
        chooser.setTitle("Save Employee Import Template");
        chooser.getExtensionFilters().addAll(
                new FileChooser.ExtensionFilter("Excel Workbook (*.xlsx)", "*.xlsx"),
                new FileChooser.ExtensionFilter("CSV File (*.csv)", "*.csv")
        );
        chooser.setInitialFileName(FileNamingUtil.suggest("employee-import-template.xlsx"));
        File file = chooser.showSaveDialog(getScene() != null ? getScene().getWindow() : null);
        if (file == null) return;
        FileDialogMemory.remember(file);
        try {
            new EmployeeImportService(service).exportTemplate(file.toPath());
            AlertUtil.info("Template Saved", "Employee import template saved to:\\n" + file.getAbsolutePath());
        } catch (Exception ex) {
            AlertUtil.error("Export Failed", ex.getMessage());
        }
    }

    private void openImportDialog() {
        FileChooser chooser = new FileChooser();
        chooser.setTitle("Select Employee Spreadsheet (.csv or .xlsx)");
        chooser.getExtensionFilters().addAll(
                new FileChooser.ExtensionFilter("Spreadsheets (*.xlsx, *.csv)", "*.xlsx", "*.csv"),
                new FileChooser.ExtensionFilter("Excel Workbook (*.xlsx)", "*.xlsx"),
                new FileChooser.ExtensionFilter("CSV File (*.csv)", "*.csv")
        );
        File file = chooser.showOpenDialog(getScene() != null ? getScene().getWindow() : null);
        if (file == null) return;
        FileDialogMemory.remember(file);

        Alert modePrompt = new Alert(
                Alert.AlertType.CONFIRMATION,
                "If an employee number in the file already exists in the system, how should it be handled?",
                new ButtonType("Update Existing Records"),
                new ButtonType("Skip Existing Records"),
                ButtonType.CANCEL
        );
        modePrompt.setTitle("Employee Import Mode");
        modePrompt.setHeaderText("Importing: " + file.getName());
        Optional<ButtonType> choice = modePrompt.showAndWait();
        if (choice.isEmpty() || choice.get() == ButtonType.CANCEL) {
            return;
        }
        boolean updateExisting = "Update Existing Records".equals(choice.get().getText());

        try {
            EmployeeImportService.ImportSummary summary =
                    new EmployeeImportService(service).importFile(file.toPath(), updateExisting);
            refresh();

            StringBuilder msg = new StringBuilder();
            msg.append("Created: ").append(summary.created()).append("\\n");
            msg.append("Updated: ").append(summary.updated()).append("\\n");
            msg.append("Salary Structures Assigned: ").append(summary.salaryStructuresAssigned()).append("\\n");
            msg.append("Skipped / Failed: ").append(summary.skipped());

            if (!summary.errors().isEmpty()) {
                String details = summary.errors().stream()
                        .limit(15)
                        .map(err -> "Row " + err.rowNumber()
                                + (err.employeeNumber().isBlank() ? "" : " [" + err.employeeNumber() + "]")
                                + ": " + err.message())
                        .collect(Collectors.joining("\\n"));
                if (summary.errors().size() > 15) {
                    details += "\\n... and " + (summary.errors().size() - 15) + " more.";
                }
                AlertUtil.warn("Import Completed with Warnings", msg + "\\n\\nIssues:\\n" + details);
            } else {
                AlertUtil.info("Import Successful", msg.toString());
            }
        } catch (Exception ex) {
            AlertUtil.error("Import Failed", ex.getMessage());
        }
    }
"""

idx = src.rfind("}")
assert idx != -1
src = src[:idx] + import_methods + "\n}\n"
path.write_text(src, encoding="utf-8")
print("EmployeeView.java patched successfully.")
PY

echo "[3/4] Updating SettingsView.java with Statutory Rates Editor Card..."
python3 - <<'PY'
from pathlib import Path

path = Path("src/main/java/com/schaccs/ui/settings/SettingsView.java")
src = path.read_text(encoding="utf-8")

# 1. Add imports for StatutoryConfig and StatutoryConfigStore
if "StatutoryConfigStore" not in src:
    src = src.replace(
        "import com.schaccs.repository.PersistenceService;",
        "import com.schaccs.model.payroll.StatutoryConfig;\n"
        "import com.schaccs.repository.PersistenceService;\n"
        "import com.schaccs.store.StatutoryConfigStore;\n"
        "import java.math.BigDecimal;\n"
        "import java.math.RoundingMode;\n"
        "import java.util.ArrayList;"
    )

# 2. Wire statutoryCard into allContent VBox
old_content = """        VBox paymentModesCard = buildPaymentModesCard();
        VBox dbCard = buildDatabaseConfigCard();
        VBox dbStorageCard = buildDatabaseStorageCard();
        VBox purgeCard = buildSystemPurgeCard();
        UpdateSettingsView updateCard = new UpdateSettingsView(updateService);

        VBox allContent = new VBox(14, heading, card, paymentModesCard, historyCard, dbCard, dbStorageCard, purgeCard, updateCard);"""

new_content = """        VBox paymentModesCard = buildPaymentModesCard();
        VBox statutoryCard = buildStatutoryRatesCard();
        VBox dbCard = buildDatabaseConfigCard();
        VBox dbStorageCard = buildDatabaseStorageCard();
        VBox purgeCard = buildSystemPurgeCard();
        UpdateSettingsView updateCard = new UpdateSettingsView(updateService);

        VBox allContent = new VBox(14, heading, card, paymentModesCard, statutoryCard, historyCard, dbCard, dbStorageCard, purgeCard, updateCard);"""

assert old_content in src, "Could not locate allContent VBox in SettingsView.java"
src = src.replace(old_content, new_content, 1)

# 3. Append buildStatutoryRatesCard() before final brace
statutory_methods = """
    private VBox buildStatutoryRatesCard() {
        Label title = new Label("Payroll Statutory Rates (Kenya)");
        title.getStyleClass().add("section-title");

        Label subtitle = new Label(
                "Configure runtime PAYE bands, Personal Relief, SHIF, Affordable Housing Levy (AHL), and NSSF ceilings. "
                + "Changes take effect immediately on the next payroll run without rebuilding the application.");
        subtitle.getStyleClass().add("muted");
        subtitle.setWrapText(true);

        TextField labelField = new TextField();
        TextField personalReliefField = new TextField();
        TextField payeTopRateField = new TextField();
        TextField shifRateField = new TextField();
        TextField ahlEmpRateField = new TextField();
        TextField ahlEmployerRateField = new TextField();
        TextField nssfTier1LowerField = new TextField();
        TextField nssfTier1CeilingField = new TextField();
        TextField nssfTier2CeilingField = new TextField();
        TextField nssfEmpRateField = new TextField();
        TextField nssfEmployerRateField = new TextField();

        TextArea payeBandsArea = new TextArea();
        payeBandsArea.setPrefRowCount(4);
        payeBandsArea.setPromptText("One band per line as ceiling:percent (e.g. 24000:10)");

        Runnable loadStatutory = () -> {
            StatutoryConfig cfg = StatutoryConfigStore.getInstance().findActive()
                    .orElseGet(() -> {
                        StatutoryConfig fresh = new StatutoryConfig();
                        StatutoryConfigStore.getInstance().getConfigs().add(fresh);
                        return fresh;
                    });

            labelField.setText(cfg.getLabel() != null ? cfg.getLabel() : "Default Kenya Statutory Rates");
            personalReliefField.setText(cfg.getPersonalRelief().toPlainString());
            payeTopRateField.setText(toPercentString(cfg.getPayeTopRate()));
            shifRateField.setText(toPercentString(cfg.getShifRate()));
            ahlEmpRateField.setText(toPercentString(cfg.getAhlEmployeeRate()));
            ahlEmployerRateField.setText(toPercentString(cfg.getAhlEmployerRate()));
            nssfTier1LowerField.setText(cfg.getNssfTierILower().toPlainString());
            nssfTier1CeilingField.setText(cfg.getNssfTierICeiling().toPlainString());
            nssfTier2CeilingField.setText(cfg.getNssfTierIICeiling().toPlainString());
            nssfEmpRateField.setText(toPercentString(cfg.getNssfRate()));
            nssfEmployerRateField.setText(toPercentString(cfg.getNssfEmployerRate()));

            StringBuilder bandsText = new StringBuilder();
            for (StatutoryConfig.PayeBand b : cfg.getPayeBands()) {
                if (!bandsText.isEmpty()) bandsText.append("\\n");
                bandsText.append(b.getCeiling().toPlainString())
                        .append(":")
                        .append(toPercentString(b.getRate()));
            }
            payeBandsArea.setText(bandsText.toString());
        };

        loadStatutory.run();

        GridPane grid = new GridPane();
        grid.setHgap(16);
        grid.setVgap(10);
        ColumnConstraints c0 = new ColumnConstraints();
        c0.setMinWidth(210);
        ColumnConstraints c1 = new ColumnConstraints();
        c1.setHgrow(Priority.ALWAYS);
        ColumnConstraints c2 = new ColumnConstraints();
        c2.setMinWidth(210);
        ColumnConstraints c3 = new ColumnConstraints();
        c3.setHgrow(Priority.ALWAYS);
        grid.getColumnConstraints().addAll(c0, c1, c2, c3);

        int r = 0;
        grid.add(new Label("Schedule Label"), 0, r);
        grid.add(labelField, 1, r, 3, 1);
        r++;

        grid.add(new Label("Monthly Personal Relief (KES)"), 0, r);
        grid.add(personalReliefField, 1, r);
        grid.add(new Label("PAYE Top Marginal Rate (%)"), 2, r);
        grid.add(payeTopRateField, 3, r++);

        grid.add(new Label("SHIF Rate (% of Gross)"), 0, r);
        grid.add(shifRateField, 1, r);
        grid.add(new Label("NSSF Tier I Lower Limit (KES)"), 2, r);
        grid.add(nssfTier1LowerField, 3, r++);

        grid.add(new Label("AHL Employee Rate (%)"), 0, r);
        grid.add(ahlEmpRateField, 1, r);
        grid.add(new Label("AHL Employer Rate (%)"), 2, r);
        grid.add(ahlEmployerRateField, 3, r++);

        grid.add(new Label("NSSF Tier I Ceiling (KES)"), 0, r);
        grid.add(nssfTier1CeilingField, 1, r);
        grid.add(new Label("NSSF Tier II Ceiling (KES)"), 2, r);
        grid.add(nssfTier2CeilingField, 3, r++);

        grid.add(new Label("NSSF Employee Rate (%)"), 0, r);
        grid.add(nssfEmpRateField, 1, r);
        grid.add(new Label("NSSF Employer Rate (%)"), 2, r);
        grid.add(nssfEmployerRateField, 3, r++);

        grid.add(new Label("PAYE Graduated Bands\\n(Width KES : Rate %)"), 0, r);
        grid.add(payeBandsArea, 1, r, 3, 1);

        Button saveStatutoryBtn = new Button("Save Statutory Rates");
        saveStatutoryBtn.getStyleClass().add("primary-button");
        saveStatutoryBtn.setOnAction(e -> {
            try {
                StatutoryConfig cfg = StatutoryConfigStore.getInstance().findActive()
                        .orElseGet(() -> {
                            StatutoryConfig fresh = new StatutoryConfig();
                            StatutoryConfigStore.getInstance().getConfigs().add(fresh);
                            return fresh;
                        });

                List<StatutoryConfig.PayeBand> parsedBands = new ArrayList<>();
                for (String rawLine : payeBandsArea.getText().split("\\R")) {
                    String trimmed = rawLine.trim();
                    if (trimmed.isEmpty()) continue;
                    String[] parts = trimmed.split(":");
                    if (parts.length != 2) {
                        throw new IllegalArgumentException("Invalid PAYE band '" + trimmed + "'. Use ceiling:percent (e.g. 24000:10).");
                    }
                    BigDecimal ceiling = CurrencyConfig.money(new BigDecimal(parts[0].trim()));
                    BigDecimal rate = fromPercentString(parts[1].trim());
                    parsedBands.add(new StatutoryConfig.PayeBand(ceiling, rate));
                }
                if (parsedBands.isEmpty()) {
                    throw new IllegalArgumentException("At least one PAYE band is required.");
                }

                cfg.setLabel(labelField.getText().trim());
                cfg.setActive(true);
                cfg.setPayeBands(parsedBands);
                cfg.setPersonalRelief(CurrencyConfig.money(new BigDecimal(personalReliefField.getText().trim())));
                cfg.setPayeTopRate(fromPercentString(payeTopRateField.getText().trim()));
                cfg.setShifRate(fromPercentString(shifRateField.getText().trim()));
                cfg.setAhlEmployeeRate(fromPercentString(ahlEmpRateField.getText().trim()));
                cfg.setAhlEmployerRate(fromPercentString(ahlEmployerRateField.getText().trim()));
                cfg.setNssfTierILower(CurrencyConfig.money(new BigDecimal(nssfTier1LowerField.getText().trim())));
                cfg.setNssfTierICeiling(CurrencyConfig.money(new BigDecimal(nssfTier1CeilingField.getText().trim())));
                cfg.setNssfTierIICeiling(CurrencyConfig.money(new BigDecimal(nssfTier2CeilingField.getText().trim())));
                cfg.setNssfRate(fromPercentString(nssfEmpRateField.getText().trim()));
                cfg.setNssfEmployerRate(fromPercentString(nssfEmployerRateField.getText().trim()));

                PersistenceService.getInstance().saveAll();
                AlertUtil.info("Statutory Rates Saved", "Updated Kenya statutory payroll rates have been persisted.");
            } catch (Exception ex) {
                AlertUtil.error("Invalid Statutory Configuration", ex.getMessage());
            }
        });

        Button resetDefaultsBtn = new Button("Restore Finance Act Defaults");
        resetDefaultsBtn.getStyleClass().add("secondary-button");
        resetDefaultsBtn.setOnAction(e -> {
            StatutoryConfig cfg = StatutoryConfigStore.getInstance().findActive()
                    .orElseGet(() -> {
                        StatutoryConfig fresh = new StatutoryConfig();
                        StatutoryConfigStore.getInstance().getConfigs().add(fresh);
                        return fresh;
                    });
            cfg.setLabel("Default Kenya Statutory Rates");
            cfg.setPayeBands(List.of(
                    new StatutoryConfig.PayeBand(CurrencyConfig.money(24000), new BigDecimal("0.10")),
                    new StatutoryConfig.PayeBand(CurrencyConfig.money(8333), new BigDecimal("0.25")),
                    new StatutoryConfig.PayeBand(CurrencyConfig.money(467667), new BigDecimal("0.30")),
                    new StatutoryConfig.PayeBand(CurrencyConfig.money(300000), new BigDecimal("0.325"))
            ));
            cfg.setPayeTopRate(new BigDecimal("0.35"));
            cfg.setPersonalRelief(CurrencyConfig.money(2400));
            cfg.setShifRate(new BigDecimal("0.0275"));
            cfg.setAhlEmployeeRate(new BigDecimal("0.015"));
            cfg.setAhlEmployerRate(new BigDecimal("0.015"));
            cfg.setNssfTierILower(CurrencyConfig.money(0));
            cfg.setNssfTierICeiling(CurrencyConfig.money(7000));
            cfg.setNssfTierIICeiling(CurrencyConfig.money(36000));
            cfg.setNssfRate(new BigDecimal("0.06"));
            cfg.setNssfEmployerRate(new BigDecimal("0.06"));
            loadStatutory.run();
        });

        HBox actions = new HBox(10, saveStatutoryBtn, resetDefaultsBtn);
        actions.setAlignment(Pos.CENTER_LEFT);

        VBox card = new VBox(12, title, subtitle, grid, actions);
        card.getStyleClass().add("card");
        return card;
    }

    private String toPercentString(BigDecimal decimalRate) {
        if (decimalRate == null) return "0";
        return decimalRate.multiply(BigDecimal.valueOf(100))
                .stripTrailingZeros()
                .toPlainString();
    }

    private BigDecimal fromPercentString(String percentText) {
        BigDecimal pct = new BigDecimal(percentText.replace("%", "").trim());
        if (pct.compareTo(BigDecimal.ZERO) < 0 || pct.compareTo(BigDecimal.valueOf(100)) > 0) {
            throw new IllegalArgumentException("Percentage rate must be between 0 and 100: " + percentText);
        }
        return pct.divide(BigDecimal.valueOf(100), 6, RoundingMode.HALF_UP).stripTrailingZeros();
    }
"""

idx = src.rfind("}")
assert idx != -1
src = src[:idx] + statutory_methods + "\n}\n"
path.write_text(src, encoding="utf-8")
print("SettingsView.java patched successfully.")
PY

echo "[4/4] Verifying compilation with Maven..."
if command -v mvn >/dev/null 2>&1; then
  mvn -q test-compile
  echo "SUCCESS: Maven compiled cleanly. Backups stored in $BACKUP_DIR"
else
  echo "Patch applied (mvn not found in PATH for auto-compile). Backups stored in $BACKUP_DIR"
fi
