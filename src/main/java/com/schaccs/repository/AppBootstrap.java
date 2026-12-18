package com.schaccs.repository;

import com.schaccs.service.Services;
import com.schaccs.service.school.AcademicCalendarService;
import com.schaccs.store.AccountStore;
import com.schaccs.store.LedgerStore;
import com.schaccs.util.DisasterRecoveryEngine;

import java.time.LocalDate;
import java.util.logging.Logger;

/**
 * Load persisted SQLite data without creating sample records. Runs the automatic
 * end-of-term transition only when an academic calendar has been configured.
 */
public final class AppBootstrap {

    private static final Logger LOG = Logger.getLogger(AppBootstrap.class.getName());

    private AppBootstrap() {
    }

    private static DisasterRecoveryEngine disasterRecoveryEngine;
    private static boolean initialized;

    public static synchronized void initialize() {
        if (initialized) {
            return;
        }
        Database.getInstance(); // ensure schema
        PersistenceService persistence = PersistenceService.getInstance();
        persistence.loadAll();
        AccountStore.getInstance().seedDefaultAccounts();
        try {
            new com.schaccs.service.finance.FiscalYearService().ensureCurrentYearExists();
        } catch (RuntimeException e) {
            LOG.warning("Could not ensure a current fiscal year: " + e.getMessage());
        }

        LedgerStore.ChainVerification chain = LedgerStore.getInstance().verifyChain();
        if (chain.valid()) {
            LOG.info("Ledger integrity check passed (" + chain.verifiedEntries()
                    + " entries sealed, " + chain.unsealedEntries() + " legacy unsealed)");
        } else {
            LOG.severe("Ledger integrity check FAILED: " + chain.message()
                    + ". The ledger may have been modified outside the application.");
        }
        if (!com.schaccs.util.IntegrityKey.isKeyed()) {
            LOG.severe("Ledger sealing is unavailable; new receipts and ledger rows "
                    + "will use the legacy unkeyed SHA-256 format. Set SCHACCS_INTEGRITY_KEY "
                    + "or protect the local integrity.key file.");
        }

        AcademicCalendarService calendar = Services.getInstance().academicCalendar();
        if (!calendar.getPeriods().isEmpty()) {
            // Apply ended-term transitions only against periods configured by the school.
            calendar.rolloverIfDue(LocalDate.now());
        }

        disasterRecoveryEngine = DisasterRecoveryEngine.getInstance();
        disasterRecoveryEngine.start();
        Services.getInstance().trialBalanceAlert().start();
        initialized = true;
    }

    public static synchronized void shutdown() {
        if (initialized) {
            Services.getInstance().trialBalanceAlert().stop();
            if (disasterRecoveryEngine != null) {
                disasterRecoveryEngine.onAppShutdown();
            }
            try {
                PersistenceService.getInstance().saveAll();
            } catch (Exception e) {
                LOG.warning("Could not save application data during shutdown: " + e.getMessage());
            }
            initialized = false;
        }
        Database.getInstance().close();
    }
}
