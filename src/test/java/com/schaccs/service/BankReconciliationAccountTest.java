package com.schaccs.service;

import com.schaccs.AuthenticatedTestSession;
import com.schaccs.accounting.DoubleEntryEngine;
import com.schaccs.config.CurrencyConfig;
import com.schaccs.enums.AccountType;
import com.schaccs.enums.BoardingStatus;
import com.schaccs.enums.StudentStatus;
import com.schaccs.enums.UserRole;
import com.schaccs.model.finance.BankStatementEntry;
import com.schaccs.model.student.Student;
import com.schaccs.repository.PersistenceService;
import com.schaccs.service.finance.BankReconciliationService;
import com.schaccs.store.BankReconciliationStore;
import com.schaccs.store.BankStatementStore;
import com.schaccs.store.LedgerStore;
import com.schaccs.store.ReceiptStore;
import com.schaccs.store.StudentStore;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class BankReconciliationAccountTest {

    private AuthenticatedTestSession session;

    @BeforeEach
    void setUp() {
        session = AuthenticatedTestSession.as("Test Bursar", UserRole.BURSAR);
        PersistenceService.getInstance().clearAll();
        LedgerStore.getInstance().clear();
        BankReconciliationStore.getInstance().clear();
        BankStatementStore.getInstance().clear();
        StudentStore.getInstance().clear();
        ReceiptStore.getInstance().clear();
        com.schaccs.config.AppConfig.getInstance().getSchoolProfile().setNextReceiptNumber(91000);
    }

    @AfterEach
    void tearDown() {
        PersistenceService.getInstance().clearAll();
        LedgerStore.getInstance().clear();
        BankReconciliationStore.getInstance().clear();
        BankStatementStore.getInstance().clear();
        StudentStore.getInstance().clear();
        ReceiptStore.getInstance().clear();
        session.close();
    }

    private BankReconciliationService service() {
        return new BankReconciliationService(BankReconciliationStore.getInstance(),
                LedgerStore.getInstance(), new DoubleEntryEngine(LedgerStore.getInstance()));
    }

    private Student addStudent(String adm) {
        Student s = new Student();
        s.setAdmissionNumber(adm);
        s.setName("Student " + adm);
        s.setFormClass("Form 2");
        s.setStream("A");
        s.setBoardingStatus(BoardingStatus.DAY);
        s.setStatus(StudentStatus.ACTIVE);
        s.setAcademicYear(2026);
        StudentStore.getInstance().add(s);
        return s;
    }

    @Test
    @DisplayName("statement entry bank account persists across save/load")
    void statementEntryBankAccountPersists() {
        BankStatementEntry e = new BankStatementEntry();
        e.setStatementDate(LocalDate.of(2026, 6, 2));
        e.setDescription("Fees deposit");
        e.setReference("REF-1");
        e.setCredit(CurrencyConfig.money("12000"));
        e.setBankAccountType(AccountType.BANK_TUITION.name());
        BankStatementStore.getInstance().add(e);

        PersistenceService.getInstance().saveAll();
        BankStatementStore.getInstance().clear();
        PersistenceService.getInstance().loadAll();

        BankStatementEntry reloaded = BankStatementStore.getInstance().getEntries().stream()
                .filter(x -> "REF-1".equals(x.getReference())).findFirst().orElse(null);
        assertNotNull(reloaded);
        assertEquals("BANK_TUITION", reloaded.getBankAccountType());
    }

    @Test
    @DisplayName("stampStatementBankAccount fills missing accounts and keeps explicit ones")
    void stampStatementAccount() {
        BankStatementEntry a = new BankStatementEntry();
        a.setCredit(CurrencyConfig.money("100"));
        BankStatementEntry b = new BankStatementEntry();
        b.setCredit(CurrencyConfig.money("200"));
        b.setBankAccountType(AccountType.BANK_INFRASTRUCTURE.name());

        service().stampStatementBankAccount(List.of(a, b), AccountType.BANK_OPERATIONS);
        assertEquals("BANK_OPERATIONS", a.getBankAccountType());
        assertEquals("BANK_INFRASTRUCTURE", b.getBankAccountType(), "Existing account must be preserved");
    }

    @Test
    @DisplayName("statement credit receipt posts to the selected bank account and isolates other accounts")
    void generatedReceiptPostsToSelectedBankAccount() {
        Student student = addStudent("ADM-STMT-1");
        BigDecimal tuitionBefore = LedgerStore.getInstance().getAccountBalance(AccountType.BANK_TUITION);
        BigDecimal operationsBefore = LedgerStore.getInstance().getAccountBalance(AccountType.BANK_OPERATIONS);

        var result = service().generateReceiptFromStatement(student, CurrencyConfig.money("15000"),
                LocalDate.of(2026, 6, 5), "STMT-OP-1", "Direct bank credit", AccountType.BANK_OPERATIONS);
        assertTrue(result.isSuccess(), String.valueOf(result.getErrors()));
        assertEquals("BANK_OPERATIONS", result.getReceipt().getBankAccountType());

        assertEquals(0, LedgerStore.getInstance().getAccountBalance(AccountType.BANK_OPERATIONS)
                        .compareTo(operationsBefore.add(CurrencyConfig.money("15000"))),
                "Bank Operations must increase by the receipt");
        assertEquals(0, LedgerStore.getInstance().getAccountBalance(AccountType.BANK_TUITION)
                        .compareTo(tuitionBefore),
                "Bank Tuition must be untouched (per-account isolation)");
    }

    @Test
    @DisplayName("bank statement entry credit chooses its own bank account over the fallback")
    void entryBankAccountOverridesFallback() {
        BankStatementEntry entry = new BankStatementEntry();
        entry.setBankAccountType(AccountType.BANK_INFRASTRUCTURE.name());
        assertEquals(AccountType.BANK_INFRASTRUCTURE,
                BankReconciliationService.bankAccountOf(entry, AccountType.BANK_TUITION));
        BankStatementEntry unset = new BankStatementEntry();
        assertEquals(AccountType.BANK_TUITION,
                BankReconciliationService.bankAccountOf(unset, AccountType.BANK_TUITION));
    }

    @Test
    @DisplayName("bank charges reduce the selected bank account and leave other accounts unchanged")
    void bankChargesReduceSelectedAccountOnly() {
        LedgerStore ledger = LedgerStore.getInstance();
        // Seed both accounts with a balanced journal.
        com.schaccs.model.finance.JournalEntry seed = new com.schaccs.model.finance.JournalEntry();
        seed.setDate(LocalDate.of(2026, 6, 1));
        seed.setReference("OPEN-SEED");
        seed.setNarration("Seed banks");
        seed.addLine(AccountType.BANK_TUITION, "OPEN", CurrencyConfig.money("50000"), CurrencyConfig.zero(), "Tuition");
        seed.addLine(AccountType.BANK_OPERATIONS, "OPEN", CurrencyConfig.money("30000"), CurrencyConfig.zero(), "Operations");
        seed.addLine(AccountType.OPENING_BALANCE_EQUITY, "OBE", CurrencyConfig.zero(), CurrencyConfig.money("80000"), "Equity");
        new DoubleEntryEngine(ledger).postJournal(seed, "tester", null, null, null,
                com.schaccs.enums.TransactionType.JOURNAL);

        service().postBankCharges(AccountType.BANK_TUITION, LocalDate.of(2026, 6, 30), "BCH-1",
                "Ledger fees", CurrencyConfig.money("1200"));

        assertEquals(0, ledger.getAccountBalance(AccountType.BANK_TUITION)
                .compareTo(CurrencyConfig.money("48800")), "Tuition reduced by charges");
        assertEquals(0, ledger.getAccountBalance(AccountType.BANK_OPERATIONS)
                .compareTo(CurrencyConfig.money("30000")), "Operations unchanged");

        BigDecimal debits = ledger.getLedgerEntries().stream()
                .map(e -> e.getDebit() == null ? BigDecimal.ZERO : e.getDebit())
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal credits = ledger.getLedgerEntries().stream()
                .map(e -> e.getCredit() == null ? BigDecimal.ZERO : e.getCredit())
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        assertEquals(0, debits.compareTo(credits), "Ledger must stay balanced");
    }

    @Test
    @DisplayName("M-Pesa sweep increases the selected bank account only")
    void sweepIncreasesSelectedBankAccount() {
        LedgerStore ledger = LedgerStore.getInstance();
        com.schaccs.model.finance.JournalEntry seed = new com.schaccs.model.finance.JournalEntry();
        seed.setDate(LocalDate.of(2026, 6, 1));
        seed.setReference("MPESA-SEED");
        seed.setNarration("In transit");
        seed.addLine(AccountType.MPESA_CLEARING, null, CurrencyConfig.money("20000"), CurrencyConfig.zero(), "Transit");
        seed.addLine(AccountType.ACCOUNTS_RECEIVABLE, null, CurrencyConfig.zero(), CurrencyConfig.money("20000"), "AR");
        new DoubleEntryEngine(ledger).postJournal(seed, "tester", null, null, null,
                com.schaccs.enums.TransactionType.FEE_RECEIPT);

        service().sweepMpesaClearing(AccountType.BANK_OPERATIONS, LocalDate.of(2026, 6, 30), "SWEEP-1",
                CurrencyConfig.money("20000"), "Bulk transfer");

        assertEquals(0, ledger.getAccountBalance(AccountType.BANK_OPERATIONS)
                .compareTo(CurrencyConfig.money("20000")));
        assertEquals(0, ledger.getAccountBalance(AccountType.BANK_TUITION)
                .compareTo(CurrencyConfig.zero()), "Tuition untouched by Operations sweep");
        assertEquals(0, ledger.getAccountBalance(AccountType.MPESA_CLEARING)
                .compareTo(CurrencyConfig.zero()));
    }

    @Test
    @DisplayName("generated receipt rejects a non-bank account")
    void generatedReceiptRejectsNonBankAccount() {
        Student student = addStudent("ADM-STMT-2");
        assertThrows(IllegalArgumentException.class, () -> service().generateReceiptFromStatement(
                student, CurrencyConfig.money("100"), LocalDate.of(2026, 6, 5), "STMT-X", "note",
                AccountType.TUITION_FEES));
    }
}
