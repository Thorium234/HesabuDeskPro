package com.schaccs.service.payroll;

import com.schaccs.config.CurrencyConfig;
import com.schaccs.model.payroll.PayrollItem;
import com.schaccs.model.payroll.PayrollRun;
import com.schaccs.store.PayrollStore;

import java.math.BigDecimal;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Payslip history and year-to-date totals for one employee, derived from the
 * persisted PayrollItems and PayrollRuns (no extra schema).
 *
 * <p>History lists every payslip ordered by run period (oldest first), including
 * REVERSED runs so the audit trail is complete. YTD totals include only
 * non-reversed runs (DRAFT/PENDING_APPROVAL/APPROVED/POSTED) for the selected
 * year — reversed payrolls are excluded from gross/net/statutory sums.</p>
 */
public class PayrollHistoryService {

    public record PayslipRecord(PayrollRun run, PayrollItem item) {
        public String periodLabel() {
            if (run == null) {
                return "";
            }
            YearMonth ym = YearMonth.of(run.getYear(), run.getMonth());
            return ym.getMonth().getDisplayName(java.time.format.TextStyle.SHORT, java.util.Locale.ENGLISH)
                    + " " + run.getYear();
        }

        public String runNumber() {
            return run == null ? "" : run.getRunNumber();
        }

        public String statusLabel() {
            return run == null || run.getStatus() == null ? "" : run.getStatus().getDisplayName();
        }

        public boolean isReversed() {
            return run != null && run.getStatus() == PayrollRun.PayrollStatus.REVERSED;
        }

        /** Payslips can be exported/re-printed once the run is approved or posted (and not reversed). */
        public boolean canExportPayslip() {
            return run != null && (run.getStatus() == PayrollRun.PayrollStatus.APPROVED
                    || run.getStatus() == PayrollRun.PayrollStatus.POSTED);
        }
    }

    public record YtdTotals(int year,
                            int payslipCount,
                            BigDecimal gross,
                            BigDecimal paye,
                            BigDecimal nssf,
                            BigDecimal shif,
                            BigDecimal ahl,
                            BigDecimal otherDeductions,
                            BigDecimal totalDeductions,
                            BigDecimal netPaid) {
        public boolean isEmpty() {
            return payslipCount == 0;
        }
    }

    private final PayrollStore store;

    public PayrollHistoryService() {
        this(PayrollStore.getInstance());
    }

    public PayrollHistoryService(PayrollStore store) {
        this.store = store;
    }

    /** Every payslip for the employee across all runs, oldest period first. */
    public List<PayslipRecord> payslipHistory(String employeeId) {
        if (employeeId == null || employeeId.isBlank()) {
            return List.of();
        }
        List<PayslipRecord> records = new ArrayList<>();
        for (PayrollItem item : store.getPayrollItems()) {
            if (!employeeId.equals(item.getEmployeeId())) {
                continue;
            }
            PayrollRun run = store.findRunById(item.getPayrollRunId()).orElse(null);
            records.add(new PayslipRecord(run, item));
        }
        records.sort(Comparator
                .comparingInt((PayslipRecord r) -> r.run() == null ? 0 : r.run().getYear())
                .thenComparingInt(r -> r.run() == null ? 0 : r.run().getMonth())
                .thenComparing(r -> r.runNumber() == null ? "" : r.runNumber()));
        return records;
    }

    /**
     * Year-to-date totals for one employee and calendar year. Reversed runs are
     * excluded; "other deductions" = totalDeductions minus PAYE, NSSF, SHIF and AHL.
     */
    public YtdTotals ytdTotals(String employeeId, int year) {
        BigDecimal gross = CurrencyConfig.zero();
        BigDecimal paye = CurrencyConfig.zero();
        BigDecimal nssf = CurrencyConfig.zero();
        BigDecimal shif = CurrencyConfig.zero();
        BigDecimal ahl = CurrencyConfig.zero();
        BigDecimal totalDed = CurrencyConfig.zero();
        BigDecimal net = CurrencyConfig.zero();
        int count = 0;
        for (PayslipRecord rec : payslipHistory(employeeId)) {
            PayrollRun run = rec.run();
            if (run == null || run.getYear() != year || rec.isReversed()) {
                continue;
            }
            PayrollItem item = rec.item();
            gross = gross.add(nz(item.getGrossPay()));
            paye = paye.add(nz(item.getPaye()));
            nssf = nssf.add(nz(item.getNssf()));
            shif = shif.add(nz(item.getShif()));
            ahl = ahl.add(nz(item.getAhl()));
            totalDed = totalDed.add(nz(item.getTotalDeductions()));
            net = net.add(nz(item.getNetPay()));
            count++;
        }
        BigDecimal statutory = paye.add(nssf).add(shif).add(ahl);
        BigDecimal other = CurrencyConfig.money(totalDed.subtract(statutory).max(CurrencyConfig.zero()));
        return new YtdTotals(year, count, CurrencyConfig.money(gross), CurrencyConfig.money(paye),
                CurrencyConfig.money(nssf), CurrencyConfig.money(shif), CurrencyConfig.money(ahl),
                other, CurrencyConfig.money(totalDed), CurrencyConfig.money(net));
    }

    private static BigDecimal nz(BigDecimal value) {
        return value != null ? value : CurrencyConfig.zero();
    }
}
