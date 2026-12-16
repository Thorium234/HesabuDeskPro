package com.schaccs.repository.migration;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;

/**
 * Cleans mojibake already stored in the database: replaces double-encoded
 * UTF-8 sequences (em/en dash, quotes, bullet, accented characters, NBSP)
 * with their correct UTF-8 characters across every TEXT column of every
 * application table. Safe to run repeatedly (idempotent).
 */
public final class MigrationV44CleanStoredMojibake implements SchemaMigration {

    private static final String[][] REPLACEMENTS = {
            {"\u00e2\u20ac\u201d", "\u2014"},   // â€” -> —
            {"\u00e2\u20ac\u201c", "\u2013"},   // â€“ -> –
            {"\u00e2\u20ac\u2122", "\u2019"},   // â€™ -> ’
            {"\u00e2\u20ac\u0153", "\u201c"},   // â€œ -> “
            {"\u00e2\u20ac\u009d", "\u201d"},   // â€? -> ”
            {"\u00e2\u20ac\u00a2", "\u2022"},   // â€¢ -> •
            {"\u00e2\u20ac\u00a6", "\u2026"},   // â€¦ -> …
            {"\u00c3\u00a9", "\u00e9"},         // Ã© -> é
            {"\u00c3\u00a8", "\u00e8"},         // Ã¨ -> è
            {"\u00c3\u00a1", "\u00e1"},         // Ã¡ -> á
            {"\u00c3 ", "\u00e0"},              // Ã  -> à
            {"\u00c2\u00a7", "\u00a7"},         // Â§ -> §
            {"\u00c2\u00b7", "\u00b7"},         // Â· -> ·
            {"\u00c2\u00a0", " "},              // Â  -> space
    };

    @Override
    public int version() {
        return 44;
    }

    @Override
    public String description() {
        return "Clean stored mojibake text in existing database rows";
    }

    @Override
    public void apply(Connection connection) throws SQLException {
        List<String> tables = new ArrayList<>();
        try (Statement st = connection.createStatement();
             ResultSet rs = st.executeQuery(
                     "SELECT name FROM sqlite_master WHERE type='table' AND name NOT LIKE 'sqlite_%'")) {
            while (rs.next()) {
                tables.add(rs.getString("name"));
            }
        }
        for (String table : tables) {
            if ("migration_history".equalsIgnoreCase(table)) {
                continue;
            }
            List<String> textColumns = new ArrayList<>();
            try (Statement st = connection.createStatement();
                 ResultSet rs = st.executeQuery("PRAGMA table_info(\"" + table.replace("\"", "\"\"") + "\")")) {
                while (rs.next()) {
                    String type = rs.getString("type");
                    if (type != null && type.toUpperCase().contains("TEXT")) {
                        textColumns.add(rs.getString("name"));
                    }
                }
            }
            if (textColumns.isEmpty()) {
                continue;
            }
            String quotedTable = "\"" + table.replace("\"", "\"\"") + "\"";
            for (String column : textColumns) {
                String quotedCol = "\"" + column.replace("\"", "\"\"") + "\"";
                for (String[] pair : REPLACEMENTS) {
                    String sql = "UPDATE " + quotedTable + " SET " + quotedCol
                            + " = REPLACE(" + quotedCol + ", ?, ?) WHERE " + quotedCol + " LIKE ?";
                    try (PreparedStatement ps = connection.prepareStatement(sql)) {
                        ps.setString(1, pair[0]);
                        ps.setString(2, pair[1]);
                        ps.setString(3, "%" + pair[0] + "%");
                        ps.executeUpdate();
                    }
                }
            }
        }
    }
}
