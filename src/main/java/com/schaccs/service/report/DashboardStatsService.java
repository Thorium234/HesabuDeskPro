package com.schaccs.service.report;

import com.schaccs.config.AppConfig;
import com.schaccs.config.CurrencyConfig;
import com.schaccs.enums.AccountType;
import com.schaccs.enums.AcademicTerm;
import com.schaccs.enums.StudentStatus;
import com.schaccs.enums.VoucherStatus;
import com.schaccs.model.finance.BankReconciliation;
import com.schaccs.model.finance.CapitationRecord;
import com.schaccs.model.receipt.Receipt;
import com.schaccs.model.student.Student;
import com.schaccs.model.student.StudentBalance;
import com.schaccs.model.voucher.PaymentVoucher;
import com.schaccs.service.finance.AccountingService;
import com.schaccs.service.finance.CapitationService;
import com.schaccs.service.finance.SchoolAccountsPositionService;
import com.schaccs.store.BankReconciliationStore;
import com.schaccs.store.ReceiptStore;
import com.schaccs.store.StudentStore;
import com.schaccs.store.VoucherStore;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Aggregated dashboard statistics for the current academic year, built from the
 * existing report/fee/accounting/school-account services and stores (no
 * invented figures). Pre-aggregates everything the dashboard needs so refresh
 * does not rescan stores per card.
 */
public class DashboardStatsService {

    /** Actionable "Needs attention" item with the sidebar key to navigate to. */
    public record AttentionItem(String message, String severity, String targetKey, String detail) {
    }

    /** Capitation snapshot for the current academic year / term. */
    public record CapitationSnapshot(int academicYear,
                                     String termLabel,
                                     BigDecimal expected,
                                     BigDecimal received,
                                     BigDecimal variance,
                                     BigDecimal receivedPercent,
                                     LocalDate lastReceiptDate,
                                     int recordCount) {
        public boolean shortfall() {
            return variance != null && variance.signum() > 0;
        }
    }

    private final ReportService reportService;
    private final StudentStore studentStore;
    private final ReceiptStore receiptStore;
    private final AccountingService accountingService;
    private final SchoolAccountsPositionService positionService;
    private final CapitationService capitationService;
    private final BankReconciliationStore reconciliationStore;
    private final VoucherStore voucherStore;
    private final com.schaccs.service.finance.TrialBalanceAlertService trialBalanceAlertService;

    public DashboardStatsService() {
        this(new ReportService(), StudentStore.getInstance(), ReceiptStore.getInstance(),
                new AccountingService(), new SchoolAccountsPositionService(), new CapitationService(),
                BankReconciliationStore.getInstance(), VoucherStore.getInstance());
    }

    public DashboardStatsService(ReportService reportService, StudentStore studentStore,
                                 ReceiptStore receiptStore, AccountingService accountingService) {
        this(reportService, studentStore, receiptStore, accountingService,
                new SchoolAccountsPositionService(), new CapitationService(),
                BankReconciliationStore.getInstance(), VoucherStore.getInstance());
    }

    public DashboardStatsService(ReportService reportService, StudentStore studentStore,
                                 ReceiptStore receiptStore, AccountingService accountingService,
                                 SchoolAccountsPositionService positionService,
                                 CapitationService capitationService,
                                 BankReconciliationStore reconciliationStore,
                                 VoucherStore voucherStore) {
        this.reportService = reportService;
        this.studentStore = studentStore;
        this.receiptStore = receiptStore;
        this.accountingService = accountingService;
        this.positionService = positionService;
        this.capitationService = capitationService;
        this.reconciliationStore = reconciliationStore;
        this.voucherStore = voucherStore;
        this.trialBalanceAlertService = com.schaccs.service.Services.getInstance().trialBalanceAlert();
    }

    public record DashboardStats(int activeStudents,
                                 BigDecimal feesBilled,
                                 BigDecimal feesCollected,
                                 BigDecimal outstandingBalance,
                                 BigDecimal collectionRatePercent,
                                 BigDecimal todayReceiptsAmount,
                                 int todayReceiptsCount,
                                 int recentReceiptsCount,
                                 int defaultersCount,
                                 BigDecimal cashAndBank,
                                 int academicYear,
                                 List<AttentionItem> attentionItems,
                                 List<SchoolAccountsPositionService.CashPositionRow> cashPosition,
                                 CapitationSnapshot capitation) {
    }

    public DashboardStats compute(LocalDate today) {
        String role = AppConfig.getInstance().getCurrentUserRole();
        return compute(today, role);
    }

    public DashboardStats compute(LocalDate today, String role) {
        LocalDate day = today != null ? today : LocalDate.now();
        int academicYear = AppConfig.getInstance().getAcademicYear();

        int active = 0;
        for (Student s : studentStore.getStudents()) {
            if (s.getStatus() == StudentStatus.ACTIVE && !s.isDeleted()) {
                active++;
            }
        }

        List<StudentBalance> balances = reportService.feeBalances();
        BigDecimal billed = CurrencyConfig.zero();
        BigDecimal collected = CurrencyConfig.zero();
        BigDecimal outstanding = CurrencyConfig.zero();
        int defaulters = 0;
        for (StudentBalance b : balances) {
            billed = billed.add(nz(b.getTotalCharged()));
            collected = collected.add(nz(b.getTotalPaid()));
            BigDecimal bal = nz(b.getBalance());
            if (bal.signum() > 0) {
                outstanding = outstanding.add(bal);
                defaulters++;
            }
        }
        billed = CurrencyConfig.money(billed);
        collected = CurrencyConfig.money(collected);
        outstanding = CurrencyConfig.money(outstanding);
        BigDecimal rate = billed.signum() > 0
                ? collected.multiply(BigDecimal.valueOf(100))
                        .divide(billed, 2, RoundingMode.HALF_UP)
                : CurrencyConfig.money(BigDecimal.ZERO);

        BigDecimal todayTotal = CurrencyConfig.zero();
        int todayCount = 0;
        for (Receipt r : receiptStore.getReceipts()) {
            if (r.isReversed() || r.getDate() == null || !r.getDate().equals(day)) {
                continue;
            }
            todayTotal = todayTotal.add(nz(r.getAmount()));
            todayCount++;
        }
        todayTotal = CurrencyConfig.money(todayTotal);

        int recent = 0;
        for (Receipt r : receiptStore.getReceipts()) {
            if (!r.isReversed() && r.getDate() != null
                    && !r.getDate().isBefore(day.minusDays(30))) {
                recent++;
            }
        }

        BigDecimal cashAndBank = CurrencyConfig.money(
                accountingService.balance(AccountType.CASH_AT_BANK)
                        .add(accountingService.balance(AccountType.BANK_TUITION))
                        .add(accountingService.balance(AccountType.BANK_INFRASTRUCTURE))
                        .add(accountingService.balance(AccountType.BANK_BOARDING)));

        List<SchoolAccountsPositionService.CashPositionRow> cashPosition = positionService.cashPosition();
        CapitationSnapshot capitation = capitationSnapshot(academicYear, day);
        List<AttentionItem> attention = attentionItems(role, capitation);

        return new DashboardStats(active, billed, collected, outstanding, rate,
                todayTotal, todayCount, recent, defaulters, cashAndBank, academicYear,
                attention, cashPosition, capitation);
    }

    /** Current academic term derived from the calendar month (Jan-Apr / May-Aug / Sep-Dec). */
    public static AcademicTerm currentTerm(LocalDate day) {
        int month = (day != null ? day : LocalDate.now()).getMonthValue();
        if (month <= 4) return AcademicTerm.TERM_1;
        if (month <= 8) return AcademicTerm.TERM_2;
        return AcademicTerm.TERM_3;
    }

    public CapitationSnapshot capitationSnapshot(int academicYear, LocalDate day) {
        AcademicTerm term = currentTerm(day);
        BigDecimal expected = CurrencyConfig.zero();
        BigDecimal received = CurrencyConfig.zero();
        LocalDate lastDate = null;
        int count = 0;
        for (CapitationRecord r : capitationService.recordsForYear(academicYear)) {
            count++;
            expected = expected.add(nz(r.getExpectedAmount()));
            received = received.add(nz(r.getReceivedAmount()));
            if (r.getDateReceived() != null && (lastDate == null || r.getDateReceived().isAfter(lastDate))) {
                lastDate = r.getDateReceived();
            }
        }
        expected = CurrencyConfig.money(expected);
        received = CurrencyConfig.money(received);
        BigDecimal variance = CurrencyConfig.money(expected.subtract(received));
        BigDecimal pct = expected.signum() > 0
                ? received.multiply(BigDecimal.valueOf(100)).divide(expected, 2, RoundingMode.HALF_UP)
                : CurrencyConfig.money(BigDecimal.ZERO);
        return new CapitationSnapshot(academicYear, term.getDisplayName(), expected, received,
                variance, pct, lastDate, count);
    }

    /**
     * Builds up to four role-aware "Needs attention" items from live data.
     * Viewers (read-only) only see informational discrepancies, not operational
     * follow-ups they cannot act on.
     */
    public List<AttentionItem> attentionItems(String role, CapitationSnapshot capitation) {
        String normalized = role == null ? "" : role.trim().toUpperCase(java.util.Locale.ROOT);
        boolean readOnly = "VIEWER".equals(normalized) || "UNAUTHENTICATED".equals(normalized);
        List<AttentionItem> items = new ArrayList<>();

        // 0. Monthly trial-balance alert (latest scheduled check found an imbalance)
        com.schaccs.service.finance.TrialBalanceAlertService.AlertResult balanceAlert =
                trialBalanceAlertService.activeAlert(LocalDate.now()).orElse(null);
        if (balanceAlert != null) {
            items.add(new AttentionItem(
                    balanceAlert.message(),
                    "danger", com.schaccs.ui.layout.Sidebar.REPORTS,
                    "Review the Trial Balance report and correct the unbalanced postings."));
        }

        // 1. Open bank reconciliations with a non-zero difference
        int openWithDiff = 0;
        BigDecimal diffTotal = CurrencyConfig.zero();
        for (BankReconciliation rec : reconciliationStore.getReconciliations()) {
            if ("RECONCILED".equalsIgnoreCase(rec.getStatus())) {
                continue;
            }
            BigDecimal diff = nz(rec.getDifference());
            if (diff.signum() != 0) {
                openWithDiff++;
                diffTotal = diffTotal.add(diff.abs());
            }
        }
        if (openWithDiff > 0) {
            items.add(new AttentionItem(
                    openWithDiff + " open bank reconciliation(s) with a difference of KES "
                            + com.schaccs.util.CurrencyUtil.formatPlain(diffTotal),
                    "danger", com.schaccs.ui.layout.Sidebar.BANK_RECONCILIATION,
                    "Match or finalize the open reconciliations."));
        }

        // 2. Capitation shortfall for the current academic year
        if (capitation != null && capitation.shortfall()) {
            items.add(new AttentionItem(
                    "Capitation shortfall (" + capitation.termLabel() + " " + capitation.academicYear()
                            + "): KES " + com.schaccs.util.CurrencyUtil.formatPlain(capitation.variance()),
                    "warning", com.schaccs.ui.layout.Sidebar.SCHOOL_ACCOUNTS,
                    "Expected KES " + com.schaccs.util.CurrencyUtil.formatPlain(capitation.expected())
                            + " vs received KES " + com.schaccs.util.CurrencyUtil.formatPlain(capitation.received())
                            + ". Record received tranches or review expectations."));
        }

        // 3. Money received into bank accounts but not yet allocated to a vote head
        if (!readOnly) {
            BigDecimal unallocated = positionService.unallocatedBankFunds();
            if (unallocated.signum() > 0) {
                items.add(new AttentionItem(
                        "KES " + com.schaccs.util.CurrencyUtil.formatPlain(unallocated)
                                + " received into bank accounts is not yet allocated to a vote head",
                        "warning", com.schaccs.ui.layout.Sidebar.SCHOOL_ACCOUNTS,
                        "Review unallocated receipts and tag them to their purpose."));
            }
        }

        // 4. Vouchers awaiting approval
        if (!readOnly) {
            int pending = 0;
            for (PaymentVoucher v : voucherStore.getVouchers()) {
                if (v.getStatus() == VoucherStatus.PENDING) {
                    pending++;
                }
            }
            if (pending > 0) {
                items.add(new AttentionItem(
                        pending + " payment voucher(s) awaiting approval",
                        "info", com.schaccs.ui.layout.Sidebar.VOUCHERS,
                        "Approve or reject pending vouchers."));
            }
        }

        items.sort(Comparator.comparingInt(a -> severityRank(a.severity())));
        return items.size() > 4 ? new ArrayList<>(items.subList(0, 4)) : items;
    }

    private static int severityRank(String severity) {
        if ("danger".equalsIgnoreCase(severity)) return 0;
        if ("warning".equalsIgnoreCase(severity)) return 1;
        return 2;
    }

    private static BigDecimal nz(BigDecimal v) {
        return v != null ? v : CurrencyConfig.zero();
    }
}
