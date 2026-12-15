package com.schaccs.service;

import com.schaccs.AuthenticatedTestSession;
import com.schaccs.config.CurrencyConfig;
import com.schaccs.enums.AcademicTerm;
import com.schaccs.enums.AccountType;
import com.schaccs.enums.BoardingStatus;
import com.schaccs.enums.PaymentMode;
import com.schaccs.enums.StudentStatus;
import com.schaccs.enums.UserRole;
import com.schaccs.model.fee.FeeStructure;
import com.schaccs.model.fee.FeeStructureItem;
import com.schaccs.model.student.Student;
import com.schaccs.model.student.StudentFeeLedger;
import com.schaccs.repository.PersistenceService;
import com.schaccs.service.export.FeeStructureExportService;
import com.schaccs.service.importer.FeeStructureImportService;
import com.schaccs.service.importer.FeesBalanceImportService;
import com.schaccs.service.importer.FeesBalanceRow;
import com.schaccs.service.receipt.ReceiptService;
import com.schaccs.service.report.ReportService;
import com.schaccs.store.FeeStructureStore;
import com.schaccs.store.LedgerStore;
import com.schaccs.store.ReceiptStore;
import com.schaccs.store.StudentStore;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Regression tests for the eight P0 review fixes (per-sheet year, name
 * matching, opening-balance journals, advance double-count, offset header
 * names, side-by-side table selection, F4X19 names, fee-structure guards).
 */
class ReviewFixes2026Test {

    private AuthenticatedTestSession session;
    private FeesBalanceImportService service;

    @BeforeEach
    void setUp() {
        session = AuthenticatedTestSession.as("Test Bursar", UserRole.BURSAR);
        PersistenceService.getInstance().clearAll();
        service = new FeesBalanceImportService();
    }

    @AfterEach
    void tearDown() {
        PersistenceService.getInstance().clearAll();
        if (session != null) { session.close(); }
    }

    // ------------------------------------------------------------ helpers

    private static void title(Sheet sheet, int rowIdx, int col, String text) {
        cell(sheet.getRow(rowIdx) != null ? sheet.getRow(rowIdx) : sheet.createRow(rowIdx), col, text);
    }

    private static void header(Sheet sheet, int rowIdx, String... headers) {
        Row row = sheet.createRow(rowIdx);
        for (int i = 0; i < headers.length; i++) {
            if (headers[i] != null && !headers[i].isEmpty()) {
                cell(row, i, headers[i]);
            }
        }
    }

    private static void row(Sheet sheet, int rowIdx, Object... values) {
        Row row = sheet.createRow(rowIdx);
        for (int i = 0; i < values.length; i++) {
            if (values[i] != null) {
                cell(row, i, values[i]);
            }
        }
    }

    private static void cell(Row row, int col, Object value) {
        Cell cell = row.createCell(col);
        if (value instanceof Number n) {
            cell.setCellValue(n.doubleValue());
        } else {
            cell.setCellValue(String.valueOf(value));
        }
    }

    private void addStructure(int year, BoardingStatus status, String code, String t1, String t2, String t3) {
        FeeStructure fs = new FeeStructure(year, "ALL", status, status + " " + year);
        fs.addItem(new FeeStructureItem(code, code, status,
                CurrencyConfig.money(t1), CurrencyConfig.money(t2), CurrencyConfig.money(t3)));
        FeeStructureStore.getInstance().replaceStructure(fs);
    }

    private Student createStudent(String adm, String name, BoardingStatus status, int year) {
        Student s = new Student();
        s.setAdmissionNumber(adm);
        s.setName(name);
        s.setFormClass("Form 4");
        s.setStream("W");
        s.setBoardingStatus(status);
        s.setStatus(StudentStatus.ACTIVE);
        s.setAcademicYear(year);
        StudentStore.getInstance().add(s);
        return s;
    }

    // 1. per-sheet year derivation and per-year booking

    @Test
    void sheetYearsAreDerivedFromNamesAndTitles() {
        Workbook wb = new XSSFWorkbook();
        Sheet s18 = wb.createSheet("F4Y18");
        title(s18, 0, 0, "FORM FOUR Y FEES BALANCES AS AT 20TH NOVEMBER 2018");
        header(s18, 1, "NO.", "NAMES", "", "ADM. NO.", "T/FEES");
        row(s18, 2, 1, "COLLINS KIBOMA", "B", 3411, 23464);

        Sheet s17 = wb.createSheet(" F4X17");
        title(s17, 0, 0, "FORM FOUR X FEES BALANCES AS AT 20TH OCTOBER 2017");
        header(s17, 1, "NO.", "NAME", "", "ADM. NO", "C/FEES", "ARREARS", "T/FEES");
        row(s17, 2, 1, "AMOS KIRUI", "B", 2925, 17474, 17787, 35261);

        Sheet g10 = wb.createSheet("G 10-26");
        title(g10, 0, 0, "GRADE 10 FEES BALANCES AS AT 24TH 2026");
        header(g10, 1, "NO.", "NAME OF STUDENT", "ADM NO.", "D/B", "AMOUNT");
        row(g10, 2, 1, "GODGIVER WEKESA", 4617, "D", 9000);

        List<FeesBalanceRow> rows = service.parseWorkbook(wb);
        assertEquals(2018, rowByName(rows, "COLLINS KIBOMA").getSheetYear());
        assertEquals(2017, rowByName(rows, "AMOS KIRUI").getSheetYear());
        assertEquals(2026, rowByName(rows, "GODGIVER WEKESA").getSheetYear());
    }

    @Test
    void applyBooksEachSheetIntoItsOwnYearNotTheSelectedFallbackYear() {
        Workbook wb = new XSSFWorkbook();
        Sheet s18 = wb.createSheet("F4Y18");
        title(s18, 0, 0, "FORM FOUR Y FEES BALANCES AS AT 20TH NOVEMBER 2018");
        header(s18, 1, "NO.", "NAMES", "", "ADM. NO.", "T/FEES");
        row(s18, 2, 1, "OLD YEAR STUDENT", "B", 3411, 23464);

        Sheet g10 = wb.createSheet("G 10-26");
        title(g10, 0, 0, "GRADE 10 FEES BALANCES AS AT 24TH 2026");
        header(g10, 1, "NO.", "NAME OF STUDENT", "ADM NO.", "D/B", "AMOUNT");
        row(g10, 2, 1, "CURRENT YEAR STUDENT", 4617, "D", 9000);

        List<FeesBalanceRow> rows = service.parseWorkbook(wb);
        service.apply(rows, FeesBalanceImportService.ImportContext.of(2026, "TESTER"));

        Student old = StudentStore.getInstance().findByAdmissionNumber("3411").orElseThrow();
        Student current = StudentStore.getInstance().findByAdmissionNumber("4617").orElseThrow();
        assertEquals(2018, old.getAcademicYear(), "F4Y18 row must be booked into 2018");
        assertEquals(2026, current.getAcademicYear(), "G 10-26 row must be booked into 2026");
        assertEquals(0, CurrencyConfig.money("23464")
                .compareTo(StudentStore.getInstance().getLedger(old.getId()).getArrears()));
    }

    // 2. name fallback must not merge distinct students

    @Test
    void nonBlankAdmissionNeverMatchesByAnotherStudentsName() {
        Student existing = createStudent("100", "JOHN DOE", BoardingStatus.BOARDING, 2026);
        Workbook wb = new XSSFWorkbook();
        Sheet sheet = wb.createSheet("F4E");
        title(sheet, 0, 1, "FORM FOUR EAST FEES BALANCES AS AT 11TH FEB. 2026");
        header(sheet, 1, "NO.", "NAMES", "", "ADM. NO.", "T/FEES");
        row(sheet, 2, 1, "JOHN DOE", "B", 200, 5000);

        List<FeesBalanceRow> rows = service.parseWorkbook(wb);
        service.scrutinize(rows);
        service.apply(rows);

        Student created = StudentStore.getInstance().findByAdmissionNumber("200").orElseThrow();
        assertNotEquals(existing.getId(), created.getId(), "Different admission number must create a new student");
        assertEquals(0, CurrencyConfig.money("5000")
                .compareTo(StudentStore.getInstance().getLedger(created.getId()).getArrears()));
        assertEquals(0, CurrencyConfig.zero().compareTo(
                StudentStore.getInstance().getLedger(existing.getId()).getArrears()),
                "Existing same-name student must not be touched");
    }

    @Test
    void blankAdmissionAmbiguousNameIsHeldNotMerged() {
        createStudent("100", "JOHN DOE", BoardingStatus.BOARDING, 2026);
        createStudent("101", "JOHN DOE", BoardingStatus.BOARDING, 2026);
        Workbook wb = new XSSFWorkbook();
        Sheet sheet = wb.createSheet("F4E");
        title(sheet, 0, 1, "FORM FOUR EAST FEES BALANCES AS AT 11TH FEB. 2026");
        header(sheet, 1, "NO.", "NAMES", "", "ADM. NO.", "T/FEES");
        row(sheet, 2, 1, "JOHN DOE", "B", null, 5000);

        List<FeesBalanceRow> rows = service.parseWorkbook(wb);
        service.scrutinize(rows);
        FeesBalanceRow row = rows.get(0);
        assertTrue(row.requiresCleaning());
        assertTrue(row.getWarningText().contains("Ambiguous name match"));

        var result = service.apply(rows);
        assertEquals(0, result.getCreated());
        assertEquals(0, result.getExisting());
        assertEquals(1, result.getSkipped());
    }

    // 3. opening balance journal

    @Test
    void importedBalancePostsOpeningJournalAndBalancesTrialBalance() {
        Workbook wb = new XSSFWorkbook();
        Sheet sheet = wb.createSheet("F4Y18");
        title(sheet, 0, 0, "FORM FOUR Y FEES BALANCES AS AT 20TH NOVEMBER 2018");
        header(sheet, 1, "NO.", "NAMES", "", "ADM. NO.", "T/FEES");
        row(sheet, 2, 1, "OPENING STUDENT", "B", 3411, 23464);

        List<FeesBalanceRow> rows = service.parseWorkbook(wb);
        service.apply(rows, FeesBalanceImportService.ImportContext.of(2026, "TESTER"));

        Student student = StudentStore.getInstance().findByAdmissionNumber("3411").orElseThrow();
        StudentFeeLedger ledger = StudentStore.getInstance().getLedger(student.getId());
        assertEquals(0, CurrencyConfig.money("23464").compareTo(ledger.getBalance()));
        assertEquals(0, CurrencyConfig.money("23464")
                .compareTo(LedgerStore.getInstance().getAccountBalance(AccountType.ACCOUNTS_RECEIVABLE)),
                "AR control account must equal the imported student balance");
        assertEquals(0, CurrencyConfig.money("23464")
                .compareTo(LedgerStore.getInstance().getAccountBalance(AccountType.OPENING_BALANCE_EQUITY)),
                "Opening balance must be credited to Opening Balance Equity");
        assertTrue(ReceiptStore.getInstance().getReceipts().isEmpty(), "No receipt may be invented");
        assertTrue(LedgerStore.getInstance().getTransactions().stream()
                .anyMatch(t -> t.getType() == com.schaccs.enums.TransactionType.OPENING_BALANCE));
        assertTrue(LedgerStore.getInstance().getTransactions().stream()
                .allMatch(t -> t.getDate().getYear() == 2018),
                "Opening/billing entries must be dated in the imported year, not today");
        assertTrue(new ReportService().isLedgerBalanced());
    }

    @Test
    void currentYearImportPostsOpeningAdjustmentSoArMatchesLedger() {
        addStructure(2026, BoardingStatus.BOARDING, "BOARD", "14000", "6500", "4000");
        new com.schaccs.service.school.AcademicCalendarService().ensureYearCalendar(2026);
        Workbook wb = new XSSFWorkbook();
        Sheet sheet = wb.createSheet("F4E");
        title(sheet, 0, 1, "FORM FOUR EAST FEES BALANCES AS AT 11TH FEB. 2026");
        header(sheet, 1, "NO.", "NAMES", "", "ADM. NO.", "T/FEES");
        row(sheet, 2, 1, "CURRENT STUDENT", "B", 4490, 9000);

        List<FeesBalanceRow> rows = service.parseWorkbook(wb);
        service.apply(rows, FeesBalanceImportService.ImportContext.of(2026, "TESTER"));

        Student student = StudentStore.getInstance().findByAdmissionNumber("4490").orElseThrow();
        StudentFeeLedger ledger = StudentStore.getInstance().getLedger(student.getId());
        assertEquals(0, CurrencyConfig.money("9000").compareTo(ledger.getBalance()));
        assertEquals(0, ledger.getBalance().compareTo(
                LedgerStore.getInstance().getAccountBalance(AccountType.ACCOUNTS_RECEIVABLE)),
                "AR must equal the student ledger closing balance");
        assertTrue(new ReportService().isLedgerBalanced());
        assertTrue(LedgerStore.getInstance().getTransactions().stream()
                .allMatch(t -> t.getDate().getYear() == 2026));
        assertTrue(ReceiptStore.getInstance().getReceipts().isEmpty());
    }

    // 4. receipt advance double-count

    @Test
    void paymentDoesNotDoubleCountExistingAdvanceCredit() {
        Student student = createStudent("ADV-1", "Advance Student", BoardingStatus.BOARDING, 2026);
        StudentFeeLedger ledger = StudentStore.getInstance().getLedger(student.getId());
        ledger.charge("BOARD", CurrencyConfig.money("10000"));
        ledger.setAdvance(CurrencyConfig.money("2000"));
        assertEquals(0, CurrencyConfig.money("8000").compareTo(ledger.getBalance()));

        ReceiptService.Result result = new ReceiptService().receivePayment(student,
                CurrencyConfig.money("5000"), PaymentMode.MPESA, "ADV-REF", LocalDate.now(), null);

        assertTrue(result.isSuccess(), () -> String.join(", ", result.getErrors()));
        assertEquals(0, CurrencyConfig.money("3000").compareTo(ledger.getBalance()),
                "10,000 charged + 2,000 advance - 5,000 cash must leave 3,000, not 5,000");
        assertEquals(0, CurrencyConfig.money("2000").compareTo(ledger.getAdvance()));
        assertEquals(0, CurrencyConfig.money("5000").compareTo(ledger.getPaid("BOARD")));
    }

    // 5. offset header names + skipped status preserved

    @Test
    void offsetNameHeaderStillReadsRows() {
        Workbook wb = new XSSFWorkbook();
        Sheet sheet = wb.createSheet("F4E24");
        title(sheet, 0, 0, "FORM FOUR EAST FEES BALANCES AS AT  31ST DEC.2024");
        Row header = sheet.createRow(1);
        cell(header, 2, "NAMES");
        cell(header, 4, "ADM NO.");
        cell(header, 6, "C/FEES");
        cell(header, 7, "ARREARS");
        cell(header, 8, "T/FEES");
        row(sheet, 2, 1, 3, "BRIAN WANJALA WEKESA", null, 4187, null, 9000, 23000, 32000);
        row(sheet, 3, 1, 4, "WYCLIFEE WEKESA", null, 4116, null, 9000, 22800, 31800);

        List<FeesBalanceRow> rows = service.parseWorkbook(wb);
        assertEquals(2, rows.size(), "F4E24-style offset header must parse both students");
        assertEquals("BRIAN WANJALA WEKESA", rows.get(0).getName());
        assertEquals("4187", rows.get(0).getAdmissionNumber());
        assertEquals(2024, rows.get(0).getSheetYear());
    }

    @Test
    void scrutinizePreservesSkippedSheetStatusAndReason() {
        Workbook wb = new XSSFWorkbook();
        Sheet payroll = wb.createSheet("colo");
        title(payroll, 0, 1, "SCHOOL FINANCE MANAGEMENT");
        header(payroll, 1, "DATE", "MONTH", "GROSS", "NET PAY");
        row(payroll, 2, "03-May-2020", "Jan-2020", 7000, 7000);

        List<FeesBalanceRow> rows = service.parseWorkbook(wb);
        service.scrutinize(rows);

        assertEquals("Skipped", rows.get(0).getMatchStatus());
        assertFalse(rows.get(0).isInclude());
        assertTrue(rows.get(0).getWarningText().contains("No student table found"),
                "Original skip reason must survive scrutiny: " + rows.get(0).getWarningText());
    }

    // 6. side-by-side tables require explicit selection

    @Test
    void sideBySideTablesCannotBothBeImportedSilently() {
        Workbook wb = new XSSFWorkbook();
        Sheet sheet = wb.createSheet("F3W");
        row(sheet, 0, "NO.", "NAMES", "B", "ADM. NO.", "C/FEES", "ARREARS", "T/FEES",
                null, null, "FORM THREE W FEES BALANCE AS AT 11TH FEB. 2026");
        Row r1 = sheet.createRow(1);
        cell(r1, 1, "HAGGAI KIPROTICH NDIEMA");
        cell(r1, 2, "B");
        cell(r1, 3, 4408);
        cell(r1, 4, 30000);
        cell(r1, 5, 7820);
        cell(r1, 6, 37820);
        cell(r1, 8, "NO.");
        cell(r1, 9, "NAMES");
        cell(r1, 13, "B");
        cell(r1, 14, "ADM.NO");
        cell(r1, 15, "C/FEES");
        cell(r1, 16, "ARREARS");
        cell(r1, 17, "T/FEES");
        Row r2 = sheet.createRow(2);
        cell(r2, 1, "MORGAN ROTICH SIYOI");
        cell(r2, 2, "B");
        cell(r2, 3, 4427);
        cell(r2, 4, 21660);
        cell(r2, 5, 0);
        cell(r2, 6, 21660);
        cell(r2, 8, 1);
        cell(r2, 9, "MORGAN ROTICH SIYOI");
        cell(r2, 13, "B");
        cell(r2, 14, 4427);
        cell(r2, 15, 40500);
        cell(r2, 16, 15290);
        cell(r2, 17, 55790);

        List<FeesBalanceRow> rows = service.parseWorkbook(wb);
        assertEquals(3, rows.size(), "Left table has 2 rows (row 1 shares the right table's header row), right table has 1");
        assertTrue(rows.stream().allMatch(r -> r.getSheetTableCount() == 2));
        assertTrue(rows.stream().allMatch(r -> !r.isTableSelected()));
        service.scrutinize(rows);
        assertTrue(rows.stream().allMatch(r -> r.getWarningText().contains("Multiple tables on sheet")));

        // Without a table selection nothing may be imported.
        var blocked = service.apply(rows, FeesBalanceImportService.ImportContext.of(2026, "TESTER"));
        assertEquals(0, blocked.getCreated());
        assertEquals(3, blocked.getSkipped());

        // Choose table 2 only.
        for (FeesBalanceRow r : rows) {
            boolean chosen = r.getTableIndex() == 2;
            r.setTableSelected(chosen);
            r.setInclude(chosen);
        }
        service.scrutinize(rows);
        var applied = service.apply(rows, FeesBalanceImportService.ImportContext.of(2026, "TESTER"));
        assertEquals(1, applied.getCreated(), "Only the chosen table's row may be imported");
        Student student = StudentStore.getInstance().findByAdmissionNumber("4427").orElseThrow();
        assertEquals(0, CurrencyConfig.money("55790")
                .compareTo(StudentStore.getInstance().getLedger(student.getId()).getArrears()),
                "Chosen table's balance must win (55,790, not 21,660)");
    }

    // 7. F4X19 first names left of header

    @Test
    void namesLeftOfNamesHeaderAreAssembled() {
        Workbook wb = new XSSFWorkbook();
        Sheet sheet = wb.createSheet("F4X19");
        title(sheet, 0, 0, "FORM THREE X FEES BALANCES AS AT 31ST OCTOBER 2019");
        Row header = sheet.createRow(1);
        cell(header, 2, "NAMES");
        cell(header, 4, "ADMN. NO.");
        cell(header, 6, "T/FEES");
        row(sheet, 2, 1, 1, "KELVIN", "BARASA", null, 3553, "B", 43110);
        row(sheet, 3, 1, 2, "ISAAC", "KIPROTICH", null, 3573, "B", 29760);
        row(sheet, 4, 1, 3, "TIMOTHY", "SITATI", null, 3624, null, 19844);

        List<FeesBalanceRow> rows = service.parseWorkbook(wb);
        assertEquals(3, rows.size());
        assertEquals("KELVIN BARASA", rows.get(0).getName());
        assertEquals("ISAAC KIPROTICH", rows.get(1).getName());
        assertEquals("TIMOTHY SITATI", rows.get(2).getName());
    }

    // 8. fee-structure guards

    @Test
    void emptyImportCannotReplaceExistingStructure() {
        FeeStructureImportService importService = new FeeStructureImportService();
        FeeStructureImportService.ImportResult empty = new FeeStructureImportService.ImportResult(List.of(), List.of("bad"));
        assertThrows(IllegalArgumentException.class, () -> importService.buildStructureForReplace(
                "New", 2026, "ALL", BoardingStatus.BOARDING, empty));

        FeeStructureStore store = FeeStructureStore.getInstance();
        FeeStructure existing = new FeeStructure(2026, "ALL", BoardingStatus.BOARDING, "Existing");
        existing.addItem(new FeeStructureItem("BOARD", "Boarding", BoardingStatus.BOARDING,
                CurrencyConfig.money("1000"), CurrencyConfig.money("1000"), CurrencyConfig.money("1000")));
        store.replaceStructure(existing);
        assertEquals(1, store.getStructures().size());
        assertEquals("Existing", store.findStructure(2026, BoardingStatus.BOARDING).orElseThrow().getName());
    }

    @Test
    void duplicateFeeStructureCreateReplacesInsteadOfAdding() {
        FeeStructureStore store = FeeStructureStore.getInstance();
        FeeStructure first = new FeeStructure(2026, "ALL", BoardingStatus.BOARDING, "First");
        first.addItem(new FeeStructureItem("BOARD", "Boarding", BoardingStatus.BOARDING,
                CurrencyConfig.money("1000"), CurrencyConfig.money("1000"), CurrencyConfig.money("1000")));
        store.replaceStructure(first);

        FeeStructure second = new FeeStructure(2026, "ALL", BoardingStatus.BOARDING, "Second");
        second.addItem(new FeeStructureItem("BOARD", "Boarding", BoardingStatus.BOARDING,
                CurrencyConfig.money("2000"), CurrencyConfig.money("2000"), CurrencyConfig.money("2000")));
        store.replaceStructure(second);

        assertEquals(1, store.getStructures().size(), "Duplicate year/form/boarding must upsert, not add");
        assertEquals("Second", store.findStructure(2026, BoardingStatus.BOARDING).orElseThrow().getName());
    }

    @Test
    void viewerIsDeniedFeeStructureImportExportAndTemplateWrites() throws Exception {
        FeeStructureImportService importService = new FeeStructureImportService();
        FeeStructureImportService.ImportResult result = new FeeStructureImportService.ImportResult(
                List.of(new FeeStructureItem("BOARD", "Boarding", BoardingStatus.BOARDING,
                        CurrencyConfig.money("1000"), CurrencyConfig.money("1000"), CurrencyConfig.money("1000"))),
                List.of());
        Path file = Files.createTempFile("viewer-fee", ".xlsx");
        FeeStructure structure = new FeeStructure(2026, "ALL", BoardingStatus.BOARDING, "Viewer Test");
        structure.addItem(result.items().get(0));

        try (AuthenticatedTestSession viewer = AuthenticatedTestSession.as("Viewer", UserRole.VIEWER)) {
            assertThrows(SecurityException.class, () -> importService.buildStructureForReplace(
                    "X", 2026, "ALL", BoardingStatus.BOARDING, result));
            assertThrows(SecurityException.class,
                    () -> new FeeStructureExportService().exportStructure(file, structure));
            assertThrows(SecurityException.class,
                    () -> new FeeStructureExportService().generateTemplate(file));
            assertThrows(SecurityException.class,
                    () -> new com.schaccs.service.fee.FeeStructureTemplateService().saveAsTemplate(structure));
        }
    }

    private static FeesBalanceRow rowByName(List<FeesBalanceRow> rows, String name) {
        return rows.stream().filter(r -> name.equalsIgnoreCase(r.getName())).findFirst().orElseThrow();
    }
}
