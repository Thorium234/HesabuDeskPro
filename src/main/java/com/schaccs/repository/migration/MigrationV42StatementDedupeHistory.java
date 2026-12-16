package com.schaccs.repository.migration;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;

/**
 * Statement import dedupe + history:
 * <ul>
 *   <li>Creates {@code statement_imports} (unique file SHA-256 fingerprint) so
 *       the same statement file can never be imported twice.</li>
 *   <li>Adds {@code archived} and {@code receipted} flags to
 *       {@code bank_statement_entry} so processed rows leave the active import
 *       view but stay in Statement History for reference and dedupe.</li>
 * </ul>
 */
public final class MigrationV42StatementDedupeHistory implements SchemaMigration {

    @Override
    public int version() {
        return 42;
    }

    @Override
    public String description() {
        return "Statement import file fingerprint table and archived/receipted entry flags";
    }

    @Override
    public void apply(Connection connection) throws SQLException {
        try (Statement st = connection.createStatement()) {
            st.executeUpdate("""
                    CREATE TABLE IF NOT EXISTS statement_imports (
                        id TEXT PRIMARY KEY,
                        file_hash TEXT NOT NULL UNIQUE,
                        file_name TEXT,
                        bank_account_type TEXT,
                        imported_at TEXT,
                        imported_by TEXT,
                        line_count INTEGER NOT NULL DEFAULT 0,
                        total_credit TEXT NOT NULL DEFAULT '0.00',
                        total_debit TEXT NOT NULL DEFAULT '0.00'
                    )""");
        }
        List<String> cols = existingColumns(connection, "bank_statement_entry");
        if (!cols.isEmpty()) {
            try (Statement st = connection.createStatement()) {
                if (!cols.contains("archived")) {
                    st.execute("ALTER TABLE bank_statement_entry ADD COLUMN archived INTEGER NOT NULL DEFAULT 0");
                }
                if (!cols.contains("receipted")) {
                    st.execute("ALTER TABLE bank_statement_entry ADD COLUMN receipted INTEGER NOT NULL DEFAULT 0");
                }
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
