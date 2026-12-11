package com.schaccs.service;

import com.schaccs.enums.PaymentMode;
import com.schaccs.model.receipt.Receipt;
import com.schaccs.model.receipt.ReceiptLine;
import com.schaccs.repository.Database;
import com.schaccs.repository.PersistenceService;
import com.schaccs.store.ReceiptStore;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Guards against the regression where loading a receipt regenerated its line
 * identifiers, so every later save appended another copy of every line.
 */
class ReceiptLinePersistenceTest {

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
    void reloadedReceiptLinesKeepTheirIdsAndDoNotMultiply() throws Exception {
        Receipt receipt = new Receipt();
        receipt.setReceiptNumber(90_001);
        receipt.setDate(LocalDate.now());
        receipt.setStudentId("student-1");
        receipt.setAdmissionNumber("ADM-1");
        receipt.setStudentName("Test Student");
        receipt.setClassLabel("Form 2");
        receipt.setAmount(new BigDecimal("3000.00"));
        receipt.setPaymentMode(PaymentMode.CASH);

        ReceiptLine tuition = new ReceiptLine("TUITION", "Tuition", new BigDecimal("2000.00"));
        ReceiptLine boarding = new ReceiptLine("BOARD", "Boarding", new BigDecimal("1000.00"));
        receipt.addLine(tuition);
        receipt.addLine(boarding);

        ReceiptStore.getInstance().add(receipt);
        PersistenceService.getInstance().saveAll();
        PersistenceService.getInstance().loadAll();

        Receipt loaded = ReceiptStore.getInstance().getReceipts().stream()
                .filter(r -> receipt.getId().equals(r.getId()))
                .findFirst()
                .orElseThrow();
        assertEquals(List.of(tuition.getId(), boarding.getId()),
                loaded.getLines().stream().map(ReceiptLine::getId).toList());

        PersistenceService.getInstance().saveAll();
        PersistenceService.getInstance().saveReceiptsOnly();

        assertEquals(2, storedLineCount(receipt.getId()));
    }

    private int storedLineCount(String receiptId) throws SQLException {
        try (Connection conn = Database.getInstance().getConnection();
             PreparedStatement ps = conn.prepareStatement(
                     "SELECT COUNT(*) FROM receipt_lines WHERE receipt_id = ?")) {
            ps.setString(1, receiptId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getInt(1) : -1;
            }
        }
    }
}
