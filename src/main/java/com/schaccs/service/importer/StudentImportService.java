package com.schaccs.service.importer;

import com.schaccs.enums.AcademicTerm;
import com.schaccs.enums.BoardingStatus;
import com.schaccs.enums.StudentStatus;
import com.schaccs.model.student.Student;
import com.schaccs.repository.PersistenceService;
import com.schaccs.service.fee.FeeCalculationService;
import com.schaccs.service.school.AcademicCalendarService;
import com.schaccs.service.student.StudentService;
import com.schaccs.store.StudentStore;
import com.schaccs.validation.StudentValidator;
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
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public class StudentImportService {

    private final StudentService studentService;
    private final FeeCalculationService feeCalculationService;
    private final AcademicCalendarService academicCalendarService;
    private final StudentStore studentStore;
    private final StudentValidator studentValidator;

    public StudentImportService() {
        this(new StudentService(), new FeeCalculationService(), new AcademicCalendarService(), StudentStore.getInstance());
    }

    public StudentImportService(StudentService studentService, FeeCalculationService feeCalculationService) {
        this(studentService, feeCalculationService, new AcademicCalendarService(), StudentStore.getInstance());
    }

    public StudentImportService(StudentService studentService, FeeCalculationService feeCalculationService,
                                StudentStore studentStore) {
        this(studentService, feeCalculationService, new AcademicCalendarService(), studentStore);
    }

    public StudentImportService(StudentService studentService, FeeCalculationService feeCalculationService,
                                AcademicCalendarService academicCalendarService, StudentStore studentStore) {
        this.studentService = studentService;
        this.feeCalculationService = feeCalculationService;
        this.academicCalendarService = academicCalendarService;
        this.studentStore = studentStore;
        this.studentValidator = new StudentValidator(studentStore);
    }

    public ImportResult importFile(Path path) {
        com.schaccs.util.RoleGuard.requireDataEntry();
        return importFile(path, true);
    }

    public ImportResult previewFile(Path path) {
        return importFile(path, false);
    }

    private ImportResult importFile(Path path, boolean commit) {
        String name = path.getFileName().toString().toLowerCase(Locale.ROOT);
        try {
            if (name.endsWith(".csv")) {
                return importCsv(path, commit);
            }
            if (name.endsWith(".xlsx")) {
                return importXlsx(path, commit);
            }
            return ImportResult.failure(List.of("Unsupported file type. Use .csv or .xlsx."));
        } catch (Exception e) {
            return ImportResult.failure(List.of("Import failed: " + e.getMessage()));
        }
    }

    private ImportResult importCsv(Path path, boolean commit) throws IOException {
        return importRows(parseCsv(path), commit);
    }

    private ImportResult importXlsx(Path path, boolean commit) throws IOException {
        return importRows(parseXlsx(path), commit);
    }

    /**
     * Parse a CSV or XLSX file into raw rows (header-normalized maps) without any
     * validation. All rows are returned, including those with mistakes, so the
     * caller can review and correct them.
     */
    public List<Map<String, String>> parseFile(Path path) throws IOException {
        String name = path.getFileName().toString().toLowerCase(Locale.ROOT);
        if (name.endsWith(".csv")) {
            return parseCsv(path);
        }
        if (name.endsWith(".xlsx")) {
            return parseXlsx(path);
        }
        throw new IllegalArgumentException("Unsupported file type. Use .csv or .xlsx.");
    }

    private List<Map<String, String>> parseCsv(Path path) throws IOException {
        List<Map<String, String>> rows = new ArrayList<>();
        try (BufferedReader reader = Files.newBufferedReader(path, StandardCharsets.UTF_8)) {
            String headerLine = reader.readLine();
            if (headerLine == null) {
                throw new IllegalArgumentException("The selected CSV file is empty.");
            }
            List<String> headers = splitCsv(headerLine);
            String line;
            while ((line = reader.readLine()) != null) {
                if (line.isBlank()) {
                    continue;
                }
                List<String> values = splitCsv(line);
                Map<String, String> row = new HashMap<>();
                for (int i = 0; i < headers.size(); i++) {
                    String key = normalize(headers.get(i));
                    String value = i < values.size() ? values.get(i).trim() : "";
                    row.put(key, value);
                }
                rows.add(row);
            }
        }
        return rows;
    }

    private List<Map<String, String>> parseXlsx(Path path) throws IOException {
        List<Map<String, String>> rows = new ArrayList<>();
        DataFormatter formatter = new DataFormatter();
        try (Workbook workbook = new XSSFWorkbook(Files.newInputStream(path))) {
            Sheet sheet = workbook.getNumberOfSheets() > 0 ? workbook.getSheetAt(0) : null;
            if (sheet == null) {
                throw new IllegalArgumentException("The selected workbook has no sheets.");
            }
            Row headerRow = sheet.getRow(sheet.getFirstRowNum());
            if (headerRow == null) {
                throw new IllegalArgumentException("The selected workbook is empty.");
            }
            List<String> headers = new ArrayList<>();
            for (Cell cell : headerRow) {
                headers.add(formatter.formatCellValue(cell));
            }
            for (int i = sheet.getFirstRowNum() + 1; i <= sheet.getLastRowNum(); i++) {
                Row rowObj = sheet.getRow(i);
                if (rowObj == null) {
                    continue;
                }
                Map<String, String> row = new HashMap<>();
                boolean any = false;
                for (int j = 0; j < headers.size(); j++) {
                    Cell cell = rowObj.getCell(j, Row.MissingCellPolicy.RETURN_BLANK_AS_NULL);
                    String value = cell == null ? "" : formatter.formatCellValue(cell);
                    if (!value.isBlank()) {
                        any = true;
                    }
                    row.put(normalize(headers.get(j)), value.trim());
                }
                if (any) {
                    rows.add(row);
                }
            }
        }
        return rows;
    }

    public ImportResult importRows(List<Map<String, String>> rows) {
        com.schaccs.util.RoleGuard.requireDataEntry();
        return importRows(rows, true);
    }

    public ImportResult previewRows(List<Map<String, String>> rows) {
        return importRows(rows, false);
    }

    public ImportResult importRows(List<Map<String, String>> rows, boolean commit) {
        if (commit) {
            com.schaccs.util.RoleGuard.requireDataEntry();
        }
        List<String> warnings = new ArrayList<>();
        List<RowFailure> failures = new ArrayList<>();
        int imported = 0;
        int skipped = 0;
        List<Student> stagedStudents = new ArrayList<>();
        for (int i = 0; i < rows.size(); i++) {
            Map<String, String> row = rows.get(i);
            int displayRow = i + 2;
            Student student = toStudent(row);

            List<String> errors = validateCandidate(student, stagedStudents);
            if (!errors.isEmpty()) {
                String message = String.join("; ", errors);
                warnings.add("Row " + displayRow + " skipped: " + message);
                failures.add(new RowFailure(displayRow, message));
                skipped++;
                continue;
            }
            stagedStudents.add(student);
            imported++;
        }
        if (commit && imported > 0) {
            // Scaffold one calendar per cohort timeline year:
            // [Y_admit .. Y_admit + D - 1]
            java.util.Set<Integer> cohortYears = new java.util.TreeSet<>();
            for (Student student : stagedStudents) {
                Integer admissionYear = student.getYearOfAdmission();
                Integer duration = student.getCourseDurationYears();
                if (duration == null || duration <= 0) {
                    duration = student.getDurationValue();
                }
                if (admissionYear != null && duration != null && duration > 0) {
                    for (int y = admissionYear; y < admissionYear + duration; y++) {
                        cohortYears.add(y);
                    }
                }
            }
            // Scaffold multi-year academic calendars for the cohort
            for (int year : cohortYears) {
                academicCalendarService.ensureYearCalendar(year);
            }
            com.schaccs.service.student.CohortReplayService replayService =
                    new com.schaccs.service.student.CohortReplayService();
            for (Student student : stagedStudents) {
                try {
                    if (student.getLifecycleStatus() == null || student.getLifecycleStatus().isBlank()) {
                        student.setLifecycleStatus("ACTIVE");
                    }
                    studentStore.add(student);
                    // Reconstruct pre-arrival history (no-op when the cohort
                    // starts in the arrival year), then bill the live term.
                    replayService.replay(student);
                    feeCalculationService.chargeTermFees(student, AcademicTerm.TERM_1);
                } catch (IllegalArgumentException e) {
                    warnings.add("Skipped " + student.getAdmissionNumber() + ": " + e.getMessage());
                    imported--;
                    skipped++;
                }
            }
            PersistenceService.getInstance().saveAll();
        }
        return new ImportResult(imported, skipped, warnings, failures);
    }

    /**
     * Map a raw imported row (header-normalized keys) to a Student, applying the
     * same defaults the classic import path uses.
     */
    public Student toStudent(Map<String, String> row) {
        Student student = new Student();
        student.setAdmissionNumber(value(row, "admissionnumber", "admissionno", "admno", "adm", "admission"));
        student.setName(value(row, "fullname", "name", "studentname"));
        student.setGender(blankToDefault(value(row, "gender", "sex"), "Male"));
        student.setFormClass(value(row, "formclass", "form", "class"));
        student.setStream(value(row, "stream", "section"));
        student.setParentName(value(row, "parentname", "parent", "guardian", "guardianname"));
        student.setPhone(value(row, "phone", "phonenumber", "contact"));
        student.setBoardingStatus(parseBoardingStatus(value(row, "boardingstatus", "boarding", "status")));
        student.setStatus(parseStudentStatus(value(row, "studentstatus", "active", "recordstatus")));
        Integer academicYear = parseInteger(value(row, "academicyear", "year"));
        Integer yearOfAdmission = parseInteger(value(row, "yearofadmission", "admissionyear"));
        if (academicYear != null) {
            student.setAcademicYear(academicYear);
        }
        if (yearOfAdmission != null) {
            student.setYearOfAdmission(yearOfAdmission);
        }
        Integer courseDuration = parseInteger(value(row, "coursedurationyears", "courseduration",
                "durationyears", "duration"));
        if (courseDuration != null) {
            student.setCourseDurationYears(courseDuration);
        }
        String lifecycleStatus = value(row, "lifecyclestatus", "lifecycle");
        if (lifecycleStatus != null && !lifecycleStatus.isBlank()) {
            student.setLifecycleStatus(lifecycleStatus);
        } else {
            student.setLifecycleStatus("ACTIVE");
        }
        return student;
    }

    /**
     * Validate a staged row for review. Unlike the classic path (which silently
     * drops unparsable year values), this also flags non-numeric Academic Year and
     * Year of Admission cells so they can be corrected before committing.
     *
     * @param others all other rows currently staged in the same import batch
     */
    public List<String> validateRow(Map<String, String> row, Student student, List<Student> others) {
        List<String> errors = new ArrayList<>(validateCandidate(student, others));
        addYearFormatError(row, "Academic Year", errors, "academicyear", "year");
        addYearFormatError(row, "Year of Admission", errors, "yearofadmission", "admissionyear");
        return errors;
    }

    /**
     * Apply batch-level defaults (academic year + class label, e.g. "Form 3" or
     * "Grade 11", plus optional stream) to staged rows before they are committed.
     *
     * <p>Behaviour per field:
     * <ul>
     *   <li>Class / Stream â€” fills blank cells only, or every cell when
     *       {@code overwriteExisting} is set;</li>
     *   <li>Academic Year â€” same fill/overwrite rule;</li>
     *   <li>Year of Admission â€” only ever filled when blank, defaulting to the
     *       batch academic year so a fresh intake cohort gets its full calendar
     *       scaffold and ledger replay without extra typing.</li>
     * </ul>
     * The parallel raw rows are kept in sync (copied on write) so revalidation
     * sees exactly what the table shows.
     *
     * @return how many students were modified
     */
    public int applyImportContext(List<Map<String, String>> rawRows,
                                  List<Student> students,
                                  ImportContext context) {
        if (context == null || context.isEmpty()) {
            return 0;
        }
        int changed = 0;
        for (int i = 0; i < students.size(); i++) {
            Student student = students.get(i);
            Map<String, String> raw = rawRows != null && i < rawRows.size() && rawRows.get(i) != null
                    ? new HashMap<>(rawRows.get(i))
                    : new HashMap<>();
            boolean rowChanged = false;

            if (context.classLabel() != null
                    && (context.overwriteExisting() || isBlank(student.getFormClass()))
                    && !context.classLabel().equalsIgnoreCase(safe(student.getFormClass()))) {
                student.setFormClass(context.classLabel());
                raw.put("formclass", context.classLabel());
                rowChanged = true;
            }
            if (context.stream() != null
                    && (context.overwriteExisting() || isBlank(student.getStream()))
                    && !context.stream().equalsIgnoreCase(safe(student.getStream()))) {
                student.setStream(context.stream());
                raw.put("stream", context.stream());
                rowChanged = true;
            }
            if (context.academicYear() != null
                    && (context.overwriteExisting() || student.getAcademicYear() == null)
                    && !context.academicYear().equals(student.getAcademicYear())) {
                student.setAcademicYear(context.academicYear());
                raw.put("academicyear", String.valueOf(context.academicYear()));
                rowChanged = true;
            }
            if (context.academicYear() != null && student.getYearOfAdmission() == null) {
                student.setYearOfAdmission(context.academicYear());
                raw.put("yearofadmission", String.valueOf(context.academicYear()));
                rowChanged = true;
            }

            if (rowChanged) {
                changed++;
                if (rawRows != null && i < rawRows.size()) {
                    rawRows.set(i, raw);
                }
            }
        }
        return changed;
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    private static String safe(String value) {
        return value == null ? "" : value;
    }

    /**
     * Batch-level defaults chosen in the import review dialog: the academic
     * year first, then the class (Form N or Grade N) and optionally a stream.
     */
    public record ImportContext(Integer academicYear,
                                String classLabel,
                                String stream,
                                boolean overwriteExisting) {

        public ImportContext {
            classLabel = classLabel == null || classLabel.isBlank() ? null : classLabel.trim();
            stream = stream == null || stream.isBlank() ? null : stream.trim();
        }

        public boolean isEmpty() {
            return academicYear == null && classLabel == null && stream == null;
        }

        /** Human-readable summary, e.g. "2026 Â· Grade 10 Â· Stream A". */
        public String describe() {
            List<String> parts = new ArrayList<>();
            if (academicYear != null) {
                parts.add(String.valueOf(academicYear));
            }
            if (classLabel != null) {
                parts.add(classLabel);
            }
            if (stream != null) {
                parts.add("Stream " + stream);
            }
            return String.join(" Â· ", parts);
        }
    }

    /**
     * Validate and commit a single corrected row: adds the student and charges Term
     * 1 fees, matching the manual add behaviour. Returns any validation errors.
     */
    public List<String> commitStudent(Student student) {
        com.schaccs.util.RoleGuard.requireDataEntry();
        List<String> errors = validateCandidate(student, List.of());
        if (!errors.isEmpty()) {
            return errors;
        }
        try {
            studentStore.add(student);
            feeCalculationService.chargeTermFees(student, AcademicTerm.TERM_1);
            return List.of();
        } catch (IllegalArgumentException e) {
            return List.of(e.getMessage());
        }
    }

    private List<String> splitCsv(String line) {
        List<String> values = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        boolean inQuotes = false;
        for (int i = 0; i < line.length(); i++) {
            char ch = line.charAt(i);
            if (ch == '"') {
                if (inQuotes && i + 1 < line.length() && line.charAt(i + 1) == '"') {
                    current.append('"');
                    i++;
                } else {
                    inQuotes = !inQuotes;
                }
            } else if (ch == ',' && !inQuotes) {
                values.add(current.toString());
                current.setLength(0);
            } else {
                current.append(ch);
            }
        }
        values.add(current.toString());
        return values;
    }

    private String normalize(String value) {
        return value == null ? "" : value.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", "");
    }

    private String value(Map<String, String> row, String... keys) {
        for (String key : keys) {
            String value = row.get(key);
            if (value != null && !value.isBlank()) {
                return value.trim();
            }
        }
        return "";
    }

    private String blankToDefault(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value;
    }

    private BoardingStatus parseBoardingStatus(String value) {
        String normalized = normalize(value);
        if (normalized.contains("day")) {
            return BoardingStatus.DAY;
        }
        return BoardingStatus.BOARDING;
    }

    private StudentStatus parseStudentStatus(String value) {
        String normalized = normalize(value);
        if (normalized.equals("inactive") || normalized.equals("false")) {
            return StudentStatus.INACTIVE;
        }
        return StudentStatus.ACTIVE;
    }

    private List<String> validateCandidate(Student student, List<Student> stagedStudents) {
        List<String> errors = new ArrayList<>(studentValidator.validate(student, true));
        String admission = student.getAdmissionNumber();
        if (admission != null && !admission.isBlank()) {
            studentService.findByAdmission(admission).ifPresent(existing ->
                    errors.add("Admission number already exists: " + admission));
            boolean duplicateInFile = stagedStudents.stream()
                    .anyMatch(s -> admission.equalsIgnoreCase(s.getAdmissionNumber()));
            if (duplicateInFile) {
                errors.add("Admission number is duplicated in the import file: " + admission);
            }
        }
        return errors;
    }

    private Integer parseInteger(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return new BigDecimal(value.trim()).intValueExact();
        } catch (Exception e) {
            return null;
        }
    }

    private void addYearFormatError(Map<String, String> row, String label, List<String> errors, String... keys) {
        if (row == null) {
            return;
        }
        String raw = value(row, keys);
        if (raw != null && !raw.isBlank() && parseInteger(raw) == null) {
            errors.add(label + " must be a number (e.g. 2026), got \"" + raw + "\".");
        }
    }

    public static final class ImportResult {
        private final int imported;
        private final int skipped;
        private final List<String> warnings;
        private final List<RowFailure> failures;

        public ImportResult(int imported, int skipped, List<String> warnings, List<RowFailure> failures) {
            this.imported = imported;
            this.skipped = skipped;
            this.warnings = List.copyOf(warnings);
            this.failures = List.copyOf(failures);
        }

        public static ImportResult failure(List<String> warnings) {
            return new ImportResult(0, 0, warnings, List.of());
        }

        public int getImported() {
            return imported;
        }

        public int getSkipped() {
            return skipped;
        }

        public List<String> getWarnings() {
            return warnings;
        }

        public boolean hasWarnings() {
            return !warnings.isEmpty();
        }

        public int getRejected() {
            return skipped;
        }

        public List<RowFailure> getFailures() {
            return failures;
        }
    }

    public static final class RowFailure {
        private final int rowNumber;
        private final String reason;

        public RowFailure(int rowNumber, String reason) {
            this.rowNumber = rowNumber;
            this.reason = reason;
        }

        public int getRowNumber() {
            return rowNumber;
        }

        public String getReason() {
            return reason;
        }
    }
}
