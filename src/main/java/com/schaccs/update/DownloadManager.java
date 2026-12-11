package com.schaccs.update;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.HexFormat;
import java.util.concurrent.CompletableFuture;
import java.util.function.DoubleConsumer;

public class DownloadManager {

    private static final Duration TIMEOUT = Duration.ofMinutes(10);

    private final HttpClient client;

    public DownloadManager() {
        this.client = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(15))
            // GitHub serves release assets with a 302 redirect to its asset
            // storage. HttpClient does not follow redirects by default, so
            // without this the download stops at the 302. NORMAL follows
            // redirects but still refuses an HTTPS-to-HTTP downgrade.
            .followRedirects(HttpClient.Redirect.NORMAL)
            .build();
    }

    public CompletableFuture<Path> downloadInstaller(
            String downloadUrl, long expectedSize, String expectedSha256,
            DoubleConsumer progressCallback) {
        HttpRequest request = HttpRequest.newBuilder()
            .uri(URI.create(downloadUrl))
            .timeout(TIMEOUT)
            .GET()
            .build();

        return client.sendAsync(request, HttpResponse.BodyHandlers.ofInputStream())
            .thenApply(response -> {
                if (response.statusCode() != 200) {
                    String location = response.headers()
                        .firstValue("Location")
                        .orElse("");
                    throw new RuntimeException(
                        "Download failed with HTTP " + response.statusCode()
                        + (location.isBlank() ? "" : " (redirect target: " + location + ")"));
                }
                long contentLength = response.headers()
                    .firstValueAsLong("Content-Length")
                    .orElse(expectedSize);

                Path tempFile = null;
                try {
                    tempFile = Files.createTempFile("HesabuDeskPro-Update-", ".exe");
                    try (InputStream in = response.body();
                         OutputStream out = Files.newOutputStream(tempFile)) {
                        byte[] buffer = new byte[8192];
                        long totalBytesRead = 0;
                        int bytesRead;
                        while ((bytesRead = in.read(buffer)) != -1) {
                            out.write(buffer, 0, bytesRead);
                            totalBytesRead += bytesRead;
                            if (contentLength > 0 && progressCallback != null) {
                                progressCallback.accept(
                                    (double) totalBytesRead / contentLength);
                            }
                        }
                    }
                    long actualSize = Files.size(tempFile);
                    if (expectedSize > 0 && actualSize != expectedSize) {
                        throw new RuntimeException(
                            "Downloaded file size mismatch: expected "
                            + expectedSize + " but got " + actualSize);
                    }
                    String expectedHash = expectedSha256 == null
                            ? "" : expectedSha256.replaceFirst("(?i)^sha256:", "").trim();
                    if (!expectedHash.matches("(?i)[0-9a-f]{64}")) {
                        throw new RuntimeException(
                                "This release does not provide a valid SHA-256 digest. The installer was not accepted.");
                    }
                    if (!verifyChecksum(tempFile, expectedHash)) {
                        throw new RuntimeException(
                                "Installer SHA-256 verification failed. The downloaded file was rejected.");
                    }
                    return tempFile;
                } catch (IOException | RuntimeException e) {
                    if (tempFile != null) {
                        try {
                            Files.deleteIfExists(tempFile);
                        } catch (IOException cleanupFailure) {
                            e.addSuppressed(cleanupFailure);
                        }
                    }
                    if (e instanceof RuntimeException runtimeException) {
                        throw runtimeException;
                    }
                    throw new RuntimeException("Failed to save or verify the downloaded installer", e);
                }
            });
    }

    public static String sha256(Path file) throws IOException {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            try (InputStream input = Files.newInputStream(file)) {
                byte[] buffer = new byte[8192];
                int bytesRead;
                while ((bytesRead = input.read(buffer)) != -1) {
                    md.update(buffer, 0, bytesRead);
                }
            }
            return HexFormat.of().formatHex(md.digest());
        } catch (NoSuchAlgorithmException e) {
            throw new RuntimeException("SHA-256 not available", e);
        }
    }

    public static boolean verifyChecksum(Path file, String expectedSha256)
            throws IOException {
        String expected = expectedSha256 == null ? ""
                : expectedSha256.replaceFirst("(?i)^sha256:", "").trim();
        String actual = sha256(file);
        // Compare as bytes in constant time so verification does not leak how
        // many leading characters matched.
        return java.security.MessageDigest.isEqual(
                actual.toLowerCase(java.util.Locale.ROOT)
                        .getBytes(java.nio.charset.StandardCharsets.US_ASCII),
                expected.toLowerCase(java.util.Locale.ROOT)
                        .getBytes(java.nio.charset.StandardCharsets.US_ASCII));
    }
}
