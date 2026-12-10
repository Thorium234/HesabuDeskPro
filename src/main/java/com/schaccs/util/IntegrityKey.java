package com.schaccs.util;

import com.schaccs.repository.Database;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Set;

/**
 * Key material for tamper-evident records (receipt verification hashes and the
 * ledger hash chain).
 *
 * <p>Unlike the legacy unkeyed SHA-256 hashes, a keyed HMAC can only be
 * recomputed by this installation, so editing a receipt row directly in the
 * database no longer produces a valid hash. Key material is taken from, in
 * order: the {@code SCHACCS_INTEGRITY_KEY} environment variable, the matching
 * system property, or a randomly generated key persisted in the application
 * data directory.
 *
 * <p>When no key can be resolved the signer falls back to the historical
 * unkeyed {@code v2} format so older installations keep working; stored
 * {@code v3} hashes then simply fail verification.
 */
public final class IntegrityKey {

    private static final Logger LOG = LoggerFactory.getLogger(IntegrityKey.class);
    private static final String ENV = "SCHACCS_INTEGRITY_KEY";
    private static final String LOCAL_KEY_FILE = "integrity.key";
    private static final String HMAC_ALGORITHM = "HmacSHA256";
    private static final String KEYED_PREFIX = "v3:";
    private static final String UNKEYED_PREFIX = "v2:";

    private static final Object KEY_LOCK = new Object();
    private static volatile byte[] cachedKey;
    private static volatile boolean resolved;

    private IntegrityKey() {
    }

    /**
     * Signs a payload, returning either {@code v3:<hex hmac>} when a key is
     * available or {@code v2:<hex sha256>} otherwise.
     */
    public static String sign(String payload) {
        byte[] key = keyOrNull();
        if (key == null) {
            return UNKEYED_PREFIX + sha256(payload);
        }
        return KEYED_PREFIX + hmac(payload, key);
    }

    /**
     * Verifies a stored value produced by {@link #sign(String)}. Supports both
     * the keyed {@code v3} format and the legacy unkeyed {@code v2} format.
     */
    public static boolean verify(String payload, String stored) {
        if (stored == null || stored.isEmpty()) {
            return false;
        }
        if (stored.startsWith(KEYED_PREFIX)) {
            byte[] key = keyOrNull();
            if (key == null) {
                return false;
            }
            return constantTimeEquals(stored.substring(KEYED_PREFIX.length()),
                    hmac(payload, key));
        }
        if (stored.startsWith(UNKEYED_PREFIX)) {
            return constantTimeEquals(stored.substring(UNKEYED_PREFIX.length()),
                    sha256(payload));
        }
        return false;
    }

    /** True when a key is available, i.e. new records are keyed. */
    public static boolean isKeyed() {
        return keyOrNull() != null;
    }

    private static byte[] keyOrNull() {
        byte[] key = cachedKey;
        if (resolved) {
            return key;
        }
        synchronized (KEY_LOCK) {
            if (!resolved) {
                try {
                    cachedKey = resolveKey();
                } catch (Exception e) {
                    LOG.warn("Could not load integrity key; falling back to unkeyed hashes", e);
                    cachedKey = null;
                } finally {
                    resolved = true;
                }
            }
            return cachedKey;
        }
    }

    private static byte[] resolveKey() throws IOException {
        String configured = System.getenv(ENV);
        if (configured == null || configured.isBlank()) {
            configured = System.getProperty(ENV);
        }
        if (configured != null && !configured.isBlank()) {
            return configured.getBytes(StandardCharsets.UTF_8);
        }
        String stored = loadOrCreateLocalKey();
        try {
            return Base64.getDecoder().decode(stored);
        } catch (IllegalArgumentException e) {
            return stored.getBytes(StandardCharsets.UTF_8);
        }
    }

    private static String loadOrCreateLocalKey() throws IOException {
        Path keyFile = Database.getInstance().getDatabaseDirectory().resolve(LOCAL_KEY_FILE);

        String existing = readKey(keyFile);
        if (existing != null) {
            return existing;
        }

        Files.createDirectories(keyFile.getParent());
        String generated = generateRandomKey();
        try {
            Files.writeString(keyFile, generated, StandardCharsets.UTF_8,
                    StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
            restrictPermissions(keyFile);
            LOG.info("Created local integrity key at " + keyFile
                    + ". Set SCHACCS_INTEGRITY_KEY to use a portable key instead.");
            return generated;
        } catch (FileAlreadyExistsException race) {
            String raced = readKey(keyFile);
            if (raced != null) {
                return raced;
            }
            throw race;
        }
    }

    private static String readKey(Path keyFile) throws IOException {
        if (!Files.isRegularFile(keyFile)) {
            return null;
        }
        String value = Files.readString(keyFile, StandardCharsets.UTF_8).trim();
        return value.isBlank() ? null : value;
    }

    private static void restrictPermissions(Path keyFile) {
        try {
            Set<PosixFilePermission> ownerOnly = PosixFilePermissions.fromString("rw-------");
            Files.setPosixFilePermissions(keyFile, ownerOnly);
        } catch (UnsupportedOperationException | IOException e) {
            LOG.debug("Could not restrict integrity key permissions: " + e.getMessage());
        }
    }

    private static String generateRandomKey() {
        byte[] keyBytes = new byte[32];
        new SecureRandom().nextBytes(keyBytes);
        return Base64.getEncoder().encodeToString(keyBytes);
    }

    private static String hmac(String payload, byte[] key) {
        try {
            Mac mac = Mac.getInstance(HMAC_ALGORITHM);
            mac.init(new SecretKeySpec(key, HMAC_ALGORITHM));
            return HexFormat.of().formatHex(
                    mac.doFinal(payload.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException("HmacSHA256 is not available", e);
        }
    }

    private static String sha256(String raw) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(md.digest(raw.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is not available", e);
        }
    }

    private static boolean constantTimeEquals(String a, String b) {
        return MessageDigest.isEqual(
                a.getBytes(StandardCharsets.US_ASCII),
                b.getBytes(StandardCharsets.US_ASCII));
    }

    /** Test hook: forget the cached key so key selection can be re-exercised. */
    public static void clearCachedKeyForTests() {
        synchronized (KEY_LOCK) {
            cachedKey = null;
            resolved = false;
        }
    }
}
