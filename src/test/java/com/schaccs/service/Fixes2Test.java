package com.schaccs.service;

import com.schaccs.AuthenticatedTestSession;
import com.schaccs.accounting.AccountingEngine;
import com.schaccs.accounting.ReceiptAllocationEngine;
import com.schaccs.config.AppConfig;
import com.schaccs.config.CurrencyConfig;
import com.schaccs.enums.AcademicTerm;
import com.schaccs.enums.AccountType;
import com.schaccs.enums.BoardingStatus;
import com.schaccs.enums.PaymentMode;
import com.schaccs.enums.StudentStatus;
import com.schaccs.enums.UserRole;
import com.schaccs.model.fee.FeeStructure;
import com.schaccs.model.fee.FeeStructureItem;
import com.schaccs.model.finance.FiscalYear;
import com.schaccs.model.finance.Votehead;
import com.schaccs.model.receipt.Receipt;
import com.schaccs.model.student.Student;
import com.schaccs.model.student.StudentBalance;
import com.schaccs.model.student.StudentFeeLedger;
import com.schaccs.repository.PersistenceService;
import com.schaccs.service.export.PdfExportService;
import com.schaccs.service.finance.FiscalYearService;
import com.schaccs.service.receipt.ReceiptNumberService;
import com.schaccs.service.receipt.ReceiptService;
import com.schaccs.service.report.ReportService;
import com.schaccs.store.AccountStore;
import com.schaccs.store.FeeStructureStore;
import com.schaccs.store.LedgerStore;
import com.schaccs.store.ReceiptStore;
import com.schaccs.store.StudentStore;
import com.schaccs.validation.ReceiptValidator;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class Fixes2Test {

    private AuthenticatedTestSession session;

    @TempDir
    Path tempDir;

    @BeforeEach
    void setUp() {
        session = AuthenticatedTestSession.as("Test Admin", UserRole.ADMIN);
        PersistenceService.getInstance().clearAll();
        AccountStore.getInstance().clear();
        LedgerStore.getInstance().clear();
        StudentStore.getInstance().clear();
        FeeStructureStore.getInstance().clear();
        ReceiptStore.getInstance().clear();
        AppConfig.getInstance().getSchoolProfile().setSchoolName("Test School");
        AppConfig.getInstance().getSchoolProfile().setAcademicYear(2026);
        AppConfig.getInstance().getSchoolProfile().setNextReceiptNumber(60000);
    }

    @AfterEach
    void tearDown() {
        PersistenceService.getInstance().clearAll();
        AccountStore.getInstance().clear();
        LedgerStore.getInstance().clear();
        StudentStore.getInstance().clear();
        FeeStructureStore.getInstance().clear();
        ReceiptStore.getInstance().clear();
        session.close();
    }

    private ReceiptService receiptService() {
        return new ReceiptService(
                ReceiptStore.getInstance(), StudentStore.getInstance(), FeeStructureStore.getInstance(),
                new ReceiptValidator(), new ReceiptAllocationEngine(), new AccountingEngine(),
                new ReceiptNumberService(), () -> {});
    }

    private Student addStudent(String adm, BoardingStatus boarding, int academicYear) {
        Student s = new Student();
        s.setAdmissionNumber(adm);
        s.setName("Student " + adm);
        s.setFormClass("Form 2");
        s.setStream("A");
        s.setBoardingStatus(boarding);
        s.setGender("M");
        s.setPhone("0712345678");
        s.setParentName("Parent " + adm);
        s.setStatus(StudentStatus.ACTIVE);
        s.setAcademicYear(academicYear);
        StudentStore.getInstance().add(s);
        return s;
    }

    private void addStructure(int year, BoardingStatus boarding, String code, String name,
                              BigDecimal t1, BigDecimal t2, BigDecimal t3) {
        FeeStructureStore store = FeeStructureStore.getInstance();
        if (store.findVoteheadByCode(code).isEmpty()) {
            store.addVotehead(new Votehead(code, name, AccountType.SCHOOL_FUND, 1));
        }
        FeeStructure fs = store.findStructure(year, boarding).orElse(null);
        if (fs == null) {
            fs = new FeeStructure(year, "ALL", boarding, boarding + " Structure " + year);
            store.addStructure(fs);
        }
        fs.addItem(new FeeStructureItem(code, name, boarding, t1, t2, t3));
    }

    // ---- 1. Financial periods / fiscal year persistence ----

    @Test
    @DisplayName("isTransactionAllowed accepts a date inside any open fiscal year")
    void allowsDateInAnyOpenYear() {
        FiscalYearService service = new FiscalYearService();
        service.openFiscalYear(2025);
        service.openFiscalYear(2026);

        assertTrue(service.isTransactionAllowed(LocalDate.of(2025, 3, 1)));
        assertTrue(service.isTransactionAllowed(LocalDate.of(2026, 12, 16)));
        assertFalse(service.isTransactionAllowed(LocalDate.of(2024, 12, 31)));
        assertFalse(service.isTransactionAllowed(LocalDate.of(2027, 1, 1)));
    }

    @Test
    @DisplayName("opening a fiscal year is persisted immediately and survives reload")
    void openFiscalYearPersistsImmediately() {
        new FiscalYearService().openFiscalYear(2025);
        AccountStore.getInstance().clear();

        PersistenceService.getInstance().loadAll();

        assertTrue(AccountStore.getInstance().findFiscalYearByYear(2025).isPresent(),
                "Opened FY 2025 must be reloaded from SQLite");
    }

    @Test
    @DisplayName("saveAll with an empty in-memory fiscal-year store does not wipe fiscal_years")
    void saveAllDoesNotPruneFiscalYears() {
        new FiscalYearService().openFiscalYear(2025);
        AccountStore.getInstance().getFiscalYears().clear();

        PersistenceService.getInstance().saveAll();

        AccountStore.getInstance().clear();
        PersistenceService.getInstance().loadAll();
        assertTrue(AccountStore.getInstance().findFiscalYearByYear(2025).isPresent(),
                "Fiscal years must never be pruned by an unloaded/empty store");
    }

    @Test
    @DisplayName("loadAll seeds an open fiscal year for the current year when none exists")
    void loadAllSeedsCurrentYear() {
        PersistenceService.getInstance().loadAll();
        int currentYear = LocalDate.now().getYear();
        FiscalYear fy = AccountStore.getInstance().findFiscalYearByYear(currentYear).orElse(null);
        assertNotNull(fy, "Current year fiscal year should be seeded");
        assertTrue(fy.isOpen());
    }

    @Test
    @DisplayName("closing a fiscal year persists the close and the auto-opened next year")
    void closeFiscalYearPersists() {
        FiscalYearService service = new FiscalYearService();
        service.openFiscalYear(2025);
        FiscalYear fy = AccountStore.getInstance().findFiscalYearByYear(2025).orElseThrow();
        service.closeFiscalYear(fy, "Year end");

        AccountStore.getInstance().clear();
        PersistenceService.getInstance().loadAll();

        FiscalYear reloaded25 = AccountStore.getInstance().findFiscalYearByYear(2025).orElseThrow();
        assertFalse(reloaded25.isOpen());
        assertTrue(reloaded25.isClosed());
        FiscalYear reloaded26 = AccountStore.getInstance().findFiscalYearByYear(2026).orElseThrow();
        assertTrue(reloaded26.isOpen());
    }

    @Test
    @DisplayName("Open Fiscal Year suggestion uses current year when uncovered, else highest year")
    void suggestOpenYear() {
        AccountStore store = AccountStore.getInstance();
        LocalDate today = LocalDate.of(2026, 12, 16);
        assertEquals(2026, FiscalYearService.suggestOpenYear(store, today));

        FiscalYear closed25 = new FiscalYear();
        closed25.setYear(2025);
        closed25.setStartDate(LocalDate.of(2025, 1, 1));
        closed25.setEndDate(LocalDate.of(2025, 12, 31));
        closed25.setOpen(false);
        closed25.setClosed(true);
        store.getFiscalYears().add(closed25);
        assertEquals(2026, FiscalYearService.suggestOpenYear(store, today));

        FiscalYear open26 = new FiscalYear();
        open26.setYear(2026);
        open26.setStartDate(LocalDate.of(2026, 1, 1));
        open26.setEndDate(LocalDate.of(2026, 12, 31));
        open26.setOpen(true);
        store.getFiscalYears().add(open26);
        assertEquals(2026, FiscalYearService.suggestOpenYear(store, today));

        FiscalYear closed27 = new FiscalYear();
        closed27.setYear(2027);
        closed27.setStartDate(LocalDate.of(2027, 1, 1));
        closed27.setEndDate(LocalDate.of(2027, 12, 31));
        closed27.setOpen(false);
        store.getFiscalYears().add(closed27);
        assertEquals(2027, FiscalYearService.suggestOpenYear(store, today));
    }

    // ---- 2. Payment flow ----

    @Test
    @DisplayName("payment outside the open year fails with an actionable message and succeeds after opening the year")
    void paymentOutsideOpenYearThenOpenAndRetry() {
        FeeStructureStore.getInstance().addVotehead(
                new Votehead("TUITION", "Tuition", AccountType.TUITION_FEES, 1));
        Student student = addStudent("ADM-FY", BoardingStatus.DAY, 2026);
        StudentFeeLedger ledger = StudentStore.getInstance().getLedger(student.getId());
        ledger.charge("TUITION", CurrencyConfig.money("20000"));

        FiscalYearService fyService = new FiscalYearService();
        fyService.openFiscalYear(2026);
        ReceiptService service = receiptService();

        ReceiptService.Result failed = service.receivePayment(student, CurrencyConfig.money("5000"),
                PaymentMode.BANK_SLIP, "REF-2025", LocalDate.of(2025, 6, 15), null);
        assertFalse(failed.isSuccess());
        String message = String.join("\n", failed.getErrors());
        assertTrue(message.contains("outside the open fiscal year"), message);
        assertTrue(message.contains("2026-01-01 to 2026-12-31"), message);
        assertTrue(message.contains("Open the year"), message);

        // No fiscal year record for 2025 yet
        assertTrue(AccountStore.getInstance().findFiscalYearByYear(2025).isEmpty());

        fyService.openFiscalYear(2025);
        ReceiptService.Result retried = service.receivePayment(student, CurrencyConfig.money("5000"),
                PaymentMode.BANK_SLIP, "REF-2025", LocalDate.of(2025, 6, 15), null);
        assertTrue(retried.isSuccess(), "Retry after opening FY 2025 should succeed: " + retried.getErrors());
        assertNotNull(retried.getReceipt());
        assertEquals(LocalDate.of(2025, 6, 15), retried.getReceipt().getDate());
    }

    // ---- 3. Fee clearance form ----

    @Test
    @DisplayName("clearance PDF reports CLEARED when the year's fees are fully paid")
    void clearancePdfCleared() throws Exception {
        addStructure(2025, BoardingStatus.BOARDING, "TUITION", "Tuition",
                CurrencyConfig.money("10000"), CurrencyConfig.money("10000"), CurrencyConfig.money("10000"));
        Student student = addStudent("ADM-CLR", BoardingStatus.BOARDING, 2025);
        StudentFeeLedger ledger = StudentStore.getInstance().getLedger(student.getId());
        ledger.charge("TUITION", CurrencyConfig.money("30000"));

        ReceiptService.Result paid = receiptService().receivePayment(student, CurrencyConfig.money("30000"),
                PaymentMode.BANK_SLIP, "CLEAR-REF", LocalDate.of(2025, 4, 10), null);
        assertTrue(paid.isSuccess(), String.valueOf(paid.getErrors()));

        Path pdf = tempDir.resolve("clearance-cleared.pdf");
        new PdfExportService().exportFeeClearancePdf(pdf, student, 2025);

        assertTrue(Files.exists(pdf));
        assertTrue(Files.size(pdf) > 0);
        try (PDDocument doc = Loader.loadPDF(pdf.toFile())) {
            String text = new PDFTextStripper().getText(doc);
            assertTrue(text.contains(student.getName()), "PDF should contain student name");
            assertTrue(text.contains("ADM-CLR"), "PDF should contain admission number");
            assertTrue(text.contains("CLEARED"), "PDF should show CLEARED status");
            assertFalse(text.contains("NOT CLEARED"), "Fully paid student must not be NOT CLEARED");
        }
    }

    @Test
    @DisplayName("clearance PDF reports NOT CLEARED with the outstanding balance when fees are unpaid")
    void clearancePdfNotCleared() throws Exception {
        addStructure(2025, BoardingStatus.DAY, "TUITION", "Tuition",
                CurrencyConfig.money("5000"), CurrencyConfig.money("5000"), CurrencyConfig.money("5000"));
        Student student = addStudent("ADM-NOTCLR", BoardingStatus.DAY, 2025);
        StudentFeeLedger ledger = StudentStore.getInstance().getLedger(student.getId());
        ledger.charge("TUITION", CurrencyConfig.money("15000"));

        ReceiptService.Result paid = receiptService().receivePayment(student, CurrencyConfig.money("5000"),
                PaymentMode.BANK_SLIP, "PARTIAL-REF", LocalDate.of(2025, 5, 10), null);
        assertTrue(paid.isSuccess(), String.valueOf(paid.getErrors()));

        Path pdf = tempDir.resolve("clearance-not-cleared.pdf");
        new PdfExportService().exportFeeClearancePdf(pdf, student, 2025);

        try (PDDocument doc = Loader.loadPDF(pdf.toFile())) {
            String text = new PDFTextStripper().getText(doc);
            assertTrue(text.contains(student.getName()));
            assertTrue(text.contains("NOT CLEARED"), "Unpaid student should be NOT CLEARED");
            assertTrue(text.contains("10,000.00"), "Outstanding balance should be printed");
        }
    }

    // ---- 4. Fee reminders ----

    @Test
    @DisplayName("fee reminder defaulters exclude zero-balance and deleted students and keep exact amounts")
    void feeReminderDefaultersComputation() {
        addStructure(2026, BoardingStatus.BOARDING, "TUITION", "Tuition",
                CurrencyConfig.money("5000"), CurrencyConfig.money("5000"), CurrencyConfig.money("5000"));

        Student owing = addStudent("ADM-OWE", BoardingStatus.BOARDING, 2026);
        Student paid = addStudent("ADM-PAID", BoardingStatus.BOARDING, 2026);
        Student deleted = addStudent("ADM-DEL", BoardingStatus.BOARDING, 2026);
        StudentFeeLedger l1 = StudentStore.getInstance().getLedger(owing.getId());
        l1.charge("TUITION", CurrencyConfig.money("15000"));
        l1.pay("TUITION", CurrencyConfig.money("4000"));
        StudentFeeLedger l2 = StudentStore.getInstance().getLedger(paid.getId());
        l2.charge("TUITION", CurrencyConfig.money("15000"));
        l2.pay("TUITION", CurrencyConfig.money("15000"));
        StudentFeeLedger l3 = StudentStore.getInstance().getLedger(deleted.getId());
        l3.charge("TUITION", CurrencyConfig.money("15000"));
        deleted.markDeleted("left");

        ReportService report = new ReportService();
        List<StudentBalance> defaulters = report.defaulters(null);
        assertEquals(1, defaulters.size());
        StudentBalance b = defaulters.get(0);
        assertEquals("ADM-OWE", b.getAdmissionNumber());
        assertEquals(0, b.getBalance().compareTo(CurrencyConfig.money("11000")));

        List<StudentBalance> termDefaulters = report.defaulters(AcademicTerm.TERM_1, null);
        assertTrue(termDefaulters.stream().noneMatch(x -> "ADM-DEL".equals(x.getAdmissionNumber())),
                "Deleted students must not appear in term-scoped reminders either");
    }
}
