package com.schaccs.service;

import com.schaccs.AuthenticatedTestSession;
import com.schaccs.config.CurrencyConfig;
import com.schaccs.enums.AccountType;
import com.schaccs.enums.TransactionType;
import com.schaccs.enums.UserRole;
import com.schaccs.model.finance.FinancialTransaction;
import com.schaccs.repository.PersistenceService;
import com.schaccs.service.audit.AuditService;
import com.schaccs.service.finance.TrialBalanceAlertService;
import com.schaccs.service.report.ReportService;
import com.schaccs.store.AuditStore;
import com.schaccs.store.LedgerStore;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Optional;
import java.util.UUID;
import java.util.prefs.Preferences;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TrialBalanceAlertServiceTest {

    private AuthenticatedTestSession session;
    private Preferences prefs;
    private TrialBalanceAlertService service;

    @BeforeEach
    void setUp() {
        PersistenceService.getInstance().clearAll();
        LedgerStore.getInstance().clear();
        session = AuthenticatedTestSession.as("Test Admin", UserRole.ADMIN);
        prefs = Preferences.userRoot().node("/com/schaccs/alerts-test-" + UUID.randomUUID());
        service = new TrialBalanceAlertService(new ReportService(), prefs, new AuditService());
    }

    @AfterEach
    void tearDown() throws Exception {
        LedgerStore.getInstance().clear();
        if (session != null) {
            session.close();
        }
        PersistenceService.getInstance().clearAll();
        if (prefs != null) {
            prefs.removeNode();
        }
    }

    @Test
    void checkRunsOncePerMonthAndRecordsAudit() {
        Optional<TrialBalanceAlertService.AlertResult> first = service.runIfDue(LocalDate.of(2026, 6, 15));
        assertTrue(first.isPresent());
        assertTrue(first.get().balanced());
        assertEquals("2026-06", first.get().month());

        // Same month must not run again.
        assertTrue(service.runIfDue(LocalDate.of(2026, 6, 28)).isEmpty());

        // Next month runs again.
        Optional<TrialBalanceAlertService.AlertResult> next = service.runIfDue(LocalDate.of(2026, 7, 1));
        assertTrue(next.isPresent());
        assertEquals("2026-07", next.get().month());
        assertTrue(service.activeAlert(LocalDate.of(2026, 7, 2)).isEmpty());
        assertTrue(AuditStore.getInstance().getEntries().stream()
                .anyMatch(a -> "TRIAL_BALANCE_OK".equals(a.getActionType())));
    }

    @Test
    void startAfterStopIsSafe() {
        service.start();
        service.stop();
        // A second start must create a fresh scheduler instead of using the terminated one.
        service.start();
        service.stop();
    }

    @Test
    void unbalancedLedgerRaisesMonthlyAlert() {
        FinancialTransaction tx = new FinancialTransaction();
        tx.setDate(LocalDate.of(2026, 6, 1));
        tx.setType(TransactionType.FEE_RECEIPT);
        tx.setAccountType(AccountType.CASH_AT_BANK);
        tx.setReference("UNBAL-1");
        tx.setDescription("Deliberately unbalanced line");
        tx.setDebit(CurrencyConfig.money(new BigDecimal("100")));
        tx.setCredit(CurrencyConfig.zero());
        LedgerStore.getInstance().addTransaction(tx);

        Optional<TrialBalanceAlertService.AlertResult> result =
                service.runIfDue(LocalDate.of(2026, 6, 15));
        assertTrue(result.isPresent());
        assertFalse(result.get().balanced());
        assertTrue(result.get().message().toLowerCase().contains("out of balance"));
        assertTrue(result.get().message().contains("June 2026"));

        Optional<TrialBalanceAlertService.AlertResult> alert =
                service.activeAlert(LocalDate.of(2026, 6, 20));
        assertTrue(alert.isPresent());
        assertEquals("2026-06", alert.get().month());
        assertTrue(AuditStore.getInstance().getEntries().stream()
                .anyMatch(a -> "TRIAL_BALANCE_ALERT".equals(a.getActionType())));

        // The alert does not carry into the next month until that month is checked.
        assertTrue(service.activeAlert(LocalDate.of(2026, 7, 1)).isEmpty());
    }
}
