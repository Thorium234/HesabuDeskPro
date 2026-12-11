package com.schaccs.service.sms;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SmsGatewayClientTest {

    @Test
    void gatewayPasswordIsEncryptedBeforeStorage() {
        String stored = SmsGatewayClient.protectPassword("gateway-secret");

        assertTrue(stored.startsWith("enc:"));
        assertFalse(stored.contains("gateway-secret"));
        assertEquals("gateway-secret", SmsGatewayClient.revealPassword(stored));
    }

    @Test
    void legacyPlaintextPasswordStillWorks() {
        assertEquals("old-secret", SmsGatewayClient.revealPassword("old-secret"));
    }

    @Test
    void blankPasswordStaysBlank() {
        assertEquals("", SmsGatewayClient.protectPassword(null));
        assertEquals("", SmsGatewayClient.protectPassword("  "));
        assertEquals("", SmsGatewayClient.revealPassword(""));
    }
}
