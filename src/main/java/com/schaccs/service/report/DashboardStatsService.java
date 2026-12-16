package com.schaccs.service.report;

import com.schaccs.config.AppConfig;
import com.schaccs.config.CurrencyConfig;
import com.schaccs.enums.AccountType;
import com.schaccs.enums.StudentStatus;
import com.schaccs.model.receipt.Receipt;
import com.schaccs.model.student.Student;
import com.schaccs.model.student.StudentBalance;
import com.schaccs.service.finance.AccountingService;
import com.schaccs.store.ReceiptStore;
import com.schaccs.store.StudentStore;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.List;

/**
 * Aggregated dashboard statistics for the current academic year, built from the
 * existing report/fee/accounting services and stores (no invented figures).
 */
public class DashboardStatsService {

    private final ReportService reportService;
    private final StudentStore studentStore;
    private final ReceiptStore receiptStore;
    private final AccountingService accountingService;

    public DashboardStatsService() {
        this(new ReportService(), StudentStore.getInstance(), ReceiptStore.getInstance(),
                new AccountingService());
    }

    public DashboardStatsService(ReportService reportService, StudentStore studentStore,
                                 ReceiptStore receiptStore, AccountingService accountingService) {
        this.reportService = reportService;
        this.studentStore = studentStore;
        this.receiptStore = receiptStore;
        this.accountingService = accountingService;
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
                                 int academicYear) {
    }

    public DashboardStats compute(LocalDate today) {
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

        return new DashboardStats(active, billed, collected, outstanding, rate,
                todayTotal, todayCount, recent, defaulters, cashAndBank, academicYear);
    }

    private static BigDecimal nz(BigDecimal v) {
        return v != null ? v : CurrencyConfig.zero();
    }
}
