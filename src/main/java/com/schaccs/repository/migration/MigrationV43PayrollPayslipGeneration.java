package com.schaccs.repository.migration;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;

/**
 * Payroll payslip auto-generation: adds payslips_generated and
 * payslips_generated_at to payroll_runs so posting a run can issue one payslip
 * PDF per employee and the UI can show/retry payslip issuance.
 */
public final class MigrationV43PayrollPayslipGeneration implements SchemaMigration {

    @Override
    public int version() {
        return 43;
    }

    @Override
    public String description() {
        return "Payroll run payslip generation flags";
    }

    @Override
    public void apply(Connection connection) throws SQLException {
        List<String> columns = existingColumns(connection, "payroll_runs");
        if (columns.isEmpty()) {
            return;
        }
        try (Statement st = connection.createStatement()) {
            if (!columns.contains("payslips_generated")) {
                st.execute("ALTER TABLE payroll_runs ADD COLUMN payslips_generated INTEGER NOT NULL DEFAULT 0");
            }
            if (!columns.contains("payslips_generated_at")) {
                st.execute("ALTER TABLE payroll_runs ADD COLUMN payslips_generated_at TEXT");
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
