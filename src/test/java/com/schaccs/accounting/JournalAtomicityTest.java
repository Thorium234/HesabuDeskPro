package com.schaccs.accounting;

import com.schaccs.config.CurrencyConfig;
import com.schaccs.enums.AccountType;
import com.schaccs.enums.TransactionType;
import com.schaccs.model.finance.FinancialTransaction;
import com.schaccs.model.finance.JournalEntry;
import com.schaccs.store.LedgerStore;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.EnumMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class JournalAtomicityTest {

    /**
     * Ledger store that can be armed to fail on a chosen addTransaction call.
     * Used to force a multi-line journal to fail after some lines were posted.
     */
    private static final class FailingLedgerStore extends LedgerStore {
        int callsUntilFailure = Integer.MAX_VALUE;

        @Override
        public synchronized void addTransaction(FinancialTransaction tx) {
            if (callsUntilFailure == 0) {
                throw new RuntimeException("forced posting failure");
            }
            callsUntilFailure--;
            super.addTransaction(tx);
        }
    }

    private FailingLedgerStore ledgerStore;
    private DoubleEntryEngine engine;

    @BeforeEach
    void setUp() {
        ledgerStore = new FailingLedgerStore();
        ledgerStore.clear();
        engine = new DoubleEntryEngine(ledgerStore);
    }

    @AfterEach
    void tearDown() {
        ledgerStore.clear();
    }

    private JournalEntry journal(String reference, String debitAmount, String creditAmount) {
        JournalEntry journal = new JournalEntry();
        journal.setDate(LocalDate.of(2026, 6, 1));
        journal.setReference(reference);
        journal.setNarration("Test journal " + reference);
        journal.addLine(AccountType.CASH_AT_BANK, null,
                new BigDecimal(debitAmount), CurrencyConfig.zero(), "Debit bank");
        journal.addLine(AccountType.TUITION_FEES, null,
                CurrencyConfig.zero(), new BigDecimal(creditAmount), "Credit tuition");
        return journal;
    }

    @Test
    @DisplayName("postJournal rolls back transactions, entries and balances when a later line fails")
    void postJournal_failsPartWay_leavesNoTrace() {
        // Baseline: one successful posting so the ledger has existing state and balances.
        engine.postJournal(journal("BASE-001", "1000", "1000"),
                "test-user", null, null, null, TransactionType.FEE_RECEIPT);

        int baselineTransactions = ledgerStore.getTransactions().size();
        int baselineEntries = ledgerStore.getLedgerEntries().size();
        Map<AccountType, BigDecimal> baselineBalances =
                new EnumMap<>(ledgerStore.getAccountBalances());
        assertEquals(2, baselineTransactions);
        assertEquals(2, baselineEntries);

        // Let the first line of the failing journal post, then throw on the second line.
        ledgerStore.callsUntilFailure = 1;

        assertThrows(RuntimeException.class, () ->
                engine.postJournal(journal("FAIL-001", "500", "500"),
                        "test-user", null, null, null, TransactionType.FEE_RECEIPT));

        assertEquals(baselineTransactions, ledgerStore.getTransactions().size(),
                "no transaction from the failed journal should remain");
        assertEquals(baselineEntries, ledgerStore.getLedgerEntries().size(),
                "no ledger entry from the failed journal should remain");
        for (AccountType type : AccountType.values()) {
            assertEquals(baselineBalances.get(type), ledgerStore.getAccountBalance(type),
                    "balance for " + type + " should be restored");
        }
    }
}
