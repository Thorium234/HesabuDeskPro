package com.schaccs.util;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class CredentialCryptoTest {

    @Test
    void decryptRejectsInvalidCiphertext() {
        assertThrows(IllegalArgumentException.class, () -> CredentialCrypto.decrypt("not-valid-ciphertext"));
    }

    @Test
    void encryptThenDecryptRoundTrips() {
        String secret = "p@ssw0rd-with-ünïcode-✓";
        String ciphertext = CredentialCrypto.encrypt(secret);

        assertNotEquals(secret, ciphertext, "credential must not be stored in plaintext");
        assertEquals(secret, CredentialCrypto.decrypt(ciphertext));
    }

    @Test
    void decryptsAfterKeyCacheIsCleared() {
        // Simulates a restart: the persisted key (or configured master key)
        // must decrypt ciphertext produced before the cache was dropped.
        String ciphertext = CredentialCrypto.encrypt("restart-me");
        CredentialCrypto.clearCachedKeyForTests();

        assertEquals("restart-me", CredentialCrypto.decrypt(ciphertext));
    }
}
