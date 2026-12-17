package com.schaccs.accounting;

import com.schaccs.config.CurrencyConfig;
import com.schaccs.enums.AccountType;
import com.schaccs.enums.TransactionType;
import com.schaccs.model.finance.FinancialTransaction;
import com.schaccs.model.finance.JournalEntry;
import com.schaccs.model.finance.LedgerEntry;
import com.schaccs.store.LedgerStore;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

/**
 * Posts balanced journal entries into the ledger store.
 */
public class DoubleEntryEngine {

    private static final String GENESIS_HASH = "0".repeat(64);

    private final LedgerStore ledgerStore;

    public DoubleEntryEngine() {
        this(LedgerStore.getInstance());
    }

    public DoubleEntryEngine(LedgerStore ledgerStore) {
        this.ledgerStore = ledgerStore;
    }

    public void postJournal(JournalEntry journal, String createdBy, String studentId, String receiptId,
                             String voucherId, TransactionType type) {
        if (!journal.isBalanced()) {
            throw new IllegalStateException("Journal is not balanced: debits="
                    + journal.totalDebits() + " credits=" + journal.totalCredits());
        }

        String prevHash = ledgerStore.lastHash();

        java.util.Set<String> preservedTransactionIds = ledgerStore.getTransactions().stream()
                .map(FinancialTransaction::getId).collect(java.util.stream.Collectors.toSet());

        try {
        for (JournalEntry.JournalLine line : journal.getLines()) {
            FinancialTransaction tx = new FinancialTransaction();
            tx.setDate(journal.getDate());
            tx.setType(type);
            tx.setAccountType(line.getAccountType());
            tx.setVoteheadCode(line.getVoteheadCode());
            tx.setReference(journal.getReference());
            tx.setDescription(line.getDescription() != null ? line.getDescription() : journal.getNarration());
            tx.setDebit(line.getDebit());
            tx.setCredit(line.getCredit());
            tx.setStudentId(studentId);
            tx.setReceiptId(receiptId);
            tx.setVoucherId(voucherId);
            tx.setCreatedBy(createdBy);
            tx.setCreatedAt(journal.getDate().atStartOfDay());
            ledgerStore.addTransaction(tx);

            LedgerEntry entry = new LedgerEntry();
            entry.setDate(journal.getDate());
            entry.setAccountType(line.getAccountType());
            entry.setVoteheadCode(line.getVoteheadCode());
            entry.setReference(journal.getReference());
            entry.setDescription(tx.getDescription());
            entry.setDebit(line.getDebit());
            entry.setCredit(line.getCredit());
            entry.setTransactionId(tx.getId());
            entry.setPreviousHash(prevHash);

            String hashPayload = ledgerHashPayload(prevHash, line.getAccountType(),
                    line.getVoteheadCode(), journal.getReference(),
                    line.getDebit(), line.getCredit(), journal.getDate());
            String hash = com.schaccs.util.IntegrityKey.sign(hashPayload);
            entry.setHash(hash);
            prevHash = hash;

            ledgerStore.addLedgerEntry(entry);
        }
        } catch (RuntimeException e) {
            ledgerStore.rollbackToSnapshot(preservedTransactionIds);
            throw e;
        }
    }

    /**
     * Fee receipt: Debit ring-fenced bank (or Cash at Bank), Credit Accounts Receivable.
     * Revenue was already recognized at billing time via {@link #postFeeBilling}.
     * The bank account is determined by the income account's restricted group
     * (e.g. tuition income â†’ BANK_TUITION, boarding income â†’ BANK_BOARDING).
     */
    public void postFeeReceipt(String reference, String narration, AccountType incomeAccount,
                                String voteheadCode, BigDecimal amount, String studentId,
                                String receiptId, String voucherId, String createdBy, java.time.LocalDate date) {
        postFeeReceipt(reference, narration, incomeAccount, voteheadCode, amount, studentId,
                receiptId, voucherId, createdBy, date, null);
    }

    /**
     * Fee receipt with an explicit school bank account override. When
     * {@code bankAccountOverride} is null the bank account is derived from the
     * income vote head's ring-fencing group as before.
     */
    public void postFeeReceipt(String reference, String narration, AccountType incomeAccount,
                                String voteheadCode, BigDecimal amount, String studentId,
                                String receiptId, String voucherId, String createdBy,
                                java.time.LocalDate date, AccountType bankAccountOverride) {
        JournalEntry journal = new JournalEntry();
        journal.setDate(date);
        journal.setReference(reference);
        journal.setNarration(narration);
        AccountType bankAccount = bankAccountOverride != null
                ? bankAccountOverride : resolveBankForIncome(incomeAccount);
        journal.addLine(bankAccount, "CASH_BANK", amount, CurrencyConfig.zero(),
                "Cash/Bank — " + narration);
        // Credit accounts receivable (settle student's outstanding balance)
        journal.addLine(AccountType.ACCOUNTS_RECEIVABLE, voteheadCode, CurrencyConfig.zero(), amount,
                "AR settlement — " + narration);
        postJournal(journal, createdBy, studentId, receiptId, voucherId, TransactionType.FEE_RECEIPT);
    }

    /**
     * Fee billing: Debit Accounts Receivable, Credit income votehead.
     * Recognizes revenue when the fee is charged to the student.
     */
    public void postFeeBilling(String reference, String narration, AccountType incomeAccount,
                                String voteheadCode, BigDecimal amount, String studentId,
                                String createdBy, java.time.LocalDate date) {
        if (amount == null || amount.compareTo(BigDecimal.ZERO) <= 0) {
            return;
        }
        JournalEntry journal = new JournalEntry();
        journal.setDate(date);
        journal.setReference(reference);
        journal.setNarration(narration);
        // Debit accounts receivable (asset — student owes this)
        journal.addLine(AccountType.ACCOUNTS_RECEIVABLE, voteheadCode, amount, CurrencyConfig.zero(),
                "AR — " + narration);
        // Credit income votehead (revenue recognized)
        journal.addLine(incomeAccount, voteheadCode, CurrencyConfig.zero(), amount, narration);
        postJournal(journal, createdBy, studentId, null, null, TransactionType.FEE_CHARGE);
    }

    /**
     * Opening balance brought in from an imported fee balance: Debit Accounts
     * Receivable (or credit it when the imported balance is a credit/advance)
     * and balance against Opening Balance Equity. Dates are always the import
     * year's date supplied by the caller.
     */
    public void postOpeningBalance(String reference, String narration, BigDecimal amount,
                                   String voteheadCode, String studentId, String createdBy,
                                   java.time.LocalDate date) {
        if (amount == null || amount.compareTo(BigDecimal.ZERO) == 0) {
            return;
        }
        JournalEntry journal = new JournalEntry();
        journal.setDate(date);
        journal.setReference(reference);
        journal.setNarration(narration);
        if (amount.compareTo(BigDecimal.ZERO) > 0) {
            journal.addLine(AccountType.ACCOUNTS_RECEIVABLE, voteheadCode, amount, CurrencyConfig.zero(),
                    "Opening receivable — " + narration);
            journal.addLine(AccountType.OPENING_BALANCE_EQUITY, "OBE", CurrencyConfig.zero(), amount,
                    "Opening balance equity — " + narration);
        } else {
            BigDecimal credit = amount.abs();
            journal.addLine(AccountType.OPENING_BALANCE_EQUITY, "OBE", credit, CurrencyConfig.zero(),
                    "Opening balance equity — " + narration);
            journal.addLine(AccountType.ACCOUNTS_RECEIVABLE, voteheadCode, CurrencyConfig.zero(), credit,
                    "Opening credit balance — " + narration);
        }
        postJournal(journal, createdBy, studentId, null, null, TransactionType.OPENING_BALANCE);
    }

    /**
     * Resolves the correct bank account for an income source based on its
     * restricted group and specific account type. Returns CASH_AT_BANK for
     * unrestricted accounts.
     */
    public static AccountType resolveBankForIncome(AccountType incomeAccount) {
        if (incomeAccount == null) return AccountType.CASH_AT_BANK;
        return switch (incomeAccount) {
            case GOVT_CAPITATION_TUITION -> AccountType.BANK_TUITION;
            case GOVT_CAPITATION_OPERATIONS -> AccountType.BANK_OPERATIONS;
            case INFRASTRUCTURE_GRANT -> AccountType.BANK_INFRASTRUCTURE;
            case FEES_BOARDING_ACTIVITY -> AccountType.BANK_BOARDING;
            case TUITION_FEES -> AccountType.BANK_TUITION;
            case BOARDING_FEES -> AccountType.BANK_BOARDING;
            case ACTIVITY_FEES -> AccountType.BANK_BOARDING;
            default -> AccountType.CASH_AT_BANK;
        };
    }

    /**
     * Resolves the correct bank account for an expense based on its
     * restricted group and specific type. Returns CASH_AT_BANK for
     * unrestricted accounts.
     */
    public static AccountType resolveBankForExpense(AccountType expenseAccount) {
        if (expenseAccount == null) return AccountType.CASH_AT_BANK;
        return switch (expenseAccount) {
            case TEACHING_LEARNING_MATERIALS -> AccountType.BANK_TUITION;
            case INFRASTRUCTURE_EXPANSION -> AccountType.BANK_INFRASTRUCTURE;
            case OPERATIONS_EXPENSE -> AccountType.BANK_OPERATIONS;
            default -> {
                String group = expenseAccount.getRestrictedGroup();
                yield switch (group != null ? group : "") {
                    case "GOVT" -> AccountType.BANK_TUITION;
                    case "PARENT" -> AccountType.BANK_BOARDING;
                    default -> AccountType.CASH_AT_BANK;
                };
            }
        };
    }

    /**
     * Canonical payload for a ledger entry's hash chain. Kept in one place so
     * posting and verification can never drift apart.
     */
    public static String ledgerHashPayload(String previousHash, AccountType accountType,
                                           String voteheadCode, String reference,
                                           BigDecimal debit, BigDecimal credit,
                                           java.time.LocalDate date) {
        return nvl(previousHash)
                + "|" + (accountType != null ? accountType.name() : "")
                + "|" + nvl(voteheadCode)
                + "|" + nvl(reference)
                + "|" + nvlMoney(debit)
                + "|" + nvlMoney(credit)
                + "|" + date;
    }

    /**
     * Verifies a stored ledger entry hash. Supports the keyed {@code v3}
     * format, the unkeyed {@code v2} format and the original plain SHA-256
     * format written before keying was introduced.
     */
    public static boolean isLedgerEntryHashValid(LedgerEntry entry) {
        if (entry == null || entry.getHash() == null || entry.getPreviousHash() == null) {
            return false;
        }
        String payload = ledgerHashPayload(entry.getPreviousHash(), entry.getAccountType(),
                entry.getVoteheadCode(), entry.getReference(), entry.getDebit(),
                entry.getCredit(), entry.getDate());
        String stored = entry.getHash();
        if (stored.startsWith("v3:") || stored.startsWith("v2:")) {
            return com.schaccs.util.IntegrityKey.verify(payload, stored);
        }
        return stored.equals(sha256(payload));
    }

    private static String nvlMoney(BigDecimal value) {
        return value != null ? value.toPlainString() : "0.00";
    }

    private static String sha256(String input) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(input.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash);
        } catch (NoSuchAlgorithmException e) {
            throw new RuntimeException("SHA-256 not available", e);
        }
    }

    private static String nvl(String s) {
        return s != null ? s : "";
    }
}
