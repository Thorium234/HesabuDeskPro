package com.schaccs.ui.auth;

import com.schaccs.service.auth.AuthenticationService;
import com.schaccs.service.auth.AuthenticationService.AuthenticatedUser;
import javafx.concurrent.Task;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.PasswordField;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextField;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;

import java.util.Arrays;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.logging.Level;
import java.util.logging.Logger;

public final class AuthenticationView extends BorderPane {

    private static final Logger LOG = Logger.getLogger(AuthenticationView.class.getName());

    private final AuthenticationService authenticationService;
    private final boolean setupRequired;
    private final Consumer<AuthenticatedUser> onAuthenticated;
    private final TextField displayName = new TextField();
    private final TextField username = new TextField();
    private final PasswordField password = new PasswordField();
    private final PasswordField passwordConfirmation = new PasswordField();
    private final Button submitButton = new Button();
    private final Label errorLabel = new Label();
    private final Label statusLabel = new Label();

    public AuthenticationView(
            AuthenticationService authenticationService,
            boolean setupRequired,
            Consumer<AuthenticatedUser> onAuthenticated) {
        this.authenticationService = authenticationService;
        this.setupRequired = setupRequired;
        this.onAuthenticated = onAuthenticated;

        getStyleClass().add("auth-root");

        VBox card = new VBox(12);
        card.getStyleClass().addAll("card", "auth-card");
        card.setAlignment(Pos.CENTER_LEFT);
        card.setMaxWidth(440);

        Label title = new Label(setupRequired ? "Create your administrator account" : "Sign in");
        title.getStyleClass().add("section-title");
        Label description = new Label(setupRequired
                ? "Set up the first account to secure this installation."
                : "Sign in with your HesabuDeskPro account to continue.");
        description.getStyleClass().add("muted");
        description.setWrapText(true);

        if (setupRequired) {
            displayName.setPromptText("Full name");
            card.getChildren().addAll(
                    title,
                    description,
                    fieldLabel("Administrator name"),
                    displayName,
                    fieldLabel("Username"),
                    username,
                    fieldLabel("Password (12 characters minimum)"),
                    password,
                    fieldLabel("Confirm password"),
                    passwordConfirmation,
                    administratorNote());
            passwordConfirmation.setOnAction(event -> submit());
        } else {
            username.setPromptText("Username");
            password.setPromptText("Password");
            card.getChildren().addAll(
                    title,
                    description,
                    fieldLabel("Username"),
                    username,
                    fieldLabel("Password"),
                    password);
            password.setOnAction(event -> submit());
        }

        errorLabel.getStyleClass().add("auth-error");
        errorLabel.setWrapText(true);
        errorLabel.setManaged(false);
        errorLabel.setVisible(false);
        statusLabel.getStyleClass().add("muted");

        submitButton.getStyleClass().add("primary-button");
        submitButton.setMaxWidth(Double.MAX_VALUE);
        submitButton.setDefaultButton(true);
        submitButton.setText(setupRequired ? "Create administrator account" : "Sign in");
        submitButton.setOnAction(event -> submit());

        card.getChildren().addAll(errorLabel, submitButton, statusLabel);
        StackPane container = new StackPane(card);
        container.setAlignment(Pos.CENTER);
        ScrollPane scrollPane = new ScrollPane(container);
        scrollPane.setFitToWidth(true);
        scrollPane.setFitToHeight(true);
        scrollPane.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        scrollPane.setVbarPolicy(ScrollPane.ScrollBarPolicy.AS_NEEDED);
        scrollPane.getStyleClass().add("auth-scroll");
        setCenter(scrollPane);
    }

    private Label administratorNote() {
        Label note = new Label("This first account is assigned the Administrator role.");
        note.getStyleClass().add("auth-note");
        note.setWrapText(true);
        return note;
    }

    private Label fieldLabel(String text) {
        Label label = new Label(text);
        label.getStyleClass().add("muted");
        return label;
    }

    private void submit() {
        clearError();
        char[] passwordValue = password.getText().toCharArray();
        char[] confirmationValue = setupRequired
                ? passwordConfirmation.getText().toCharArray()
                : new char[0];
        if (setupRequired && !Arrays.equals(passwordValue, confirmationValue)) {
            Arrays.fill(passwordValue, '\0');
            Arrays.fill(confirmationValue, '\0');
            password.clear();
            passwordConfirmation.clear();
            showError("Passwords do not match.");
            return;
        }

        String enteredUsername = username.getText();
        String enteredDisplayName = displayName.getText();
        password.clear();
        passwordConfirmation.clear();
        submitButton.setDisable(true);
        statusLabel.setText(setupRequired ? "Creating secure account..." : "Signing in...");

        Task<AuthenticatedUser> task = new Task<>() {
            @Override
            protected AuthenticatedUser call() throws Exception {
                try {
                    if (setupRequired) {
                        return authenticationService.createInitialAdministrator(
                                enteredDisplayName, enteredUsername, passwordValue);
                    }
                    Optional<AuthenticatedUser> authenticated =
                            authenticationService.authenticate(enteredUsername, passwordValue);
                    return authenticated.orElse(null);
                } finally {
                    Arrays.fill(confirmationValue, '\0');
                }
            }
        };
        task.setOnSucceeded(event -> {
            submitButton.setDisable(false);
            statusLabel.setText("");
            AuthenticatedUser user = task.getValue();
            if (user == null) {
                try {
                    new com.schaccs.service.audit.AuditService().logSecurityEvent(
                            "LOGIN_FAILED", enteredUsername,
                            "Invalid username, password, disabled account, or lockout");
                } catch (RuntimeException auditFailure) {
                    LOG.log(Level.WARNING, "Could not record failed sign-in.", auditFailure);
                }
                showError("Invalid username or password. After five failed attempts the account is locked for 15 minutes.");
                return;
            }
            onAuthenticated.accept(user);
        });
        task.setOnFailed(event -> {
            submitButton.setDisable(false);
            statusLabel.setText("");
            Throwable failure = task.getException();
            LOG.log(Level.SEVERE, "Account authentication failed.", failure);
            if (failure instanceof IllegalStateException
                    && failure.getMessage() != null
                    && failure.getMessage().contains("already been created")) {
                showError(failure.getMessage());
            } else if (failure instanceof IllegalArgumentException
                    && failure.getMessage() != null) {
                showError(failure.getMessage());
            } else {
                showError("Unable to access the local account database. Check the application logs and try again.");
            }
        });

        Thread worker = new Thread(task, "hesabudeskpro-authentication");
        worker.setDaemon(true);
        worker.start();
    }

    private void clearError() {
        errorLabel.setText("");
        errorLabel.setManaged(false);
        errorLabel.setVisible(false);
    }

    private void showError(String message) {
        errorLabel.setText(message);
        errorLabel.setManaged(true);
        errorLabel.setVisible(true);
    }
}
