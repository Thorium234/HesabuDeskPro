package com.schaccs.update;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import javafx.application.Platform;

public class UpdateService {

    private final GitHubApiClient apiClient;
    private final DownloadManager downloadManager;
    private final UpdateSettings settings;
    private final String currentVersion;

    public UpdateService(String currentVersion) {
        this.currentVersion = currentVersion;
        this.settings = new UpdateSettings();
        this.apiClient = new GitHubApiClient();
        this.downloadManager = new DownloadManager();
    }

    public UpdateSettings getSettings() {
        return settings;
    }

    public String getCurrentVersion() {
        return currentVersion;
    }

    private static final long RATE_LIMIT_MS = 24 * 60 * 60 * 1000; // 24 hours

    public void checkForUpdates(boolean userInitiated) {
        checkForUpdates(userInitiated, null);
    }

    public void checkForUpdates(boolean userInitiated, Consumer<String> resultCallback) {
        if (!userInitiated && !settings.isAutoCheckEnabled()) {
            return;
        }

        long now = System.currentTimeMillis();
        long lastCheck = settings.getLastCheckTime();
        if (!userInitiated && (now - lastCheck) < RATE_LIMIT_MS) {
            return;
        }

        settings.setLastCheckTime(now);

        apiClient.fetchLatestRelease().orTimeout(30, java.util.concurrent.TimeUnit.SECONDS).thenAccept(release -> {
            String tagVersion = release.tagName().replaceFirst("^v", "");
            String skipped = settings.getSkippedVersion();

            if (tagVersion.equals(skipped)) {
                if (resultCallback != null) resultCallback.accept("up-to-date");
                return;
            }

            if (VersionComparator.isNewer(currentVersion, tagVersion)) {
                if (release.prerelease() && !"prerelease".equals(settings.getChannel())) {
                    if (resultCallback != null) resultCallback.accept("up-to-date");
                    return;
                }
                if (resultCallback != null) resultCallback.accept("update-available");
                Platform.runLater(() -> showUpdateDialog(release));
            } else {
                if (resultCallback != null) resultCallback.accept("up-to-date");
            }
        }).exceptionally(ex -> {
            if (!userInitiated) {
                settings.setLastCheckTime(0);
            }
            if (userInitiated) {
                String msg = ex.getMessage();
                if (resultCallback != null) {
                    Platform.runLater(() -> resultCallback.accept(msg));
                } else {
                    Platform.runLater(() -> showError(msg));
                }
            }
            return null;
        });
    }

    private void showUpdateDialog(GitHubRelease release) {
        UpdateDialog dialog = new UpdateDialog(release, this, settings.isAutoDownloadEnabled());
        dialog.showAndWait();
    }

    private void showError(String message) {
        UpdateDialog.showError(message);
    }

    public CompletableFuture<Path> downloadUpdate(
            GitHubRelease.Asset asset, UpdateDialog dialog) {
        return downloadManager.downloadInstaller(
            asset.browserDownloadUrl(), asset.size(), asset.digest(), dialog::setProgress);
    }

    /**
     * Starts the silent installer and closes the application so its files can
     * be replaced. The installer restarts the new version when it finishes.
     *
     * <p>The app is not closed immediately: if the installer cannot start
     * (for example the Windows permission prompt is declined), the failure is
     * reported and the current version stays open instead of leaving the user
     * with nothing.
     *
     * @param failureHandler receives a user-facing failure message on the
     *                       JavaFX thread; may be {@code null}
     */
    public void installUpdate(Path installerPath, Consumer<String> failureHandler) {
        final Process process;
        try {
            process = InstallerLauncher.launch(installerPath);
        } catch (IOException e) {
            reportInstallFailure(failureHandler,
                    "Failed to launch installer: " + e.getMessage());
            return;
        }

        Thread watchdog = new Thread(() -> {
            try {
                // Give setup a moment to start or fail before closing the app.
                boolean exitedEarly = process.waitFor(
                        3, java.util.concurrent.TimeUnit.SECONDS);
                if (exitedEarly && process.exitValue() != 0) {
                    reportInstallFailure(failureHandler,
                            "The installer stopped with exit code "
                                    + process.exitValue()
                                    + ". Approve the Windows permission prompt and try again.");
                    return;
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            Platform.runLater(Platform::exit);
        }, "update-installer-watchdog");
        watchdog.setDaemon(true);
        watchdog.start();
    }

    public void installUpdate(Path installerPath) {
        installUpdate(installerPath, null);
    }

    private void reportInstallFailure(Consumer<String> failureHandler, String message) {
        if (failureHandler == null) {
            Platform.runLater(() -> showError(message));
        } else {
            Platform.runLater(() -> failureHandler.accept(message));
        }
    }
}
