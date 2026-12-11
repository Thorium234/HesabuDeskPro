package com.schaccs.ui.layout;

import com.schaccs.config.AppConfig;
import com.schaccs.util.IntegrityKey;
import javafx.geometry.Pos;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;

public class StatusBar extends HBox {

    private final Label messageLabel;

    public StatusBar() {
        getStyleClass().add("status-bar");
        setAlignment(Pos.CENTER_LEFT);
        setSpacing(12);

        messageLabel = new Label("Ready");
        messageLabel.getStyleClass().add("muted");

        Label integrityWarning = new Label();
        integrityWarning.setStyle("-fx-text-fill: #F39C12; -fx-font-weight: bold;");
        integrityWarning.setVisible(false);
        integrityWarning.setManaged(false);
        if (!IntegrityKey.isKeyed()) {
            integrityWarning.setText("\u26A0 Ledger sealing unavailable");
            integrityWarning.setTooltip(new Tooltip(
                    "New ledger and receipt hashes are using the legacy unkeyed format. "
                    + "Set SCHACCS_INTEGRITY_KEY or keep the local integrity.key file safe."));
            integrityWarning.setVisible(true);
            integrityWarning.setManaged(true);
        }

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        Label school = new Label(AppConfig.getInstance().getSchoolProfile().getSchoolName());
        school.getStyleClass().add("muted");

        getChildren().addAll(messageLabel, integrityWarning, spacer, school);
    }

    public void setMessage(String message) {
        messageLabel.setText(message);
    }
}
