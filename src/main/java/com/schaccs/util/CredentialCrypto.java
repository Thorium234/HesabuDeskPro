package com.schaccs.util;

import com.schaccs.repository.Database;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.crypto.Cipher;
import javax.crypto.SecretKey;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.PBEKeySpec;
import javax.crypto.spec.SecretKeySpec;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.Set;

/**
 * AES-GCM encryption for locally stored connection credentials.
 *
 * <p>The key is derived once per process and cached. Key material is taken
 * from, in order: the {@code SCHACCS_MASTER_KEY} environment variable, the
 * matching system property, or a randomly generated key persisted in the
 * application data directory. The persisted fallback lets credentials survive
 * a restart on the same machine without forcing every school to configure an
 * environment variable, while a configured master key remains the portable
 * option (for example, when restoring a database onto new hardware).
 */
public final class CredentialCrypto {

    private static final Logger LOG = LoggerFactory.getLogger(CredentialCrypto.class);
    private static final String ALGORITHM = "AES/GCM/NoPadding";
    private static final int GCM_TAG_LENGTH = 128;
    private static final int IV_LENGTH = 12;
    private static final int ITERATIONS = 100_000;
    private static final String MASTER_KEY_ENV = "SCHACCS_MASTER_KEY";
    private static final String LOCAL_KEY_FILE = "credential.key";
    // Kept at this value so credentials encrypted by earlier releases remain
    // readable for installations that already configure SCHACCS_MASTER_KEY.
    // This is a public, non-secret diversity salt baked into the JAR, not a
    // confidentiality secret: the real key material comes from
    // SCHACCS_MASTER_KEY or the owner-only credential.key file.
    private static final byte[] KEY_SALT = "Schaccs!DB2024#Secret".getBytes(StandardCharsets.UTF_8);

    private static final Object KEY_LOCK = new Object();
    private static volatile SecretKey cachedKey;

    private CredentialCrypto() {}

    private static SecretKey deriveKey() throws Exception {
        SecretKey key = cachedKey;
        if (key != null) {
            return key;
        }
        synchronized (KEY_LOCK) {
            if (cachedKey == null) {
                cachedKey = deriveKeyUncached();
            }
            return cachedKey;
        }
    }

    private static SecretKey deriveKeyUncached() throws Exception {
        String material = resolveMasterKey();
        PBEKeySpec spec = new PBEKeySpec(
                material.toCharArray(),
                KEY_SALT,
                ITERATIONS,
                256);
        SecretKeyFactory factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256");
        byte[] keyBytes = factory.generateSecret(spec).getEncoded();
        return new SecretKeySpec(keyBytes, "AES");
    }

    private static String resolveMasterKey() throws IOException {
        String configured = System.getenv(MASTER_KEY_ENV);
        if (configured == null || configured.isBlank()) {
            configured = System.getProperty(MASTER_KEY_ENV);
        }
        if (configured != null && !configured.isBlank()) {
            return configured;
        }
        return loadOrCreateLocalKey();
    }

    /**
     * Reads the per-installation key, creating it on first use. The file is
     * readable only by the current user where the filesystem supports POSIX
     * permissions.
     */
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
            LOG.info("Created local credential key at " + keyFile
                    + ". Set SCHACCS_MASTER_KEY to use a portable key instead.");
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
            Set<PosixFilePermission> ownerOnly =
                    PosixFilePermissions.fromString("rw-------");
            Files.setPosixFilePermissions(keyFile, ownerOnly);
        } catch (UnsupportedOperationException | IOException e) {
            // Windows and some filesystems have no POSIX permissions; the file
            // still inherits the user profile's ACLs.
            LOG.debug("Could not restrict credential key permissions: " + e.getMessage());
        }
    }

    private static String generateRandomKey() {
        byte[] keyBytes = new byte[32];
        new SecureRandom().nextBytes(keyBytes);
        return Base64.getEncoder().encodeToString(keyBytes);
    }

    public static String encrypt(String plaintext) {
        if (plaintext == null || plaintext.isEmpty()) return "";
        try {
            SecretKey key = deriveKey();
            Cipher cipher = Cipher.getInstance(ALGORITHM);
            byte[] iv = new byte[IV_LENGTH];
            SecureRandom.getInstanceStrong().nextBytes(iv);
            GCMParameterSpec spec = new GCMParameterSpec(GCM_TAG_LENGTH, iv);
            cipher.init(Cipher.ENCRYPT_MODE, key, spec);
            byte[] ciphertext = cipher.doFinal(plaintext.getBytes(StandardCharsets.UTF_8));
            byte[] combined = new byte[IV_LENGTH + ciphertext.length];
            System.arraycopy(iv, 0, combined, 0, IV_LENGTH);
            System.arraycopy(ciphertext, 0, combined, IV_LENGTH, ciphertext.length);
            return Base64.getEncoder().encodeToString(combined);
        } catch (Exception e) {
            LOG.warn("Credential encryption failed", e);
            throw new IllegalStateException("Unable to encrypt credential", e);
        }
    }

    public static String decrypt(String encrypted) {
        if (encrypted == null || encrypted.isEmpty()) return "";
        try {
            SecretKey key = deriveKey();
            byte[] combined = Base64.getDecoder().decode(encrypted);
            if (combined.length < IV_LENGTH) {
                throw new IllegalArgumentException("Ciphertext is too short");
            }
            Cipher cipher = Cipher.getInstance(ALGORITHM);
            GCMParameterSpec spec = new GCMParameterSpec(GCM_TAG_LENGTH, combined, 0, IV_LENGTH);
            cipher.init(Cipher.DECRYPT_MODE, key, spec);
            byte[] plaintext = cipher.doFinal(combined, IV_LENGTH, combined.length - IV_LENGTH);
            return new String(plaintext, StandardCharsets.UTF_8);
        } catch (IllegalArgumentException e) {
            LOG.warn("Credential decryption failed due to invalid ciphertext", e);
            throw e;
        } catch (Exception e) {
            LOG.warn("Credential decryption failed", e);
            throw new IllegalStateException("Unable to decrypt credential", e);
        }
    }

    /** Test hook: forget the cached key so key selection can be re-exercised. */
    static void clearCachedKeyForTests() {
        synchronized (KEY_LOCK) {
            cachedKey = null;
        }
    }
}
