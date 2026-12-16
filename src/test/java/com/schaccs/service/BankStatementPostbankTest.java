package com.schaccs.service;

import com.schaccs.AuthenticatedTestSession;
import com.schaccs.config.AppConfig;
import com.schaccs.config.CurrencyConfig;
import com.schaccs.enums.AccountType;
import com.schaccs.enums.BoardingStatus;
import com.schaccs.enums.StudentStatus;
import com.schaccs.enums.UserRole;
import com.schaccs.model.finance.BankStatementEntry;
import com.schaccs.model.receipt.Receipt;
import com.schaccs.model.student.Student;
import com.schaccs.repository.PersistenceService;
import com.schaccs.service.finance.BankReconciliationService;
import com.schaccs.service.finance.BankStatementAllocationService;
import com.schaccs.service.finance.BankStatementMatcher;
import com.schaccs.service.finance.BankStatementPdfParser;
import com.schaccs.store.BankStatementStore;
import com.schaccs.store.LedgerStore;
import com.schaccs.store.ReceiptStore;
import com.schaccs.store.StudentStore;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class BankStatementPostbankTest {

    private static final String POSTBANK_TEXT = String.join("\n",
            "POSTBANK KENYA",
            "KENYA POST OFFICE SAVINGS BANK",
            "ACCOUNT STATEMENT",
            "Statement Date: 24/02/2026",
            "Currency: KES (Kenya Shillings)",
            "Statement Period: 16/02/2026 - 24/02/2026",
            "Account Name: SCHOOL FEES COLLECTION ACCOUNT - GRADE 10",
            "Account Number: 074413009482",
            "Account Type: Institutional Bidii / School Collection A/C",
            "Branch Name: Bungoma Branch (Code: 042)",
            "Total Entries: 49 Credit Transactions (@ KES 2,000.00)",
            "Opening Balance: KES 125,400.00",
            "# Time AdmNo Name RefNo Desc Amnt (KES) Balance",
            "1 16/02/2026 08:36 4617 GODGIVER WEKESA PBK26021610450 MPESA/PBK FEES 4617 GODGIVER WEKESA GR10 2,000.00 127,400.00",
            "2 16/02/2026 13:48 4619 CHRISPUS SIFUNA PBK26021610457 MPESA/PBK FEES 4619 CHRISPUS SIFUNA GR10 2,000.00 129,400.00",
            "3 16/02/2026 17:11 4620 GRIFFIN NDIWA PBK26021610464 MPESA/PBK FEES 4620 GRIFFIN NDIWA GR10 2,000.00 131,400.00",
            "4 17/02/2026 09:05 4621 JANE WANJIKU PBK26021710470 MPESA/PBK FEES 4621 JANE",
            "WANJIKU GR10 2,000.00 133,400.00",
            "Page 1 of 3",
            "# Time AdmNo Name RefNo Desc Amnt (KES) Balance",
            "5 17/02/2026 10:15 4622 PETER OTIENO PBK26021710480 LEDGER FEE CHARGE -DR 500.00 132,900.00",
            "Opening Balance: KES 125,400.00");

    private AuthenticatedTestSession session;

    @BeforeEach
    void setUp() {
        session = AuthenticatedTestSession.as("Test Bursar", UserRole.BURSAR);
        PersistenceService.getInstance().clearAll();
        StudentStore.getInstance().clear();
        BankStatementStore.getInstance().clear();
        ReceiptStore.getInstance().clear();
        LedgerStore.getInstance().clear();
        AppConfig.getInstance().getSchoolProfile().setAcademicYear(2026);
        AppConfig.getInstance().getSchoolProfile().setNextReceiptNumber(92000);
    }

    @AfterEach
    void tearDown() {
        PersistenceService.getInstance().clearAll();
        StudentStore.getInstance().clear();
        BankStatementStore.getInstance().clear();
        ReceiptStore.getInstance().clear();
        LedgerStore.getInstance().clear();
        session.close();
    }

    private Student addStudent(String adm, String name) {
        Student s = new Student();
        s.setAdmissionNumber(adm);
        s.setName(name);
        s.setFormClass("Grade 10");
        s.setStream("A");
        s.setBoardingStatus(BoardingStatus.DAY);
        s.setStatus(StudentStatus.ACTIVE);
        s.setAcademicYear(2026);
        StudentStore.getInstance().add(s);
        return s;
    }

    @Test
    @DisplayName("Postbank tabular statement rows parse with admNo, name, ref, amount, balance and wrapped description")
    void parsesPostbankTabularText() {
        List<BankStatementEntry> entries = new BankStatementPdfParser().parseText(POSTBANK_TEXT);
        assertEquals(5, entries.size(), "Five transaction rows should be parsed");

        BankStatementEntry first = entries.get(0);
        assertEquals(LocalDate.of(2026, 2, 16), first.getStatementDate());
        assertEquals("4617", first.getAdmNo());
        assertEquals("GODGIVER WEKESA", first.getHolderName());
        assertEquals("PBK26021610450", first.getReference());
        assertEquals(0, first.getCredit().compareTo(CurrencyConfig.money("2000")));
        assertEquals(0, first.getDebit().compareTo(CurrencyConfig.zero()));
        assertEquals(0, first.getBalance().compareTo(CurrencyConfig.money("127400")));
        assertTrue(first.getDescription().contains("MPESA/PBK FEES"));
        assertTrue(first.getDescription().contains("GODGIVER WEKESA"));

        BankStatementEntry second = entries.get(1);
        assertEquals("4619", second.getAdmNo());
        assertEquals("CHRISPUS SIFUNA", second.getHolderName());
        assertEquals(0, second.getBalance().compareTo(CurrencyConfig.money("129400")));

        // wrapped description row (row 4 split over two lines)
        BankStatementEntry wrapped = entries.get(3);
        assertEquals("4621", wrapped.getAdmNo());
        assertEquals("JANE WANJIKU", wrapped.getHolderName());
        assertTrue(wrapped.getDescription().contains("WANJIKU"));
        assertEquals(0, wrapped.getCredit().compareTo(CurrencyConfig.money("2000")));
        assertEquals(0, wrapped.getBalance().compareTo(CurrencyConfig.money("133400")));

        // DR row: balance dropped by 500 => debit
        BankStatementEntry debit = entries.get(4);
        assertEquals("4622", debit.getAdmNo());
        assertEquals(0, debit.getDebit().compareTo(CurrencyConfig.money("500")));
        assertEquals(0, debit.getCredit().compareTo(CurrencyConfig.zero()));
        assertEquals(0, debit.getBalance().compareTo(CurrencyConfig.money("132900")));
    }

    @Test
    @DisplayName("admission number found in registry matches READY by AdmNo")
    void matchesByAdmissionNumberFirst() {
        addStudent("4617", "GODGIVER WEKESA");
        BankStatementEntry entry = new BankStatementEntry();
        entry.setStatementDate(LocalDate.of(2026, 2, 16));
        entry.setAdmNo("4617");
        entry.setHolderName("GODGIVER WEKESA");
        entry.setDescription("MPESA/PBK FEES 4617 GODGIVER WEKESA GR10 PBK26021610450");
        entry.setReference("PBK26021610450");
        entry.setCredit(CurrencyConfig.money("2000"));

        BankStatementMatcher.Match m = new BankStatementMatcher().match(entry);
        assertEquals(BankStatementMatcher.Status.READY, m.status, m.note);
        assertNotNull(m.student);
        assertEquals("4617", m.student.getAdmissionNumber());
    }

    @Test
    @DisplayName("unknown admission number becomes ADMISSION_NOT_FOUND and does not fall back to name matching")
    void unknownAdmissionNumberNotMatchedByName() {
        addStudent("4617", "GODGIVER WEKESA");
        BankStatementEntry entry = new BankStatementEntry();
        entry.setStatementDate(LocalDate.of(2026, 2, 16));
        entry.setAdmNo("9999");
        entry.setHolderName("GODGIVER WEKESA");
        entry.setDescription("MPESA/PBK FEES 9999 GODGIVER WEKESA GR10");
        entry.setCredit(CurrencyConfig.money("2000"));

        BankStatementMatcher.Match m = new BankStatementMatcher().match(entry);
        assertEquals(BankStatementMatcher.Status.ADMISSION_NOT_FOUND, m.status);
        assertNull(m.student, "Must not fall back to name matching when AdmNo is present");
        assertTrue(m.note.contains("9999"));
    }

    @Test
    @DisplayName("AdmNo matches but statement name contradicts -> flagged for verification")
    void admNoNameContradictionFlagged() {
        addStudent("4617", "GODGIVER WEKESA");
        BankStatementEntry entry = new BankStatementEntry();
        entry.setStatementDate(LocalDate.of(2026, 2, 16));
        entry.setAdmNo("4617");
        entry.setHolderName("SOMEONE ELSE");
        entry.setDescription("MPESA FEES 4617 SOMEONE ELSE");
        entry.setCredit(CurrencyConfig.money("2000"));

        BankStatementMatcher.Match m = new BankStatementMatcher().match(entry);
        assertEquals(BankStatementMatcher.Status.NAME_MATCH, m.status);
        assertEquals("4617", m.student.getAdmissionNumber());
        assertTrue(m.note.contains("verify"));
    }

    @Test
    @DisplayName("unknown AdmNo entries are imported UNMATCHED, not receipted, and can be assigned manually")
    void mismatchedWorkflowAssignAndReceipt() {
        addStudent("4617", "GODGIVER WEKESA");
        Student target = addStudent("4620", "GRIFFIN NDIWA");
        List<BankStatementEntry> entries = new BankStatementPdfParser().parseText(POSTBANK_TEXT);
        BankStatementStore.getInstance().replaceAll(entries);

        BankStatementAllocationService allocation = new BankStatementAllocationService();
        List<BankStatementAllocationService.MismatchRow> mismatched = allocation.mismatchedEntries();
        // 4619, 4621, 4622 are not in the registry (4620 IS in the registry -> matched, 4617 matched)
        assertTrue(mismatched.stream().anyMatch(r -> "4619".equals(r.entry().getAdmNo())));
        assertTrue(mismatched.stream().allMatch(r -> !r.entry().isAllocated()));
        assertEquals(BankStatementEntry.UNMATCHED, entries.get(1).getMatchingStatus());

        // No receipts are generated for mismatched entries
        assertEquals(0, ReceiptStore.getInstance().getReceipts().size());

        // Manually allocate the 4619 row to the student with AdmNo 4620
        BankStatementEntry unknown = entries.get(1);
        allocation.assignToStudent(unknown, target, "Paid on behalf of student");
        assertTrue(unknown.isAllocated());
        assertEquals(target.getId(), unknown.getMatchedStudentId());
        assertTrue(allocation.mismatchedEntries().stream().noneMatch(r -> r.entry().getId().equals(unknown.getId())));
        assertTrue(allocation.canGenerateReceipt(unknown));

        // Receipt generation now works for the allocated entry
        var result = new BankReconciliationService().generateReceiptFromStatement(
                target, unknown.getCredit(), unknown.getStatementDate(),
                BankStatementMatcher.receiptReference(unknown), "Manual allocation", AccountType.BANK_TUITION);
        assertTrue(result.isSuccess(), String.valueOf(result.getErrors()));
        assertEquals(1, ReceiptStore.getInstance().getReceipts().size());
        Receipt receipt = ReceiptStore.getInstance().getReceipts().get(0);
        assertEquals(target.getId(), receipt.getStudentId());
    }

    @Test
    @DisplayName("re-check auto-matches previously mismatched entries once the student is added")
    void recheckAutoMatchesAfterStudentAdded() {
        List<BankStatementEntry> entries = new BankStatementPdfParser().parseText(POSTBANK_TEXT);
        BankStatementStore.getInstance().replaceAll(entries);
        BankStatementAllocationService allocation = new BankStatementAllocationService();
        BankStatementEntry unknown = entries.get(0); // AdmNo 4617
        assertEquals(BankStatementEntry.UNMATCHED, unknown.getMatchingStatus());

        Student added = addStudent("4617", "GODGIVER WEKESA");
        List<BankStatementEntry> resolved = allocation.recheckUnmatched();
        assertTrue(resolved.stream().anyMatch(e -> e.getId().equals(unknown.getId())));
        assertTrue(unknown.isAllocated());
        assertEquals(added.getId(), unknown.getMatchedStudentId());
        assertTrue(allocation.mismatchedEntries().stream().noneMatch(r -> r.entry().getId().equals(unknown.getId())));
    }

    @Test
    @DisplayName("ignored entries stay ignored, are excluded from mismatches and cannot be receipted")
    void ignoredStaysIgnored() {
        List<BankStatementEntry> entries = new BankStatementPdfParser().parseText(POSTBANK_TEXT);
        BankStatementStore.getInstance().replaceAll(entries);
        BankStatementAllocationService allocation = new BankStatementAllocationService();
        BankStatementEntry entry = entries.get(0);
        allocation.ignore(entry, "Not a fee payment");
        assertTrue(entry.isIgnored());
        assertFalse(allocation.canGenerateReceipt(entry));
        assertTrue(allocation.mismatchedEntries().stream().noneMatch(r -> r.entry().getId().equals(entry.getId())));

        addStudent("4617", "GODGIVER WEKESA");
        allocation.recheckUnmatched();
        assertTrue(entry.isIgnored(), "Ignored entry must not be re-allocated by re-check");
        assertFalse(entry.isAllocated());

        assertThrows(IllegalArgumentException.class, () -> allocation.ignore(entries.get(1), "  "));
        try (AuthenticatedTestSession viewer = AuthenticatedTestSession.as("Viewer", UserRole.VIEWER)) {
            assertThrows(SecurityException.class, () -> allocation.assignToStudent(entries.get(1),
                    StudentStore.getInstance().getStudents().get(0), "x"));
        }
    }

    @Test
    @DisplayName("statement matching status, admNo and holder name persist across save/load")
    void mismatchStatePersists() {
        List<BankStatementEntry> entries = new BankStatementPdfParser().parseText(POSTBANK_TEXT);
        BankStatementStore.getInstance().replaceAll(entries);
        BankStatementAllocationService allocation = new BankStatementAllocationService();
        Student s = addStudent("4617", "GODGIVER WEKESA");
        allocation.assignToStudent(entries.get(0), s, "manual");
        allocation.ignore(entries.get(1), "Not fees");

        PersistenceService.getInstance().saveAll();
        BankStatementStore.getInstance().clear();
        PersistenceService.getInstance().loadAll();

        List<BankStatementEntry> reloaded = BankStatementStore.getInstance().getEntries();
        BankStatementEntry a = reloaded.stream().filter(e -> "PBK26021610450".equals(e.getReference())).findFirst().orElseThrow();
        assertEquals("4617", a.getAdmNo());
        assertEquals("GODGIVER WEKESA", a.getHolderName());
        assertEquals(BankStatementEntry.ALLOCATED, a.getMatchingStatus());
        assertEquals(s.getId(), a.getMatchedStudentId());
        BankStatementEntry b = reloaded.stream().filter(e -> "PBK26021610457".equals(e.getReference())).findFirst().orElseThrow();
        assertEquals(BankStatementEntry.IGNORED, b.getMatchingStatus());
        assertEquals("Not fees", b.getResolutionNote());
    }
}
