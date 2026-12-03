package com.schaccs.ui.component;

import javafx.beans.property.StringProperty;
import javafx.geometry.Pos;
import javafx.scene.control.TextField;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import org.kordamp.ikonli.fontawesome5.FontAwesomeSolid;
import org.kordamp.ikonli.javafx.FontIcon;

public class SearchBar extends HBox {

    private final TextField field;

    public SearchBar(String prompt) {
        setSpacing(10);
        setAlignment(Pos.CENTER_LEFT);
        FontIcon icon = new FontIcon(FontAwesomeSolid.SEARCH);
        icon.getStyleClass().add("muted");
        field = new TextField();
        field.setPromptText(prompt);
        field.setPrefWidth(320);
        HBox.setHgrow(field, Priority.ALWAYS);
        getChildren().addAll(icon, field);
    }

    public TextField getField() {
        return field;
    }

    public StringProperty textProperty() {
        return field.textProperty();
    }

    public String getText() {
        return field.getText();
    }

    public void clear() {
        field.clear();
    }
}
