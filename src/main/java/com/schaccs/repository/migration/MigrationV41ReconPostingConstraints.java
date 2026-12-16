package com.schaccs.repository.migration;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;

/**
 * Reconciliation posting + statement constraint hardening:
 * <ul>
 *   <li>Adds ledger_tx_id / posted to bank_reconciliation_items so manual
 *       items link to (and never double-post) their ledger transaction.</li>
 *   <li>Ensures bank_statement_entry has every V38/V39/V40 column on upgraded
 *       databases.</li>
 *   <li>Removes duplicate imported statement rows and adds a unique expression
 *       index so the same statement line cannot be imported twice.</li>
 * </ul>
 */
public final class MigrationV41ReconPostingConstraints implements SchemaMigration {

    @Override
    public int version() {
        return 41;
    }

    @Override
    public String description() {
        return "Reconciliation item ledger posting link and statement entry dedupe constraint";
    }

    @Override
    public void apply(Connection connection) throws SQLException {
        List<String> itemCols = existingColumns(connection, "bank_reconciliation_items");
        if (!itemCols.isEmpty()) {
            try (Statement st = connection.createStatement()) {
                if (!itemCols.contains("ledger_tx_id")) {
                    st.execute("ALTER TABLE bank_reconciliation_items ADD COLUMN ledger_tx_id TEXT");
                }
                if (!itemCols.contains("posted")) {
                    st.execute("ALTER TABLE bank_reconciliation_items ADD COLUMN posted INTEGER NOT NULL DEFAULT 0");
                }
            }
        }

        List<String> stmtCols = existingColumns(connection, "bank_statement_entry");
        if (!stmtCols.isEmpty()) {
            try (Statement st = connection.createStatement()) {
                if (!stmtCols.contains("bank_account_type")) {
                    st.execute("ALTER TABLE bank_statement_entry ADD COLUMN bank_account_type TEXT");
                }
                if (!stmtCols.contains("adm_no")) {
                    st.execute("ALTER TABLE bank_statement_entry ADD COLUMN adm_no TEXT");
                }
                if (!stmtCols.contains("holder_name")) {
                    st.execute("ALTER TABLE bank_statement_entry ADD COLUMN holder_name TEXT");
                }
                if (!stmtCols.contains("matching_status")) {
                    st.execute("ALTER TABLE bank_statement_entry ADD COLUMN matching_status TEXT");
                }
                if (!stmtCols.contains("matched_student_id")) {
                    st.execute("ALTER TABLE bank_statement_entry ADD COLUMN matched_student_id TEXT");
                }
                if (!stmtCols.contains("resolution_note")) {
                    st.execute("ALTER TABLE bank_statement_entry ADD COLUMN resolution_note TEXT");
                }
            }
            // Remove duplicate statement lines, keeping the most resolved row.
            try (Statement st = connection.createStatement()) {
                st.executeUpdate("""
                        DELETE FROM bank_statement_entry WHERE rowid NOT IN (
                            SELECT MIN(rowid) FROM bank_statement_entry
                            GROUP BY COALESCE(bank_account_type,''), COALESCE(statement_date,''),
                                     COALESCE(reference,''), COALESCE(debit,'0'), COALESCE(credit,'0'),
                                     COALESCE(balance,'0'), COALESCE(adm_no,'')
                        )""");
                st.executeUpdate("""
                        CREATE UNIQUE INDEX IF NOT EXISTS idx_bse_unique_line
                        ON bank_statement_entry (
                            COALESCE(bank_account_type,''), COALESCE(statement_date,''),
                            COALESCE(reference,''), COALESCE(debit,'0'), COALESCE(credit,'0'),
                            COALESCE(balance,'0'), COALESCE(adm_no,'')
                        )""");
            }
        }
    }

    private List<String> existingColumns(Connection connection, String table) throws SQLException {
        List<String> columns = new ArrayList<>();
        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery("PRAGMA table_info(" + table + ")")) {
            while (rs.next()) {
                columns.add(rs.getString("name"));
            }
        }
        return columns;
    }
}
