package com.schaccs.repository.migration;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;

/**
 * Live School Accounts foundation:
 * <ul>
 *   <li>Creates {@code capitation_records} for government capitation expected
 *       vs received tracking per academic year, term and vote head.</li>
 *   <li>Adds {@code receipts.bank_account_type} so each student fee receipt
 *       records the school bank account the money landed in.</li>
 *   <li>Ensures existing chart-of-accounts rows carry an {@code account_type}
 *       (the ledger mapping used to compute live per-account balances).</li>
 * </ul>
 */
public final class MigrationV38SchoolAccountsLive implements SchemaMigration {

    @Override
    public int version() {
        return 38;
    }

    @Override
    public String description() {
        return "Live school accounts: capitation records, receipt bank-account link, ledger mapping";
    }

    @Override
    public void apply(Connection connection) throws SQLException {
        try (Statement st = connection.createStatement()) {
            st.executeUpdate("""
                    CREATE TABLE IF NOT EXISTS capitation_records (
                        id TEXT PRIMARY KEY,
                        academic_year INTEGER NOT NULL,
                        term TEXT,
                        votehead_code TEXT,
                        votehead_name TEXT,
                        expected_amount TEXT NOT NULL DEFAULT '0.00',
                        received_amount TEXT NOT NULL DEFAULT '0.00',
                        date_received TEXT,
                        bank_account_type TEXT,
                        reference TEXT,
                        notes TEXT,
                        created_at TEXT,
                        updated_at TEXT
                    )""");
        }

        List<String> receiptColumns = existingColumns(connection, "receipts");
        if (!receiptColumns.contains("bank_account_type")) {
            try (Statement st = connection.createStatement()) {
                st.execute("ALTER TABLE receipts ADD COLUMN bank_account_type TEXT");
            }
        }

        // Backfill the ledger mapping for legacy chart-of-accounts rows that
        // predate V35 or were created without an explicit account_type.
        try (Statement st = connection.createStatement();
             ResultSet rs = st.executeQuery(
                     "SELECT id, code FROM accounts WHERE account_type IS NULL OR account_type = ''")) {
            List<String[]> missing = new ArrayList<>();
            while (rs.next()) {
                missing.add(new String[]{rs.getString("id"), rs.getString("code")});
            }
            for (String[] row : missing) {
                String code = row[1];
                com.schaccs.enums.AccountType mapped = com.schaccs.enums.AccountType.fromCodeOrName(code);
                if (mapped != null) {
                    try (PreparedStatement ps = connection.prepareStatement(
                            "UPDATE accounts SET account_type = ? WHERE id = ?")) {
                        ps.setString(1, mapped.name());
                        ps.setString(2, row[0]);
                        ps.executeUpdate();
                    }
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
