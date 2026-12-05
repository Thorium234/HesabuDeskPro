package com.schaccs.update;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DownloadManagerTest {

    @TempDir
    Path tempDir;

    @Test
    void verifiesExpectedSha256AndRejectsMismatches() throws IOException {
        Path installer = tempDir.resolve("installer.exe");
        Files.writeString(installer, "abc");
        String sha256 = "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad";

        assertTrue(DownloadManager.verifyChecksum(installer, sha256));
        assertTrue(DownloadManager.verifyChecksum(installer, sha256.toUpperCase()));
        assertFalse(DownloadManager.verifyChecksum(installer, "0".repeat(64)));
    }
}
