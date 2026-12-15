package com.schaccs.service.importer;

import com.schaccs.accounting.AccountingEngine;
import com.schaccs.config.AppConfig;
import com.schaccs.config.CurrencyConfig;
import com.schaccs.enums.AcademicTerm;
import com.schaccs.enums.BoardingStatus;
import com.schaccs.enums.StudentStatus;
import com.schaccs.model.school.TermPeriod;
import com.schaccs.model.student.Student;
import com.schaccs.model.student.StudentFeeLedger;
import com.schaccs.model.student.StudentTermBalance;
import com.schaccs.repository.PersistenceService;
import com.schaccs.service.audit.AuditService;
import com.schaccs.service.fee.FeeCalculationService;
import com.schaccs.service.school.AcademicCalendarService;
import com.schaccs.service.student.CohortReplayService;
import com.schaccs.store.LedgerStore;
import com.schaccs.store.StudentStore;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.DataFormatter;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Imports fee balances into student ledgers. Two input paths:
 *
 * <ul>
 *   <li><b>Official template</b> (recommended) â€” one fixed table with the
 *       headers Adm No / Name / Class / Stream / Boarding / Balance. BALANCE is
 *       exactly what the student still owes today and is imported verbatim;
 *       nothing is guessed.</li>
 *   <li><b>Legacy "FEES BALANCE AS AT" workbooks</b> â€” layout varies per sheet
 *       (single/split name columns, boarding markers, side-by-side tables,
 *       totals rows), so tables are located heuristically. Note that a
 *       workbook's T/FEES is billed-to-date (C/FEES + ARREARS), not the
 *       outstanding balance; prefer the template for exact figures.</li>
 * </ul>
 *
 * For newly created students the imported BALANCE is reconciled against the
 * live academic calendar and fee structure, so the ledger reads the way a
 * bursar expects: the current term's fee is charged, fees of terms that
 * already ended become arrears, paid becomes billed-to-date minus the balance,
 * and the closing balance equals the workbook figure exactly. Existing
 * students keep their billing history â€” only their arrears are adjusted.
 * The source file is never modified.
 */
public class FeesBalanceImportService {

    private static final Pattern FORM_TITLE = Pattern.compile(
            "(?i)\\bFORM\\s+(ONE|TWO|THREE|FOUR|FIVE|SIX|1|2|3|4|5|6)(?:\\s+([A-Z])(?=\\s|\\d|$))?");
    private static final Pattern GRADE_TITLE = Pattern.compile(
            "(?i)\\bGRADE\\s+(EIGHT|NINE|TEN|ELEVEN|TWELVE|8|9|10|11|12)(?:\\s+([A-Z])(?=\\s|\\d|$))?");
    private static final Pattern SHEET_NAME = Pattern.compile("(?i)^F(\\d)([A-Z]*)(\\d*)$");
    private static final Pattern GRADE_SHEET = Pattern.compile("(?i)^G\\s*([1-9]\\d*)\\s*([A-Z]*)(?:\\s*[-]?\\d*)?$");

    private final StudentStore studentStore;
    private final AuditService auditService;
    private final FeeCalculationService feeCalc;
    private final AcademicCalendarService calendarService;
    private final AccountingEngine accountingEngine;

    public FeesBalanceImportService() {
        this(StudentStore.getInstance(), new AuditService(), new FeeCalculationService(),
                new AcademicCalendarService());
    }

    public FeesBalanceImportService(StudentStore studentStore, AuditService auditService,
                                     FeeCalculationService feeCalc,
                                     AcademicCalendarService calendarService) {
        this.studentStore = studentStore;
        this.auditService = auditService;
        this.feeCalc = feeCalc;
        this.calendarService = calendarService;
        this.accountingEngine = new AccountingEngine();
    }

    /**
     * Import context for a fees-balance batch: the calendar year the workbook
     * belongs to (balances are booked against that year), the batch id, the
     * bursar who ran the import and the time it happened, plus the optional
     * batch class ("Form 3" / "Grade 10") and stream chosen after the year â€”
     * used to fill rows whose class could not be inferred from the sheet.
     * Carried through to the audit log so each import is fully traceable.
     */
    public record ImportContext(int year, String batchId, String importedBy,
                                java.time.LocalDateTime importedAt,
                                String defaultClassLabel, String defaultStream) {

        public ImportContext {
            defaultClassLabel = defaultClassLabel == null || defaultClassLabel.isBlank()
                    ? null : defaultClassLabel.trim();
            defaultStream = defaultStream == null || defaultStream.isBlank()
                    ? null : defaultStream.trim();
        }

        public static ImportContext of(int year, String importedBy) {
            return of(year, importedBy, null, null);
        }

        public static ImportContext of(int year, String importedBy, String classLabel, String stream) {
            return new ImportContext(year, "BATCH-" + java.util.UUID.randomUUID()
                    .toString().substring(0, 8).toUpperCase(), importedBy,
                    java.time.LocalDateTime.now(), classLabel, stream);
        }
    }

    /**
     * Fill the batch class/stream into staged rows before review: every row
     * whose Form column could not be inferred gets the given label
     * ("Form 3" / "Grade 10") and optional stream, so it no longer blocks the
     * import. Blank cells only unless {@code overwrite} is set.
     *
     * @return how many rows were changed
     */
    public int applyWorkbookDefaults(List<FeesBalanceRow> rows, String classLabel,
                                     String stream, boolean overwrite) {
        boolean hasClass = classLabel != null && !classLabel.isBlank();
        boolean hasStream = stream != null && !stream.isBlank();
        if (!hasClass && !hasStream) {
            return 0;
        }
        int changed = 0;
        for (FeesBalanceRow row : rows) {
            if ("Skipped".equals(row.getMatchStatus())) {
                continue;
            }
            boolean rowChanged = false;
            if (hasClass
                    && (overwrite || isBlank(row.getFormClass()))
                    && !classLabel.trim().equalsIgnoreCase(safe(row.getFormClass()))) {
                row.setFormClass(classLabel.trim());
                rowChanged = true;
            }
            if (hasStream
                    && (overwrite || isBlank(row.getStream()))
                    && !stream.trim().equalsIgnoreCase(safe(row.getStream()))) {
                row.setStream(stream.trim());
                rowChanged = true;
            }
            if (rowChanged) {
                changed++;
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
     * Parse the whole workbook into staged rows (one per student entry found on
     * any sheet). No validation is performed here â€” callers review via
     * {@link #scrutinize(List)} before applying.
     */
    public List<FeesBalanceRow> parseWorkbook(Path path) {
        try (Workbook workbook = new XSSFWorkbook(Files.newInputStream(path))) {
            return parseWorkbook(workbook);
        } catch (IOException e) {
            throw new UncheckedIOException("Could not read the workbook: " + e.getMessage(), e);
        }
    }

    public List<FeesBalanceRow> parseWorkbook(Workbook workbook) {
        if (looksLikeTemplate(workbook)) {
            return parseTemplateSheet(workbook.getSheetAt(0));
        }
        List<FeesBalanceRow> rows = new ArrayList<>();
        DataFormatter formatter = new DataFormatter();
        formatter.setUseCachedValuesForFormulaCells(true);
        for (int s = 0; s < workbook.getNumberOfSheets(); s++) {
            Sheet sheet = workbook.getSheetAt(s);
            List<FeesBalanceRow> sheetRows = parseSheet(sheet, formatter);
            if (sheetRows.isEmpty() && hasContent(sheet, formatter)) {
                rows.add(skippedRow(sheet.getSheetName(), "No student table found (sheet skipped)"));
            } else {
                rows.addAll(sheetRows);
            }
        }
        return rows;
    }

    // ------------------------------------------------------- fixed template

    /**
     * True when the first sheet carries the official template header set
     * (Adm No / Name / Class / Stream / Boarding / Balance). Template files are
     * read strictly â€” BALANCE is imported exactly as typed, with no column
     * guessing.
     */
    private boolean looksLikeTemplate(Workbook workbook) {
        Sheet sheet = workbook.getNumberOfSheets() == 0 ? null : workbook.getSheetAt(0);
        if (sheet == null) {
            return false;
        }
        DataFormatter formatter = new DataFormatter();
        int max = Math.min(sheet.getLastRowNum(), 5);
        for (int r = 0; r <= max; r++) {
            Row row = sheet.getRow(r);
            if (row == null) {
                continue;
            }
            boolean hasAdm = false;
            boolean hasName = false;
            boolean hasClass = false;
            boolean hasStream = false;
            boolean hasBoarding = false;
            boolean hasBalance = false;
            for (int c = 0; c <= row.getLastCellNum(); c++) {
                String normalized = normalize(cellText(row, c, formatter));
                if (normalized.equals("admno") || normalized.equals("admissionno")
                        || normalized.equals("admissionnumber")) {
                    hasAdm = true;
                } else if (normalized.equals("name")) {
                    hasName = true;
                } else if (normalized.equals("class") || normalized.equals("formclass")) {
                    hasClass = true;
                } else if (normalized.equals("stream")) {
                    hasStream = true;
                } else if (normalized.equals("boarding")) {
                    hasBoarding = true;
                } else if (normalized.equals("balance")) {
                    hasBalance = true;
                }
            }
            if (hasAdm && hasName && hasClass && hasStream && hasBoarding && hasBalance) {
                return true;
            }
        }
        return false;
    }

    /** Strict mapping of the fixed template table: one row per student. */
    private List<FeesBalanceRow> parseTemplateSheet(Sheet sheet) {
        List<FeesBalanceRow> rows = new ArrayList<>();
        DataFormatter formatter = new DataFormatter();
        int lastRow = sheet.getLastRowNum();
        int headerRow = -1;
        TemplateColumns cols = null;
        for (int r = 0; r <= Math.min(lastRow, 5); r++) {
            Row row = sheet.getRow(r);
            if (row == null) {
                continue;
            }
            TemplateColumns candidate = new TemplateColumns();
            for (int c = 0; c <= row.getLastCellNum(); c++) {
                String normalized = normalize(cellText(row, c, formatter));
                if (normalized.equals("admno") || normalized.equals("admissionno")
                        || normalized.equals("admissionnumber")) {
                    candidate.adm = c;
                } else if (normalized.equals("name")) {
                    candidate.name = c;
                } else if (normalized.equals("class") || normalized.equals("formclass")) {
                    candidate.formClass = c;
                } else if (normalized.equals("stream")) {
                    candidate.stream = c;
                } else if (normalized.equals("boarding")) {
                    candidate.boarding = c;
                } else if (normalized.equals("balance")) {
                    candidate.balance = c;
                }
            }
            if (candidate.isComplete()) {
                headerRow = r;
                cols = candidate;
                break;
            }
        }
        if (cols == null) {
            throw new IllegalArgumentException(
                    "The fees-balance template is missing its headers. Download the template again and "
                            + "fill it in without renaming the columns.");
        }
        for (int r = headerRow + 1; r <= lastRow; r++) {
            Row row = sheet.getRow(r);
            if (row == null) {
                continue;
            }
            String name = cellText(row, cols.name, formatter);
            String balanceRaw = cellText(row, cols.balance, formatter);
            if (name.isBlank() && balanceRaw.isBlank()) {
                continue;
            }
            FeesBalanceRow out = new FeesBalanceRow(sheet.getSheetName(), r + 1);
            out.setName(name);
            out.setAdmissionNumber(cols.adm >= 0 ? cellText(row, cols.adm, formatter) : "");
            out.setFormClass(cols.formClass >= 0 ? cellText(row, cols.formClass, formatter) : "");
            out.setStream(cols.stream >= 0 ? cellText(row, cols.stream, formatter) : "");
            BoardingStatus boarding = cols.boarding >= 0
                    ? parseBoardingMarker(cellText(row, cols.boarding, formatter))
                    : null;
            out.setBoardingStatus(boarding == null ? BoardingStatus.BOARDING : boarding);
            // BALANCE is exactly what the student still owes today.
            out.setTotalFees(amount(row, cols.balance, formatter));
            rows.add(out);
        }
        return rows;
    }

    private static final class TemplateColumns {
        private int adm = -1;
        private int name = -1;
        private int formClass = -1;
        private int stream = -1;
        private int boarding = -1;
        private int balance = -1;

        private boolean isComplete() {
            return name >= 0 && adm >= 0 && formClass >= 0 && stream >= 0
                    && boarding >= 0 && balance >= 0;
        }
    }

    /**
     * Cross-check every staged row against the student registry and the numbers
     * on the sheet: match status, missing details, inconsistent totals, penalty
     * and credit balances. Populates each row's status and warnings.
     */
    public void scrutinize(List<FeesBalanceRow> rows) {
        Map<String, FeesBalanceRow> seenAdm = new HashMap<>();
        for (FeesBalanceRow row : rows) {
            // A sheet-level skip marker carries the original reason (e.g. payroll
            // sheet, empty sheet). Never erase it and never re-label it as data.
            if ("Skipped".equals(row.getMatchStatus())) {
                continue;
            }
            List<String> warnings = row.getWarnings();
            warnings.clear();
            if (row.getName() == null || row.getName().isBlank()) {
                warnings.add("No name");
            }
            if (row.getAdmissionNumber() == null || row.getAdmissionNumber().isBlank()) {
                warnings.add("No admission number");
            }
            if (row.getFormClass() == null || row.getFormClass().isBlank()) {
                warnings.add("Class not inferred - edit Form column");
            }
            if (row.getSheetTableCount() > 1 && !row.isTableSelected()) {
                warnings.add("Multiple tables on sheet - select the table to import (table "
                        + row.getTableIndex() + " of " + row.getSheetTableCount() + ")");
            }
            checkTotals(row, warnings);
            if (row.getPenalty().signum() > 0) {
                warnings.add("PENALTY " + format(row.getPenalty()) + " is added to the balance");
            }
            if (row.getTotalFees().signum() < 0) {
                warnings.add("Credit balance - imported as advance");
            }
            if (row.getBalance().signum() == 0
                    && row.getCurrentFees().signum() == 0
                    && row.getArrears().signum() == 0
                    && row.getPenalty().signum() == 0) {
                warnings.add("Zero balance");
            }
            String admKey = row.getAdmissionNumber() == null ? "" : row.getAdmissionNumber().trim();
            if (!admKey.isEmpty()) {
                FeesBalanceRow first = seenAdm.putIfAbsent(admKey, row);
                if (first != null) {
                    boolean sameSheet = first.getSheetName() != null
                            && first.getSheetName().equals(row.getSheetName());
                    if (sameSheet) {
                        warnings.add("Duplicate admission number in sheet (also row " + first.getRowNumber()
                                + " on " + first.getSheetName() + ")");
                    } else {
                        warnings.add("Duplicate admission number in file (also row " + first.getRowNumber()
                                + " on " + first.getSheetName() + ")");
                    }
                }
            }
            List<Student> nameMatches = blankAdmissionNameMatches(row);
            Student existing = findExisting(row);
            if (existing != null) {
                row.setMatchStatus("Existing");
                boolean admMatch = row.getAdmissionNumber() != null
                        && row.getAdmissionNumber().equalsIgnoreCase(existing.getAdmissionNumber());
                if (!admMatch) {
                    warnings.add("Matched existing student by name (no admission number)");
                }
            } else {
                row.setMatchStatus("New");
                if (row.getAdmissionNumber() != null && row.getAdmissionNumber().isBlank()
                        && nameMatches.size() > 1) {
                    warnings.add("Ambiguous name match - " + nameMatches.size()
                            + " existing students share this name; add the admission number");
                }
            }
        }
    }

    /**
     * Apply the staged rows: create unmatched students in the registry and write
     * each included student's opening balance into their fee ledger (T/FEES plus
     * penalty as arrears; a credit balance becomes advance). Existing students
     * keep their registry details and only get the balance updated.
     */
    public ApplyResult apply(List<FeesBalanceRow> rows) {
        com.schaccs.util.RoleGuard.requireDataEntry();
        return apply(rows, ImportContext.of(AppConfig.getInstance().getAcademicYear(),
                AppConfig.getInstance().getCurrentUser()));
    }

    /**
     * Apply the staged rows against a specific calendar year: unmatched students
     * are created in the registry for that year and each included student's
     * opening balance is written into their fee ledger (T/FEES plus penalty as
     * arrears; a credit balance becomes advance). The whole batch is recorded in
     * the audit trail with its batch id, bursar and import timestamp.
     */
    public ApplyResult apply(List<FeesBalanceRow> rows, ImportContext context) {
        com.schaccs.util.RoleGuard.requireDataEntry();
        int created = 0;
        int existing = 0;
        int skipped = 0;
        int credits = 0;
        List<String> warnings = new ArrayList<>();
        int fallbackYear = context.year();
        Map<Integer, Integer> perYear = new java.util.TreeMap<>();
        // Process oldest year first so that when a student appears on several
        // sheets the most recent workbook year is the one that lands last.
        List<FeesBalanceRow> ordered = new ArrayList<>(rows);
        ordered.sort(Comparator.comparingInt(r -> rowYear(r, fallbackYear)));
        for (FeesBalanceRow row : ordered) {
            if (!row.isInclude()) {
                skipped++;
                continue;
            }
            if (row.getName() == null || row.getName().isBlank()) {
                warnings.add("Skipped " + label(row) + ": no name");
                skipped++;
                continue;
            }
            if (row.getSheetTableCount() > 1 && !row.isTableSelected()) {
                warnings.add("Skipped " + label(row) + ": table not selected for sheet "
                        + row.getSheetName());
                skipped++;
                continue;
            }
            String adm = row.getAdmissionNumber() == null ? "" : row.getAdmissionNumber().trim();
            if (adm.isEmpty() && blankAdmissionNameMatches(row).size() > 1) {
                warnings.add("Skipped " + label(row)
                        + ": ambiguous name match - multiple existing students share this name");
                skipped++;
                continue;
            }
            int year = rowYear(row, fallbackYear);
            Student student = findExisting(row);
            if (student == null) {
                student = new Student();
                student.setAdmissionNumber(row.getAdmissionNumber());
                student.setName(row.getName());
                student.setFormClass(row.getFormClass());
                student.setStream(row.getStream());
                student.setBoardingStatus(row.getBoardingStatus() == null
                        ? BoardingStatus.BOARDING : row.getBoardingStatus());
                student.setGender("Male");
                student.setStatus(StudentStatus.ACTIVE);
                student.setAcademicYear(year);
                student.setYearOfAdmission(year);
                try {
                    studentStore.add(student);
                } catch (IllegalArgumentException e) {
                    warnings.add("Skipped " + label(row) + ": " + e.getMessage());
                    skipped++;
                    continue;
                }
                StudentFeeLedger ledger = studentStore.getLedger(student.getId());
                LedgerState before = LedgerState.capture(ledger);
                java.util.Set<String> txSnapshot = transactionIds();
                try {
                    applyNewStudentBalance(student, row, year);
                    created++;
                    perYear.merge(year, 1, Integer::sum);
                } catch (RuntimeException e) {
                    before.restore(ledger);
                    LedgerStore.getInstance().rollbackToSnapshot(txSnapshot);
                    studentStore.remove(student);
                    warnings.add("Skipped " + label(row) + ": " + e.getMessage());
                    skipped++;
                    continue;
                }
            } else {
                StudentFeeLedger ledger = studentStore.getLedger(student.getId());
                LedgerState before = LedgerState.capture(ledger);
                java.util.Set<String> txSnapshot = transactionIds();
                try {
                    reconcileExistingBalance(student, row, year);
                    existing++;
                    perYear.merge(year, 1, Integer::sum);
                } catch (RuntimeException e) {
                    before.restore(ledger);
                    LedgerStore.getInstance().rollbackToSnapshot(txSnapshot);
                    warnings.add("Skipped " + label(row) + ": " + e.getMessage());
                    skipped++;
                    continue;
                }
            }
            if (row.getBalance().signum() < 0) {
                credits++;
            }
        }
        PersistenceService.getInstance().saveAll();
        StringBuilder yearsJson = new StringBuilder("{");
        for (Map.Entry<Integer, Integer> e : perYear.entrySet()) {
            if (yearsJson.length() > 1) yearsJson.append(",");
            yearsJson.append("\"").append(e.getKey()).append("\":").append(e.getValue());
        }
        yearsJson.append("}");
        auditService.log("FEES_BALANCE_IMPORT", "System", "ALL",
                "{\"year\":" + fallbackYear
                        + ",\"years\":" + yearsJson
                        + ",\"batchId\":\"" + context.batchId()
                        + "\",\"importedBy\":\"" + context.importedBy()
                        + "\",\"importedAt\":\"" + context.importedAt()
                        + "\",\"created\":" + created + ",\"existing\":" + existing
                        + ",\"skipped\":" + skipped + "}");
        return new ApplyResult(created, existing, skipped, credits, warnings);
    }

    private int rowYear(FeesBalanceRow row, int fallbackYear) {
        return row.getSheetYear() != null ? row.getSheetYear() : fallbackYear;
    }

    private java.util.Set<String> transactionIds() {
        java.util.Set<String> ids = new java.util.HashSet<>();
        for (var tx : LedgerStore.getInstance().getTransactions()) {
            ids.add(tx.getId());
        }
        return ids;
    }

    private static final class LedgerState {
        private final Map<String, BigDecimal> charged;
        private final Map<String, BigDecimal> paid;
        private final BigDecimal arrears;
        private final BigDecimal advance;
        private final AcademicTerm currentTerm;

        private LedgerState(StudentFeeLedger ledger) {
            this.charged = new java.util.LinkedHashMap<>(ledger.getChargedByVotehead());
            this.paid = new java.util.LinkedHashMap<>(ledger.getPaidByVotehead());
            this.arrears = ledger.getArrears();
            this.advance = ledger.getAdvance();
            this.currentTerm = ledger.getCurrentTerm();
        }

        static LedgerState capture(StudentFeeLedger ledger) {
            return new LedgerState(ledger);
        }

        void restore(StudentFeeLedger ledger) {
            ledger.restoreChargedByVotehead(charged);
            ledger.restorePaidByVotehead(paid);
            ledger.setArrears(arrears);
            ledger.setAdvance(advance);
            ledger.setCurrentTerm(currentTerm);
        }
    }

    // ------------------------------------------------------------------ parse

    private List<FeesBalanceRow> parseSheet(Sheet sheet, DataFormatter formatter) {
        List<FeesBalanceRow> rows = new ArrayList<>();
        int lastRow = sheet.getLastRowNum();
        List<HeaderTable> tables = findHeaderTables(sheet, formatter, lastRow);
        if (tables.isEmpty()) {
            return rows;
        }
        Integer sheetYear = deriveSheetYear(sheet, formatter);
        int tableCount = tables.size();
        for (int ti = 0; ti < tables.size(); ti++) {
            HeaderTable table = tables.get(ti);
            String[] inferred = inferClassAndStream(sheet, table.nameCol);
            boolean markerColumn = sheetUsesBoardingMarkers(sheet, table, formatter, lastRow);
            String tableLabel = tableLabel(sheet, table, ti, formatter);
            for (int r = table.rowIndex + 1; r <= lastRow; r++) {
                Row row = sheet.getRow(r);
                if (row == null) {
                    continue;
                }
                parseDataRow(sheet.getSheetName(), row, table, inferred, markerColumn, formatter, rows,
                        sheetYear, ti + 1, tableCount, tableLabel);
            }
        }
        return rows;
    }

    /**
     * Derives the workbook year for a sheet: first from the sheet name
     * (F4Y18 -> 2018, F4 Y17 -> 2017, G 10-26 -> 2026), then from the title
     * text. Returns null when the sheet carries no year, in which case the
     * caller falls back to the selected import year.
     */
    private Integer deriveSheetYear(Sheet sheet, DataFormatter formatter) {
        String name = sheet.getSheetName() == null ? "" : sheet.getSheetName().trim();
        Matcher f = Pattern.compile("(?i)^F\\s*\\d\\s*[A-Z]*\\s*(\\d{2})$").matcher(name);
        if (f.matches()) {
            return twoDigitYear(f.group(1));
        }
        Matcher g = Pattern.compile("(?i)^G\\s*\\d+\\s*[- ]\\s*(\\d{2})$").matcher(name);
        if (g.matches()) {
            return twoDigitYear(g.group(1));
        }
        Matcher g2 = Pattern.compile("(?i)^G\\s*\\d+\\s*(\\d{2})$").matcher(name);
        if (g2.matches()) {
            return twoDigitYear(g2.group(1));
        }
        int max = Math.min(sheet.getLastRowNum(), 5);
        Pattern yearPattern = Pattern.compile("\\b(19|20)\\d{2}\\b");
        for (int r = 0; r <= max; r++) {
            Row row = sheet.getRow(r);
            if (row == null) continue;
            for (int c = 0; c <= row.getLastCellNum(); c++) {
                String v = cellText(row, c, formatter);
                if (v.isEmpty()) continue;
                Matcher ym = yearPattern.matcher(v);
                if (ym.find()) {
                    return Integer.parseInt(ym.group());
                }
            }
        }
        return null;
    }

    private Integer twoDigitYear(String yy) {
        int n = Integer.parseInt(yy);
        return n <= 50 ? 2000 + n : 1900 + n;
    }

    private String tableLabel(Sheet sheet, HeaderTable table, int index, DataFormatter formatter) {
        for (int r = 0; r <= Math.min(table.rowIndex, sheet.getLastRowNum()); r++) {
            Row row = sheet.getRow(r);
            if (row == null) continue;
            for (int c = Math.max(0, table.startCol); c < table.endCol && c <= row.getLastCellNum(); c++) {
                String v = cellText(row, c, formatter);
                if (isFormTitle(v) || (v.length() > 12 && v.matches(".*[A-Za-z].*"))) {
                    return v.length() > 60 ? v.substring(0, 60) : v;
                }
            }
        }
        return "Table " + (index + 1);
    }

    private List<HeaderTable> findHeaderTables(Sheet sheet, DataFormatter formatter, int lastRow) {
        List<HeaderTable> tables = new ArrayList<>();
        for (int r = 0; r <= lastRow; r++) {
            Row row = sheet.getRow(r);
            if (row == null) {
                continue;
            }
            Map<Integer, String> rowHeaders = new HashMap<>();
            List<Integer> nameCols = new ArrayList<>();
            int lastCell = row.getLastCellNum() - 1;
            for (int c = 0; c <= lastCell; c++) {
                String normalized = normalize(cellText(row, c, formatter));
                if (normalized.isEmpty()) {
                    continue;
                }
                rowHeaders.put(c, normalized);
                if (normalized.contains("name")) {
                    nameCols.add(c);
                }
            }
            if (nameCols.isEmpty()) {
                continue;
            }
            // Every NAMES header starts its own table. Side-by-side tables on the
            // same sheet share rows, so each table gets its own column range
            // and only the headers inside that range are mapped for it.
            int[] starts = new int[nameCols.size()];
            for (int i = 0; i < nameCols.size(); i++) {
                starts[i] = blockStart(rowHeaders, nameCols.get(i));
            }
            for (int i = 0; i < nameCols.size(); i++) {
                int start = starts[i];
                int end = i + 1 < nameCols.size() ? starts[i + 1] : lastCell + 1;
                int nameCol = nameCols.get(i);
                if (nameCol < start || nameCol >= end) {
                    continue;
                }
                Map<Integer, String> headers = new HashMap<>();
                boolean hasAdm = false;
                for (Map.Entry<Integer, String> e : rowHeaders.entrySet()) {
                    if (e.getKey() >= start && e.getKey() < end) {
                        headers.put(e.getKey(), e.getValue());
                        if (e.getValue().contains("adm")) {
                            hasAdm = true;
                        }
                    }
                }
                if (!hasAdm) {
                    continue;
                }
                HeaderTable table = new HeaderTable(r, nameCol, start, end, headers);
                for (Map.Entry<Integer, String> e : headers.entrySet()) {
                    classify(e.getKey(), e.getValue(), table);
                }
                tables.add(table);
            }
        }
        return tables;
    }

    /**
     * First column of the table header block that ends at the NAMES column.
     * Walks left over the leading index header columns (e.g. NO.) and stops at
     * a blank separator or at a value column that belongs to the previous table.
     */
    private int blockStart(Map<Integer, String> rowHeaders, int nameCol) {
        int c = nameCol - 1;
        int lowest = Math.max(0, nameCol - 3);
        while (c >= lowest) {
            String header = rowHeaders.get(c);
            if (header == null || isValueHeader(header)) {
                break;
            }
            c--;
        }
        return c + 1;
    }

    private boolean isValueHeader(String header) {
        return header.contains("adm") || header.contains("cfees") || header.contains("tfees")
                || header.contains("fees") || header.contains("arrear") || header.contains("amount")
                || header.contains("balance") || header.contains("penalt") || header.contains("board")
                || header.equals("b") || header.equals("d")
                || header.equals("bd") || header.equals("db");
    }

    private void classify(int col, String header, HeaderTable table) {
        if (header.contains("adm")) {
            table.admCol = col;
        } else if (header.equals("b") || header.equals("bd") || header.equals("db") || header.contains("board")) {
            table.boardingCol = col;
        } else if (header.contains("cfees") || (header.contains("fees") && header.contains("current"))) {
            table.cfeesCol = col;
        } else if (header.contains("arrear")) {
            table.arrearsCol = col;
        } else if (header.contains("tfees") || header.contains("totalfees")) {
            table.tfeesCol = col;
        } else if (header.contains("penalt")) {
            table.penaltyCol = col;
        } else if (header.equals("amount")) {
            table.tfeesCol = col;
        }
    }

    private void parseDataRow(String sheetName, Row row, HeaderTable table, String[] inferred,
                              boolean markerColumn, DataFormatter formatter, List<FeesBalanceRow> rows,
                              Integer sheetYear, int tableIndex, int sheetTableCount, String tableLabel) {
        String name = readName(row, table, formatter);
        if (name.isBlank() || looksLikeTotal(name)) {
            return;
        }
        FeesBalanceRow out = new FeesBalanceRow(sheetName, row.getRowNum() + 1);
        out.setName(name);
        out.setSheetYear(sheetYear);
        out.setTableIndex(tableIndex);
        out.setSheetTableCount(sheetTableCount);
        out.setTableLabel(tableLabel);
        out.setTableSelected(sheetTableCount <= 1);
        out.setFormClass(inferred[0]);
        out.setStream(inferred[1]);
        if (table.admCol >= 0) {
            out.setAdmissionNumber(cellText(row, table.admCol, formatter));
        }
        BoardingStatus boarding = readBoarding(row, table, markerColumn, formatter);
        if (boarding != null) {
            out.setBoardingStatus(boarding);
        } else if (markerColumn) {
            out.setBoardingStatus(BoardingStatus.DAY);
        }
        if (table.cfeesCol >= 0 || table.arrearsCol >= 0) {
            out.setHasBreakdown(true);
        }
        if (table.cfeesCol >= 0) {
            out.setCurrentFees(amount(row, table.cfeesCol, formatter));
        }
        if (table.arrearsCol >= 0) {
            out.setArrears(amount(row, table.arrearsCol, formatter));
        }
        if (table.tfeesCol >= 0) {
            out.setTotalFees(amount(row, table.tfeesCol, formatter));
        }
        if (table.penaltyCol >= 0) {
            out.setPenalty(amount(row, table.penaltyCol, formatter));
        }
        rows.add(out);
    }

    /**
     * Build the student name from the name column, expanding into neighbouring
     * cells when the sheet splits names across columns (e.g. FELIX | KIMTAI) or
     * leaves the header blank next to the NAMES column.
     */
    private String readName(Row row, HeaderTable table, DataFormatter formatter) {
        int nc = table.nameCol;
        StringBuilder sb = new StringBuilder();
        int c = nc - 1;
        // Names may start one or two columns left of the NAMES header when the
        // header block is offset from the data columns (e.g. F4X19, F4E24,
        // F4W25). Walk left while the cell holds a name token and is not a
        // labelled header/value column.
        int lowest = Math.max(0, table.startCol - 3);
        while (c >= lowest) {
            if (table.headers.containsKey(c)) {
                break;
            }
            String v = cellText(row, c, formatter);
            if (!isNameToken(v)) {
                break;
            }
            sb.insert(0, v + " ");
            c--;
        }
        String core = cellText(row, nc, formatter);
        if (!isNameToken(core)) {
            return sb.toString().trim();
        }
        sb.append(core);
        c = nc + 1;
        while (c <= row.getLastCellNum() && c < table.endCol) {
            if (table.headers.containsKey(c)) {
                break;
            }
            String v = cellText(row, c, formatter);
            if (!isNameToken(v) || isMarker(v)) {
                break;
            }
            sb.append(" ").append(v);
            c++;
        }
        return sb.toString().trim();
    }

    private BoardingStatus readBoarding(Row row, HeaderTable table, boolean markerColumn, DataFormatter formatter) {
        if (table.boardingCol >= 0) {
            return parseBoardingMarker(cellText(row, table.boardingCol, formatter));
        }
        if (!markerColumn) {
            return null;
        }
        int end = Math.min(Math.min(table.nameCol + 5, table.endCol - 1), row.getLastCellNum());
        for (int c = table.nameCol + 1; c <= end; c++) {
            BoardingStatus status = parseBoardingMarker(cellText(row, c, formatter));
            if (status != null) {
                return status;
            }
        }
        return null;
    }

    /**
     * Detect whether a sheet uses a boarding marker column (labelled or unlabelled
     * B/D values near the names). Sheets with markers treat a missing marker as a
     * Day student; sheets without one default everyone to Boarding.
     */
    private boolean sheetUsesBoardingMarkers(Sheet sheet, HeaderTable table, DataFormatter formatter, int lastRow) {
        if (table.boardingCol >= 0) {
            return true;
        }
        int scanned = 0;
        for (int r = table.rowIndex + 1; r <= lastRow && scanned < 40; r++, scanned++) {
            Row row = sheet.getRow(r);
            if (row == null) {
                continue;
            }
            int end = Math.min(Math.min(table.nameCol + 5, table.endCol - 1), row.getLastCellNum());
            for (int c = table.nameCol + 1; c <= end; c++) {
                if (parseBoardingMarker(cellText(row, c, formatter)) != null) {
                    return true;
                }
            }
        }
        return false;
    }

    private String[] inferClassAndStream(Sheet sheet, int nameCol) {
        String name = sheet.getSheetName().trim();
        String[] fromSheet = parseFormText(name);
        if (fromSheet != null) {
            return fromSheet;
        }
        String[] fromTitle = parseFormText(titleNearTable(sheet, nameCol));
        if (fromTitle != null) {
            return fromTitle;
        }
        if (!name.isEmpty() && Character.isLetter(name.charAt(0))) {
            return new String[]{"", String.valueOf(Character.toUpperCase(name.charAt(0)))};
        }
        return new String[]{"", ""};
    }

    private String titleNearTable(Sheet sheet, int nameCol) {
        DataFormatter formatter = new DataFormatter();
        int max = Math.min(sheet.getLastRowNum(), 5);
        for (int r = 0; r <= max; r++) {
            Row row = sheet.getRow(r);
            if (row == null) {
                continue;
            }
            for (int c = 0; c <= row.getLastCellNum(); c++) {
                String v = cellText(row, c, formatter).trim();
                if (c == nameCol && isFormTitle(v)) {
                    return v;
                }
            }
        }
        for (int r = 0; r <= max; r++) {
            Row row = sheet.getRow(r);
            if (row == null) {
                continue;
            }
            for (int c = 0; c <= row.getLastCellNum(); c++) {
                String v = cellText(row, c, formatter).trim();
                if (c >= nameCol - 3 && c <= nameCol + 3 && isFormTitle(v)) {
                    return v;
                }
            }
        }
        return "";
    }

    private boolean isFormTitle(String value) {
        return !value.isEmpty()
                && (value.matches("(?i).*\\bFORM\\s+(ONE|TWO|THREE|FOUR|FIVE|SIX|1|2|3|4|5|6)\\b.*")
                || value.matches("(?i).*\\bGRADE\\s+(EIGHT|NINE|TEN|ELEVEN|TWELVE|8|9|10|11|12)\\b.*"));
    }

    private String[] parseFormText(String text) {
        if (text == null) {
            return null;
        }
        Matcher form = FORM_TITLE.matcher(text);
        if (form.find()) {
            String formClass = formWordToClass(form.group(1));
            String stream = form.group(2) == null ? "" : form.group(2).trim();
            return new String[]{formClass, stream};
        }
        Matcher grade = GRADE_TITLE.matcher(text);
        if (grade.find()) {
            String formClass = gradeWordToClass(grade.group(1));
            String stream = grade.group(2) == null ? "" : grade.group(2).trim();
            return new String[]{formClass, stream};
        }
        Matcher sheet = SHEET_NAME.matcher(text);
        if (sheet.matches()) {
            String formClass = "Form " + sheet.group(1);
            String stream = sheet.group(2) == null ? "" : sheet.group(2).trim();
            return new String[]{formClass, stream};
        }
        Matcher gradeSheet = GRADE_SHEET.matcher(text);
        if (gradeSheet.matches()) {
            String formClass = "Grade " + gradeSheet.group(1);
            String stream = gradeSheet.group(2) == null ? "" : gradeSheet.group(2).trim();
            return new String[]{formClass, stream};
        }
        return null;
    }

    private String formWordToClass(String token) {
        switch (token.toLowerCase(Locale.ROOT)) {
            case "one":
            case "1":
                return "Form 1";
            case "two":
            case "2":
                return "Form 2";
            case "three":
            case "3":
                return "Form 3";
            case "four":
            case "4":
                return "Form 4";
            case "five":
            case "5":
                return "Form 5";
            case "six":
            case "6":
                return "Form 6";
            default:
                return "Form " + token;
        }
    }

    private String gradeWordToClass(String token) {
        switch (token.toLowerCase(Locale.ROOT)) {
            case "eight":
            case "8":
                return "Grade 8";
            case "nine":
            case "9":
                return "Grade 9";
            case "ten":
            case "10":
                return "Grade 10";
            case "eleven":
            case "11":
                return "Grade 11";
            case "twelve":
            case "12":
                return "Grade 12";
            default:
                return "Grade " + token;
        }
    }

    private boolean hasContent(Sheet sheet, DataFormatter formatter) {
        int max = Math.min(sheet.getLastRowNum(), 20);
        for (int r = 0; r <= max; r++) {
            Row row = sheet.getRow(r);
            if (row == null) {
                continue;
            }
            for (int c = 0; c <= row.getLastCellNum(); c++) {
                if (!cellText(row, c, formatter).isBlank()) {
                    return true;
                }
            }
        }
        return false;
    }

    // ----------------------------------------------------------------- apply

    private Student findExisting(FeesBalanceRow row) {
        String adm = row.getAdmissionNumber() == null ? "" : row.getAdmissionNumber().trim();
        if (!adm.isEmpty()) {
            // A non-blank admission number is authoritative: never fall back to
            // a name match, because two different students can share a name.
            return studentStore.findByAdmissionNumber(adm).orElse(null);
        }
        List<Student> matches = blankAdmissionNameMatches(row);
        return matches.size() == 1 ? matches.get(0) : null;
    }

    private List<Student> blankAdmissionNameMatches(FeesBalanceRow row) {
        String normalizedName = normalizeName(row.getName());
        List<Student> matches = new ArrayList<>();
        if (normalizedName.isEmpty()) {
            return matches;
        }
        for (Student student : studentStore.getStudents()) {
            if (normalizedName.equals(normalizeName(student.getName()))) {
                matches.add(student);
            }
        }
        return matches;
    }

    private String normalizeName(String value) {
        return value == null ? "" : value.trim().replaceAll("\\s+", " ").toLowerCase(Locale.ROOT);
    }

    /**
     * Land the imported BALANCE for a newly created student, reconciled against
     * the live academic calendar and fee structure so the ledger reads the way
     * a bursar expects:
     *
     * <ul>
     *   <li><b>charged</b> â€” the CURRENT term's fee from the structure (posted
     *       per votehead; also pins the ledger's current term so the Pay
     *       workspace shows this term's expectation, not an ended one)</li>
     *   <li><b>arrears</b> â€” the fees of the terms that already ended before it</li>
     *   <li><b>paid</b> â€” billed to date minus the imported balance (waterfall,
     *       earliest term first)</li>
     *   <li><b>balance</b> â€” exactly the figure from the workbook</li>
     * </ul>
     *
     * A credit balance settles all billing and lands as advance. Without a
     * calendar period or fee structure there is nothing to reconcile against,
     * so the balance falls back to plain arrears. Per-term snapshots are
     * written for the year so far so termly balances stay continuous.
     */
    private void applyNewStudentBalance(Student student, FeesBalanceRow row, int year) {
        StudentFeeLedger ledger = studentStore.getLedger(student.getId());
        BigDecimal balance = row.getBalance();
        AcademicTerm current = currentTermInYear(year, LocalDate.now()).orElse(null);
        if (current == null || feeCalc.structureFor(student).isEmpty()) {
            landAsArrears(ledger, balance);
            postOpeningAdjustment(student, balance, year, "imported balance");
            return;
        }

        List<AcademicTerm> earlierTerms = new ArrayList<>();
        BigDecimal arrears = CurrencyConfig.zero();
        for (AcademicTerm term : termsInYear(year)) {
            if (term.ordinal() >= current.ordinal()) {
                continue;
            }
            arrears = arrears.add(feeCalc.discountedTermTotal(student, term));
            earlierTerms.add(term);
        }
        // Posts the current term's fee per votehead and sets ledger.currentTerm.
        // The billing journal is dated inside the imported year's term, not today.
        feeCalc.chargeTermFees(student, current, journalDate(year, current));

        BigDecimal billedToDate = arrears.add(ledger.getTotalCharged());
        BigDecimal owed = balance.max(CurrencyConfig.zero());
        BigDecimal paid = billedToDate.subtract(owed).max(CurrencyConfig.zero());
        // Payments sit on the current term's voteheads first; any surplus
        // settles the ended terms' fees by reducing arrears directly.
        BigDecimal toVoteheads = paid.min(ledger.getTotalCharged());
        distributePayments(ledger, toVoteheads);
        arrears = arrears.subtract(paid.subtract(toVoteheads)).max(CurrencyConfig.zero());
        BigDecimal advance = balance.signum() < 0 ? balance.negate() : CurrencyConfig.zero();

        // Safety net: when the workbook owes more than has been billed to date,
        // fold the difference into arrears so the closing balance stays exact.
        BigDecimal landed = ledger.getTotalCharged().add(arrears)
                .subtract(ledger.getTotalPaid()).subtract(advance);
        BigDecimal residual = balance.subtract(landed);
        if (residual.signum() > 0) {
            arrears = arrears.add(residual);
        }

        ledger.setArrears(arrears);
        ledger.setAdvance(advance);
        // The billing entry above recognised the current-term charge (AR debit).
        // Bring AR to the imported closing balance with an opening-balance entry
        // against Opening Balance Equity, so the trial balance agrees with the
        // student ledger without inventing a receipt.
        BigDecimal openingAdjustment = balance.subtract(ledger.getTotalCharged());
        postOpeningAdjustment(student, openingAdjustment, year, "opening balance adjustment");
        writeTermSnapshots(student, year, earlierTerms, current, paid, balance);
    }

    private LocalDate journalDate(int year, AcademicTerm term) {
        for (TermPeriod period : calendarService.getPeriods()) {
            if (period.getYear() == year && period.getTerm() == term
                    && period.getFrom() != null) {
                return period.getFrom();
            }
        }
        return LocalDate.of(year, 1, 1);
    }

    private void postOpeningAdjustment(Student student, BigDecimal amount, int year, String reason) {
        if (amount == null || amount.signum() == 0) {
            return;
        }
        AcademicTerm term = studentStore.getLedger(student.getId()).getCurrentTerm();
        LocalDate date = journalDate(year, term);
        String adm = student.getAdmissionNumber();
        String key = adm == null || adm.isBlank() ? student.getId() : adm;
        accountingEngine.postOpeningBalanceLine(
                "OPEN-" + key + "-" + year,
                "Imported fee balance — " + reason + " (" + student.getName() + ")",
                CurrencyConfig.money(amount),
                "OPEN",
                student.getId(),
                date);
    }

    /** Terms that exist in the calendar for the selected academic year, in order. */
    private List<AcademicTerm> termsInYear(int year) {
        List<AcademicTerm> terms = new ArrayList<>();
        for (TermPeriod period : calendarService.getPeriods()) {
            if (period.getYear() == year && period.getTerm() != null
                    && !terms.contains(period.getTerm())) {
                terms.add(period.getTerm());
            }
        }
        terms.sort(Comparator.naturalOrder());
        return terms;
    }

    /**
     * The term of the selected academic year that is in session today, or the
     * next term of that year when today falls in a gap before it starts.
     * Returns empty when the year has no calendar periods or all its terms have
     * ended, so the imported balance lands as arrears.
     */
    private Optional<AcademicTerm> currentTermInYear(int year, LocalDate today) {
        List<TermPeriod> periods = calendarService.getPeriods().stream()
                .filter(p -> p.getYear() == year && p.getTerm() != null
                        && p.getFrom() != null && p.getTo() != null)
                .toList();
        if (periods.isEmpty()) {
            return Optional.empty();
        }
        Optional<TermPeriod> inSession = periods.stream()
                .filter(p -> !today.isBefore(p.getFrom()) && !today.isAfter(p.getTo()))
                .findFirst();
        if (inSession.isPresent()) {
            return inSession.map(TermPeriod::getTerm);
        }
        return periods.stream()
                .filter(p -> today.isBefore(p.getFrom()))
                .min(Comparator.comparing(TermPeriod::getFrom))
                .map(TermPeriod::getTerm);
    }

    /** Spread a payment across charged voteheads in billing order. */
    private void distributePayments(StudentFeeLedger ledger, BigDecimal paid) {
        BigDecimal remaining = paid;
        for (Map.Entry<String, BigDecimal> entry : ledger.getChargedByVotehead().entrySet()) {
            if (remaining.signum() <= 0) {
                break;
            }
            BigDecimal take = remaining.min(entry.getValue());
            ledger.pay(entry.getKey(), take);
            remaining = remaining.subtract(take);
        }
    }

    /**
     * Termly balances for the year so far: each ended term carries its share of
     * the payment waterfall forward into the next, and the current term closes
     * at exactly the imported balance.
     */
    private void writeTermSnapshots(Student student, int year, List<AcademicTerm> earlierTerms,
                                     AcademicTerm current, BigDecimal totalPaid, BigDecimal balance) {
        BigDecimal broughtForward = CurrencyConfig.zero();
        BigDecimal paidLeft = totalPaid;
        for (AcademicTerm term : earlierTerms) {
            BigDecimal billed = feeCalc.discountedTermTotal(student, term);
            BigDecimal paidThisTerm = paidLeft.min(billed);
            paidLeft = paidLeft.subtract(paidThisTerm);
            BigDecimal closing = broughtForward.add(billed).subtract(paidThisTerm);
            upsertSnapshot(student, year, term, billed, broughtForward, paidThisTerm, closing);
            broughtForward = closing;
        }
        BigDecimal currentCharge = studentStore.getLedger(student.getId()).getTotalCharged();
        BigDecimal paidThisTerm = paidLeft.min(currentCharge);
        upsertSnapshot(student, year, current, currentCharge, broughtForward, paidThisTerm, balance);
    }

    private void upsertSnapshot(Student student, int year, AcademicTerm term, BigDecimal billed,
                                 BigDecimal broughtForward, BigDecimal paid, BigDecimal closing) {
        CohortReplayService.upsertSnapshot(new StudentTermBalance(student.getId(), year, term,
                billed, broughtForward, paid, closing));
    }

    /**
     * Existing students keep their billing history untouched, but their ledger
     * is adjusted so the closing balance equals the imported figure. An increase
     * uses up advance credit first, then adds to arrears. A decrease clears
     * arrears first, then cuts unpaid current-term charges, and records any
     * remainder as advance credit.
     */
    private void reconcileExistingBalance(Student student, FeesBalanceRow row, int year) {
        StudentFeeLedger ledger = studentStore.getLedger(student.getId());
        BigDecimal delta = row.getBalance().subtract(ledger.getBalance());
        if (delta.signum() == 0) {
            return;
        }
        if (delta.signum() > 0) {
            BigDecimal need = delta;
            BigDecimal fromAdvance = need.min(ledger.getAdvance());
            if (fromAdvance.signum() > 0) {
                ledger.reduceAdvance(fromAdvance);
                need = need.subtract(fromAdvance);
            }
            if (need.signum() > 0) {
                ledger.setArrears(ledger.getArrears().add(need));
            }
            postOpeningAdjustment(student, delta, year, "balance reconciliation");
            return;
        }
        BigDecimal need = delta.negate();
        BigDecimal fromArrears = need.min(ledger.getArrears());
        if (fromArrears.signum() > 0) {
            ledger.setArrears(ledger.getArrears().subtract(fromArrears));
            need = need.subtract(fromArrears);
        }
        if (need.signum() > 0) {
            BigDecimal unpaidCharges = ledger.getTotalCharged().subtract(ledger.getTotalPaid())
                    .max(CurrencyConfig.zero());
            BigDecimal cut = need.min(unpaidCharges);
            if (cut.signum() > 0) {
                reduceCharges(ledger, cut);
                need = need.subtract(cut);
            }
        }
        if (need.signum() > 0) {
            ledger.addAdvance(need);
        }
        postOpeningAdjustment(student, delta, year, "balance reconciliation");
    }

    /** Reduce unpaid current-term charges by the given amount, latest charges first. */
    private void reduceCharges(StudentFeeLedger ledger, BigDecimal amount) {
        BigDecimal remaining = amount;
        List<Map.Entry<String, BigDecimal>> entries =
                new ArrayList<>(ledger.getChargedByVotehead().entrySet());
        for (int i = entries.size() - 1; i >= 0 && remaining.signum() > 0; i--) {
            String code = entries.get(i).getKey();
            BigDecimal outstanding = ledger.getOutstanding(code);
            BigDecimal take = remaining.min(outstanding);
            if (take.signum() > 0) {
                ledger.reduceCharge(code, take);
                remaining = remaining.subtract(take);
            }
        }
    }

    private void landAsArrears(StudentFeeLedger ledger, BigDecimal balance) {
        if (balance.signum() >= 0) {
            ledger.setArrears(balance);
            ledger.setAdvance(CurrencyConfig.zero());
        } else {
            ledger.setAdvance(balance.negate());
            ledger.setArrears(CurrencyConfig.zero());
        }
    }

    private void checkTotals(FeesBalanceRow row, List<String> warnings) {
        if (!row.isHasBreakdown()) {
            return;
        }
        BigDecimal c = row.getCurrentFees();
        BigDecimal a = row.getArrears();
        BigDecimal t = row.getTotalFees();
        if (t.signum() != 0 || c.signum() != 0 || a.signum() != 0) {
            if (t.compareTo(c.add(a)) != 0) {
                warnings.add("T/FEES " + format(t) + " != C/FEES " + format(c) + " + ARREARS " + format(a));
            }
        }
    }

    private String label(FeesBalanceRow row) {
        return row.getName() + (row.getAdmissionNumber().isBlank() ? "" : " (" + row.getAdmissionNumber() + ")");
    }

    // ---------------------------------------------------------------- helpers

    private String cellText(Row row, int col, DataFormatter formatter) {
        Cell cell = row.getCell(col, Row.MissingCellPolicy.RETURN_BLANK_AS_NULL);
        return cell == null ? "" : formatter.formatCellValue(cell).trim();
    }

    private BigDecimal amount(Row row, int col, DataFormatter formatter) {
        String raw = cellText(row, col, formatter).trim();
        if (raw.isEmpty()) {
            return CurrencyConfig.zero();
        }
        String clean = raw.replaceAll("[^0-9.\\-]", "");
        if (clean.isEmpty() || clean.equals("-") || clean.equals(".")) {
            return CurrencyConfig.zero();
        }
        try {
            return CurrencyConfig.money(clean);
        } catch (NumberFormatException e) {
            return CurrencyConfig.zero();
        }
    }

    private boolean looksLikeTotal(String name) {
        String upper = name.toUpperCase(Locale.ROOT);
        return upper.contains("TOTAL") || upper.contains("GRAND") || upper.contains("SUB TOTAL");
    }

    private boolean isNameToken(String value) {
        if (value == null || value.isBlank()) {
            return false;
        }
        return value.matches(".*[A-Za-z].*");
    }

    private boolean isMarker(String value) {
        return value != null && value.length() == 1 && "BCD".indexOf(Character.toUpperCase(value.charAt(0))) >= 0;
    }

    private BoardingStatus parseBoardingMarker(String value) {
        String v = value == null ? "" : value.trim().toUpperCase(Locale.ROOT);
        if (v.contains("DAY")) {
            return BoardingStatus.DAY;
        }
        if (v.equals("D")) {
            return BoardingStatus.DAY;
        }
        if (v.equals("B") || v.contains("BOARD")) {
            return BoardingStatus.BOARDING;
        }
        return null;
    }

    private String normalize(String value) {
        return value == null ? "" : value.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", "");
    }

    private String format(BigDecimal value) {
        return value == null ? "0" : value.toPlainString();
    }

    /** A located table on a sheet: header row index plus mapped columns. */
    private static final class HeaderTable {
        private final int rowIndex;
        private final int nameCol;
        private final int startCol;
        private final int endCol;
        private final Map<Integer, String> headers;
        private int admCol = -1;
        private int boardingCol = -1;
        private int cfeesCol = -1;
        private int arrearsCol = -1;
        private int tfeesCol = -1;
        private int penaltyCol = -1;

        private HeaderTable(int rowIndex, int nameCol, int startCol, int endCol,
                            Map<Integer, String> headers) {
            this.rowIndex = rowIndex;
            this.nameCol = nameCol;
            this.startCol = startCol;
            this.endCol = endCol;
            this.headers = headers;
        }
    }

    private FeesBalanceRow skippedRow(String sheetName, String reason) {
        FeesBalanceRow row = new FeesBalanceRow(sheetName, 0);
        row.setInclude(false);
        row.setMatchStatus("Skipped");
        row.getWarnings().add(reason);
        return row;
    }

    public static final class ApplyResult {
        private final int created;
        private final int existing;
        private final int skipped;
        private final int credits;
        private final List<String> warnings;

        public ApplyResult(int created, int existing, int skipped, int credits, List<String> warnings) {
            this.created = created;
            this.existing = existing;
            this.skipped = skipped;
            this.credits = credits;
            this.warnings = List.copyOf(warnings);
        }

        public int getCreated() {
            return created;
        }

        public int getExisting() {
            return existing;
        }

        public int getSkipped() {
            return skipped;
        }

        public int getCredits() {
            return credits;
        }

        public List<String> getWarnings() {
            return warnings;
        }
    }
}
