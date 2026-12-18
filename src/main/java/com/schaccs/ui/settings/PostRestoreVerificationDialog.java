package com.schaccs.ui.settings;

import com.schaccs.config.ThemeManager;
import com.schaccs.service.finance.PostRestoreVerificationService;
import com.schaccs.service.finance.PostRestoreVerificationService.CheckResult;
import com.schaccs.service.finance.PostRestoreVerificationService.VerificationReport;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.stage.Modality;
import javafx.stage.Window;

/**
 * Post-restore verification wizard. Shows each check with a pass/fail status
 * and lets the user re-run the checks before closing.
 */
public class PostRestoreVerificationDialog extends Dialog<Void> {

    private static final ButtonType RERUN =
            new ButtonType("Re-run Checks", ButtonBar.ButtonData.OTHER);
    private static final ButtonType FINISH =
            new ButtonType("Finish", ButtonBar.ButtonData.CANCEL_CLOSE);

    private final PostRestoreVerificationService service = new PostRestoreVerificationService();
    private final String backupName;
    private final VBox checksBox = new VBox(8);
    private final ScrollPane checksScroll = new ScrollPane(checksBox);
    private final Label summaryLabel = new Label();

    public PostRestoreVerificationDialog(Window owner, String backupName, VerificationReport report) {
        this.backupName = backupName;
        initOwner(owner);
        initModality(Modality.APPLICATION_MODAL);
        setTitle("Post-Restore Verification");
        setHeaderText("Post-restore verification wizard"
                + (backupName == null || backupName.isBlank() ? "" : " — " + backupName));
        getDialogPane().getButtonTypes().addAll(RERUN, FINISH);
        if (owner != null && owner.getScene() != null) {
            getDialogPane().getStylesheets().addAll(owner.getScene().getStylesheets());
        }
        if (ThemeManager.getInstance().isDark()) {
            getDialogPane().getStyleClass().add("dark");
        }

        summaryLabel.setWrapText(true);
        summaryLabel.setMaxWidth(Double.MAX_VALUE);
        summaryLabel.setMinHeight(javafx.scene.layout.Region.USE_PREF_SIZE);
        summaryLabel.getStyleClass().add("section-title");

        checksBox.setPadding(new Insets(4, 0, 4, 0));

        Label hint = new Label("Review each check below. If any check fails, do not continue "
                + "working on this data until the problem is resolved.");
        hint.setWrapText(true);
        hint.setMaxWidth(Double.MAX_VALUE);
        hint.setMinHeight(javafx.scene.layout.Region.USE_PREF_SIZE);
        hint.getStyleClass().add("muted");

        checksScroll.setFitToWidth(true);
        checksScroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        checksScroll.setVbarPolicy(ScrollPane.ScrollBarPolicy.AS_NEEDED);
        checksScroll.setPrefHeight(315);
        checksScroll.setMaxHeight(360);
        checksScroll.getStyleClass().add("content-scroll");

        VBox content = new VBox(10, summaryLabel, checksScroll, hint);
        content.setPadding(new Insets(8));
        getDialogPane().setContent(content);
        getDialogPane().setPrefWidth(620);

        Button rerunButton = (Button) getDialogPane().lookupButton(RERUN);
        rerunButton.getStyleClass().add("secondary-button");
        rerunButton.addEventFilter(javafx.event.ActionEvent.ACTION, event -> {
            render(service.verify());
            event.consume();
        });
        Button finishButton = (Button) getDialogPane().lookupButton(FINISH);
        finishButton.getStyleClass().add("primary-button");
        finishButton.setDefaultButton(true);

        render(report != null ? report : service.verify());
        setResultConverter(button -> null);
    }

    private void render(VerificationReport report) {
        boolean dark = ThemeManager.getInstance().isDark();
        summaryLabel.setText(report.summary());
        summaryLabel.setStyle(report.allPassed()
                ? "-fx-text-fill: " + (dark ? "#7EE2A8;" : "#1a472a;")
                : "-fx-text-fill: " + (dark ? "#FF6B6B;" : "#b00020;"));
        checksBox.getChildren().clear();
        for (CheckResult check : report.checks()) {
            Label status = new Label(check.passed() ? "PASS" : "FAIL");
            status.getStyleClass().addAll("chip", check.passed() ? "chip-success" : "chip-danger");
            status.setMinWidth(60);

            Label name = new Label(check.name());
            name.getStyleClass().add("card-title");
            name.setMinWidth(170);

            Label detail = new Label(check.detail());
            detail.setWrapText(true);
            detail.getStyleClass().add("muted");
            HBox.setHgrow(detail, Priority.ALWAYS);

            HBox row = new HBox(10, status, name, detail);
            row.setStyle("-fx-padding: 8 12 8 12;");
            row.getStyleClass().add("card");
            checksBox.getChildren().add(row);
        }
        checksScroll.setVvalue(0);
        Platform.runLater(() -> checksScroll.setVvalue(0));
    }
}
