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
import com.schaccs.service.finance.BankStatementImportService;
import com.schaccs.service.finance.BankStatementMatcher;
import com.schaccs.store.BankStatementStore;
import com.schaccs.store.LedgerStore;
import com.schaccs.store.ReceiptStore;
import com.schaccs.store.StatementImportStore;
import com.schaccs.store.StudentStore;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class StatementDedupeHistoryTest {

    @TempDir
    Path tempDir;

    private AuthenticatedTestSession session;

    @BeforeEach
    void setUp() {
        session = AuthenticatedTestSession.as("Test Bursar", UserRole.BURSAR);
        PersistenceService.getInstance().clearAll();
        BankStatementStore.getInstance().clear();
        StatementImportStore.getInstance().clear();
        StudentStore.getInstance().clear();
        ReceiptStore.getInstance().clear();
        LedgerStore.getInstance().clear();
        AppConfig.getInstance().getSchoolProfile().setAcademicYear(2026);
        AppConfig.getInstance().getSchoolProfile().setNextReceiptNumber(93000);
    }

    @AfterEach
    void tearDown() {
        PersistenceService.getInstance().clearAll();
        BankStatementStore.getInstance().clear();
        StatementImportStore.getInstance().clear();
        StudentStore.getInstance().clear();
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

    private Path csv(String name, String... rows) throws Exception {
        Path file = tempDir.resolve(name);
        Files.write(file, List.of(rows));
        return file;
    }

    private static final String[] ROWS = {
            "Date,Narration,Reference,Withdrawal,Deposit,Balance",
            "16/02/2026,Fees 4617 GODGIVER WEKESA,PBK26021610450,,2000.00,127400.00",
            "16/02/2026,Fees 4619 CHRISPUS SIFUNA,PBK26021610457,,2000.00,129400.00"
    };

    @Test
    @DisplayName("re-importing the identical statement file is refused with import details")
    void sameFileRefused() throws Exception {
        Path file = csv("postbank.csv", ROWS);
        BankStatementImportService service = new BankStatementImportService();

        var first = service.importChecked(file, AccountType.BANK_TUITION, "Bursar One");
        assertTrue(first.success(), first.message());
        assertEquals(2, first.entries().size());
        assertEquals(1, StatementImportStore.getInstance().getImports().size());

        var second = service.importChecked(file, AccountType.BANK_TUITION, "Bursar Two");
        assertFalse(second.success());
        assertTrue(second.duplicateFile());
        assertTrue(second.message().contains("already imported"), second.message());
        assertTrue(second.message().contains("Bursar One"), second.message());
        assertEquals(2, BankStatementStore.getInstance().getEntries().size(),
                "No extra rows may be added by a refused duplicate import");
        assertEquals(1, StatementImportStore.getInstance().getImports().size());
    }

    @Test
    @DisplayName("a different file with overlapping lines skips duplicates and imports only new lines")
    void overlappingFileSkipsDuplicates() throws Exception {
        Path first = csv("s1.csv", ROWS);
        Path second = csv("s2.csv",
                "Date,Narration,Reference,Withdrawal,Deposit,Balance",
                "16/02/2026,Fees 4617 GODGIVER WEKESA,PBK26021610450,,2000.00,127400.00",
                "17/02/2026,Fees 4620 GRIFFIN NDIWA,PBK26021710464,,2000.00,131400.00");
        BankStatementImportService service = new BankStatementImportService();

        var r1 = service.importChecked(first, AccountType.BANK_TUITION, "Bursar");
        assertTrue(r1.success());
        var r2 = service.importChecked(second, AccountType.BANK_TUITION, "Bursar");
        assertTrue(r2.success(), r2.message());
        assertEquals(1, r2.entries().size(), "Only the new line should be imported");
        assertEquals(1, r2.skippedDuplicates());
        assertEquals(3, BankStatementStore.getInstance().getEntries().size());
        assertEquals(2, StatementImportStore.getInstance().getImports().size(),
                "A different file is recorded as its own import");
    }

    @Test
    @DisplayName("same bank reference cannot generate two receipts and reference is kept on the receipt")
    void sameBankReferenceCannotReceiptTwice() {
        addStudent("4617", "GODGIVER WEKESA");
        Student student = StudentStore.getInstance().getStudents().get(0);
        BankReconciliationService service = new BankReconciliationService();

        var first = service.generateReceiptFromStatement(student, CurrencyConfig.money("2000"),
                LocalDate.of(2026, 2, 16), "PBK26021610450", "Statement credit", AccountType.BANK_TUITION);
        assertTrue(first.isSuccess(), String.valueOf(first.getErrors()));
        Receipt receipt = first.getReceipt();
        assertEquals("PBK26021610450", receipt.getBankReference(),
                "Statement reference is kept on the generated receipt");
        assertNotEquals("PBK26021610450", receipt.getReceiptNumberDisplay(),
                "Statement reference is not stored as the system receipt number");

        var second = service.generateReceiptFromStatement(student, CurrencyConfig.money("2000"),
                LocalDate.of(2026, 2, 16), "PBK26021610450", "Duplicate attempt", AccountType.BANK_TUITION);
        assertFalse(second.isSuccess(), "Same bank reference must not create a second receipt");
        assertTrue(String.join(" ", second.getErrors()).contains("already been used"), second.getErrors().toString());
        assertEquals(1, ReceiptStore.getInstance().getReceipts().size());
    }

    @Test
    @DisplayName("already receipted statement entry is blocked from processing again")
    void alreadyReceiptedEntryBlocked() {
        addStudent("4617", "GODGIVER WEKESA");
        Student student = StudentStore.getInstance().getStudents().get(0);
        BankStatementEntry entry = new BankStatementEntry();
        entry.setStatementDate(LocalDate.of(2026, 2, 16));
        entry.setAdmNo("4617");
        entry.setHolderName("GODGIVER WEKESA");
        entry.setReference("PBK26021610450");
        entry.setDescription("Fees 4617 GODGIVER WEKESA PBK26021610450");
        entry.setCredit(CurrencyConfig.money("2000"));
        BankStatementStore.getInstance().add(entry);

        BankStatementAllocationService allocation = new BankStatementAllocationService();
        assertTrue(allocation.canGenerateReceipt(entry));

        var result = new BankReconciliationService().generateReceiptFromStatement(student,
                entry.getCredit(), entry.getStatementDate(), entry.getReference(),
                "Statement credit", AccountType.BANK_TUITION);
        assertTrue(result.isSuccess(), String.valueOf(result.getErrors()));
        allocation.markReceipted(entry, student);

        assertTrue(entry.isReceipted());
        assertFalse(allocation.canGenerateReceipt(entry), "Receipted entry cannot be processed again");
        assertTrue(allocation.receiptExistsForEntry(entry));
    }

    @Test
    @DisplayName("after matching, active statement list clears while history keeps references and can restore")
    void archiveClearsActiveAndHistoryRestores() throws Exception {
        addStudent("4617", "GODGIVER WEKESA");
        addStudent("4619", "CHRISPUS SIFUNA");
        Path file = csv("postbank.csv", ROWS);
        BankStatementImportService service = new BankStatementImportService();
        var outcome = service.importChecked(file, AccountType.BANK_TUITION, "Bursar");
        assertTrue(outcome.success());

        List<BankStatementEntry> entries = BankStatementStore.getInstance().activeEntries();
        assertEquals(2, entries.size());

        BankStatementAllocationService allocation = new BankStatementAllocationService();
        BankReconciliationService reconService = new BankReconciliationService();
        BankStatementMatcher matcher = new BankStatementMatcher();
        for (BankStatementEntry e : entries) {
            BankStatementMatcher.Match m = matcher.match(e);
            assertEquals(BankStatementMatcher.Status.READY, m.status, m.note);
            var res = reconService.generateReceiptFromStatement(m.student, e.getCredit(),
                    e.getStatementDate(), e.getReference(), "Statement credit", AccountType.BANK_TUITION);
            assertTrue(res.isSuccess(), String.valueOf(res.getErrors()));
            allocation.markReceipted(e, m.student);
        }
        int archived = allocation.archiveResolvedEntries(entries);
        assertEquals(2, archived);

        assertTrue(BankStatementStore.getInstance().activeEntries().isEmpty(),
                "Active statement tab is cleared after matching");
        List<BankStatementEntry> history = allocation.historyEntries();
        assertEquals(2, history.size());
        assertTrue(history.stream().anyMatch(e -> "PBK26021610450".equals(e.getReference())));
        assertEquals(2, ReceiptStore.getInstance().getReceipts().size(),
                "Receipts and their bank references remain for reference");

        // Re-importing the same file is still refused while entries are archived
        var again = service.importChecked(file, AccountType.BANK_TUITION, "Bursar");
        assertFalse(again.success());
        assertTrue(again.duplicateFile());

        // History survives save/load
        PersistenceService.getInstance().saveAll();
        BankStatementStore.getInstance().clear();
        PersistenceService.getInstance().loadAll();
        BankStatementAllocationService reloadedAllocation = new BankStatementAllocationService();
        assertEquals(2, reloadedAllocation.historyEntries().size());
        assertTrue(BankStatementStore.getInstance().activeEntries().isEmpty());
        assertEquals(1, StatementImportStore.getInstance().getImports().size());

        // Restore returns rows to the active view
        int restored = reloadedAllocation.restoreEntries(reloadedAllocation.historyEntries());
        assertEquals(2, restored);
        assertEquals(2, BankStatementStore.getInstance().activeEntries().size());
        assertTrue(reloadedAllocation.historyEntries().isEmpty());
    }

    @Test
    @DisplayName("archived entries still block duplicate lines from another file")
    void archivedEntriesStillBlockDuplicateLines() throws Exception {
        addStudent("4617", "GODGIVER WEKESA");
        Path first = csv("a.csv", ROWS);
        BankStatementImportService service = new BankStatementImportService();
        assertTrue(service.importChecked(first, AccountType.BANK_TUITION, "Bursar").success());
        List<BankStatementEntry> active = BankStatementStore.getInstance().activeEntries();
        for (BankStatementEntry e : active) {
            e.setArchived(true);
        }
        PersistenceService.getInstance().saveAll();

        Path other = csv("b.csv",
                "Date,Narration,Reference,Withdrawal,Deposit,Balance",
                "16/02/2026,Fees 4617 GODGIVER WEKESA,PBK26021610450,,2000.00,127400.00",
                "18/02/2026,Fees 4622 PETER OTIENO,PBK26021810490,,2000.00,133400.00");
        var outcome = service.importChecked(other, AccountType.BANK_TUITION, "Bursar");
        assertTrue(outcome.success());
        assertEquals(1, outcome.entries().size());
        assertEquals(1, outcome.skippedDuplicates(), "Archived line must still be skipped as duplicate");
    }
}
