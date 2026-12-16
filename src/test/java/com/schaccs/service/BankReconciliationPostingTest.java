package com.schaccs.service;

import com.schaccs.AuthenticatedTestSession;
import com.schaccs.accounting.DoubleEntryEngine;
import com.schaccs.config.CurrencyConfig;
import com.schaccs.enums.AccountType;
import com.schaccs.enums.UserRole;
import com.schaccs.model.finance.BankReconciliation;
import com.schaccs.model.finance.FinancialTransaction;
import com.schaccs.repository.PersistenceService;
import com.schaccs.service.finance.BankReconciliationService;
import com.schaccs.store.BankReconciliationStore;
import com.schaccs.store.BankStatementStore;
import com.schaccs.store.LedgerStore;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.*;

class BankReconciliationPostingTest {

    private AuthenticatedTestSession session;

    @BeforeEach
    void setUp() {
        session = AuthenticatedTestSession.as("Test Bursar", UserRole.BURSAR);
        PersistenceService.getInstance().clearAll();
        LedgerStore.getInstance().clear();
        BankReconciliationStore.getInstance().clear();
        BankStatementStore.getInstance().clear();
        com.schaccs.config.AppConfig.getInstance().getSchoolProfile().setAcademicYear(2026);
    }

    @AfterEach
    void tearDown() {
        PersistenceService.getInstance().clearAll();
        LedgerStore.getInstance().clear();
        BankReconciliationStore.getInstance().clear();
        BankStatementStore.getInstance().clear();
        session.close();
    }

    private BankReconciliationService service() {
        return new BankReconciliationService(BankReconciliationStore.getInstance(),
                LedgerStore.getInstance(), new DoubleEntryEngine(LedgerStore.getInstance()));
    }

    private BankReconciliation recon(AccountType account) {
        return service().createReconciliation(account, LocalDate.of(2026, 6, 30),
                CurrencyConfig.money("10000"), "test");
    }

    private BankReconciliation.ReconciliationItem item(String type, String desc, String amount) {
        BankReconciliation.ReconciliationItem it = new BankReconciliation.ReconciliationItem();
        it.setType(type);
        it.setReference("REF-" + type + "-" + System.nanoTime());
        it.setDescription(desc);
        it.setAmount(CurrencyConfig.money(amount));
        it.setPostedDate(LocalDate.of(2026, 6, 15));
        it.setSource("MANUAL");
        return it;
    }

    private void assertBalanced() {
        BigDecimal debits = LedgerStore.getInstance().getLedgerEntries().stream()
                .map(e -> e.getDebit() == null ? BigDecimal.ZERO : e.getDebit())
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal credits = LedgerStore.getInstance().getLedgerEntries().stream()
                .map(e -> e.getCredit() == null ? BigDecimal.ZERO : e.getCredit())
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        assertEquals(0, debits.compareTo(credits), "Trial balance must stay balanced");
    }

    @Test
    @DisplayName("manual DEPOSIT item posts balanced journal and increases the bank account balance")
    void manualDepositPostsToBank() {
        BankReconciliation rec = recon(AccountType.BANK_TUITION);
        BankReconciliation.ReconciliationItem dep = item("DEPOSIT", "Fees deposit", "15000");
        service().addItem(rec, dep);

        assertTrue(dep.isPosted());
        assertNotNull(dep.getLedgerTxId(), "Item must link to the created ledger transaction");
        assertEquals("MANUAL", dep.getSource());
        assertEquals(0, LedgerStore.getInstance().getAccountBalance(AccountType.BANK_TUITION)
                .compareTo(CurrencyConfig.money("15000")));
        assertEquals(0, rec.getBookBalance().compareTo(CurrencyConfig.money("15000")),
                "Reconciliation book balance must refresh from the ledger");
        assertEquals(0, LedgerStore.getInstance().getAccountBalance(AccountType.TUITION_FEES)
                .compareTo(CurrencyConfig.money("15000")));
        assertBalanced();
    }

    @Test
    @DisplayName("manual CHEQUE item decreases the bank account balance and is not double-posted")
    void manualChequeDecreasesAndIsIdempotent() {
        BankReconciliation rec = recon(AccountType.BANK_OPERATIONS);
        service().addItem(rec, item("DEPOSIT", "Opening deposit", "20000"));
        BankReconciliation.ReconciliationItem cheque = item("CHEQUE", "Supplier payment", "7000");
        service().addItem(rec, cheque);

        assertEquals(0, LedgerStore.getInstance().getAccountBalance(AccountType.BANK_OPERATIONS)
                .compareTo(CurrencyConfig.money("13000")));
        assertEquals(0, LedgerStore.getInstance().getAccountBalance(AccountType.GENERAL_EXPENSES)
                .compareTo(CurrencyConfig.money("7000")));

        int txCount = LedgerStore.getInstance().getTransactions().size();
        // Re-adding the same already-posted item must not post again
        service().addItem(rec, cheque);
        assertEquals(txCount, LedgerStore.getInstance().getTransactions().size(),
                "Already-posted item must not be posted twice");
        assertBalanced();
    }

    @Test
    @DisplayName("manual item validates type, amount, role and locked reconciliation")
    void manualItemValidationAndLock() {
        BankReconciliation rec = recon(AccountType.BANK_TUITION);
        assertThrows(IllegalArgumentException.class,
                () -> service().addItem(rec, item("TRANSFER", "x", "100")));
        assertThrows(IllegalArgumentException.class,
                () -> service().addItem(rec, item("DEPOSIT", "x", "0")));

        rec.setStatus("RECONCILED");
        assertThrows(IllegalStateException.class,
                () -> service().addItem(rec, item("DEPOSIT", "x", "100")));
        assertEquals(0, LedgerStore.getInstance().getTransactions().size());

        BankReconciliation rec2 = recon(AccountType.BANK_TUITION);
        try (AuthenticatedTestSession viewer = AuthenticatedTestSession.as("Viewer", UserRole.VIEWER)) {
            assertThrows(SecurityException.class,
                    () -> service().addItem(rec2, item("DEPOSIT", "x", "100")));
        }
    }

    @Test
    @DisplayName("bank charges and M-Pesa sweep post to the selected bank account only")
    void chargesAndSweepPostToSelectedAccount() {
        LedgerStore ledger = LedgerStore.getInstance();
        com.schaccs.model.finance.JournalEntry seed = new com.schaccs.model.finance.JournalEntry();
        seed.setDate(LocalDate.of(2026, 6, 1));
        seed.setReference("OPEN-SEED");
        seed.setNarration("Seed");
        seed.addLine(AccountType.BANK_TUITION, "OPEN", CurrencyConfig.money("50000"), CurrencyConfig.zero(), "T");
        seed.addLine(AccountType.BANK_OPERATIONS, "OPEN", CurrencyConfig.money("30000"), CurrencyConfig.zero(), "O");
        seed.addLine(AccountType.OPENING_BALANCE_EQUITY, "OBE", CurrencyConfig.zero(), CurrencyConfig.money("80000"), "E");
        new DoubleEntryEngine(ledger).postJournal(seed, "tester", null, null, null,
                com.schaccs.enums.TransactionType.JOURNAL);
        com.schaccs.model.finance.JournalEntry mpesa = new com.schaccs.model.finance.JournalEntry();
        mpesa.setDate(LocalDate.of(2026, 6, 2));
        mpesa.setReference("MPESA-SEED");
        mpesa.setNarration("Transit");
        mpesa.addLine(AccountType.MPESA_CLEARING, null, CurrencyConfig.money("9000"), CurrencyConfig.zero(), "T");
        mpesa.addLine(AccountType.ACCOUNTS_RECEIVABLE, null, CurrencyConfig.zero(), CurrencyConfig.money("9000"), "AR");
        new DoubleEntryEngine(ledger).postJournal(mpesa, "tester", null, null, null,
                com.schaccs.enums.TransactionType.FEE_RECEIPT);

        service().postBankCharges(AccountType.BANK_TUITION, LocalDate.of(2026, 6, 30), "BCH-1", "Fees", CurrencyConfig.money("1200"));
        service().sweepMpesaClearing(AccountType.BANK_OPERATIONS, LocalDate.of(2026, 6, 30), "SWEEP-1", CurrencyConfig.money("9000"), "Sweep");

        assertEquals(0, ledger.getAccountBalance(AccountType.BANK_TUITION)
                .compareTo(CurrencyConfig.money("48800")));
        assertEquals(0, ledger.getAccountBalance(AccountType.BANK_OPERATIONS)
                .compareTo(CurrencyConfig.money("39000")));
        assertEquals(0, ledger.getAccountBalance(AccountType.MPESA_CLEARING).compareTo(CurrencyConfig.zero()));
        assertBalanced();
    }
}
