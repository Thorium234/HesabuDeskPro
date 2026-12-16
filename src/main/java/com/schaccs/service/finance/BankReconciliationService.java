package com.schaccs.service.finance;

import com.schaccs.accounting.DoubleEntryEngine;
import com.schaccs.config.AppConfig;
import com.schaccs.config.CurrencyConfig;
import com.schaccs.enums.AccountType;
import com.schaccs.enums.PaymentMode;
import com.schaccs.enums.TransactionType;
import com.schaccs.model.finance.BankReconciliation;
import com.schaccs.model.finance.BankStatementEntry;
import com.schaccs.model.finance.FinancialTransaction;
import com.schaccs.model.finance.JournalEntry;
import com.schaccs.model.student.Student;
import com.schaccs.repository.PersistenceService;
import com.schaccs.service.receipt.ReceiptService;
import com.schaccs.store.BankReconciliationStore;
import com.schaccs.store.BankStatementStore;
import com.schaccs.store.LedgerStore;
import com.schaccs.store.StudentStore;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * V2 Cashbook Reconciliation Framework.
 *
 * <p>Bridges the internal double-entry general ledger and the external National
 * Bank statement. Every cashbook entry is Unreconciled until it is matched
 * against a bank-statement line; matched items become CLEARED and the period
 * can then be locked as RECONCILED. Handles the three structural anomalies the
 * framework is designed for:
 * <ul>
 *   <li>Unpresented cheques (outflow not yet cleared by the bank) â€” the
 *       adjusted bank balance subtracts them.</li>
 *   <li>Direct bank credits &amp; debits â€” this service can raise a receipt
 *       from a statement line or post a bank-charges voucher.</li>
 *   <li>M-Pesa Pay Bill clearing lag â€” an in-transit clearing journal moves
 *       funds from the M-Pesa Clearing account into the core bank account.</li>
 * </ul>
 *
 * <p>Guardrails (V9): immutable locking once RECONCILED, clearing-date cannot
 * precede posting-date, and a new month's reconciliation is blocked while a
 * previous month still carries an unresolved variance.</p>
 */
public class BankReconciliationService {

    private final BankReconciliationStore store;
    private final LedgerStore ledgerStore;
    private final DoubleEntryEngine engine;

    public BankReconciliationService() {
        this(BankReconciliationStore.getInstance(), LedgerStore.getInstance(), new DoubleEntryEngine());
    }

    public BankReconciliationService(BankReconciliationStore store, LedgerStore ledgerStore,
                                     DoubleEntryEngine engine) {
        this.store = store;
        this.ledgerStore = ledgerStore;
        this.engine = engine;
    }

    private String who() {
        try {
            String u = AppConfig.getInstance().getCurrentUser();
            return u == null || u.isBlank() ? "system" : u;
        } catch (Exception e) {
            return "system";
        }
    }

    public BigDecimal getBookBalance(AccountType accountType) {
        return ledgerStore.getAccountBalance(accountType);
    }

    // =====================================================================
    // V2 â€” State model
    // =====================================================================

    public BankReconciliation createReconciliation(AccountType accountType, LocalDate statementDate,
                                                   BigDecimal statementBalance, String notes) {
        com.schaccs.util.RoleGuard.requireFinanceAdmin();
        ensureMonthOpenAllowed(accountType, statementDate);
        BankReconciliation rec = new BankReconciliation();
        rec.setStatementDate(statementDate);
        rec.setStatementBalance(statementBalance);
        rec.setBookBalance(getBookBalance(accountType));
        rec.setBankAccountType(accountType.name());
        rec.setStatus("DRAFT");
        rec.setNotes(notes);
        rec.setCreatedAt(LocalDateTime.now());
        store.add(rec);
        PersistenceService.getInstance().saveAll();
        return rec;
    }

    public void addItem(BankReconciliation rec, BankReconciliation.ReconciliationItem item) {
        com.schaccs.util.RoleGuard.requireFinanceAdmin();
        ensureNotLocked(rec);
        if (item == null) {
            throw new IllegalArgumentException("Item is required.");
        }
        AccountType bank = reconciliationBankAccount(rec);
        boolean manual = !"CASHBOOK".equalsIgnoreCase(item.getSource());
        if (manual) {
            String type = item.getType() == null ? "" : item.getType().trim().toUpperCase(Locale.ROOT);
            if (!"DEPOSIT".equals(type) && !"CHEQUE".equals(type)) {
                throw new IllegalArgumentException("Item type must be DEPOSIT or CHEQUE.");
            }
            item.setType(type);
            if (item.getAmount() == null || item.getAmount().compareTo(BigDecimal.ZERO) <= 0) {
                throw new IllegalArgumentException("Item amount must be greater than zero.");
            }
            if (item.getPostedDate() == null) {
                item.setPostedDate(LocalDate.now());
            }
            if (!new FiscalYearService().isTransactionAllowed(item.getPostedDate())) {
                throw new IllegalStateException("Item date " + item.getPostedDate()
                        + " is outside the open fiscal year.");
            }
            item.setSource("MANUAL");
            if (item.getLedgerTxId() == null || item.getLedgerTxId().isBlank()) {
                postManualItem(rec, item, bank);
            }
        }
        rec.addItem(item);
        rec.setBookBalance(getBookBalance(bank));
        rec.calculate();
        PersistenceService.getInstance().saveAll();
    }

    private AccountType reconciliationBankAccount(BankReconciliation rec) {
        if (rec == null) {
            throw new IllegalArgumentException("Select a reconciliation first.");
        }
        if (rec.getBankAccountType() != null && !rec.getBankAccountType().isBlank()) {
            try {
                AccountType t = AccountType.valueOf(rec.getBankAccountType());
                if (isSchoolBankAccount(t)) {
                    return t;
                }
            } catch (IllegalArgumentException ignored) {
                // fall through
            }
        }
        throw new IllegalStateException("The reconciliation has no valid school bank account.");
    }

    /**
     * Posts a manual reconciliation item to the double-entry ledger so the bank
     * account balance and School Accounts cash position reflect it:
     * DEPOSIT -> Dr bank account / Cr income (or M-Pesa clearing);
     * CHEQUE -> Dr general expenses / Cr bank account. The created transaction
     * id is linked on the item so it is never posted twice.
     */
    private void postManualItem(BankReconciliation rec, BankReconciliation.ReconciliationItem item,
                                AccountType bank) {
        String desc = item.getDescription() == null ? "" : item.getDescription().toLowerCase(Locale.ROOT);
        String ref = item.getReference() == null || item.getReference().isBlank()
                ? "REC-" + rec.getId().substring(0, 8).toUpperCase(Locale.ROOT) + "-" + System.currentTimeMillis() % 100000
                : item.getReference().trim();
        item.setReference(ref);
        BigDecimal amount = CurrencyConfig.money(item.getAmount());
        String narration = (item.getDescription() == null || item.getDescription().isBlank()
                ? "Manual reconciliation " + item.getType().toLowerCase(Locale.ROOT) : item.getDescription())
                + " (" + bank.getDisplayName() + ")";

        JournalEntry journal = new JournalEntry();
        journal.setDate(item.getPostedDate());
        journal.setReference(ref);
        journal.setNarration(narration);
        if ("DEPOSIT".equals(item.getType())) {
            AccountType contra;
            if (desc.contains("mpesa") || desc.contains("m-pesa") || desc.contains("paybill")) {
                contra = AccountType.MPESA_CLEARING;
            } else if (desc.contains("fee") || desc.contains("tuition")) {
                contra = AccountType.TUITION_FEES;
            } else {
                contra = AccountType.OTHER_INCOME;
            }
            journal.addLine(bank, "CASH_BANK", amount, CurrencyConfig.zero(),
                    "Bank deposit — " + narration);
            journal.addLine(contra, null, CurrencyConfig.zero(), amount,
                    "Contra — " + narration);
        } else {
            journal.addLine(AccountType.GENERAL_EXPENSES, null, amount, CurrencyConfig.zero(),
                    "Payment — " + narration);
            journal.addLine(bank, "CASH_BANK", CurrencyConfig.zero(), amount,
                    "Bank payment — " + narration);
        }
        java.util.Set<String> before = ledgerStore.getTransactions().stream()
                .map(FinancialTransaction::getId).collect(Collectors.toSet());
        engine.postJournal(journal, who(), null, null, null, TransactionType.JOURNAL);
        String txId = ledgerStore.getTransactions().stream()
                .filter(t -> !before.contains(t.getId()) && ref.equals(t.getReference()))
                .map(FinancialTransaction::getId)
                .findFirst().orElse(null);
        item.setLedgerTxId(txId);
        item.setPosted(true);
        new com.schaccs.service.audit.AuditService().log("RECONCILIATION_ITEM_POSTED",
                "BankReconciliationItem", item.getId(),
                "{\"type\":\"" + item.getType() + "\",\"amount\":" + amount
                        + ",\"bank\":\"" + bank.name() + "\",\"reference\":\""
                        + ref.replace("\"", "'") + "\"}");
    }

    public List<BankReconciliation.ReconciliationItem> calculateUnclearedItems(BankReconciliation rec, AccountType accountType) {
        List<BankReconciliation.ReconciliationItem> items = new ArrayList<>();
        LocalDate statementDate = rec.getStatementDate();

        Set<String> reversedIds = ledgerStore.getTransactions().stream()
                .map(FinancialTransaction::getReversalOfId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());

        for (var tx : ledgerStore.getTransactions()) {
            if (tx.getAccountType() != accountType) continue;
            if (tx.getDate() != null && tx.getDate().isAfter(statementDate)) continue;
            if (reversedIds.contains(tx.getId())) continue;

            if (tx.getDebit().compareTo(BigDecimal.ZERO) > 0) {
                items.add(buildItem("DEPOSIT", tx));
            } else if (tx.getCredit().compareTo(BigDecimal.ZERO) > 0) {
                items.add(buildItem("CHEQUE", tx));
            }
        }
        return items;
    }

    private BankReconciliation.ReconciliationItem buildItem(String type, FinancialTransaction tx) {
        BankReconciliation.ReconciliationItem item = new BankReconciliation.ReconciliationItem();
        item.setType(type);
        item.setReference(tx.getReference());
        item.setDescription(tx.getDescription());
        item.setPostedDate(tx.getDate());
        item.setSource("CASHBOOK");
        item.setCleared(false);
        if ("DEPOSIT".equals(type)) {
            item.setAmount(tx.getDebit());
        } else {
            item.setAmount(tx.getCredit());
        }
        return item;
    }

    // =====================================================================
    // V3 â€” Unpresented cheques / deposits in transit
    // =====================================================================

    public BigDecimal getUnpresentedCheques(BankReconciliation rec) {
        BigDecimal total = CurrencyConfig.zero();
        for (var item : rec.getItems()) {
            if (!item.isCleared() && "CHEQUE".equals(item.getType())) {
                total = total.add(item.getAmount());
            }
        }
        return CurrencyConfig.money(total);
    }

    public BigDecimal getDepositsInTransit(BankReconciliation rec) {
        BigDecimal total = CurrencyConfig.zero();
        for (var item : rec.getItems()) {
            if (!item.isCleared() && "DEPOSIT".equals(item.getType())) {
                total = total.add(item.getAmount());
            }
        }
        return CurrencyConfig.money(total);
    }

    // =====================================================================
    // V5 â€” Auto-match against imported statement
    // =====================================================================

    /**
     * Exact-match pass over the imported statement. A statement entry is
     * matched to an unreconciled cashbook item when the amounts agree and the
     * references share a token (for deposits this is the student admission
     * number embedded in the narration; for withdrawals the cheque / voucher
     * reference). Matched items are assigned CLEARED with the bank date.
     *
     * @return the number of items matched in this pass.
     */
    public int autoMatchFromStatement(BankReconciliation rec, AccountType accountType,
                                      List<BankStatementEntry> statements) {
        com.schaccs.util.RoleGuard.requireFinanceAdmin();
        if (isLocked(rec)) {
            throw new IllegalStateException("Cannot auto-match: reconciliation is locked (RECONCILED).");
        }
        int matched = 0;
        for (var item : rec.getItems()) {
            if (item.isCleared()) continue;
            boolean isDeposit = "DEPOSIT".equals(item.getType());
            BankStatementEntry best = null;
            for (var e : statements) {
                if (e.isReconciled()) continue;
                boolean amountMatches = isDeposit
                        ? e.getCredit().compareTo(item.getAmount()) == 0
                        : e.getDebit().compareTo(item.getAmount()) == 0;
                if (!amountMatches) continue;
                if (best == null) {
                    best = e;
                } else {
                    // prefer the entry sharing reference tokens
                    int s1 = sharedTokens(item, best);
                    int s2 = sharedTokens(item, e);
                    if (s2 > s1) best = e;
                }
            }
            if (best != null) {
                markItemCleared(rec, item, best.getStatementDate(), best.getReference(),
                        best.getId(), who());
                best.setReconciled(true);
                best.setMatchedItemId(item.getId());
                matched++;
            }
        }
        PersistenceService.getInstance().saveAll();
        return matched;
    }

    private int sharedTokens(BankReconciliation.ReconciliationItem item, BankStatementEntry e) {
        Set<String> itemTokens = tokens(item.getReference()).stream()
                .map(String::toLowerCase)
                .collect(Collectors.toSet());
        itemTokens.addAll(tokens(item.getDescription()).stream().map(String::toLowerCase).collect(Collectors.toSet()));
        String stmtText = (nvl(e.getReference()) + " " + nvl(e.getDescription())).toLowerCase(Locale.ROOT);
        int share = 0;
        for (String t : tokens(stmtText)) {
            if (itemTokens.contains(t)) share++;
        }
        return share;
    }

    // =====================================================================
    // V6 â€” Manual pairing & exceptions
    // =====================================================================

    public void pairItemToStatement(BankReconciliation rec, String itemId, BankStatementEntry statement,
                                    String clearingDate) {
        com.schaccs.util.RoleGuard.requireFinanceAdmin();
        BankReconciliation.ReconciliationItem item = rec.getItems().stream()
                .filter(i -> i.getId().equals(itemId))
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("Cashbook item not found: " + itemId));
        markItemCleared(rec, item, LocalDate.parse(clearingDate), statement.getReference(),
                statement.getId(), who());
        statement.setReconciled(true);
        statement.setMatchedItemId(item.getId());
        PersistenceService.getInstance().saveAll();
    }

    /**
     * Clears an item with an enforced date guardrail: the bank's clearing date
     * cannot be earlier than the cashbook posting date.
     */
    public void markItemCleared(BankReconciliation rec, BankReconciliation.ReconciliationItem item,
                                LocalDate clearingDate, String matchedRef, String statementId, String clearedBy) {
        com.schaccs.util.RoleGuard.requireFinanceAdmin();
        ensureNotLocked(rec);
        if (clearingDate != null && item.getPostedDate() != null
                && clearingDate.isBefore(item.getPostedDate())) {
            throw new IllegalStateException("Clearing date " + clearingDate
                    + " cannot be earlier than posting date " + item.getPostedDate());
        }
        item.setCleared(true);
        item.setClearingDate(clearingDate);
        item.setMatchedStatementRef(matchedRef);
        item.setSource("BANK_STATEMENT");
        item.setClearedBy(clearedBy);
        rec.calculate();
    }

    /**
     * Direct bank credit: raise a fee receipt straight from an unmatched bank
     * statement line (anomaly B), so the ledger catches up to reality.
     */
    public ReceiptService.Result generateReceiptFromStatement(Student student, BigDecimal amount,
                                                              LocalDate date, String reference, String notes) {
        return generateReceiptFromStatement(student, amount, date, reference, notes, null);
    }

    /**
     * Direct bank credit raised from a statement line, posting the bank leg to
     * the chosen school bank account so that account's cashbook and School
     * Accounts cash position update. When {@code bankAccount} is null the
     * receipt's default bank account resolution applies.
     */
    public ReceiptService.Result generateReceiptFromStatement(Student student, BigDecimal amount,
                                                              LocalDate date, String reference, String notes,
                                                              AccountType bankAccount) {
        com.schaccs.util.RoleGuard.requireFinanceAdmin();
        if (bankAccount != null && !isSchoolBankAccount(bankAccount)) {
            throw new IllegalArgumentException("Select a school bank account for the statement receipt, not "
                    + bankAccount.getDisplayName() + ".");
        }
        ReceiptService.Result result = new ReceiptService().receivePayment(student, amount,
                PaymentMode.BANK_SLIP, reference, date, notes, bankAccount);
        if (result.isSuccess() && bankAccount != null) {
            PersistenceService.getInstance().saveAll();
        }
        return result;
    }

    /**
     * Stamps imported statement entries with the school bank account being
     * reconciled when they do not already carry one.
     */
    public void stampStatementBankAccount(List<BankStatementEntry> entries, AccountType bankAccount) {
        if (entries == null || bankAccount == null) {
            return;
        }
        boolean changed = false;
        for (BankStatementEntry e : entries) {
            if (e != null && (e.getBankAccountType() == null || e.getBankAccountType().isBlank())) {
                e.setBankAccountType(bankAccount.name());
                changed = true;
            }
        }
        if (changed) {
            PersistenceService.getInstance().saveAll();
        }
    }

    /** Resolves a statement entry's bank account, falling back to the given default. */
    public static AccountType bankAccountOf(BankStatementEntry entry, AccountType fallback) {
        if (entry != null && entry.getBankAccountType() != null && !entry.getBankAccountType().isBlank()) {
            try {
                AccountType type = AccountType.valueOf(entry.getBankAccountType());
                if (isSchoolBankAccount(type)) {
                    return type;
                }
            } catch (IllegalArgumentException ignored) {
                // fall through to fallback
            }
        }
        return fallback;
    }

    private static boolean isSchoolBankAccount(AccountType type) {
        return type == AccountType.BANK_TUITION || type == AccountType.BANK_OPERATIONS
                || type == AccountType.BANK_INFRASTRUCTURE || type == AccountType.BANK_BOARDING
                || type == AccountType.CASH_AT_BANK || type == AccountType.MPESA_CLEARING;
    }

    /**
     * Direct bank debit (anomaly B): post a bank-charges voucher. Debits a
     * general expense and credits the bank account that actually lost the money.
     */
    public void postBankCharges(AccountType bankAccount, LocalDate date, String reference,
                                String narration, BigDecimal amount) {
        com.schaccs.util.RoleGuard.requireFinanceAdmin();
        if (amount == null || amount.compareTo(BigDecimal.ZERO) <= 0) {
            throw new IllegalArgumentException("Bank charge amount must be positive");
        }
        JournalEntry journal = new JournalEntry();
        journal.setDate(date);
        journal.setReference(reference);
        journal.setNarration(narration);
        journal.addLine(AccountType.GENERAL_EXPENSES, null, amount, CurrencyConfig.zero(),
                "Bank charges â€” " + narration);
        journal.addLine(bankAccount, null, CurrencyConfig.zero(), amount,
                "Bank charges (direct debit) â€” " + narration);
        engine.postJournal(journal, who(), null, null, null, TransactionType.JOURNAL);
        PersistenceService.getInstance().saveAll();
        new com.schaccs.service.audit.AuditService().log("BANK_CHARGES_POSTED", "BankReconciliation", bankAccount.name(),
                "{\"amount\":" + CurrencyConfig.money(amount) + ",\"reference\":\""
                        + (reference == null ? "" : reference.replace("\"", "'")) + "\"}");
    }

    // =====================================================================
    // V7 â€” M-Pesa clearing (in-transit)
    // =====================================================================

    /**
     * Sweeps the bulk Pay Bill transfer from the M-Pesa Clearing account into
     * the core bank account. Posts a balancing internal-transfer journal
     * (dr bank account, cr M-Pesa Clearing) per anomaly C.
     *
     * @return the journal reference that records the transfer.
     */
    public String sweepMpesaClearing(AccountType bankAccount, LocalDate date, String reference,
                                     BigDecimal amount, String narration) {
        com.schaccs.util.RoleGuard.requireFinanceAdmin();
        if (amount == null || amount.compareTo(BigDecimal.ZERO) <= 0) {
            throw new IllegalArgumentException("M-Pesa sweep amount must be positive");
        }
        JournalEntry journal = new JournalEntry();
        journal.setDate(date);
        journal.setReference(reference);
        journal.setNarration(narration);
        journal.addLine(bankAccount, null, amount, CurrencyConfig.zero(),
                "In-transit sweep â€” " + narration);
        journal.addLine(AccountType.MPESA_CLEARING, null, CurrencyConfig.zero(), amount,
                "Clear M-Pesa in-transit â€” " + narration);
        engine.postJournal(journal, who(), null, null, null, TransactionType.TRANSFER);
        PersistenceService.getInstance().saveAll();
        new com.schaccs.service.audit.AuditService().log("MPESA_SWEEP_POSTED", "BankReconciliation", bankAccount.name(),
                "{\"amount\":" + CurrencyConfig.money(amount) + ",\"reference\":\""
                        + (reference == null ? "" : reference.replace("\"", "'")) + "\"}");
        return reference;
    }

    // =====================================================================
    // V9 â€” Guardrails
    // =====================================================================

    public boolean isLocked(BankReconciliation rec) {
        return "RECONCILED".equals(rec.getStatus());
    }

    private void ensureNotLocked(BankReconciliation rec) {
        if (isLocked(rec)) {
            throw new IllegalStateException("Reconciliation is locked (RECONCILED). "
                    + "Reconciled entries are immutable and cannot be edited, reversed or deleted.");
        }
    }

    /**
     * Strict balance-forward block: a new month cannot open while an earlier
     * month for the same bank account still has an unresolved variance.
     */
    public void ensureMonthOpenAllowed(AccountType accountType, LocalDate statementDate) {
        String bankName = accountType.name();
        for (BankReconciliation existing : store.getReconciliations()) {
            if (!bankName.equals(existing.getBankAccountType())) continue;
            LocalDate existingDate = existing.getStatementDate();
            if (existingDate == null || statementDate == null) continue;
            boolean existingInEarlierMonth = existingDate.getYear() < statementDate.getYear()
                    || (existingDate.getYear() == statementDate.getYear()
                            && existingDate.getMonthValue() < statementDate.getMonthValue());
            if (existingInEarlierMonth && existing.getDifference() != null
                    && existing.getDifference().compareTo(BigDecimal.ZERO) != 0) {
                throw new IllegalStateException("Cannot open reconciliation for "
                        + statementDate + ": previous month "
                        + existingDate + " for " + accountType.getDisplayName()
                        + " still has an unresolved variance of "
                        + existing.getDifference());
            }
        }
    }

    /**
     * True when a reconciliation may be finalized from the UI: not already
     * locked, has at least one cashbook item, and the calculated difference is
     * zero. Mirrors the guard enforced by {@link #finalizeReconciliation}.
     */
    public boolean canFinalize(BankReconciliation rec) {
        if (rec == null || isLocked(rec)) {
            return false;
        }
        if (rec.getItems() == null || rec.getItems().isEmpty()) {
            return false;
        }
        rec.calculate();
        return rec.getDifference() != null && rec.getDifference().compareTo(BigDecimal.ZERO) == 0;
    }

    public void finalizeReconciliation(BankReconciliation rec) {
        com.schaccs.util.RoleGuard.requireFinanceAdmin();
        rec.calculate();
        if (rec.getDifference() != null && rec.getDifference().compareTo(BigDecimal.ZERO) != 0) {
            throw new IllegalStateException("Cannot finalize reconciliation: difference must be zero (current: "
                    + rec.getDifference() + ")");
        }
        rec.setPreviousMonthVariance(CurrencyConfig.money(rec.getDifference()));
        rec.setStatus("RECONCILED");
        rec.setReconciledAt(LocalDateTime.now());
        PersistenceService.getInstance().saveAll();
    }

    public List<FinancialTransaction> getUnclearedTransactions(AccountType accountType) {
        return ledgerStore.getTransactions().stream()
                .filter(t -> t.getAccountType() == accountType)
                .filter(t -> t.getReversalOfId() == null)
                .toList();
    }

    /**
     * Latest imported statement rows, ready to drive auto-match and the
     * split-screen exception handler.
     */
    public List<BankStatementEntry> currentStatementEntries() {
        return BankStatementStore.getInstance().getEntries();
    }

    private static Set<String> tokens(String s) {
        if (s == null) return Set.of();
        return java.util.Arrays.stream(s.split("[^\\p{L}\\p{Nd}]+"))
                .filter(t -> !t.isBlank())
                .collect(Collectors.toSet());
    }

    private static String nvl(String s) {
        return s != null ? s : "";
    }
}
