package com.schaccs.repository.migration;

import com.schaccs.config.CurrencyConfig;
import com.schaccs.repository.Database;
import com.schaccs.repository.PersistenceService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;

class MigrationV36DeduplicateReceiptLinesTest {

    @BeforeEach
    void setUp() {
        PersistenceService.getInstance().clearAll();
    }

    @AfterEach
    void tearDown() {
        PersistenceService.getInstance().clearAll();
        Database.getInstance().close();
    }

    @Test
    void removesCompleteRepeatsOfALineSet() throws Exception {
        String receiptId = UUID.randomUUID().toString();
        try (Connection conn = Database.getInstance().getConnection()) {
            insertReceipt(conn, receiptId, "3000.00");
            for (int copy = 0; copy < 3; copy++) {
                insertLine(conn, receiptId, "TUITION", "Tuition", "2000.00");
                insertLine(conn, receiptId, "BOARD", "Boarding", "1000.00");
            }

            new MigrationV36DeduplicateReceiptLines().apply(conn);

            assertEquals(2, countLines(conn, receiptId));
        }
    }

    @Test
    void keepsLegitimateIdenticalLinesWhenTheyAddUp() {
        List<MigrationV36DeduplicateReceiptLines.LineRow> lines = List.of(
                line("TUITION", "2000.00"),
                line("TUITION", "2000.00"));

        assertEquals(-1, MigrationV36DeduplicateReceiptLines.originalBlockLength(
                lines, new BigDecimal("4000.00")));
    }

    @Test
    void detectsTheOriginalBlockInsideRepeatedCopies() {
        List<MigrationV36DeduplicateReceiptLines.LineRow> lines = List.of(
                line("TUITION", "2000.00"),
                line("BOARD", "1000.00"),
                line("TUITION", "2000.00"),
                line("BOARD", "1000.00"),
                line("TUITION", "2000.00"),
                line("BOARD", "1000.00"));

        assertEquals(2, MigrationV36DeduplicateReceiptLines.originalBlockLength(
                lines, new BigDecimal("3000.00")));
    }

    private static MigrationV36DeduplicateReceiptLines.LineRow line(String code, String amount) {
        return new MigrationV36DeduplicateReceiptLines.LineRow(0, UUID.randomUUID().toString(),
                code, code, CurrencyConfig.money(amount), CurrencyConfig.zero());
    }

    private void insertReceipt(Connection conn, String id, String amount) throws Exception {
        try (PreparedStatement ps = conn.prepareStatement(
                "INSERT INTO receipts (id, receipt_number, date, student_id, admission_number, "
                        + "student_name, class_label, amount, payment_mode, reversed) "
                        + "VALUES (?,?,?,?,?,?,?,?,?,?)")) {
            ps.setString(1, id);
            ps.setLong(2, System.nanoTime());
            ps.setString(3, "2026-01-01");
            ps.setString(4, "student-1");
            ps.setString(5, "ADM-1");
            ps.setString(6, "Test Student");
            ps.setString(7, "Form 2");
            ps.setString(8, amount);
            ps.setString(9, "CASH");
            ps.setInt(10, 0);
            ps.executeUpdate();
        }
    }

    private void insertLine(Connection conn, String receiptId, String code, String name, String amount)
            throws Exception {
        try (PreparedStatement ps = conn.prepareStatement(
                "INSERT INTO receipt_lines (id, receipt_id, votehead_code, votehead_name, amount, outstanding_before) "
                        + "VALUES (?,?,?,?,?,?)")) {
            ps.setString(1, UUID.randomUUID().toString());
            ps.setString(2, receiptId);
            ps.setString(3, code);
            ps.setString(4, name);
            ps.setString(5, amount);
            ps.setString(6, "0.00");
            ps.executeUpdate();
        }
    }

    private int countLines(Connection conn, String receiptId) throws Exception {
        try (PreparedStatement ps = conn.prepareStatement(
                "SELECT COUNT(*) FROM receipt_lines WHERE receipt_id = ?")) {
            ps.setString(1, receiptId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getInt(1) : -1;
            }
        }
    }
}
