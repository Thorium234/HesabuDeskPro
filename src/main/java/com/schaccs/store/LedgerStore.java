package com.schaccs.store;

import com.schaccs.config.CurrencyConfig;
import com.schaccs.enums.AccountType;
import com.schaccs.model.finance.FinancialTransaction;
import com.schaccs.model.finance.LedgerEntry;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;

import java.math.BigDecimal;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

public final class LedgerStore {

    private static final LedgerStore INSTANCE = new LedgerStore();

    private final ObservableList<FinancialTransaction> transactions = FXCollections.observableArrayList();
    private final ObservableList<LedgerEntry> ledgerEntries = FXCollections.observableArrayList();
    private final Map<AccountType, BigDecimal> accountBalances = new EnumMap<>(AccountType.class);

    private LedgerStore() {
        for (AccountType type : AccountType.values()) {
            accountBalances.put(type, CurrencyConfig.zero());
        }
    }

    public static LedgerStore getInstance() {
        return INSTANCE;
    }

    public ObservableList<FinancialTransaction> getTransactions() {
        return transactions;
    }

    public ObservableList<LedgerEntry> getLedgerEntries() {
        return ledgerEntries;
    }

    public synchronized void addTransaction(FinancialTransaction tx) {
        transactions.add(0, tx);
    }

    public synchronized void addLedgerEntry(LedgerEntry entry) {
        ledgerEntries.add(0, entry);
        AccountType type = entry.getAccountType();
        if (type != null) {
            BigDecimal current = accountBalances.getOrDefault(type, CurrencyConfig.zero());
            BigDecimal next;
            if (type.isDebitNormal()) {
                // Debit-normal: debit increases, credit decreases
                next = current.add(entry.getDebit()).subtract(entry.getCredit());
            } else {
                // Credit-normal: credit increases, debit decreases
                next = current.add(entry.getCredit()).subtract(entry.getDebit());
            }
            accountBalances.put(type, CurrencyConfig.money(next));
            entry.setBalance(accountBalances.get(type));
        }
    }

    public synchronized BigDecimal getAccountBalance(AccountType type) {
        return accountBalances.getOrDefault(type, CurrencyConfig.zero());
    }

    public synchronized Map<AccountType, BigDecimal> getAccountBalances() {
        return accountBalances;
    }

    public synchronized List<FinancialTransaction> forStudent(String studentId) {
        if (studentId == null) return List.of();
        return transactions.stream()
                .filter(t -> studentId.equals(t.getStudentId()))
                .collect(Collectors.toList());
    }

    /**
     * Removes all transactions and ledger entries tied to a given receipt,
     * then recalculates account balances from the remaining entries.
     * Used for rollback when persistence fails after accounting entries were posted.
     */
    public synchronized void removeByReceiptId(String receiptId) {
        if (receiptId == null) return;
        java.util.Set<String> removedTxIds = new java.util.HashSet<>();
        transactions.removeIf(tx -> {
            if (receiptId.equals(tx.getReceiptId())) {
                removedTxIds.add(tx.getId());
                return true;
            }
            return false;
        });
        ledgerEntries.removeIf(e -> removedTxIds.contains(e.getTransactionId()));
        recalculateBalances();
    }

    /**
     * Removes all transactions and ledger entries tied to a given voucher,
     * then recalculates account balances from the remaining entries.
     * Used for rollback when voucher posting fails after accounting entries were posted.
     */
    public synchronized void removeByVoucherId(String voucherId) {
        if (voucherId == null) return;
        java.util.Set<String> removedTxIds = new java.util.HashSet<>();
        transactions.removeIf(tx -> {
            if (voucherId.equals(tx.getVoucherId())) {
                removedTxIds.add(tx.getId());
                return true;
            }
            return false;
        });
        ledgerEntries.removeIf(e -> removedTxIds.contains(e.getTransactionId()));
        recalculateBalances();
    }

    /**
     * Rolls the ledger back to a snapshot taken before a partially-completed
     * posting: removes any transactions (and their ledger entries) that were
     * not present in the snapshot, then recalculates balances. Unlike
     * {@link #removeByReceiptId}, earlier postings sharing the same receipt id
     * are preserved.
     */
    public synchronized void rollbackToSnapshot(java.util.Set<String> preservedTransactionIds) {
        if (preservedTransactionIds == null || preservedTransactionIds.isEmpty()) return;
        transactions.removeIf(tx -> !preservedTransactionIds.contains(tx.getId()));
        ledgerEntries.removeIf(e -> !preservedTransactionIds.contains(e.getTransactionId()));
        recalculateBalances();
    }

    /**
     * Rebuilds account balances from scratch using all remaining ledger entries.
     */
    public synchronized void recalculateBalances() {
        for (AccountType type : AccountType.values()) {
            accountBalances.put(type, CurrencyConfig.zero());
        }
        for (int i = ledgerEntries.size() - 1; i >= 0; i--) {
            LedgerEntry entry = ledgerEntries.get(i);
            AccountType type = entry.getAccountType();
            if (type == null) continue;
            BigDecimal current = accountBalances.getOrDefault(type, CurrencyConfig.zero());
            BigDecimal next;
            if (type.isDebitNormal()) {
                next = current.add(entry.getDebit()).subtract(entry.getCredit());
            } else {
                next = current.add(entry.getCredit()).subtract(entry.getDebit());
            }
            accountBalances.put(type, CurrencyConfig.money(next));
            entry.setBalance(accountBalances.get(type));
        }
    }

    public synchronized void clear() {
        transactions.clear();
        ledgerEntries.clear();
        for (AccountType type : AccountType.values()) {
            accountBalances.put(type, CurrencyConfig.zero());
        }
    }

    /**
     * Returns the hash of the most recently added ledger entry, or a genesis
     * zero-hash if no entries exist yet. Used by the hash-chain computation
     * in {@link com.schaccs.accounting.DoubleEntryEngine}.
     */
    public synchronized String lastHash() {
        if (ledgerEntries.isEmpty()) {
            return "0".repeat(64);
        }
        String h = ledgerEntries.get(0).getHash();
        return h != null ? h : "0".repeat(64);
    }

    /**
     * Walks the ledger from oldest to newest and checks that every sealed
     * entry's stored hash matches a recomputation and that each entry links to
     * the previous one. Entries created before the hash-chain columns existed
     * carry no hash and are reported as unsealed rather than tampered with.
     *
     * <p>Entries are held newest-first, so verification traverses the list
     * backwards. When an unsealed (legacy) entry interrupts the chain, the next
     * sealed entry is checked for internal consistency but its link is not
     * asserted, because the legacy writer could only see a genesis hash.
     */
    public synchronized ChainVerification verifyChain() {
        String expectedPrevious = "0".repeat(64);
        boolean linkable = true;
        int verified = 0;
        int unsealed = 0;
        for (int i = ledgerEntries.size() - 1; i >= 0; i--) {
            LedgerEntry entry = ledgerEntries.get(i);
            String storedHash = entry.getHash();
            if (storedHash == null || storedHash.isBlank()) {
                unsealed++;
                linkable = false;
                continue;
            }
            if (linkable && !expectedPrevious.equals(entry.getPreviousHash())) {
                return new ChainVerification(false, verified, unsealed,
                        "Broken link at ledger entry " + entry.getId());
            }
            if (!com.schaccs.accounting.DoubleEntryEngine.isLedgerEntryHashValid(entry)) {
                return new ChainVerification(false, verified, unsealed,
                        "Hash mismatch at ledger entry " + entry.getId());
            }
            verified++;
            expectedPrevious = storedHash;
            linkable = true;
        }
        return new ChainVerification(true, verified, unsealed,
                unsealed == 0 ? "Ledger chain verified"
                        : "Ledger chain verified; " + unsealed + " legacy unsealed entries");
    }

    public record ChainVerification(boolean valid, int verifiedEntries,
                                    int unsealedEntries, String message) {
    }
}
