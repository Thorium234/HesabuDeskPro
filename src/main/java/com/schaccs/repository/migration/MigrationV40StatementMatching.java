package com.schaccs.repository.migration;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;

/**
 * Statement matching workflow: adds adm_no, holder_name, matching_status,
 * matched_student_id and resolution_note to bank_statement_entry so unknown
 * admission numbers are imported, flagged as mismatched/unallocated and can be
 * manually assigned or ignored across restarts.
 */
public final class MigrationV40StatementMatching implements SchemaMigration {

    @Override
    public int version() {
        return 40;
    }

    @Override
    public String description() {
        return "Bank statement entry admission number and mismatched/unallocated status";
    }

    @Override
    public void apply(Connection connection) throws SQLException {
        List<String> columns = existingColumns(connection, "bank_statement_entry");
        if (columns.isEmpty()) {
            return;
        }
        try (Statement st = connection.createStatement()) {
            if (!columns.contains("adm_no")) {
                st.execute("ALTER TABLE bank_statement_entry ADD COLUMN adm_no TEXT");
            }
            if (!columns.contains("holder_name")) {
                st.execute("ALTER TABLE bank_statement_entry ADD COLUMN holder_name TEXT");
            }
            if (!columns.contains("matching_status")) {
                st.execute("ALTER TABLE bank_statement_entry ADD COLUMN matching_status TEXT");
            }
            if (!columns.contains("matched_student_id")) {
                st.execute("ALTER TABLE bank_statement_entry ADD COLUMN matched_student_id TEXT");
            }
            if (!columns.contains("resolution_note")) {
                st.execute("ALTER TABLE bank_statement_entry ADD COLUMN resolution_note TEXT");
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
