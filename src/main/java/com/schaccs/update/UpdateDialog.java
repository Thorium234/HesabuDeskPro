package com.schaccs.update;

import com.schaccs.config.ThemeManager;
import javafx.animation.Animation;
import javafx.animation.FadeTransition;
import javafx.animation.Interpolator;
import javafx.animation.KeyFrame;
import javafx.animation.KeyValue;
import javafx.animation.ParallelTransition;
import javafx.animation.PauseTransition;
import javafx.animation.RotateTransition;
import javafx.animation.ScaleTransition;
import javafx.animation.Timeline;
import javafx.animation.TranslateTransition;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressBar;
import javafx.scene.control.ProgressIndicator;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.Tooltip;
import javafx.scene.effect.DropShadow;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.stage.Modality;
import javafx.stage.Stage;
import javafx.stage.StageStyle;
import javafx.util.Duration;

import java.nio.file.Path;
import java.util.Comparator;
import java.util.Locale;

/**
 * Friendly, animated update window.
 *
 * <p>The window moves through four clear states: available, downloading,
 * ready to install, and installing. Raw release notes are hidden behind a
 * "What's new" toggle so the main screen stays easy to read.
 */
public class UpdateDialog extends Dialog<ButtonType> {

    private static final Duration QUICK = Duration.millis(180);
    private static final Duration MEDIUM = Duration.millis(340);

    private final ProgressBar progressBar = new ProgressBar(0);
    private final Label phaseLabel = new Label();
    private final Label statusLabel = new Label();
    private final Label percentLabel = new Label();
    private final Label heroIcon = new Label("\u2191");
    private final StackPane heroBadge = new StackPane(heroIcon);
    private final ProgressIndicator spinner = new ProgressIndicator();
    private final Button downloadButton = new Button("Download update");
    private final Button installButton = new Button("Install & restart");
    private final Button laterButton = new Button("Remind me later");
    private final Button skipButton = new Button("Skip this version");
    private final Button notesToggle = new Button("What's new  \u25be");
    private final Label currentChip;
    private final Label newChip;
    private final Label arrowLabel = new Label("\u2192");
    private final VBox statusCard;
    private final VBox notesBox;
    private final VBox introContent;

    private Path downloadedFile;
    private boolean downloading;
    private boolean closed;

    private Timeline progressAnimation;
    private ScaleTransition pulseAnimation;
    private RotateTransition spinAnimation;
    private Animation notesAnimation;

    public UpdateDialog(GitHubRelease release, UpdateService service, boolean autoDownload) {
        com.schaccs.util.DialogTheme.apply(this);
        ThemeManager theme = ThemeManager.getInstance();
        String surface = theme.getColor("SURFACE");
        String card = theme.getColor("CARD");
        String text = theme.getColor("TEXT");
        String muted = theme.getColor("MUTED");
        String border = theme.getColor("BORDER");
        String primary = theme.getColor("PRIMARY");
        String accent = theme.getColor("ACCENT");
        String success = theme.getColor("SUCCESS");
        String secondaryBg = theme.getColor("SECONDARY_BG");

        String currentVersion = blankTo(service.getCurrentVersion(), "installed");
        String latestVersion = blankTo(release.tagName().replaceFirst("^v", ""), "new");

        // ----- Hero: icon, title, short friendly subtitle -----
        heroIcon.setStyle("-fx-font-size: 29px; -fx-font-weight: bold; -fx-text-fill: white;");
        heroBadge.setMinSize(66, 66);
        heroBadge.setPrefSize(66, 66);
        heroBadge.setMaxSize(66, 66);
        heroBadge.setStyle("-fx-background-color: linear-gradient(to bottom right, "
                + accent + ", " + primary + "); -fx-background-radius: 33;");
        heroBadge.setEffect(new DropShadow(18, Color.web(accent, 0.35)));

        spinner.setPrefSize(34, 34);
        spinner.setMaxSize(34, 34);
        spinner.setStyle("-fx-progress-color: white;");
        spinner.setVisible(false);

        Label title = new Label("A new version is available");
        title.setStyle("-fx-font-size: 20px; -fx-font-weight: bold; -fx-text-fill: " + text + ";");

        Label subtitle = new Label("Update HesabuDeskPro to get the latest fixes and reports. "
                + "Your school data stays safely on this computer.");
        subtitle.setWrapText(true);
        subtitle.setStyle("-fx-font-size: 12.5px; -fx-text-fill: " + muted + ";");

        VBox heroText = new VBox(4, title, subtitle);
        heroText.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(heroText, Priority.ALWAYS);

        HBox hero = new HBox(16, heroBadge, heroText);
        hero.setAlignment(Pos.CENTER_LEFT);

        // ----- Version transition chips -----
        currentChip = chip("Installed  " + currentVersion, card, muted, border);
        newChip = chip("Available  " + latestVersion, secondaryBg, text, accent);
        arrowLabel.setStyle("-fx-font-size: 16px; -fx-text-fill: " + muted + ";");

        HBox versionRow = new HBox(10, currentChip, arrowLabel, newChip);
        versionRow.setAlignment(Pos.CENTER_LEFT);

        // ----- Status and progress -----
        phaseLabel.setStyle("-fx-font-size: 14px; -fx-font-weight: bold; -fx-text-fill: " + text + ";");
        statusLabel.setWrapText(true);
        statusLabel.setStyle("-fx-font-size: 12.5px; -fx-text-fill: " + muted + ";");

        percentLabel.setStyle("-fx-font-size: 12px; -fx-font-weight: bold; -fx-text-fill: " + accent + ";");
        percentLabel.setVisible(false);
        percentLabel.setManaged(false);

        progressBar.setMaxWidth(Double.MAX_VALUE);
        progressBar.setPrefHeight(10);
        progressBar.setStyle("-fx-accent: " + accent + ";");
        progressBar.setVisible(false);
        progressBar.setManaged(false);

        VBox statusText = new VBox(4, phaseLabel, statusLabel, percentLabel);
        statusCard = new VBox(10, statusText, progressBar);
        statusCard.setPadding(new Insets(14, 16, 14, 16));
        statusCard.setStyle("-fx-background-color: " + card + "; -fx-background-radius: 10; "
                + "-fx-border-color: " + border + "; -fx-border-radius: 10;");

        // ----- Release notes, collapsed by default -----
        Label notesContent = new Label(friendlyNotes(release.body()));
        notesContent.setWrapText(true);
        notesContent.setStyle("-fx-font-size: 12.5px; -fx-text-fill: " + muted
                + "; -fx-line-spacing: 2;");

        ScrollPane notesScroll = new ScrollPane(notesContent);
        notesScroll.setFitToWidth(true);
        notesScroll.setPrefHeight(150);
        notesScroll.setMaxHeight(150);
        notesScroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        notesScroll.setStyle("-fx-background-color: transparent; -fx-background: transparent; "
                + "-fx-padding: 0;");

        notesBox = new VBox(notesScroll);
        notesBox.setPadding(new Insets(12, 14, 12, 14));
        notesBox.setStyle("-fx-background-color: " + card + "; -fx-background-radius: 10; "
                + "-fx-border-color: " + border + "; -fx-border-radius: 10;");
        notesBox.setVisible(false);
        notesBox.setManaged(false);

        notesToggle.setStyle("-fx-background-color: transparent; -fx-text-fill: " + primary
                + "; -fx-font-weight: bold; -fx-padding: 3 0 3 0; -fx-cursor: hand;");
        notesToggle.setOnAction(e -> toggleNotes());

        setPhase("Ready to download",
                "This update has been verified for your computer. Download it when you are ready.");

        // ----- Buttons -----
        stylePrimary(downloadButton, accent);
        stylePrimary(installButton, success);
        styleSecondary(laterButton, muted, border);
        styleGhost(skipButton, muted);

        installButton.setVisible(false);
        installButton.setManaged(false);
        installButton.setOpacity(0);

        addHoverScale(downloadButton);
        addHoverScale(installButton);
        addHoverScale(laterButton);

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        HBox footer = new HBox(10, skipButton, spacer, laterButton, downloadButton, installButton);
        footer.setAlignment(Pos.CENTER_LEFT);

        introContent = new VBox(15, hero, versionRow, statusCard, notesToggle, notesBox);
        introContent.setPadding(new Insets(2, 0, 0, 0));

        VBox root = new VBox(15, introContent, footer);
        root.setPadding(new Insets(18, 20, 14, 20));
        root.setStyle("-fx-background-color: " + surface + "; -fx-font-family: \"Segoe UI\";");
        if (theme.isDark()) {
            root.getStyleClass().add("dark");
        }

        getDialogPane().setContent(root);
        getDialogPane().setPrefWidth(590);
        getDialogPane().setMinWidth(530);
        getDialogPane().setStyle("-fx-background-color: " + surface + "; -fx-padding: 0;");

        // Keep the platform close button type but hide the default bar; the
        // footer above is the visible set of actions.
        ButtonType hiddenCancel = new ButtonType("Close", ButtonBar.ButtonData.CANCEL_CLOSE);
        getDialogPane().getButtonTypes().add(hiddenCancel);
        Node hiddenButton = getDialogPane().lookupButton(hiddenCancel);
        hiddenButton.setVisible(false);
        hiddenButton.setManaged(false);

        setTitle("Update HesabuDeskPro");
        setHeaderText(null);
        initModality(Modality.APPLICATION_MODAL);
        initStyle(StageStyle.UTILITY);
        setResultConverter(button -> button);

        downloadButton.setOnAction(e -> startDownload(release, service));
        installButton.setOnAction(e -> installUpdate(service));
        laterButton.setOnAction(e -> close());
        skipButton.setOnAction(e -> {
            service.getSettings().setSkippedVersion(latestVersion);
            close();
        });

        setOnShown(e -> {
            Node buttonBar = getDialogPane().lookup(".button-bar");
            if (buttonBar != null) {
                buttonBar.setVisible(false);
                buttonBar.setManaged(false);
            }
            playIntro();
        });
        setOnHidden(e -> {
            closed = true;
            stop(pulseAnimation);
            stop(spinAnimation);
            stop(progressAnimation);
            stop(notesAnimation);
        });

        if (autoDownload) {
            PauseTransition waitForIntro = new PauseTransition(Duration.millis(700));
            waitForIntro.setOnFinished(e -> {
                if (!closed && !downloading && downloadButton.isVisible()
                        && !downloadButton.isDisable()) {
                    downloadButton.fire();
                }
            });
            waitForIntro.play();
        }
    }

    // ------------------------------------------------------------------
    // States
    // ------------------------------------------------------------------

    private void startDownload(GitHubRelease release, UpdateService service) {
        if (downloading || downloadedFile != null || closed) {
            return;
        }
        GitHubRelease.Asset asset = findInstallerAsset(release);
        if (asset == null) {
            showDownloadError("This release does not include a Windows installer. "
                    + "Ask support to publish a complete release.");
            return;
        }

        downloading = true;
        setPhase("Downloading update",
                "Keep the application open. Your school data is not changed during the download.");
        downloadButton.setDisable(true);
        laterButton.setDisable(true);
        skipButton.setDisable(true);
        heroBadge.getChildren().setAll(heroIcon);
        heroIcon.setText("\u2193");

        progressBar.setVisible(true);
        progressBar.setManaged(true);
        progressBar.setProgress(0);
        percentLabel.setVisible(true);
        percentLabel.setManaged(true);
        percentLabel.setText("0%");

        service.downloadUpdate(asset, this).thenAccept(file -> Platform.runLater(() -> {
            if (closed) {
                return;
            }
            showReadyToInstall(file);
        })).exceptionally(ex -> {
            Platform.runLater(() -> {
                if (closed) {
                    return;
                }
                downloading = false;
                showDownloadError(friendlyDownloadError(ex));
            });
            return null;
        });
    }

    private void showReadyToInstall(Path file) {
        downloadedFile = file;
        downloading = false;
        animateProgress(1.0);
        percentLabel.setText("100%");
        setPhase("Ready to install",
                "The update is verified. The app will close, install, and reopen automatically.");
        heroIcon.setText("\u2713");
        bounce(heroIcon);

        downloadButton.setVisible(false);
        downloadButton.setManaged(false);
        installButton.setVisible(true);
        installButton.setManaged(true);
        installButton.setOpacity(0);
        installButton.setTranslateY(10);

        ParallelTransition reveal = new ParallelTransition(
                fade(installButton, 0, 1, MEDIUM),
                translateY(installButton, 10, 0, MEDIUM));
        reveal.play();

        laterButton.setText("Later");
        laterButton.setDisable(false);
        skipButton.setDisable(false);
    }

    private void installUpdate(UpdateService service) {
        if (downloadedFile == null || closed) {
            return;
        }
        installButton.setDisable(true);
        laterButton.setDisable(true);
        skipButton.setDisable(true);
        setPhase("Installing update",
                "Windows may ask for permission. The app will close and reopen by itself.");
        showHeroSpinner();
        service.installUpdate(downloadedFile, message -> {
            if (closed) {
                return;
            }
            showInstallError(message);
        });
    }

    private void showDownloadError(String message) {
        setPhase("Download did not finish", message);
        progressBar.setVisible(false);
        progressBar.setManaged(false);
        percentLabel.setVisible(false);
        percentLabel.setManaged(false);
        heroBadge.getChildren().setAll(heroIcon);
        heroIcon.setText("!");
        downloadButton.setDisable(false);
        downloadButton.setText("Try again");
        laterButton.setDisable(false);
        skipButton.setDisable(false);
        shake(statusCard);
    }

    private void showInstallError(String details) {
        stop(spinAnimation);
        spinner.setVisible(false);
        heroBadge.getChildren().setAll(heroIcon);
        heroIcon.setText("!");
        heroIcon.setScaleX(1);
        heroIcon.setScaleY(1);
        setPhase("Update could not start",
                "Windows may have cancelled the installer. Approve the permission prompt, then try again.");
        statusLabel.setTooltip(new Tooltip(details));
        installButton.setDisable(false);
        laterButton.setDisable(false);
        skipButton.setDisable(false);
        shake(statusCard);
    }

    private void showHeroSpinner() {
        spinner.setVisible(true);
        heroBadge.getChildren().setAll(spinner);
        spinAnimation = new RotateTransition(Duration.seconds(1.2), spinner);
        spinAnimation.setByAngle(360);
        spinAnimation.setCycleCount(Animation.INDEFINITE);
        spinAnimation.setInterpolator(Interpolator.LINEAR);
        spinAnimation.play();
    }

    // ------------------------------------------------------------------
    // Progress (called from the download thread)
    // ------------------------------------------------------------------

    public void setProgress(double value) {
        double target = Math.max(0, Math.min(1, value));
        Platform.runLater(() -> {
            if (closed) {
                return;
            }
            animateProgress(target);
            percentLabel.setText(Math.round(target * 100) + "%");
        });
    }

    // ------------------------------------------------------------------
    // Animations
    // ------------------------------------------------------------------

    private void playIntro() {
        introContent.setOpacity(0);
        introContent.setTranslateY(14);

        ParallelTransition intro = new ParallelTransition(
                fade(introContent, 0, 1, MEDIUM),
                translateY(introContent, 14, 0, MEDIUM));
        intro.play();

        animateChip(currentChip, 120);
        animateChip(arrowLabel, 210);
        animateChip(newChip, 300);

        pulseAnimation = new ScaleTransition(Duration.millis(1900), heroBadge);
        pulseAnimation.setFromX(1);
        pulseAnimation.setFromY(1);
        pulseAnimation.setToX(1.035);
        pulseAnimation.setToY(1.035);
        pulseAnimation.setAutoReverse(true);
        pulseAnimation.setCycleCount(Animation.INDEFINITE);
        pulseAnimation.setInterpolator(Interpolator.EASE_BOTH);
        pulseAnimation.setDelay(Duration.millis(450));
        pulseAnimation.play();
    }

    private void animateChip(Node node, int delayMillis) {
        node.setOpacity(0);
        node.setTranslateY(8);
        ParallelTransition transition = new ParallelTransition(
                fade(node, 0, 1, QUICK),
                translateY(node, 8, 0, QUICK));
        transition.setDelay(Duration.millis(delayMillis));
        transition.play();
    }

    private void animateProgress(double target) {
        stop(progressAnimation);
        progressAnimation = new Timeline(new KeyFrame(
                Duration.millis(150),
                new KeyValue(progressBar.progressProperty(), target, Interpolator.EASE_OUT)));
        progressAnimation.play();
    }

    private void toggleNotes() {
        stop(notesAnimation);
        if (!notesBox.isVisible()) {
            notesBox.setVisible(true);
            notesBox.setManaged(true);
            notesBox.setOpacity(0);
            notesBox.setTranslateY(-8);
            notesAnimation = new ParallelTransition(
                    fade(notesBox, 0, 1, QUICK),
                    translateY(notesBox, -8, 0, QUICK));
            notesAnimation.play();
            notesToggle.setText("What's new  \u25b4");
        } else {
            FadeTransition fadeOut = fade(notesBox, 1, 0, QUICK);
            fadeOut.setOnFinished(e -> {
                notesBox.setVisible(false);
                notesBox.setManaged(false);
            });
            notesAnimation = fadeOut;
            fadeOut.play();
            notesToggle.setText("What's new  \u25be");
        }
    }

    private void bounce(Node node) {
        Timeline timeline = new Timeline(
                new KeyFrame(Duration.ZERO,
                        new KeyValue(node.scaleXProperty(), 0.4),
                        new KeyValue(node.scaleYProperty(), 0.4)),
                new KeyFrame(Duration.millis(200),
                        new KeyValue(node.scaleXProperty(), 1.18, Interpolator.EASE_OUT),
                        new KeyValue(node.scaleYProperty(), 1.18, Interpolator.EASE_OUT)),
                new KeyFrame(Duration.millis(340),
                        new KeyValue(node.scaleXProperty(), 1),
                        new KeyValue(node.scaleYProperty(), 1)));
        timeline.play();
    }

    private void shake(Node node) {
        Timeline timeline = new Timeline(
                new KeyFrame(Duration.ZERO, new KeyValue(node.translateXProperty(), 0)),
                new KeyFrame(Duration.millis(55), new KeyValue(node.translateXProperty(), -7)),
                new KeyFrame(Duration.millis(110), new KeyValue(node.translateXProperty(), 7)),
                new KeyFrame(Duration.millis(165), new KeyValue(node.translateXProperty(), -4)),
                new KeyFrame(Duration.millis(220), new KeyValue(node.translateXProperty(), 0)));
        timeline.play();
    }

    private void addHoverScale(Button button) {
        ScaleTransition grow = new ScaleTransition(Duration.millis(120), button);
        grow.setToX(1.03);
        grow.setToY(1.03);
        grow.setInterpolator(Interpolator.EASE_OUT);

        ScaleTransition shrink = new ScaleTransition(Duration.millis(140), button);
        shrink.setToX(1);
        shrink.setToY(1);

        button.setOnMouseEntered(e -> {
            shrink.stop();
            grow.playFromStart();
        });
        button.setOnMouseExited(e -> {
            grow.stop();
            shrink.playFromStart();
        });
    }

    private static FadeTransition fade(Node node, double from, double to, Duration duration) {
        FadeTransition transition = new FadeTransition(duration, node);
        transition.setFromValue(from);
        transition.setToValue(to);
        transition.setInterpolator(Interpolator.EASE_BOTH);
        return transition;
    }

    private static TranslateTransition translateY(Node node, double from, double to, Duration duration) {
        TranslateTransition transition = new TranslateTransition(duration, node);
        transition.setFromY(from);
        transition.setToY(to);
        transition.setInterpolator(Interpolator.EASE_OUT);
        return transition;
    }

    private static void stop(Animation animation) {
        if (animation != null) {
            animation.stop();
        }
    }

    // ------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------

    private void setPhase(String heading, String detail) {
        phaseLabel.setText(heading);
        statusLabel.setText(detail);
    }

    private GitHubRelease.Asset findInstallerAsset(GitHubRelease release) {
        return release.assets().stream()
                .filter(asset -> asset.name() != null
                        && asset.name().toLowerCase(Locale.ROOT).endsWith(".exe"))
                .sorted(Comparator.comparingInt(asset ->
                        asset.name().toLowerCase(Locale.ROOT).contains("setup") ? 0 : 1))
                .findFirst()
                .orElse(null);
    }

    private static String friendlyDownloadError(Throwable error) {
        Throwable cause = error;
        while (cause.getCause() != null && cause.getMessage() == null) {
            cause = cause.getCause();
        }
        String raw = cause.getMessage() == null ? "" : cause.getMessage().toLowerCase(Locale.ROOT);
        if (raw.contains("checksum") || raw.contains("digest")) {
            return "The download did not match the published checksum and was rejected. Please try again.";
        }
        if (raw.contains("size mismatch")) {
            return "The download was incomplete. Check your connection and try again.";
        }
        if (raw.contains("http 403") || raw.contains("rate limit")) {
            return "GitHub temporarily refused the download. Please try again later.";
        }
        if (raw.contains("http 404")) {
            return "The installer is no longer available on the release page. Ask support for help.";
        }
        return "The update could not be downloaded. Check your internet connection and try again.";
    }

    /**
     * Turns raw Markdown release notes into short, readable text for the
     * collapsible "What's new" area.
     */
    static String friendlyNotes(String body) {
        if (body == null || body.isBlank()) {
            return "No release notes were provided for this update.";
        }
        String text = body.replace("\r\n", "\n").replace('\r', '\n');
        text = text.replaceAll("!\\[([^\\]]*)\\]\\([^)]*\\)", "$1");
        text = text.replaceAll("\\[([^\\]]+)\\]\\([^)]*\\)", "$1");
        text = text.replaceAll("<[^>]+>", "");
        text = text.replaceAll("(?m)^[ \\t]{0,3}#{1,6}[ \\t]*", "");
        text = text.replaceAll("(?m)^[ \\t]*[-*+][ \\t]+", "\u2022 ");
        text = text.replaceAll("(?m)^[ \\t]*---[ \\t]*$", "");
        text = text.replaceAll("(?m)^>[ \\t]?", "");
        text = text.replace("**", "").replace("__", "").replace("`", "");
        text = text.replaceAll("[ \\t]+\\n", "\n");
        text = text.replaceAll("\\n{3,}", "\n\n").trim();
        if (text.isBlank()) {
            return "No release notes were provided for this update.";
        }
        int maximum = 2400;
        if (text.length() > maximum) {
            text = text.substring(0, maximum).stripTrailing() + "\u2026";
        }
        return text;
    }

    private static Label chip(String value, String background, String foreground, String borderColor) {
        Label label = new Label(value);
        label.setStyle("-fx-background-color: " + background + "; -fx-text-fill: " + foreground + ";"
                + "-fx-border-color: " + borderColor + "; -fx-border-radius: 999;"
                + "-fx-background-radius: 999; -fx-padding: 5 11 5 11;"
                + "-fx-font-size: 11.5px; -fx-font-weight: bold;");
        return label;
    }

    private static void stylePrimary(Button button, String color) {
        button.setStyle("-fx-background-color: " + color + "; -fx-text-fill: white;"
                + "-fx-font-weight: bold; -fx-padding: 9 18 9 18;"
                + "-fx-background-radius: 9; -fx-cursor: hand;");
    }

    private static void styleSecondary(Button button, String foreground, String borderColor) {
        button.setStyle("-fx-background-color: transparent; -fx-text-fill: " + foreground + ";"
                + "-fx-border-color: " + borderColor + "; -fx-border-radius: 9;"
                + "-fx-background-radius: 9; -fx-padding: 8 15 8 15; -fx-cursor: hand;");
    }

    private static void styleGhost(Button button, String foreground) {
        button.setStyle("-fx-background-color: transparent; -fx-text-fill: " + foreground + ";"
                + "-fx-padding: 8 4 8 4; -fx-cursor: hand;");
    }

    private static String blankTo(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value;
    }

    public static void showError(String message) {
        Alert alert = new Alert(Alert.AlertType.ERROR);
        com.schaccs.util.DialogTheme.apply(alert);
        alert.setTitle("Update Check");
        alert.setHeaderText("Couldn't check for updates");
        alert.setContentText(message == null || message.isBlank()
                ? "Please check your internet connection and try again."
                : message);
        alert.showAndWait();
    }
}
