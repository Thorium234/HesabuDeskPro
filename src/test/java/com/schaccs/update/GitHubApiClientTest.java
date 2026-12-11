package com.schaccs.update;

import static org.junit.jupiter.api.Assertions.*;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class GitHubApiClientTest {

    private final GitHubApiClient client = new GitHubApiClient();

    @Test
    @DisplayName("parseRelease with all fields present")
    void parseRelease_withAllFields() {
        String json = """
            {
                "tag_name": "v1.2.3",
                "name": "Release 1.2.3",
                "body": "Bug fixes and improvements",
                "prerelease": false,
                "created_at": "2025-06-15T10:00:00Z",
                "assets": [
                    {
                        "name": "HesabuDeskPro-Setup-1.2.3.exe",
                        "size": 104857600,
                        "browser_download_url": "https://github.com/Thorium234/HesabuDeskPro/releases/download/v1.2.3/HesabuDeskPro-Setup-1.2.3.exe",
                        "digest": "sha256:0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef"
                    },
                    {
                        "name": "HesabuDeskPro-1.2.3.msi",
                        "size": 104857600,
                        "browser_download_url": "https://github.com/Thorium234/HesabuDeskPro/releases/download/v1.2.3/HesabuDeskPro-1.2.3.msi",
                        "digest": "sha256:0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef"
                    }
                ]
            }
            """;

        GitHubRelease release = client.parseRelease(json);
        assertEquals("v1.2.3", release.tagName());
        assertEquals("Release 1.2.3", release.name());
        assertEquals("Bug fixes and improvements", release.body());
        assertFalse(release.prerelease());
        assertEquals(2, release.assets().size());
        assertEquals("HesabuDeskPro-Setup-1.2.3.exe", release.assets().get(0).name());
        assertEquals(104857600, release.assets().get(0).size());
        assertEquals(
                "sha256:0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef",
                release.assets().get(0).digest());
    }

    @Test
    @DisplayName("parseRelease with prerelease flag")
    void parseRelease_withPrerelease() {
        String json = """
            {
                "tag_name": "v2.0.0-beta",
                "name": "Beta 2.0.0",
                "body": "Beta release",
                "prerelease": true,
                "created_at": "2025-07-01T00:00:00Z",
                "assets": []
            }
            """;

        GitHubRelease release = client.parseRelease(json);
        assertTrue(release.prerelease());
        assertTrue(release.assets().isEmpty());
    }

    @Test
    @DisplayName("parseRelease with tag name without v prefix")
    void parseRelease_tagNameWithoutVPrefix() {
        String json = """
            {
                "tag_name": "1.0.0",
                "name": "",
                "body": "",
                "prerelease": false,
                "created_at": "2025-01-01T00:00:00Z",
                "assets": []
            }
            """;

        GitHubRelease release = client.parseRelease(json);
        assertEquals("1.0.0", release.tagName());
    }

    @Test
    @DisplayName("parseRelease with missing assets field")
    void parseRelease_noAssets() {
        String json = """
            {
                "tag_name": "v1.0.0",
                "name": "Initial Release",
                "body": "First stable release",
                "prerelease": false,
                "created_at": "2025-01-01T00:00:00Z"
            }
            """;

        GitHubRelease release = client.parseRelease(json);
        assertTrue(release.assets().isEmpty());
    }

    @Test
    @DisplayName("parseRelease throws on invalid JSON")
    void parseRelease_throwsOnInvalidJson() {
        assertThrows(RuntimeException.class,
            () -> client.parseRelease("not valid json"));
    }

    @Test
    @DisplayName("checksums.txt is applied to assets that have no GitHub digest")
    void applyChecksums_resolvesRealisticReleaseAssets() {
        String json = """
            {
                "tag_name": "v1.3.42",
                "name": "HesabuDeskPro 1.3.42",
                "body": "Fixes",
                "prerelease": false,
                "created_at": "2026-12-11T10:00:00Z",
                "assets": [
                    {
                        "name": "HesabuDeskPro_Setup_v1.3.42.exe",
                        "size": 104857600,
                        "browser_download_url": "https://github.com/Thorium234/HesabuDeskPro/releases/download/v1.3.42/HesabuDeskPro_Setup_v1.3.42.exe"
                    },
                    {
                        "name": "HesabuDeskPro-Portable-1.3.42.zip",
                        "size": 104857600,
                        "browser_download_url": "https://github.com/Thorium234/HesabuDeskPro/releases/download/v1.3.42/HesabuDeskPro-Portable-1.3.42.zip"
                    },
                    {
                        "name": "checksums.txt",
                        "size": 200,
                        "browser_download_url": "https://github.com/Thorium234/HesabuDeskPro/releases/download/v1.3.42/checksums.txt"
                    }
                ]
            }
            """;
        String manifest = "\uFEFF"
                + "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef"
                + "  HesabuDeskPro_Setup_v1.3.42.exe\r\n"
                + "fedcba9876543210fedcba9876543210fedcba9876543210fedcba9876543210"
                + " *HesabuDeskPro-Portable-1.3.42.zip\r\n"
                + "not-a-hash  ignored.txt\r\n";

        GitHubRelease release = GitHubApiClient.applyChecksums(
                client.parseRelease(json), manifest);

        assertEquals(
                "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef",
                release.assets().get(0).digest());
        assertEquals(
                "fedcba9876543210fedcba9876543210fedcba9876543210fedcba9876543210",
                release.assets().get(1).digest());
        assertEquals("", release.assets().get(2).digest());
    }

    @Test
    @DisplayName("an existing asset digest is not overwritten by the manifest")
    void applyChecksums_keepsExistingDigest() {
        GitHubRelease release = new GitHubRelease(
                "v1", "Release", "", false, java.time.Instant.EPOCH,
                java.util.List.of(new GitHubRelease.Asset(
                        "setup.exe", 10, "https://example.com/setup.exe",
                        "sha256:" + "a".repeat(64))));

        GitHubRelease resolved = GitHubApiClient.applyChecksums(
                release, "b".repeat(64) + "  setup.exe\n");

        assertEquals("sha256:" + "a".repeat(64),
                resolved.assets().get(0).digest());
    }

    @Test
    @DisplayName("a malformed or empty checksum manifest is ignored")
    void parseChecksumManifest_ignoresMalformedLines() {
        assertTrue(GitHubApiClient.parseChecksumManifest(null).isEmpty());
        assertTrue(GitHubApiClient.parseChecksumManifest("").isEmpty());
        assertTrue(GitHubApiClient.parseChecksumManifest(
                "not a checksum\n" + "a".repeat(63) + "  setup.exe\n").isEmpty());
    }
}
