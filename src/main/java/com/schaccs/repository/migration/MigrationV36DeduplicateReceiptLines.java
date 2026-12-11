package com.schaccs.repository.migration;

import com.schaccs.config.CurrencyConfig;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;

/**
 * Removes receipt-line duplicates left behind by older builds.
 *
 * <p>Those builds reloaded receipt lines with freshly generated identifiers,
 * so every later save re-inserted a complete copy of each receipt's line set.
 * The duplication therefore appears as the original set repeated one or more
 * times. This migration keeps the first copy whose amounts add up to the
 * receipt total and deletes the rest, restoring both the printed receipt and
 * its verification hash.
 */
public final class MigrationV36DeduplicateReceiptLines implements SchemaMigration {

    @Override
    public int version() {
        return 36;
    }

    @Override
    public String description() {
        return "Remove duplicated receipt lines created by repeated saves";
    }

    @Override
    public void apply(Connection connection) throws SQLException {
        List<ReceiptRow> receipts = new ArrayList<>();
        try (Statement st = connection.createStatement();
             ResultSet rs = st.executeQuery("SELECT id, amount FROM receipts")) {
            while (rs.next()) {
                receipts.add(new ReceiptRow(rs.getString("id"), parseMoney(rs.getString("amount"))));
            }
        }

        for (ReceiptRow receipt : receipts) {
            List<LineRow> lines = loadLines(connection, receipt.id());
            if (lines.size() < 2) {
                continue;
            }
            int keep = originalBlockLength(lines, receipt.amount());
            if (keep <= 0 || keep >= lines.size()) {
                continue;
            }
            deleteLines(connection, lines.subList(keep, lines.size()));
        }
    }

    /**
     * Returns the length of the smallest leading block that repeats through the
     * whole list and sums to the receipt amount, or {@code -1} when the list is
     * not a whole-number repetition of the original lines.
     */
    static int originalBlockLength(List<LineRow> lines, BigDecimal receiptAmount) {
        int count = lines.size();
        if (receiptAmount == null || count < 2) {
            return -1;
        }
        for (int block = 1; block <= count / 2; block++) {
            if (count % block != 0) {
                continue;
            }
            BigDecimal blockTotal = CurrencyConfig.zero();
            for (int i = 0; i < block; i++) {
                blockTotal = blockTotal.add(lines.get(i).amount());
            }
            if (blockTotal.compareTo(CurrencyConfig.money(receiptAmount)) != 0) {
                continue;
            }
            boolean repeats = true;
            for (int i = block; i < count; i++) {
                if (!lines.get(i).sameContent(lines.get(i % block))) {
                    repeats = false;
                    break;
                }
            }
            if (repeats) {
                return block;
            }
        }
        return -1;
    }

    private List<LineRow> loadLines(Connection connection, String receiptId) throws SQLException {
        List<LineRow> lines = new ArrayList<>();
        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT rowid, id, votehead_code, votehead_name, amount, outstanding_before "
                        + "FROM receipt_lines WHERE receipt_id = ? ORDER BY rowid")) {
            ps.setString(1, receiptId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    lines.add(new LineRow(
                            rs.getLong("rowid"),
                            rs.getString("id"),
                            rs.getString("votehead_code"),
                            rs.getString("votehead_name"),
                            parseMoney(rs.getString("amount")),
                            parseMoney(rs.getString("outstanding_before"))));
                }
            }
        }
        return lines;
    }

    private void deleteLines(Connection connection, List<LineRow> duplicates) throws SQLException {
        if (duplicates.isEmpty()) {
            return;
        }
        try (PreparedStatement ps = connection.prepareStatement(
                "DELETE FROM receipt_lines WHERE rowid = ?")) {
            for (LineRow line : duplicates) {
                ps.setLong(1, line.rowid());
                ps.addBatch();
            }
            ps.executeBatch();
        }
    }

    private static BigDecimal parseMoney(String raw) {
        return raw == null || raw.isBlank() ? CurrencyConfig.zero() : CurrencyConfig.money(raw);
    }

    record ReceiptRow(String id, BigDecimal amount) {
    }

    record LineRow(long rowid, String id, String voteheadCode, String voteheadName,
                   BigDecimal amount, BigDecimal outstandingBefore) {

        boolean sameContent(LineRow other) {
            return equalsText(voteheadCode, other.voteheadCode)
                    && equalsText(voteheadName, other.voteheadName)
                    && amount.compareTo(other.amount) == 0
                    && outstandingBefore.compareTo(other.outstandingBefore) == 0;
        }

        private static boolean equalsText(String a, String b) {
            return a == null ? b == null : a.equals(b);
        }
    }
}
