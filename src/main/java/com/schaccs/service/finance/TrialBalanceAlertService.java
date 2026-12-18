package com.schaccs.service.finance;

import com.schaccs.config.CurrencyConfig;
import com.schaccs.model.report.TrialBalanceRow;
import com.schaccs.service.audit.AuditService;
import com.schaccs.service.report.ReportService;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.prefs.Preferences;

/**
 * Scheduled monthly trial-balance check.
 *
 * <p>Runs at most once per calendar month (and on app start while the app is
 * open across a month boundary). The result is stored in user preferences so
 * the dashboard can show an alert when the latest check found the ledger out
 * of balance, and every check is written to the audit trail.
 */
public class TrialBalanceAlertService {

    private static final Logger LOG = Logger.getLogger(TrialBalanceAlertService.class.getName());
    private static final String DEFAULT_NODE = "/com/schaccs/alerts";
    private static final String KEY_LAST_CHECKED_MONTH = "trialBalance.lastCheckedMonth";
    private static final String KEY_LAST_BALANCED = "trialBalance.lastBalanced";
    private static final String KEY_LAST_MESSAGE = "trialBalance.lastMessage";
    private static final String KEY_LAST_CHECKED_AT = "trialBalance.lastCheckedAt";

    public record AlertResult(boolean checked, boolean balanced, String month, String message) {
    }

    private final ReportService reportService;
    private final Preferences prefs;
    private final AuditService auditService;
    private ScheduledExecutorService scheduler;
    private volatile boolean started;

    public TrialBalanceAlertService() {
        this(new ReportService(), Preferences.userRoot().node(DEFAULT_NODE), new AuditService());
    }

    public TrialBalanceAlertService(ReportService reportService, Preferences prefs,
                                    AuditService auditService) {
        this.reportService = reportService;
        this.prefs = prefs;
        this.auditService = auditService;
    }

    /**
     * Runs the check if this calendar month has not been checked yet. Returns
     * empty when the month was already checked.
     */
    public Optional<AlertResult> runIfDue(LocalDate today) {
        LocalDate day = today != null ? today : LocalDate.now();
        String month = YearMonth.from(day).toString();
        if (month.equals(prefs.get(KEY_LAST_CHECKED_MONTH, ""))) {
            return Optional.empty();
        }
        return Optional.of(runCheck(day));
    }

    /** Forces the monthly check for the month of {@code day} and records the result. */
    public AlertResult runCheck(LocalDate day) {
        LocalDate date = day != null ? day : LocalDate.now();
        YearMonth yearMonth = YearMonth.from(date);
        String month = yearMonth.toString();
        String monthLabel = yearMonth.getMonth().getDisplayName(
                java.time.format.TextStyle.FULL, java.util.Locale.ENGLISH) + " " + yearMonth.getYear();

        BigDecimal debits = CurrencyConfig.zero();
        BigDecimal credits = CurrencyConfig.zero();
        List<TrialBalanceRow> rows = reportService.trialBalance();
        for (TrialBalanceRow row : rows) {
            debits = debits.add(row.getDebit());
            credits = credits.add(row.getCredit());
        }
        debits = CurrencyConfig.money(debits);
        credits = CurrencyConfig.money(credits);
        boolean balanced = debits.compareTo(credits) == 0;

        String message = balanced
                ? "Monthly trial balance for " + monthLabel + " is in balance (KES "
                + com.schaccs.util.CurrencyUtil.formatPlain(debits) + ")."
                : "Trial balance for " + monthLabel + " is out of balance: debits KES "
                + com.schaccs.util.CurrencyUtil.formatPlain(debits) + " vs credits KES "
                + com.schaccs.util.CurrencyUtil.formatPlain(credits) + ".";

        prefs.put(KEY_LAST_CHECKED_MONTH, month);
        prefs.putBoolean(KEY_LAST_BALANCED, balanced);
        prefs.put(KEY_LAST_MESSAGE, message);
        prefs.put(KEY_LAST_CHECKED_AT, date.toString());
        try {
            prefs.flush();
        } catch (Exception ignored) {
            // Preference persistence is best-effort; the in-memory result still applies.
        }

        auditService.log(balanced ? "TRIAL_BALANCE_OK" : "TRIAL_BALANCE_ALERT",
                "TrialBalance", month,
                "{\"month\":\"" + month + "\",\"balanced\":" + balanced
                        + ",\"debits\":\"" + debits.toPlainString()
                        + "\",\"credits\":\"" + credits.toPlainString() + "\"}");
        return new AlertResult(true, balanced, month, message);
    }

    /**
     * Returns the alert to show on the dashboard when the latest monthly check
     * for the current month found the ledger out of balance.
     */
    public Optional<AlertResult> activeAlert(LocalDate today) {
        LocalDate day = today != null ? today : LocalDate.now();
        String month = YearMonth.from(day).toString();
        if (!month.equals(prefs.get(KEY_LAST_CHECKED_MONTH, ""))) {
            return Optional.empty();
        }
        if (prefs.getBoolean(KEY_LAST_BALANCED, true)) {
            return Optional.empty();
        }
        return Optional.of(new AlertResult(true, false, month,
                prefs.get(KEY_LAST_MESSAGE, "Monthly trial balance is out of balance.")));
    }

    public String lastCheckedMonth() {
        return prefs.get(KEY_LAST_CHECKED_MONTH, "");
    }

    /** Starts the background scheduler that runs the check if a new month starts. */
    public synchronized void start() {
        if (started && scheduler != null && !scheduler.isShutdown()) {
            return;
        }
        started = true;
        scheduler = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "hesabudeskpro-trial-balance");
            t.setDaemon(true);
            return t;
        });
        scheduler.scheduleAtFixedRate(() -> {
            try {
                runIfDue(LocalDate.now());
            } catch (Exception e) {
                LOG.log(Level.WARNING, "Monthly trial-balance check failed", e);
            }
        }, 0, 6, TimeUnit.HOURS);
    }

    public synchronized void stop() {
        if (!started && scheduler == null) {
            return;
        }
        started = false;
        if (scheduler != null) {
            scheduler.shutdownNow();
            scheduler = null;
        }
    }
}
