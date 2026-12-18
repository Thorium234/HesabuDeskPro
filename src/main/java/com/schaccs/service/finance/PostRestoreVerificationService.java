package com.schaccs.service.finance;

import com.schaccs.config.CurrencyConfig;
import com.schaccs.model.report.TrialBalanceRow;
import com.schaccs.repository.Database;
import com.schaccs.service.report.ReportService;
import com.schaccs.store.AccountStore;
import com.schaccs.store.AuditStore;
import com.schaccs.store.LedgerStore;
import com.schaccs.store.ReceiptStore;
import com.schaccs.store.StudentStore;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Runs a set of read-only checks after a database restore so the user can see
 * that the restored data is usable before continuing work.
 */
public class PostRestoreVerificationService {

    public record CheckResult(String name, boolean passed, String detail) {
    }

    public record VerificationReport(List<CheckResult> checks, boolean allPassed, String summary) {
        public long passedCount() {
            return checks.stream().filter(CheckResult::passed).count();
        }

        public long failedCount() {
            return checks.size() - passedCount();
        }
    }

    private static final List<String> REQUIRED_TABLES = List.of(
            "students", "receipts", "transactions", "ledger_entries",
            "audit_log", "accounts", "migration_history");

    public VerificationReport verify() {
        List<CheckResult> checks = new ArrayList<>();
        checks.add(checkSchema());
        checks.add(checkDatabaseIntegrity());
        checks.add(checkLedgerChain());
        checks.add(checkTrialBalance());
        checks.add(checkDataLoaded());

        long failed = checks.stream().filter(c -> !c.passed()).count();
        String summary = failed == 0
                ? "Restore verified: all " + checks.size() + " checks passed."
                : "Restore verification found " + failed + " problem(s). Review the failed checks before continuing.";
        return new VerificationReport(List.copyOf(checks), failed == 0, summary);
    }

    private CheckResult checkSchema() {
        try (Connection conn = Database.getInstance().getConnection();
             PreparedStatement ps = conn.prepareStatement(
                     "SELECT name FROM sqlite_master WHERE type = 'table'");
             ResultSet rs = ps.executeQuery()) {
            Set<String> tables = new HashSet<>();
            while (rs.next()) {
                tables.add(rs.getString(1));
            }
            List<String> missing = new ArrayList<>();
            for (String required : REQUIRED_TABLES) {
                if (!tables.contains(required)) {
                    missing.add(required);
                }
            }
            if (missing.isEmpty()) {
                return new CheckResult("Database schema", true,
                        "All required tables are present.");
            }
            return new CheckResult("Database schema", false,
                    "Missing tables: " + String.join(", ", missing));
        } catch (Exception e) {
            return new CheckResult("Database schema", false,
                    "Could not read database schema: " + e.getMessage());
        }
    }

    private CheckResult checkDatabaseIntegrity() {
        try (Connection conn = Database.getInstance().getConnection();
             PreparedStatement ps = conn.prepareStatement("PRAGMA integrity_check");
             ResultSet rs = ps.executeQuery()) {
            String result = rs.next() ? rs.getString(1) : "no result";
            boolean ok = "ok".equalsIgnoreCase(result);
            return new CheckResult("Database integrity", ok,
                    ok ? "SQLite integrity check passed." : "Integrity check failed: " + result);
        } catch (Exception e) {
            return new CheckResult("Database integrity", false,
                    "Integrity check could not run: " + e.getMessage());
        }
    }

    private CheckResult checkLedgerChain() {
        try {
            LedgerStore.ChainVerification chain = LedgerStore.getInstance().verifyChain();
            return new CheckResult("Ledger hash chain", chain.valid(),
                    chain.message());
        } catch (Exception e) {
            return new CheckResult("Ledger hash chain", false,
                    "Could not verify the ledger chain: " + e.getMessage());
        }
    }

    private CheckResult checkTrialBalance() {
        try {
            List<TrialBalanceRow> rows = new ReportService().trialBalance();
            BigDecimal debits = CurrencyConfig.zero();
            BigDecimal credits = CurrencyConfig.zero();
            for (TrialBalanceRow row : rows) {
                debits = debits.add(row.getDebit());
                credits = credits.add(row.getCredit());
            }
            boolean balanced = debits.compareTo(credits) == 0;
            String detail = balanced
                    ? "Debits equal credits (" + com.schaccs.util.CurrencyUtil.formatPlain(debits) + ")."
                    : "Out of balance: debits " + com.schaccs.util.CurrencyUtil.formatPlain(debits)
                    + " vs credits " + com.schaccs.util.CurrencyUtil.formatPlain(credits) + ".";
            return new CheckResult("Trial balance", balanced, detail);
        } catch (Exception e) {
            return new CheckResult("Trial balance", false,
                    "Could not compute the trial balance: " + e.getMessage());
        }
    }

    private CheckResult checkDataLoaded() {
        try {
            int students = StudentStore.getInstance().getStudents().size();
            int receipts = ReceiptStore.getInstance().getReceipts().size();
            int accounts = AccountStore.getInstance().getAccounts().size();
            int auditLogs = AuditStore.getInstance().getEntries().size();
            String detail = "Loaded " + students + " student(s), " + receipts + " receipt(s), "
                    + accounts + " account(s) and " + auditLogs + " audit log(s).";
            return new CheckResult("Data loaded", true, detail);
        } catch (Exception e) {
            return new CheckResult("Data loaded", false,
                    "Could not read restored data: " + e.getMessage());
        }
    }
}
