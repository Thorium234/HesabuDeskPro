package com.schaccs.service.setup;

import com.schaccs.config.AppConfig;
import com.schaccs.repository.Database;
import com.schaccs.repository.PersistenceService;
import com.schaccs.store.AccountStore;
import com.schaccs.store.AcademicCalendarStore;
import com.schaccs.store.AuditStore;
import com.schaccs.store.BankReconciliationStore;
import com.schaccs.store.BankStatementStore;
import com.schaccs.store.CapitationStore;
import com.schaccs.store.CleanDataStore;
import com.schaccs.store.EmployeeStore;
import com.schaccs.store.FeeStructureStore;
import com.schaccs.store.LedgerStore;
import com.schaccs.store.MidTermEnrollmentStore;
import com.schaccs.store.PayrollStore;
import com.schaccs.store.ProcurementStore;
import com.schaccs.store.ReceiptStore;
import com.schaccs.store.RecycleBinStore;
import com.schaccs.store.SchoolCustomStore;
import com.schaccs.store.StatutoryConfigStore;
import com.schaccs.store.StudentStore;
import com.schaccs.store.StatementImportStore;
import com.schaccs.store.StudentTermBalanceStore;
import com.schaccs.store.VoucherStore;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;

/**
 * System Purge &amp; Reset: wipes every application table (including school
 * settings, users, accounts, capitation, audit and any custom/sync tables) so
 * the database returns to a fresh-install state, then re-creates only the
 * minimal defaults needed to keep the app usable: the signed-in administrator
 * login (re-inserted with its existing password hash), the default chart of
 * accounts / fund sources and an open fiscal year for the current year.
 * Migration history and the schema version key are preserved.
 */
public final class SystemResetService {

    private static final String[] PRESERVED_TABLES = {"migration_history", "sqlite_sequence"};

    private SystemResetService() {}

    public static void reset() {
        com.schaccs.util.RoleGuard.requireAdministrator();
        Database db = Database.getInstance();
        PersistenceService psvc = PersistenceService.getInstance();

        try {
            SavedAdmin admin = captureAdmin(db.getConnection());

            Connection resetConn = db.getConnection();
            // PRAGMA foreign_keys is ignored inside a transaction, so switch it off
            // on the connection first, wipe every table in one transaction, then
            // switch it back on.
            try (Statement st = resetConn.createStatement()) {
                st.execute("PRAGMA foreign_keys=OFF");
            }
            try {
                db.inTransaction((Connection conn) -> {
                    List<String> tables = new ArrayList<>();
                    try (Statement st = conn.createStatement();
                         ResultSet rs = st.executeQuery(
                                 "SELECT name FROM sqlite_master WHERE type='table' AND name NOT LIKE 'sqlite_%'")) {
                        while (rs.next()) {
                            String name = rs.getString("name");
                            if (!isPreserved(name)) {
                                tables.add(name);
                            }
                        }
                    }
                    try (Statement st = conn.createStatement()) {
                        for (String table : tables) {
                            if ("meta".equalsIgnoreCase(table)) {
                                st.executeUpdate("DELETE FROM meta WHERE key <> 'schema_version'");
                            } else {
                                st.executeUpdate("DELETE FROM \"" + table.replace("\"", "\"\"") + "\"");
                            }
                        }
                    }
                });
            } finally {
                try (Statement st = resetConn.createStatement()) {
                    st.execute("PRAGMA foreign_keys=ON");
                }
            }

            try (Statement st = db.getConnection().createStatement()) {
                st.execute("VACUUM");
            }

            clearStores();
            AppConfig.getInstance().getSchoolProfile().resetToDefaults();
            if (admin != null) {
                restoreAdmin(db.getConnection(), admin);
            }

            AccountStore.getInstance().seedDefaultAccounts();
            psvc.saveAll();
            new com.schaccs.service.finance.FiscalYearService().ensureCurrentYearExists();

        } catch (SQLException e) {
            throw new RuntimeException("System reset failed: " + e.getMessage(), e);
        }
    }

    private static boolean isPreserved(String table) {
        for (String kept : PRESERVED_TABLES) {
            if (kept.equalsIgnoreCase(table)) {
                return true;
            }
        }
        return false;
    }

    private static void clearStores() {
        StudentStore.getInstance().clear();
        FeeStructureStore.getInstance().clear();
        ReceiptStore.getInstance().clear();
        LedgerStore.getInstance().clear();
        VoucherStore.getInstance().clear();
        AuditStore.getInstance().clear();
        BankReconciliationStore.getInstance().clear();
        BankStatementStore.getInstance().clear();
        SchoolCustomStore.getInstance().clear();
        AccountStore.getInstance().clear();
        AcademicCalendarStore.getInstance().clear();
        EmployeeStore.getInstance().clear();
        PayrollStore.getInstance().clear();
        StatutoryConfigStore.getInstance().clear();
        ProcurementStore.getInstance().clear();
        MidTermEnrollmentStore.getInstance().clear();
        RecycleBinStore.getInstance().clear();
        StudentTermBalanceStore.getInstance().clear();
        CleanDataStore.getInstance().clear();
        CapitationStore.getInstance().clear();
        StatementImportStore.getInstance().clear();
    }

    private record SavedAdmin(String username, String displayName, String role,
                              byte[] salt, byte[] hash, int iterations, String createdAt) {
    }

    /**
     * Captures the account to preserve across the wipe: the currently signed-in
     * user when present, otherwise the initial/first administrator.
     */
    private static SavedAdmin captureAdmin(Connection conn) {
        String current = AppConfig.getInstance().getCurrentUser();
        try (PreparedStatement ps = conn.prepareStatement("""
                SELECT username, display_name, role, password_salt, password_hash,
                       password_iterations, created_at
                FROM app_users
                ORDER BY CASE WHEN display_name = ? THEN 0 ELSE 1 END,
                         CASE WHEN role = 'ADMIN' THEN 0 ELSE 1 END,
                         CASE WHEN initial_admin = 1 THEN 0 ELSE 1 END,
                         id
                LIMIT 1""")) {
            ps.setString(1, current == null ? "" : current);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    return null;
                }
                return new SavedAdmin(rs.getString("username"), rs.getString("display_name"),
                        rs.getString("role"), rs.getBytes("password_salt"),
                        rs.getBytes("password_hash"), rs.getInt("password_iterations"),
                        rs.getString("created_at"));
            }
        } catch (SQLException e) {
            // No user table / no users yet: fresh install will show account setup.
            return null;
        }
    }

    private static void restoreAdmin(Connection conn, SavedAdmin admin) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement("""
                INSERT INTO app_users (username, display_name, role, password_salt, password_hash,
                    password_iterations, initial_admin, created_at, disabled, failed_attempts)
                VALUES (?,?,?,?,?,?,1,?,0,0)""")) {
            ps.setString(1, admin.username());
            ps.setString(2, admin.displayName());
            ps.setString(3, admin.role());
            ps.setBytes(4, admin.salt());
            ps.setBytes(5, admin.hash());
            ps.setInt(6, admin.iterations());
            ps.setString(7, admin.createdAt() != null ? admin.createdAt() : "CURRENT_TIMESTAMP");
            ps.executeUpdate();
        }
    }
}
