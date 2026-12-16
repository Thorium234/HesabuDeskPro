package com.schaccs.service.finance;

import com.schaccs.accounting.DoubleEntryEngine;
import com.schaccs.config.AppConfig;
import com.schaccs.config.CurrencyConfig;
import com.schaccs.enums.AccountType;
import com.schaccs.enums.TransactionType;
import com.schaccs.model.finance.FinancialTransaction;
import com.schaccs.model.finance.FiscalYear;
import com.schaccs.model.finance.JournalEntry;
import com.schaccs.model.finance.LedgerEntry;
import com.schaccs.repository.PersistenceService;
import com.schaccs.store.AccountStore;
import com.schaccs.store.LedgerStore;
import com.schaccs.service.audit.AuditService;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;

public class FiscalYearService {

    private final AccountStore accountStore;
    private final LedgerStore ledgerStore;
    private final DoubleEntryEngine doubleEntryEngine;

    public FiscalYearService() {
        this(AccountStore.getInstance(), LedgerStore.getInstance(), new DoubleEntryEngine());
    }

    public FiscalYearService(AccountStore accountStore, LedgerStore ledgerStore, DoubleEntryEngine doubleEntryEngine) {
        this.accountStore = accountStore;
        this.ledgerStore = ledgerStore;
        this.doubleEntryEngine = doubleEntryEngine;
    }

    public FiscalYear openFiscalYear(int year) {
        com.schaccs.util.RoleGuard.requireFinanceAdmin();
        Optional<FiscalYear> existing = accountStore.findFiscalYearByYear(year);
        if (existing.isPresent()) {
            throw new IllegalStateException("Fiscal year " + year + " already exists");
        }

        FiscalYear fy = new FiscalYear();
        fy.setYear(year);
        fy.setStartDate(LocalDate.of(year, 1, 1));
        fy.setEndDate(LocalDate.of(year, 12, 31));
        fy.setOpen(true);
        fy.setClosed(false);

        accountStore.getFiscalYears().add(fy);
        PersistenceService.getInstance().saveAll();
        new AuditService().log("FISCAL_YEAR_OPENED", "FiscalYear", fy.getId(),
                "{\"year\":" + year + "}");
        return fy;
    }

    /**
     * Ensures the current calendar year has an open fiscal year when no open
     * period covers today (or when no fiscal year exists at all). This repairs
     * databases where the V11 seed was lost or where a purge cleared the table.
     * Does not touch a year that already exists (for example a closed year).
     */
    public FiscalYear ensureCurrentYearExists() {
        LocalDate today = LocalDate.now();
        boolean coveredByOpen = accountStore.getFiscalYears().stream()
                .anyMatch(fy -> fy.isOpen() && fy.getStartDate() != null && fy.getEndDate() != null
                        && !today.isBefore(fy.getStartDate()) && !today.isAfter(fy.getEndDate()));
        if (coveredByOpen) {
            return accountStore.findFiscalYearByYear(today.getYear()).orElse(null);
        }
        Optional<FiscalYear> existingForYear = accountStore.findFiscalYearByYear(today.getYear());
        if (existingForYear.isPresent()) {
            return existingForYear.get();
        }
        FiscalYear fy = new FiscalYear();
        fy.setYear(today.getYear());
        fy.setStartDate(LocalDate.of(today.getYear(), 1, 1));
        fy.setEndDate(LocalDate.of(today.getYear(), 12, 31));
        fy.setOpen(true);
        fy.setClosed(false);
        accountStore.getFiscalYears().add(fy);
        PersistenceService.getInstance().saveAll();
        return fy;
    }

    /**
     * Suggestion for the Open Fiscal Year dialog: use the current year when no
     * open year covers today, otherwise the highest year already on record.
     */
    public static int suggestOpenYear(AccountStore store, LocalDate today) {
        LocalDate day = today != null ? today : LocalDate.now();
        boolean coveredByOpen = store.getFiscalYears().stream()
                .anyMatch(fy -> fy.isOpen() && fy.getStartDate() != null && fy.getEndDate() != null
                        && !day.isBefore(fy.getStartDate()) && !day.isAfter(fy.getEndDate()));
        if (!coveredByOpen) {
            return day.getYear();
        }
        return store.getFiscalYears().stream()
                .mapToInt(FiscalYear::getYear).max().orElse(day.getYear());
    }

    public FiscalYear getCurrentFiscalYear() {
        return accountStore.findOpenFiscalYear()
                .orElseThrow(() -> new IllegalStateException("No open fiscal year found"));
    }

    public boolean isTransactionAllowed(LocalDate date) {
        if (date == null) {
            return true;
        }
        if (accountStore.getFiscalYears().isEmpty()) {
            return true;
        }
        return accountStore.getFiscalYears().stream()
                .filter(FiscalYear::isOpen)
                .filter(fy -> fy.getStartDate() != null && fy.getEndDate() != null)
                .anyMatch(fy -> !date.isBefore(fy.getStartDate()) && !date.isAfter(fy.getEndDate()));
    }

    /** Human-readable list of open fiscal year ranges, or null when none is open. */
    public String openFiscalYearRangeText() {
        List<String> ranges = accountStore.getFiscalYears().stream()
                .filter(FiscalYear::isOpen)
                .filter(fy -> fy.getStartDate() != null && fy.getEndDate() != null)
                .sorted(java.util.Comparator.comparingInt(FiscalYear::getYear))
                .map(fy -> fy.getStartDate() + " to " + fy.getEndDate())
                .collect(Collectors.toList());
        return ranges.isEmpty() ? null : String.join(", ", ranges);
    }

    public Optional<FiscalYear> findFiscalYearByYear(int year) {
        return accountStore.findFiscalYearByYear(year);
    }

    public void closeFiscalYear(FiscalYear fy) {
        closeFiscalYear(fy, null);
    }

    public void closeFiscalYear(FiscalYear fy, String reason) {
        com.schaccs.util.RoleGuard.requireFinanceAdmin();
        if (!fy.isOpen()) {
            throw new IllegalStateException("Fiscal year " + fy.getYear() + " is not open");
        }

        List<FinancialTransaction> lateTransactions = ledgerStore.getTransactions().stream()
                .filter(t -> t.getDate().isAfter(fy.getEndDate()))
                .collect(Collectors.toList());
        if (!lateTransactions.isEmpty()) {
            throw new IllegalStateException("Found " + lateTransactions.size()
                    + " transaction(s) dated after fiscal year end " + fy.getEndDate()
                    + ". Close cannot proceed.");
        }

        BigDecimal totalIncome = CurrencyConfig.zero();
        BigDecimal totalExpenses = CurrencyConfig.zero();

        for (AccountType type : AccountType.values()) {
            if (type.getStatementCategory() == com.schaccs.enums.StatementCategory.INCOME_EXPENDITURE) {
                BigDecimal balance = ledgerStore.getAccountBalance(type);
                if (type.isCreditNormal()) {
                    totalIncome = totalIncome.add(balance);
                } else {
                    totalExpenses = totalExpenses.add(balance);
                }
            }
        }

        BigDecimal netIncome = totalIncome.subtract(totalExpenses);

        JournalEntry closingJournal = new JournalEntry();
        closingJournal.setDate(fy.getEndDate());
        closingJournal.setReference("FY-CLOSE-" + fy.getYear());
        closingJournal.setNarration("Closing entries for fiscal year " + fy.getYear());

        for (AccountType type : AccountType.values()) {
            if (type.getStatementCategory() == com.schaccs.enums.StatementCategory.INCOME_EXPENDITURE) {
                BigDecimal balance = ledgerStore.getAccountBalance(type);
                if (balance.compareTo(CurrencyConfig.zero()) != 0) {
                    if (type.isCreditNormal()) {
                        closingJournal.addLine(type, type.getCode(), balance, CurrencyConfig.zero(),
                                "Close " + type.getDisplayName());
                    } else {
                        closingJournal.addLine(type, type.getCode(), CurrencyConfig.zero(), balance,
                                "Close " + type.getDisplayName());
                    }
                }
            }
        }

        if (netIncome.compareTo(CurrencyConfig.zero()) >= 0) {
            closingJournal.addLine(AccountType.RETAINED_EARNINGS, "RE", CurrencyConfig.zero(), netIncome,
                    "Net income for FY " + fy.getYear());
        } else {
            BigDecimal loss = netIncome.abs();
            closingJournal.addLine(AccountType.RETAINED_EARNINGS, "RE", loss, CurrencyConfig.zero(),
                    "Net loss for FY " + fy.getYear());
        }

        String user = AppConfig.getInstance().getCurrentUser();
        doubleEntryEngine.postJournal(closingJournal, user, null, null, null, TransactionType.JOURNAL);

        fy.setOpen(false);
        fy.setClosed(true);
        fy.setClosedAt(LocalDateTime.now());
        fy.setClosedBy(user);
        new AuditService().log("FISCAL_YEAR_CLOSED", "FiscalYear", fy.getId(),
                "{\"year\":" + fy.getYear() + ",\"reason\":\""
                        + (reason == null ? "" : reason.replace("\\", "\\\\").replace("\"", "'"))
                        + "\"}");

        int nextYear = fy.getYear() + 1;
        Optional<FiscalYear> nextFyOpt = accountStore.findFiscalYearByYear(nextYear);
        if (nextFyOpt.isEmpty()) {
            openFiscalYear(nextYear);
        } else {
            FiscalYear nextFy = nextFyOpt.get();
            nextFy.setOpen(true);
            nextFy.setClosed(false);
        }
        PersistenceService.getInstance().saveAll();
    }
}
