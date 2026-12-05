package com.schaccs.repository.migration;

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;

public final class MigrationV33UserAccounts implements SchemaMigration {

    @Override
    public int version() {
        return 33;
    }

    @Override
    public String description() {
        return "Create local user accounts for authenticated application access";
    }

    @Override
    public void apply(Connection connection) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute("""
                    CREATE TABLE IF NOT EXISTS app_users (
                        id INTEGER PRIMARY KEY AUTOINCREMENT,
                        username TEXT NOT NULL COLLATE NOCASE UNIQUE,
                        display_name TEXT NOT NULL,
                        role TEXT NOT NULL CHECK (role IN ('PRINCIPAL', 'BURSAR', 'CLERK', 'ADMIN', 'VIEWER')),
                        password_salt BLOB NOT NULL,
                        password_hash BLOB NOT NULL,
                        password_iterations INTEGER NOT NULL CHECK (password_iterations >= 100000),
                        initial_admin INTEGER NOT NULL DEFAULT 0 CHECK (initial_admin IN (0, 1)),
                        created_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP
                    )
                    """);
            statement.execute("""
                    CREATE UNIQUE INDEX IF NOT EXISTS idx_app_users_single_initial_admin
                    ON app_users(initial_admin)
                    WHERE initial_admin = 1
                    """);
        }
    }
}
