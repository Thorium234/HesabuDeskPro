package com.schaccs.update;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.logging.Logger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class GitHubApiClient {

    private static final Logger LOG = Logger.getLogger(GitHubApiClient.class.getName());
    private static final String API_URL =
        "https://api.github.com/repos/Thorium234/HesabuDeskPro/releases/latest";
    private static final Duration TIMEOUT = Duration.ofSeconds(15);
    private static final String CHECKSUMS_ASSET = "checksums.txt";
    private static final Pattern CHECKSUM_LINE =
        Pattern.compile("^\\s*([0-9a-fA-F]{64})\\s+\\*?(.+?)\\s*$");

    private final HttpClient client;

    public GitHubApiClient() {
        this.client = HttpClient.newBuilder()
            .connectTimeout(TIMEOUT)
            // Follow GitHub API redirects if the repository is renamed or the
            // API moves the request, while refusing HTTPS-to-HTTP downgrades.
            .followRedirects(HttpClient.Redirect.NORMAL)
            .build();
    }

    public CompletableFuture<GitHubRelease> fetchLatestRelease() {
        HttpRequest request = HttpRequest.newBuilder()
            .uri(URI.create(API_URL))
            .header("Accept", "application/vnd.github+json")
            .header("User-Agent", "HesabuDeskPro-App-Updater/1.0")
            .timeout(TIMEOUT)
            .GET()
            .build();

        return client.sendAsync(request, HttpResponse.BodyHandlers.ofString())
            .thenCompose(response -> {
                if (response.statusCode() == 404) {
                    throw new RuntimeException(
                        "Release not found (404). Check your internet connection.");
                }
                if (response.statusCode() == 401 || response.statusCode() == 403) {
                    throw new RuntimeException(
                        "Access denied (" + response.statusCode() + "). "
                        + "Rate limit exceeded or authentication required.");
                }
                if (response.statusCode() != 200) {
                    throw new RuntimeException(
                        "GitHub API returned " + response.statusCode());
                }
                return attachChecksums(parseRelease(response.body()));
            });
    }

    /**
     * GitHub release assets do not carry a SHA-256 digest. The release
     * workflow publishes one {@code checksums.txt} asset next to the
     * installer, so download it and copy each hash onto the matching asset
     * before the updater verifies the file.
     */
    private CompletableFuture<GitHubRelease> attachChecksums(GitHubRelease release) {
        if (release.assets().stream().allMatch(asset -> hasValidDigest(asset.digest()))) {
            return CompletableFuture.completedFuture(release);
        }

        GitHubRelease.Asset manifest = release.assets().stream()
            .filter(asset -> CHECKSUMS_ASSET.equalsIgnoreCase(asset.name()))
            .findFirst()
            .orElse(null);
        if (manifest == null || manifest.browserDownloadUrl().isBlank()) {
            return CompletableFuture.completedFuture(release);
        }

        HttpRequest request = HttpRequest.newBuilder()
            .uri(URI.create(manifest.browserDownloadUrl()))
            .header("User-Agent", "HesabuDeskPro-App-Updater/1.0")
            .timeout(TIMEOUT)
            .GET()
            .build();

        CompletionStage<GitHubRelease> lookup =
            client.sendAsync(request, HttpResponse.BodyHandlers.ofString())
                .thenApply(response -> {
                    if (response.statusCode() != 200) {
                        LOG.warning("Could not download checksums.txt: HTTP "
                                + response.statusCode());
                        return release;
                    }
                    return applyChecksums(release, response.body());
                });
        return lookup.toCompletableFuture().exceptionally(error -> {
            LOG.warning("Could not load update checksums: " + error.getMessage());
            return release;
        });
    }

    /**
     * Copies hashes from a {@code checksums.txt} manifest onto the assets with
     * the same file name. Existing valid asset digests win.
     */
    static GitHubRelease applyChecksums(GitHubRelease release, String manifest) {
        Map<String, String> hashes = parseChecksumManifest(manifest);
        if (hashes.isEmpty()) {
            return release;
        }
        List<GitHubRelease.Asset> resolved = new ArrayList<>();
        for (GitHubRelease.Asset asset : release.assets()) {
            String digest = asset.digest();
            if (!hasValidDigest(digest)) {
                digest = hashes.get(asset.name());
                if (digest == null) {
                    digest = hashes.get(asset.name().toLowerCase(Locale.ROOT));
                }
            }
            resolved.add(new GitHubRelease.Asset(
                    asset.name(), asset.size(), asset.browserDownloadUrl(),
                    digest == null ? "" : digest));
        }
        return new GitHubRelease(release.tagName(), release.name(), release.body(),
                release.prerelease(), release.createdAt(), resolved);
    }

    /**
     * Parses the {@code <sha256>  <filename>} format produced by the release
     * workflow (and by {@code sha256sum}). A UTF-8 BOM, CRLF line endings and
     * the optional {@code *} binary marker are accepted.
     */
    static Map<String, String> parseChecksumManifest(String manifest) {
        Map<String, String> hashes = new LinkedHashMap<>();
        if (manifest == null) {
            return hashes;
        }
        String text = manifest.replace("\uFEFF", "")
                .replace("\r\n", "\n").replace('\r', '\n');
        for (String line : text.split("\n")) {
            Matcher matcher = CHECKSUM_LINE.matcher(line);
            if (!matcher.matches()) {
                continue;
            }
            String hash = matcher.group(1).toLowerCase(Locale.ROOT);
            String fileName = matcher.group(2).trim();
            if (!fileName.isEmpty()) {
                hashes.put(fileName, hash);
                hashes.putIfAbsent(fileName.toLowerCase(Locale.ROOT), hash);
            }
        }
        return hashes;
    }

    private static boolean hasValidDigest(String digest) {
        return digest != null
                && digest.replaceFirst("(?i)^sha256:", "").trim()
                        .matches("(?i)[0-9a-f]{64}");
    }

    GitHubRelease parseRelease(String json) {
        try {
            String tagName = extractString(json, "tag_name");
            String name = extractString(json, "name");
            String body = extractString(json, "body");
            boolean prerelease = extractBoolean(json, "prerelease");
            Instant createdAt = Instant.parse(extractString(json, "created_at"));

            List<GitHubRelease.Asset> assets = new ArrayList<>();
            String assetsStr = extractRawArray(json, "assets");
            if (assetsStr != null) {
                List<String> objects = splitObjects(assetsStr);
                for (String obj : objects) {
                    String assetName = extractString(obj, "name");
                    long size = extractLong(obj, "size");
                    String url = extractString(obj, "browser_download_url");
                    String digest = extractString(obj, "digest");
                    if (!assetName.isEmpty()) {
                        assets.add(new GitHubRelease.Asset(assetName, size, url, digest));
                    }
                }
            }

            return new GitHubRelease(tagName, name, body, prerelease, createdAt, assets);
        } catch (Exception e) {
            throw new RuntimeException("Failed to parse GitHub release JSON", e);
        }
    }

    private String extractString(String json, String key) {
        Pattern p = Pattern.compile(
            "\"" + key + "\"\\s*:\\s*\"((?:[^\"\\\\]|\\\\.)*)\"");
        Matcher m = p.matcher(json);
        if (m.find()) {
            return m.group(1).replace("\\/", "/");
        }
        return "";
    }

    private boolean extractBoolean(String json, String key) {
        Pattern p = Pattern.compile(
            "\"" + key + "\"\\s*:\\s*(true|false)");
        Matcher m = p.matcher(json);
        return m.find() && Boolean.parseBoolean(m.group(1));
    }

    private long extractLong(String json, String key) {
        Pattern p = Pattern.compile(
            "\"" + key + "\"\\s*:\\s*(\\d+)");
        Matcher m = p.matcher(json);
        if (m.find()) {
            return Long.parseLong(m.group(1));
        }
        return 0;
    }

    private String extractRawArray(String json, String key) {
        Pattern keyPat = Pattern.compile("\"" + key + "\"\\s*:");
        Matcher m = keyPat.matcher(json);
        if (!m.find()) return null;

        int start = m.end();
        int depth = 0;
        int arrStart = -1;
        for (int i = start; i < json.length(); i++) {
            char c = json.charAt(i);
            if (c == '[') {
                if (depth == 0) arrStart = i;
                depth++;
            } else if (c == ']') {
                depth--;
                if (depth == 0 && arrStart >= 0) {
                    return json.substring(arrStart, i + 1);
                }
            }
        }
        return null;
    }

    private List<String> splitObjects(String array) {
        List<String> objects = new ArrayList<>();
        int depth = 0;
        int start = -1;
        for (int i = 0; i < array.length(); i++) {
            char c = array.charAt(i);
            if (c == '{') {
                if (depth == 0) start = i;
                depth++;
            } else if (c == '}') {
                depth--;
                if (depth == 0 && start >= 0) {
                    objects.add(array.substring(start, i + 1));
                    start = -1;
                }
            }
        }
        return objects;
    }
}
