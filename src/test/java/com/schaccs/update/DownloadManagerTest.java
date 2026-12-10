package com.schaccs.update;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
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

    @Test
    void followsGithubStyleRedirectToTheInstaller() throws Exception {
        byte[] payload = "downloaded-installer".getBytes(StandardCharsets.UTF_8);
        Path expected = tempDir.resolve("expected-installer.exe");
        Files.write(expected, payload);
        String sha256 = DownloadManager.sha256(expected);

        HttpServer server = HttpServer.create(
                new InetSocketAddress("127.0.0.1", 0), 0);
        int port = server.getAddress().getPort();
        server.createContext("/releases/download/asset.exe", exchange -> {
            exchange.getResponseHeaders().add(
                    "Location", "http://127.0.0.1:" + port + "/storage/asset.exe");
            exchange.sendResponseHeaders(302, -1);
            exchange.close();
        });
        server.createContext("/storage/asset.exe", exchange -> {
            exchange.sendResponseHeaders(200, payload.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(payload);
            }
        });
        server.start();
        try {
            Path downloaded = new DownloadManager().downloadInstaller(
                    "http://127.0.0.1:" + port + "/releases/download/asset.exe",
                    payload.length, sha256, progress -> { })
                    .get(15, TimeUnit.SECONDS);
            try {
                assertArrayEquals(payload, Files.readAllBytes(downloaded));
            } finally {
                Files.deleteIfExists(downloaded);
            }
        } finally {
            server.stop(0);
        }
    }
}
