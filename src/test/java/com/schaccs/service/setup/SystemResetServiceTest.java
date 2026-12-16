package com.schaccs.service.setup;

import com.schaccs.AuthenticatedTestSession;
import com.schaccs.enums.UserRole;
import com.schaccs.repository.Database;
import com.schaccs.repository.PersistenceService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Regression: Purge &amp; Reset used to abort with
 * "[SQLITE_ERROR] no such table: academic_calender_periods" because it
 * referenced stale table names (academic_calendar_periods, deleted_students,
 * fee_structure_templates / _items). The reset must wipe the real schema end
 * to end â€” including student_term_balances and student_categories, which it
 * previously missed entirely.
 */
class SystemResetServiceTest {

    @AfterEach
    void tearDown() {
        PersistenceService.getInstance().clearAll();
        Database.getInstance().close();
    }

    @Test
    @DisplayName("Reset purges every real table, including renamed and previously missed ones")
    void resetPurgesRealSchema() throws Exception {
        Connection conn = Database.getInstance().getConnection();
        try (Statement st = conn.createStatement()) {
            st.execute("INSERT INTO academic_calendar (id, term, from_date, to_date, status) "
                    + "VALUES ('cal-1', 'TERM_1', '2026-01-01', '2026-04-30', 'ACTIVE')");
            st.execute("INSERT INTO recycle_bin (id, admission_number, name) "
                    + "VALUES ('rb-1', 'R/001', 'Deleted Student')");
            st.execute("INSERT INTO fee_templates (id, name) VALUES ('ft-1', 'Boarding Template')");
            st.execute("INSERT INTO fee_template_items (id, template_id, votehead_code, "
                    + "votehead_name, term, boarding_status, amount) "
                    + "VALUES ('fti-1', 'ft-1', 'TUITION', 'Tuition', 'TERM_1', 'BOARDING', '1000')");
        }

        assertDoesNotThrow(() -> {
            try (AuthenticatedTestSession ignored =
                         AuthenticatedTestSession.as("Reset Administrator", UserRole.ADMIN)) {
                SystemResetService.reset();
            }
        }, "Reset must not reference tables that do not exist");

        try (Statement st2 = Database.getInstance().getConnection().createStatement()) {
            assertEquals(0, count(st2, "academic_calendar"));
            assertEquals(0, count(st2, "recycle_bin"));
            assertEquals(0, count(st2, "fee_templates"));
            assertEquals(0, count(st2, "fee_template_items"));
            assertEquals(0, count(st2, "student_term_balances"));
            assertEquals(0, count(st2, "student_categories"));
        }
    }

    @Test
    @DisplayName("Reset wipes all data including settings/users/accounts/seed rows, keeps admin and fresh defaults")
    void resetWipesAllDataAndRecreatesDefaults() throws Exception {
        Connection conn = Database.getInstance().getConnection();
        try (Statement st = conn.createStatement()) {
            st.execute("INSERT INTO school_settings (id, school_name, academic_year) VALUES (1, 'Old School', 2026)");
            st.execute("INSERT INTO students (id, admission_number, name, status) VALUES ('s-1', 'ADM/1', 'Old Student', 'ACTIVE')");
            st.execute("INSERT INTO receipts (id, receipt_number, date, amount) VALUES ('r-1', 1, '2026-01-01', '100.00')");
            st.execute("INSERT INTO accounts (id, code, name, account_type) VALUES ('acc-old', 'OLD', 'Old Account', 'BANK_TUITION')");
            st.execute("INSERT INTO capitation_records (id, academic_year, expected_amount) VALUES ('cap-old', 2026, '500.00')");
            st.execute("INSERT INTO audit_log (id, timestamp, action_type, entity_type) VALUES ('a-1', '2026-01-01', 'TEST', 'X')");
            st.execute("INSERT INTO fund_sources (id, code, name) VALUES ('fs-old', 'OLD', 'Old Source')");
            st.execute("DELETE FROM app_users");
            st.execute("INSERT INTO app_users (username, display_name, role, password_salt, password_hash, "
                    + "password_iterations, initial_admin) VALUES ('admin1', 'Reset Administrator', 'ADMIN', "
                    + "X'0102', X'0304', 100000, 1)");
        }

        try (AuthenticatedTestSession ignored =
                     AuthenticatedTestSession.as("Reset Administrator", UserRole.ADMIN)) {
            SystemResetService.reset();
        }

        try (Statement st2 = Database.getInstance().getConnection().createStatement()) {
            // All old data gone
            assertEquals(0, count(st2, "students"));
            assertEquals(0, count(st2, "receipts"));
            assertEquals(0, count(st2, "capitation_records"));
            assertEquals(0, count(st2, "audit_log"));
            assertEquals(0, count(st2, "bank_statement_entry"));
            assertEquals(0, count(st2, "bank_reconciliation"));

            // Settings wiped and reset to defaults, not the old school
            try (ResultSet rs = st2.executeQuery("SELECT school_name, academic_year FROM school_settings WHERE id = 1")) {
                assertTrue(rs.next(), "Default settings row should be recreated");
                assertNotEquals("Old School", rs.getString("school_name"));
            }

            // Old account and fund source removed; fresh defaults seeded
            assertEquals(0, countWhere(st2, "accounts", "code = 'OLD'"));
            assertEquals(0, countWhere(st2, "fund_sources", "code = 'OLD'"));
            assertTrue(count(st2, "accounts") > 0, "Default chart of accounts must be re-seeded");
            assertTrue(count(st2, "fund_sources") > 0, "Default fund sources must be re-seeded");
            assertTrue(count(st2, "fiscal_years") > 0, "Current-year fiscal year must exist");

            // Admin login preserved so the app stays usable
            assertEquals(1, count(st2, "app_users"));
            try (ResultSet rs = st2.executeQuery("SELECT username, role, initial_admin FROM app_users")) {
                assertTrue(rs.next());
                assertEquals("admin1", rs.getString("username"));
                assertEquals("ADMIN", rs.getString("role"));
                assertEquals(1, rs.getInt("initial_admin"));
            }

            // Migration history and schema version preserved
            assertTrue(count(st2, "migration_history") > 0);
            try (ResultSet rs = st2.executeQuery("SELECT value FROM meta WHERE key = 'schema_version'")) {
                assertTrue(rs.next());
                assertNotNull(rs.getString("value"));
            }
        }
    }

    private static int countWhere(Statement st, String table, String where) throws Exception {
        try (ResultSet rs = st.executeQuery("SELECT COUNT(*) FROM " + table + " WHERE " + where)) {
            rs.next();
            return rs.getInt(1);
        }
    }

    private static int count(Statement st, String table) throws Exception {
        try (ResultSet rs = st.executeQuery("SELECT COUNT(*) FROM " + table)) {
            rs.next();
            return rs.getInt(1);
        }
    }
}
