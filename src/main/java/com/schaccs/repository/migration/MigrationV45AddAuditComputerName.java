package com.schaccs.repository.migration;

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;

public class MigrationV45AddAuditComputerName implements SchemaMigration {

    @Override
    public int version() {
        return 45;
    }

    @Override
    public String description() {
        return "Add computer_name column to audit_log for machine-level audit trail";
    }

    @Override
    public void apply(Connection connection) throws SQLException {
        try (Statement st = connection.createStatement()) {
            st.executeUpdate("ALTER TABLE audit_log ADD COLUMN computer_name TEXT DEFAULT ''");
        } catch (SQLException e) {
            // Column may already exist
        }
    }
}