package com.schaccs.service;

import com.schaccs.AuthenticatedTestSession;
import com.schaccs.accounting.AccountingEngine;
import com.schaccs.accounting.ReceiptAllocationEngine;
import com.schaccs.config.AppConfig;
import com.schaccs.config.CurrencyConfig;
import com.schaccs.enums.AccountType;
import com.schaccs.enums.BoardingStatus;
import com.schaccs.enums.PaymentMode;
import com.schaccs.enums.StudentStatus;
import com.schaccs.enums.UserRole;
import com.schaccs.model.fee.FeeStructure;
import com.schaccs.model.fee.FeeStructureItem;
import com.schaccs.model.finance.Votehead;
import com.schaccs.model.receipt.Receipt;
import com.schaccs.model.student.Student;
import com.schaccs.model.student.StudentBalance;
import com.schaccs.model.student.StudentFeeLedger;
import com.schaccs.repository.PersistenceService;
import com.schaccs.service.export.PdfExportService;
import com.schaccs.service.fee.FeeClearanceService;
import com.schaccs.service.fee.FeePositionService;
import com.schaccs.service.receipt.ReceiptNumberService;
import com.schaccs.service.receipt.ReceiptService;
import com.schaccs.service.report.ReportService;
import com.schaccs.service.student.PayPreviewService;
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

class Fixes3Test {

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
        AppConfig.getInstance().getSchoolProfile().setNextReceiptNumber(70000);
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
            store.addVotehead(new Votehead(code, name, AccountType.TUITION_FEES, 1));
        }
        FeeStructure fs = store.findStructure(year, boarding).orElse(null);
        if (fs == null) {
            fs = new FeeStructure(year, "ALL", boarding, boarding + " Structure " + year);
            store.addStructure(fs);
        }
        fs.addItem(new FeeStructureItem(code, name, boarding, t1, t2, t3));
    }

    // ---- 1. Paid amount derived from fee structure minus imported balance ----

    @Test
    @DisplayName("structure 10,000 with imported balance 9,000 shows billed 10,000, paid 1,000, balance 9,000")
    void derivedPaidFromStructureMinusImportedBalance() {
        addStructure(2026, BoardingStatus.DAY, "TUITION", "Tuition",
                CurrencyConfig.money("3000"), CurrencyConfig.money("3000"), CurrencyConfig.money("4000"));
        Student student = addStudent("ADM-DER", BoardingStatus.DAY, 2026);
        StudentFeeLedger ledger = StudentStore.getInstance().getLedger(student.getId());
        ledger.setArrears(CurrencyConfig.money("9000"));

        FeePositionService.Position pos = new FeePositionService().position(student);
        assertTrue(pos.derived());
        assertEquals(0, pos.billed().compareTo(CurrencyConfig.money("10000")), "billed = yearly fee structure");
        assertEquals(0, pos.paid().compareTo(CurrencyConfig.money("1000")), "paid = 10000 - 9000");
        assertEquals(0, pos.balance().compareTo(CurrencyConfig.money("9000")), "balance = imported balance");
        assertFalse(pos.feeExceeded());
        assertFalse(pos.cleared());

        ReportService report = new ReportService();
        StudentBalance bal = report.feeBalances().stream()
                .filter(b -> "ADM-DER".equals(b.getAdmissionNumber())).findFirst().orElseThrow();
        assertEquals(0, bal.getTotalCharged().compareTo(CurrencyConfig.money("10000")));
        assertEquals(0, bal.getTotalPaid().compareTo(CurrencyConfig.money("1000")));
        assertEquals(0, bal.getBalance().compareTo(CurrencyConfig.money("9000")));

        PayPreviewService.FeeStatus status = new PayPreviewService().feeStatus(student);
        assertTrue(status.derived());
        assertEquals(0, status.charged().compareTo(CurrencyConfig.money("10000")));
        assertEquals(0, status.paid().compareTo(CurrencyConfig.money("1000")));
        assertEquals(0, status.balance().compareTo(CurrencyConfig.money("9000")));
    }

    @Test
    @DisplayName("balance above the yearly fee shows paid 0 and flags over/arrears")
    void derivedPaidFlooredAtZeroWhenBalanceExceedsFee() {
        addStructure(2026, BoardingStatus.DAY, "TUITION", "Tuition",
                CurrencyConfig.money("3000"), CurrencyConfig.money("3000"), CurrencyConfig.money("4000"));
        Student student = addStudent("ADM-OVER", BoardingStatus.DAY, 2026);
        StudentFeeLedger ledger = StudentStore.getInstance().getLedger(student.getId());
        ledger.setArrears(CurrencyConfig.money("12000"));

        FeePositionService.Position pos = new FeePositionService().position(student);
        assertTrue(pos.derived());
        assertEquals(0, pos.billed().compareTo(CurrencyConfig.money("10000")));
        assertEquals(0, pos.paid().compareTo(CurrencyConfig.zero()));
        assertEquals(0, pos.balance().compareTo(CurrencyConfig.money("12000")));
        assertTrue(pos.feeExceeded());
        assertEquals(0, pos.arrears().compareTo(CurrencyConfig.money("2000")));
    }

    @Test
    @DisplayName("no fee structure keeps existing ledger figures (no invented paid)")
    void noStructureKeepsLedgerFigures() {
        Student student = addStudent("ADM-NOSTR", BoardingStatus.BOARDING, 2026);
        StudentStore.getInstance().getLedger(student.getId()).setArrears(CurrencyConfig.money("9000"));

        FeePositionService.Position pos = new FeePositionService().position(student);
        assertFalse(pos.derived());
        assertEquals(0, pos.billed().compareTo(CurrencyConfig.zero()));
        assertEquals(0, pos.paid().compareTo(CurrencyConfig.zero()));
        assertEquals(0, pos.balance().compareTo(CurrencyConfig.money("9000")));
    }

    @Test
    @DisplayName("term-billed student with partial charges is not shown as having paid future terms")
    void termBilledStudentNotDerived() {
        addStructure(2026, BoardingStatus.DAY, "TUITION", "Tuition",
                CurrencyConfig.money("3000"), CurrencyConfig.money("3000"), CurrencyConfig.money("4000"));
        Student student = addStudent("ADM-TERM", BoardingStatus.DAY, 2026);
        StudentFeeLedger ledger = StudentStore.getInstance().getLedger(student.getId());
        ledger.charge("TUITION", CurrencyConfig.money("3000"));

        FeePositionService.Position pos = new FeePositionService().position(student);
        assertFalse(pos.derived(), "Term-billed student must keep ledger charged/paid");
        assertEquals(0, pos.billed().compareTo(CurrencyConfig.money("3000")));
        assertEquals(0, pos.paid().compareTo(CurrencyConfig.zero()));
        assertEquals(0, pos.balance().compareTo(CurrencyConfig.money("3000")));
    }

    @Test
    @DisplayName("opening-balance GL journal marks an imported balance for derivation")
    void openingBalanceTransactionMarksImported() {
        addStructure(2026, BoardingStatus.DAY, "TUITION", "Tuition",
                CurrencyConfig.money("3000"), CurrencyConfig.money("3000"), CurrencyConfig.money("4000"));
        Student student = addStudent("ADM-OPEN", BoardingStatus.DAY, 2026);
        StudentFeeLedger ledger = StudentStore.getInstance().getLedger(student.getId());
        ledger.charge("TUITION", CurrencyConfig.money("3000"));
        ledger.setArrears(CurrencyConfig.money("6000"));
        new AccountingEngine().postOpeningBalanceLine("OPEN-ADM-OPEN-2026", "Imported fee balance",
                CurrencyConfig.money("6000"), "OPEN", student.getId(), LocalDate.of(2026, 1, 12));

        FeePositionService.Position pos = new FeePositionService().position(student);
        assertTrue(pos.derived());
        assertEquals(0, pos.billed().compareTo(CurrencyConfig.money("10000")));
        assertEquals(0, pos.paid().compareTo(CurrencyConfig.money("1000")));
        assertEquals(0, pos.balance().compareTo(CurrencyConfig.money("9000")));
    }

    @Test
    @DisplayName("paying an imported balance clears the yearly fee and appears in the cleared list")
    void importedBalancePaidInFullIsCleared() {
        addStructure(2026, BoardingStatus.DAY, "TUITION", "Tuition",
                CurrencyConfig.money("3000"), CurrencyConfig.money("3000"), CurrencyConfig.money("4000"));
        Student student = addStudent("ADM-CLR3", BoardingStatus.DAY, 2026);
        StudentStore.getInstance().getLedger(student.getId()).setArrears(CurrencyConfig.money("9000"));
        new AccountingEngine().postOpeningBalanceLine("OPEN-ADM-CLR3-2026", "Imported fee balance",
                CurrencyConfig.money("9000"), "OPEN", student.getId(), LocalDate.of(2026, 1, 12));

        FeeClearanceService clearanceService = new FeeClearanceService();
        FeeClearanceService.Clearance before = clearanceService.clearanceFor(student, 2026);
        assertEquals(0, before.billed().compareTo(CurrencyConfig.money("10000")));
        assertEquals(0, before.paid().compareTo(CurrencyConfig.money("1000")));
        assertEquals(0, before.balance().compareTo(CurrencyConfig.money("9000")));
        assertFalse(before.cleared());
        assertTrue(clearanceService.clearedStudents(2026).isEmpty());

        ReceiptService.Result paid = receiptService().receivePayment(student, CurrencyConfig.money("9000"),
                PaymentMode.BANK_SLIP, "", LocalDate.of(2026, 3, 10), null);
        assertTrue(paid.isSuccess(), String.valueOf(paid.getErrors()));

        FeeClearanceService.Clearance after = clearanceService.clearanceFor(student, 2026);
        assertEquals(0, after.paid().compareTo(CurrencyConfig.money("10000")));
        assertEquals(0, after.balance().compareTo(CurrencyConfig.zero()));
        assertTrue(after.cleared());
        List<FeeClearanceService.Clearance> cleared = clearanceService.clearedStudents(2026);
        assertEquals(1, cleared.size());
        assertEquals("ADM-CLR3", cleared.get(0).student().getAdmissionNumber());
    }

    // ---- 2. Auto-generated payment reference ----

    @Test
    @DisplayName("blank reference is auto-generated from the receipt number and stored on the receipt")
    void blankReferenceAutoGenerated() {
        addStructure(2026, BoardingStatus.DAY, "TUITION", "Tuition",
                CurrencyConfig.money("3000"), CurrencyConfig.money("3000"), CurrencyConfig.money("4000"));
        Student student = addStudent("ADM-REF", BoardingStatus.DAY, 2026);
        StudentStore.getInstance().getLedger(student.getId()).setArrears(CurrencyConfig.money("9000"));

        ReceiptService.Result result = receiptService().receivePayment(student, CurrencyConfig.money("1000"),
                PaymentMode.BANK_SLIP, "   ", LocalDate.of(2026, 3, 10), null);
        assertTrue(result.isSuccess(), String.valueOf(result.getErrors()));
        Receipt receipt = result.getReceipt();
        assertEquals("RCPT-2026-" + receipt.getReceiptNumber(), receipt.getBankReference());
        assertTrue(receipt.isVerified(), "Generated reference must be covered by the receipt integrity hash");
    }

    @Test
    @DisplayName("manual reference is kept verbatim when supplied")
    void manualReferencePreserved() {
        addStructure(2026, BoardingStatus.DAY, "TUITION", "Tuition",
                CurrencyConfig.money("3000"), CurrencyConfig.money("3000"), CurrencyConfig.money("4000"));
        Student student = addStudent("ADM-MANREF", BoardingStatus.DAY, 2026);
        StudentStore.getInstance().getLedger(student.getId()).setArrears(CurrencyConfig.money("9000"));

        ReceiptService.Result result = receiptService().receivePayment(student, CurrencyConfig.money("1000"),
                PaymentMode.MPESA, "  QWE123XYZ  ", LocalDate.of(2026, 3, 10), null);
        assertTrue(result.isSuccess(), String.valueOf(result.getErrors()));
        assertEquals("QWE123XYZ", result.getReceipt().getBankReference());
    }

    @Test
    @DisplayName("auto-generated references are unique across consecutive receipts and manual override path works")
    void autoReferencesUniqueAndManualPath() {
        addStructure(2026, BoardingStatus.DAY, "TUITION", "Tuition",
                CurrencyConfig.money("3000"), CurrencyConfig.money("3000"), CurrencyConfig.money("4000"));
        Student student = addStudent("ADM-UNIQ", BoardingStatus.DAY, 2026);
        StudentStore.getInstance().getLedger(student.getId()).setArrears(CurrencyConfig.money("9000"));

        ReceiptService service = receiptService();
        ReceiptService.Result first = service.receivePayment(student, CurrencyConfig.money("1000"),
                PaymentMode.BANK_SLIP, null, LocalDate.of(2026, 3, 10), null);
        ReceiptService.Result second = service.receivePayment(student, CurrencyConfig.money("1000"),
                PaymentMode.BANK_SLIP, "", LocalDate.of(2026, 3, 11), null);
        assertTrue(first.isSuccess() && second.isSuccess());
        String ref1 = first.getReceipt().getBankReference();
        String ref2 = second.getReceipt().getBankReference();
        assertNotEquals(ref1, ref2);
        assertEquals("RCPT-2026-" + first.getReceipt().getReceiptNumber(), ref1);
        assertEquals("RCPT-2026-" + second.getReceipt().getReceiptNumber(), ref2);

        List<com.schaccs.model.fee.FeeAllocation> manual = List.of(
                new com.schaccs.model.fee.FeeAllocation("ARREARS", "Arrears",
                        CurrencyConfig.money("5000"), CurrencyConfig.money("500")));
        ReceiptService.Result manualResult = service.receivePaymentManual(student, CurrencyConfig.money("500"),
                PaymentMode.CHEQUE, "", LocalDate.of(2026, 3, 12), "manual", manual);
        assertTrue(manualResult.isSuccess(), String.valueOf(manualResult.getErrors()));
        assertEquals("RCPT-2026-" + manualResult.getReceipt().getReceiptNumber(),
                manualResult.getReceipt().getBankReference());
    }

    @Test
    @DisplayName("ReceiptValidator accepts a blank reference")
    void validatorAllowsBlankReference() {
        Student student = addStudent("ADM-VAL", BoardingStatus.DAY, 2026);
        assertTrue(new ReceiptValidator().validate(student, CurrencyConfig.money("100"),
                PaymentMode.BANK_SLIP, "").isEmpty());
        assertTrue(new ReceiptValidator().validate(student, CurrencyConfig.money("100"),
                PaymentMode.MPESA, null).isEmpty());
    }

    // ---- 3. Cleared list + clearance PDF ----

    @Test
    @DisplayName("cleared list includes only students who paid the full yearly fee")
    void clearedListOnlyFullyPaidStudents() throws Exception {
        addStructure(2026, BoardingStatus.DAY, "TUITION", "Tuition",
                CurrencyConfig.money("3000"), CurrencyConfig.money("3000"), CurrencyConfig.money("4000"));
        Student paidFull = addStudent("ADM-FULL", BoardingStatus.DAY, 2026);
        Student paidPart = addStudent("ADM-PART", BoardingStatus.DAY, 2026);
        Student imported = addStudent("ADM-IMP", BoardingStatus.DAY, 2026);
        Student inactive = addStudent("ADM-INACT", BoardingStatus.DAY, 2026);
        inactive.setStatus(StudentStatus.INACTIVE);

        ReceiptService service = receiptService();
        assertTrue(service.receivePayment(paidFull, CurrencyConfig.money("10000"), PaymentMode.BANK_SLIP,
                "FULL-1", LocalDate.of(2026, 2, 1), null).isSuccess());
        assertTrue(service.receivePayment(paidPart, CurrencyConfig.money("4000"), PaymentMode.BANK_SLIP,
                "PART-1", LocalDate.of(2026, 2, 1), null).isSuccess());
        StudentStore.getInstance().getLedger(imported.getId()).setArrears(CurrencyConfig.money("9000"));
        assertTrue(service.receivePayment(inactive, CurrencyConfig.money("10000"), PaymentMode.BANK_SLIP,
                "INACT-1", LocalDate.of(2026, 2, 1), null).isSuccess());

        FeeClearanceService clearanceService = new FeeClearanceService();
        List<FeeClearanceService.Clearance> cleared = clearanceService.clearedStudents(2026);
        assertEquals(1, cleared.size(), "Only the active, fully paid student should be listed");
        assertEquals("ADM-FULL", cleared.get(0).student().getAdmissionNumber());
        assertTrue(clearanceService.clearedStudents(2026, "Form 2", "A").size() == 1);
        assertTrue(clearanceService.clearedStudents(2026, "Form 3", null).isEmpty());

        Path pdf = tempDir.resolve("cleared.pdf");
        new PdfExportService().exportFeeClearancePdf(pdf, paidFull, 2026);
        try (PDDocument doc = Loader.loadPDF(pdf.toFile())) {
            String text = new PDFTextStripper().getText(doc);
            assertTrue(text.contains("Student ADM-FULL"));
            assertTrue(text.contains("CLEARED"));
            assertTrue(text.contains("FULL-1"), "Receipt reference should appear on the clearance form");
        }

        Path importedPdf = tempDir.resolve("imported.pdf");
        new PdfExportService().exportFeeClearancePdf(importedPdf, imported, 2026);
        try (PDDocument doc = Loader.loadPDF(importedPdf.toFile())) {
            String text = new PDFTextStripper().getText(doc);
            assertTrue(text.contains("NOT CLEARED"));
            assertTrue(text.contains("Paid is derived from the annual fee structure"));
            assertTrue(text.contains("1,000.00"), "Derived paid amount should be printed");
        }

        Path batch = tempDir.resolve("batch.pdf");
        new PdfExportService().exportFeeClearanceBatchPdf(batch, List.of(paidFull), 2026);
        assertTrue(Files.exists(batch) && Files.size(batch) > 0);
        try (PDDocument doc = Loader.loadPDF(batch.toFile())) {
            assertEquals(1, doc.getNumberOfPages());
        }
    }
}
