package com.schaccs.repository.migration;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;

/**
 * Adds the bank account type to imported bank statement entries so every
 * statement line (and any receipt, charge or sweep raised from it) carries the
 * school bank account it belongs to and updates that account's cashbook.
 */
public final class MigrationV39BankStatementAccount implements SchemaMigration {

    @Override
    public int version() {
        return 39;
    }

    @Override
    public String description() {
        return "Bank statement entries carry the school bank account type";
    }

    @Override
    public void apply(Connection connection) throws SQLException {
        List<String> columns = existingColumns(connection, "bank_statement_entry");
        if (!columns.isEmpty() && !columns.contains("bank_account_type")) {
            try (Statement st = connection.createStatement()) {
                st.execute("ALTER TABLE bank_statement_entry ADD COLUMN bank_account_type TEXT");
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
