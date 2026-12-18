package com.schaccs.util;

import com.schaccs.config.ThemeManager;
import javafx.geometry.Rectangle2D;
import javafx.scene.Scene;
import javafx.scene.control.Dialog;
import javafx.scene.control.DialogPane;
import javafx.stage.Screen;
import javafx.stage.Window;

import java.util.List;

/**
 * Applies the application stylesheets and the current light/dark theme to
 * JavaFX dialogs, alerts and stage-based dialogs.
 */
public final class DialogTheme {

    private static final String[] STYLESHEETS = {"/styles/app.css", "/styles/app-dark.css"};

    private DialogTheme() {
    }

    /** Styles a JavaFX Dialog or Alert (including subclasses such as TextInputDialog). */
    public static void apply(Dialog<?> dialog) {
        if (dialog == null) {
            return;
        }
        apply(dialog.getDialogPane(), dialog.getOwner());
    }

    /** Styles a dialog pane directly, using the owner stylesheets when available. */
    public static void apply(DialogPane pane, Window owner) {
        if (pane == null) {
            return;
        }
        addStylesheets(pane.getStylesheets(), owner);
        pane.getStyleClass().remove("dark");
        if (ThemeManager.getInstance().isDark()) {
            pane.getStyleClass().add("dark");
        }
    }

    /**
     * Sets the preferred dialog size, clamped to the screen work area so large
     * dialogs still fit on small displays instead of opening off-screen.
     */
    public static void fitToScreen(Dialog<?> dialog, double prefWidth, double prefHeight) {
        if (dialog == null || dialog.getDialogPane() == null) {
            return;
        }
        Rectangle2D bounds = Screen.getPrimary().getVisualBounds();
        double width = Math.min(prefWidth, Math.max(640, bounds.getWidth() - 80));
        double height = Math.min(prefHeight, Math.max(420, bounds.getHeight() - 100));
        dialog.getDialogPane().setPrefSize(width, height);
    }

    /** Styles a Scene belonging to a stage-based dialog and applies the current theme. */
    public static void apply(Scene scene, Window owner) {
        if (scene == null) {
            return;
        }
        addStylesheets(scene.getStylesheets(), owner);
        ThemeManager.getInstance().applyTheme(scene);
    }

    private static void addStylesheets(List<String> target, Window owner) {
        if (owner != null && owner.getScene() != null
                && !owner.getScene().getStylesheets().isEmpty()) {
            for (String sheet : owner.getScene().getStylesheets()) {
                if (!target.contains(sheet)) {
                    target.add(sheet);
                }
            }
            return;
        }
        for (String resource : STYLESHEETS) {
            var url = DialogTheme.class.getResource(resource);
            if (url != null) {
                String sheet = url.toExternalForm();
                if (!target.contains(sheet)) {
                    target.add(sheet);
                }
            }
        }
    }
}
