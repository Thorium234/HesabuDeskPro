package com.schaccs.service;

import com.schaccs.enums.PaymentMode;
import com.schaccs.model.receipt.Receipt;
import com.schaccs.model.receipt.ReceiptLine;
import com.schaccs.util.IntegrityKey;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.*;

/**
 * New receipts are signed with a keyed HMAC, so an attacker who edits the
 * SQLite row cannot simply recompute the old unkeyed SHA-256 value.
 */
class ReceiptKeyedIntegrityTest {

    private static Receipt receipt() {
        Receipt receipt = new Receipt();
        receipt.setReceiptNumber(91001);
        receipt.setDate(LocalDate.of(2026, 5, 20));
        receipt.setStudentId("student-1");
        receipt.setAmount(new BigDecimal("2500.00"));
        receipt.setPaymentMode(PaymentMode.MPESA);
        receipt.setBankReference("MPESA-REF");
        receipt.addLine(new ReceiptLine("TUITION", "Tuition", new BigDecimal("2500.00"), null));
        return receipt;
    }

    @Test
    void computedHashVerifiesAndUsesTheKeyedFormat() {
        Receipt receipt = receipt();
        receipt.computeVerificationHash();

        assertTrue(receipt.isVerified());
        assertTrue(receipt.getVerificationHash().startsWith("v3:"),
                "New receipts must use the keyed v3 MAC, got " + receipt.getVerificationHash());
        assertTrue(IntegrityKey.isKeyed());
    }

    @Test
    void tamperingWithAStoredFieldIsDetected() {
        Receipt receipt = receipt();
        receipt.computeVerificationHash();
        receipt.setAmount(new BigDecimal("1.00"));

        assertFalse(receipt.isVerified(), "Changing the receipt amount must break the MAC");
    }

    @Test
    void forgedHashValueIsRejected() {
        Receipt receipt = receipt();
        receipt.computeVerificationHash();
        receipt.setVerificationHash("v3:" + "0".repeat(64));

        assertFalse(receipt.isVerified(), "A fabricated MAC must not verify");
    }
}
