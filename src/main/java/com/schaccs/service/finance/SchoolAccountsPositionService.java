package com.schaccs.service.finance;

import com.schaccs.accounting.DoubleEntryEngine;
import com.schaccs.config.AppConfig;
import com.schaccs.config.CurrencyConfig;
import com.schaccs.enums.TransactionType;
import com.schaccs.model.finance.JournalEntry;
import com.schaccs.repository.PersistenceService;
import com.schaccs.service.audit.AuditService;
import com.schaccs.util.RoleGuard;
import com.schaccs.enums.AccountType;
import com.schaccs.enums.StatementCategory;
import com.schaccs.model.finance.Account;
import com.schaccs.model.finance.CapitationRecord;
import com.schaccs.model.finance.FundSource;
import com.schaccs.model.finance.LedgerEntry;
import com.schaccs.model.receipt.Receipt;
import com.schaccs.service.receipt.ReceiptService;
import com.schaccs.store.AccountStore;
import com.schaccs.store.LedgerStore;
import com.schaccs.store.ReceiptStore;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Live position and cashbook views over the double-entry ledger for the
 * school's chart-of-accounts rows. A school account (accounts table) maps to
 * the ledger through {@code accounts.account_type}; balances are always
 * computed from the ledger, never stored on the account.
 */
public class SchoolAccountsPositionService {

    public record AccountPosition(Account account,
                                  AccountType ledgerType,
                                  BigDecimal balance,
                                  LocalDate lastMovementDate,
                                  int movementCount,
                                  String fundSourceName,
                                  boolean active,
                                  boolean bankAccount) {
        public String statusLabel() {
            return active ? "Active" : "Inactive";
        }
    }

    public record CashbookLine(LocalDate date,
                               String reference,
                               String description,
                               BigDecimal debit,
                               BigDecimal credit,
                               BigDecimal amount,
                               BigDecimal runningBalance,
                               boolean inflow) {
    }

    public record CashPositionRow(AccountType accountType,
                                  String accountName,
                                  String fundSourceName,
                                  BigDecimal balance,
                                  BigDecimal totalInflows,
                                  BigDecimal totalOutflows,
                                  int movementCount,
                                  LocalDate lastMovementDate) {
    }

    public record CapitationUtilisationRow(int year,
                                           String term,
                                           String voteheadName,
                                           BigDecimal expected,
                                           BigDecimal received,
                                           BigDecimal variance,
                                           String status) {
    }

    public record VoteheadSpendRow(String voteheadCode,
                                   String voteheadName,
                                   AccountType expenseAccount,
                                   BigDecimal spent,
                                   BigDecimal budget,
                                   BigDecimal remaining) {
    }

    private final AccountStore accountStore;
    private final LedgerStore ledgerStore;
    private final ReceiptStore receiptStore;

    public SchoolAccountsPositionService() {
        this(AccountStore.getInstance(), LedgerStore.getInstance(), ReceiptStore.getInstance());
    }

    public SchoolAccountsPositionService(AccountStore accountStore, LedgerStore ledgerStore,
                                         ReceiptStore receiptStore) {
        this.accountStore = accountStore;
        this.ledgerStore = ledgerStore;
        this.receiptStore = receiptStore;
    }

    /** Resolves the ledger account type for a chart-of-accounts row. */
    public AccountType ledgerTypeFor(Account account) {
        if (account == null) {
            return null;
        }
        if (account.getAccountType() != null) {
            return account.getAccountType();
        }
        return AccountType.fromCodeOrName(account.getCode());
    }

    public List<AccountPosition> positions() {
        List<AccountPosition> list = new ArrayList<>();
        for (Account account : accountStore.getAccounts()) {
            AccountType type = ledgerTypeFor(account);
            if (type == null) {
                continue;
            }
            List<LedgerEntry> entries = entriesFor(type);
            LocalDate last = null;
            for (LedgerEntry e : entries) {
                if (e.getDate() != null && (last == null || e.getDate().isAfter(last))) {
                    last = e.getDate();
                }
            }
            BigDecimal balance = ledgerStore.getAccountBalance(type);
            String sourceName = accountStore.findFundSourceById(account.getFundSourceId())
                    .map(FundSource::getName).orElse("");
            list.add(new AccountPosition(account, type, balance, last, entries.size(),
                    sourceName, account.isActive(), isBankLedgerType(type)));
        }
        list.sort(Comparator.comparing((AccountPosition p) -> !p.bankAccount())
                .thenComparing(p -> p.account().getCode() == null ? "" : p.account().getCode()));
        return list;
    }

    public List<AccountPosition> bankAccountPositions() {
        return positions().stream().filter(AccountPosition::bankAccount).toList();
    }

    public static boolean isBankLedgerType(AccountType type) {
        return type != null && type.getStatementCategory() == StatementCategory.BALANCE_SHEET
                && type.isDebitNormal() && (type.name().startsWith("BANK_")
                    || type == AccountType.CASH_AT_BANK || type == AccountType.MPESA_CLEARING);
    }

    /** Ledger entries for an account type, oldest first. */
    public List<LedgerEntry> entriesFor(AccountType type) {
        List<LedgerEntry> entries = new ArrayList<>();
        if (type == null) {
            return entries;
        }
        // LedgerStore holds entries newest-first; walk backwards for chronological order.
        var all = ledgerStore.getLedgerEntries();
        for (int i = all.size() - 1; i >= 0; i--) {
            LedgerEntry e = all.get(i);
            if (e.getAccountType() == type) {
                entries.add(e);
            }
        }
        return entries;
    }

    /** Chronological cashbook with running balance, optionally date-filtered. */
    public List<CashbookLine> cashbook(AccountType type, LocalDate from, LocalDate to) {
        List<CashbookLine> lines = new ArrayList<>();
        if (type == null) {
            return lines;
        }
        BigDecimal running = CurrencyConfig.zero();
        for (LedgerEntry e : entriesFor(type)) {
            if (e.getDate() != null) {
                if (from != null && e.getDate().isBefore(from)) {
                    continue;
                }
                if (to != null && e.getDate().isAfter(to)) {
                    continue;
                }
            }
            BigDecimal debit = e.getDebit() == null ? CurrencyConfig.zero() : e.getDebit();
            BigDecimal credit = e.getCredit() == null ? CurrencyConfig.zero() : e.getCredit();
            BigDecimal signed = type.isDebitNormal()
                    ? debit.subtract(credit) : credit.subtract(debit);
            running = CurrencyConfig.money(running.add(signed));
            boolean inflow = signed.signum() > 0;
            BigDecimal amount = inflow ? signed : signed.negate();
            lines.add(new CashbookLine(e.getDate(), e.getReference(), e.getDescription(),
                    debit, credit, CurrencyConfig.money(amount), running, inflow));
        }
        return lines;
    }

    public BigDecimal closingBalance(AccountType type, LocalDate from, LocalDate to) {
        List<CashbookLine> lines = cashbook(type, from, to);
        return lines.isEmpty() ? CurrencyConfig.zero() : lines.get(lines.size() - 1).runningBalance();
    }

    /**
     * Cash position per school bank account: live balance, inflows, outflows,
     * movement count and last movement date.
     */
    public List<CashPositionRow> cashPosition() {
        List<CashPositionRow> rows = new ArrayList<>();
        for (Account account : accountStore.getAccounts()) {
            AccountType type = ledgerTypeFor(account);
            if (type == null || !isBankLedgerType(type)) {
                continue;
            }
            List<LedgerEntry> entries = entriesFor(type);
            BigDecimal inflows = CurrencyConfig.zero();
            BigDecimal outflows = CurrencyConfig.zero();
            LocalDate last = null;
            for (LedgerEntry e : entries) {
                BigDecimal debit = e.getDebit() == null ? CurrencyConfig.zero() : e.getDebit();
                BigDecimal credit = e.getCredit() == null ? CurrencyConfig.zero() : e.getCredit();
                inflows = inflows.add(debit);
                outflows = outflows.add(credit);
                if (e.getDate() != null && (last == null || e.getDate().isAfter(last))) {
                    last = e.getDate();
                }
            }
            String sourceName = accountStore.findFundSourceById(account.getFundSourceId())
                    .map(FundSource::getName).orElse("");
            rows.add(new CashPositionRow(type, account.getName(), sourceName,
                    ledgerStore.getAccountBalance(type), CurrencyConfig.money(inflows),
                    CurrencyConfig.money(outflows), entries.size(), last));
        }
        rows.sort(Comparator.comparing(r -> r.accountType().getCode()));
        return rows;
    }

    /**
     * Money that has been received into a bank account but not tagged to a
     * vote head (debit lines with no votehead code that are not fee receipts,
     * capitation or opening balances). Flags receipts needing allocation.
     */
    public BigDecimal unallocatedBankFunds() {
        BigDecimal total = CurrencyConfig.zero();
        for (LedgerEntry e : ledgerStore.getLedgerEntries()) {
            if (e.getAccountType() == null || !isBankLedgerType(e.getAccountType())) {
                continue;
            }
            if (e.getDebit() == null || e.getDebit().signum() <= 0) {
                continue;
            }
            String ref = e.getReference() == null ? "" : e.getReference();
            if (ref.startsWith("RCPT-") || ref.startsWith("CAP-") || ref.startsWith("OPEN-")
                    || ref.startsWith("BILL-") || ref.startsWith("PV-")) {
                continue;
            }
            if (e.getVoteheadCode() == null || e.getVoteheadCode().isBlank()) {
                total = total.add(e.getDebit());
            }
        }
        return CurrencyConfig.money(total);
    }

    /** Receipts linked to a school bank account (for the account cashbook drill-down). */
    public List<Receipt> receiptsForBankAccount(AccountType type) {
        if (type == null) {
            return List.of();
        }
        return receiptStore.getReceipts().stream()
                .filter(r -> !r.isReversed())
                .filter(r -> type.name().equals(r.getBankAccountType()))
                .toList();
    }

    /**
     * Manually adjusts a school account's book balance by posting a balanced
     * journal against Opening Balance Equity. A positive amount increases the
     * account's normal balance (debit for a bank asset, credit for an income
     * account); a negative amount decreases it. The adjustment appears in the
     * account cashbook and is audited. Finance-admin role required.
     */
    public String adjustBalance(AccountType ledgerType, BigDecimal signedAmount, LocalDate date,
                                String reason) {
        RoleGuard.requireFinanceAdmin();
        if (ledgerType == null) {
            throw new IllegalArgumentException("Select a school account to adjust.");
        }
        if (signedAmount == null || signedAmount.signum() == 0) {
            throw new IllegalArgumentException("Enter a non-zero adjustment amount (positive to add, negative to reduce).");
        }
        if (reason == null || reason.isBlank()) {
            throw new IllegalArgumentException("A reason / note is required for a manual balance adjustment.");
        }
        return postAdjustment(ledgerType, signedAmount, date, reason.trim(), "ADJ");
    }

    /** Sets an opening balance for a newly created account (same mechanics as adjustBalance). */
    public String setOpeningBalance(AccountType ledgerType, BigDecimal amount, LocalDate date, String reason) {
        if (amount == null || amount.signum() < 0) {
            throw new IllegalArgumentException("Opening balance cannot be negative.");
        }
        return postAdjustment(ledgerType, amount, date,
                reason == null || reason.isBlank() ? "Opening balance" : reason.trim(), "OPEN");
    }

    private String postAdjustment(AccountType ledgerType, BigDecimal signedAmount, LocalDate date,
                                  String reason, String prefix) {
        LocalDate postingDate = date != null ? date : LocalDate.now();
        BigDecimal amount = CurrencyConfig.money(signedAmount.abs());
        boolean increase = signedAmount.signum() > 0;
        String ref = prefix + "-" + ledgerType.getCode() + "-" + System.currentTimeMillis();
        String narration = (prefix.equals("OPEN") ? "Opening balance — " : "Manual balance adjustment — ")
                + ledgerType.getDisplayName() + " (" + reason + ")";

        JournalEntry journal = new JournalEntry();
        journal.setDate(postingDate);
        journal.setReference(ref);
        journal.setNarration(narration);
        boolean debitAccount = ledgerType.isDebitNormal() == increase;
        if (debitAccount) {
            journal.addLine(ledgerType, ledgerType.getCode(), amount, CurrencyConfig.zero(), narration);
            journal.addLine(AccountType.OPENING_BALANCE_EQUITY, "OBE", CurrencyConfig.zero(), amount,
                    "Opening balance equity — " + reason);
        } else {
            journal.addLine(AccountType.OPENING_BALANCE_EQUITY, "OBE", amount, CurrencyConfig.zero(),
                    "Opening balance equity — " + reason);
            journal.addLine(ledgerType, ledgerType.getCode(), CurrencyConfig.zero(), amount, narration);
        }
        new DoubleEntryEngine(ledgerStore).postJournal(journal, AppConfig.getInstance().getCurrentUser(),
                null, null, null, TransactionType.JOURNAL);
        PersistenceService.getInstance().saveAll();
        new AuditService().log("ACCOUNT_BALANCE_ADJUSTED", "Account", ledgerType.name(),
                "{\"account\":\"" + ledgerType.name() + "\",\"amount\":\"" + signedAmount.toPlainString()
                        + "\",\"date\":\"" + postingDate + "\",\"reference\":\"" + ref
                        + "\",\"reason\":\"" + reason.replace("\\", "\\\\").replace("\"", "'") + "\"}");
        return ref;
    }

    /** Capitation utilisation rows (expected / received / variance) for a year. */
    public List<CapitationUtilisationRow> capitationUtilisation(int year) {
        CapitationService cap = new CapitationService();
        List<CapitationUtilisationRow> rows = new ArrayList<>();
        for (CapitationRecord r : cap.recordsForYear(year)) {
            rows.add(new CapitationUtilisationRow(year,
                    r.getTerm() == null ? "" : r.getTerm().getDisplayName(),
                    r.getVoteheadName(),
                    r.getExpectedAmount(), r.getReceivedAmount(), cap.variance(r),
                    CapitationService.statusLabel(cap.status(r))));
        }
        return rows;
    }

    /**
     * Spending by vote head against the source of funds: expense postings in
     * the ledger grouped by votehead, with the fund source attached to the
     * expense account (or its budget).
     */
    public List<VoteheadSpendRow> voteheadSpending() {
        Map<String, BigDecimal> spentByCode = new LinkedHashMap<>();
        Map<String, AccountType> typeByCode = new LinkedHashMap<>();
        for (LedgerEntry e : ledgerStore.getLedgerEntries()) {
            AccountType type = e.getAccountType();
            if (type == null || type.getStatementCategory() != StatementCategory.INCOME_EXPENDITURE
                    || !type.isDebitNormal()) {
                continue;
            }
            String code = e.getVoteheadCode() == null || e.getVoteheadCode().isBlank()
                    ? type.name() : e.getVoteheadCode();
            BigDecimal debit = e.getDebit() == null ? CurrencyConfig.zero() : e.getDebit();
            BigDecimal credit = e.getCredit() == null ? CurrencyConfig.zero() : e.getCredit();
            spentByCode.merge(code, debit.subtract(credit), BigDecimal::add);
            typeByCode.putIfAbsent(code, type);
        }
        Map<String, BigDecimal> budgetByCode = new LinkedHashMap<>();
        for (var v : com.schaccs.store.FeeStructureStore.getInstance().getVoteheads()) {
            if (v.getAnnualBudget() != null && v.getAnnualBudget().signum() > 0) {
                budgetByCode.put(v.getCode(), v.getAnnualBudget());
            }
        }
        List<VoteheadSpendRow> rows = new ArrayList<>();
        for (Map.Entry<String, BigDecimal> e : spentByCode.entrySet()) {
            BigDecimal spent = CurrencyConfig.money(e.getValue());
            BigDecimal budget = budgetByCode.getOrDefault(e.getKey(), CurrencyConfig.zero());
            rows.add(new VoteheadSpendRow(e.getKey(), e.getKey(), typeByCode.get(e.getKey()),
                    spent, budget, CurrencyConfig.money(budget.subtract(spent))));
        }
        rows.sort(Comparator.comparing(VoteheadSpendRow::voteheadCode));
        return rows;
    }
}
