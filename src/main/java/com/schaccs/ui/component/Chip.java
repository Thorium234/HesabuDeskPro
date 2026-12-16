package com.schaccs.ui.component;

import javafx.scene.control.Label;

/**
 * Small rounded status badge. Reuses the shared {@code chip} CSS classes so
 * light and dark themes stay consistent.
 */
public final class Chip {

    private Chip() {
    }

    public static Label of(String text, String toneClass) {
        Label label = new Label(text == null ? "" : text);
        label.getStyleClass().add("chip");
        if (toneClass != null && !toneClass.isBlank()) {
            label.getStyleClass().add(toneClass);
        }
        return label;
    }

    public static Label success(String text) {
        return of(text, "chip-success");
    }

    public static Label warning(String text) {
        return of(text, "chip-warning");
    }

    public static Label danger(String text) {
        return of(text, "chip-danger");
    }

    public static Label info(String text) {
        return of(text, "chip-info");
    }

    public static Label neutral(String text) {
        return of(text, "chip-neutral");
    }
}
