package com.schaccs.repository.migration;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;

/**
 * Account lockout and enable/disable support for local sign-in accounts.
 *
 * <p>Adds the columns needed to throttle brute-force attempts and to let an
 * administrator revoke an account without deleting its audit history.
 */
public final class MigrationV34AccountSecurity implements SchemaMigration {

    @Override
    public int version() {
        return 34;
    }

    @Override
    public String description() {
        return "Add account lockout and disabled flags to app_users";
    }

    @Override
    public void apply(Connection connection) throws SQLException {
        List<String> existing = existingColumns(connection, "app_users");
        try (Statement statement = connection.createStatement()) {
            if (!existing.contains("disabled")) {
                statement.execute("ALTER TABLE app_users ADD COLUMN disabled INTEGER NOT NULL DEFAULT 0");
            }
            if (!existing.contains("failed_attempts")) {
                statement.execute("ALTER TABLE app_users ADD COLUMN failed_attempts INTEGER NOT NULL DEFAULT 0");
            }
            if (!existing.contains("locked_until")) {
                statement.execute("ALTER TABLE app_users ADD COLUMN locked_until TEXT");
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
