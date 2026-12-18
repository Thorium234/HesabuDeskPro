package com.schaccs.ui.users;

import com.schaccs.enums.UserRole;
import com.schaccs.repository.auth.UserAccountRepository.UserSummary;
import com.schaccs.service.auth.AuthenticationService;
import com.schaccs.util.AlertUtil;
import javafx.concurrent.Task;
import javafx.geometry.Insets;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.PasswordField;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;

import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.List;
import java.util.logging.Level;
import java.util.logging.Logger;

public final class UserManagementView extends VBox {

    private static final Logger LOG = Logger.getLogger(UserManagementView.class.getName());

    private final AuthenticationService authenticationService = new AuthenticationService();
    private final TextField displayName = new TextField();
    private final TextField username = new TextField();
    private final PasswordField password = new PasswordField();
    private final ComboBox<UserRole> role = new ComboBox<>();
    private final Button createButton = new Button("Create account");
    private final Button disableButton = new Button("Disable account");
    private final Button resetPasswordButton = new Button("Reset password");
    private final Button deleteButton = new Button("Delete account");
    private final Label status = new Label();
    private final TableView<UserSummary> users = new TableView<>();

    public UserManagementView() {
        com.schaccs.util.RoleGuard.requireAdministrator();
        setSpacing(14);
        setPadding(new Insets(4));

        Label heading = new Label("User Accounts");
        heading.getStyleClass().add("section-title");
        Label description = new Label(
                "Create sign-in accounts for school staff. Passwords must be at least 12 characters. "
                        + "Five failed sign-ins lock an account for 15 minutes.");
        description.getStyleClass().add("muted");
        description.setWrapText(true);

        GridPane form = new GridPane();
        form.setHgap(10);
        form.setVgap(10);
        form.getStyleClass().add("card");
        form.add(fieldLabel("Full name"), 0, 0);
        form.add(fieldLabel("Username"), 1, 0);
        form.add(fieldLabel("Role"), 2, 0);
        form.add(fieldLabel("Temporary password"), 3, 0);
        form.add(displayName, 0, 1);
        form.add(username, 1, 1);
        form.add(role, 2, 1);
        form.add(password, 3, 1);
        role.getItems().setAll(UserRole.values());
        role.setValue(UserRole.BURSAR);
        displayName.setPromptText("Staff member name");
        username.setPromptText("Username");
        password.setPromptText("12 characters minimum");
        GridPane.setHgrow(displayName, Priority.ALWAYS);
        GridPane.setHgrow(username, Priority.ALWAYS);
        GridPane.setHgrow(role, Priority.ALWAYS);
        GridPane.setHgrow(password, Priority.ALWAYS);

        createButton.getStyleClass().add("primary-button");
        createButton.setOnAction(event -> createAccount());
        password.setOnAction(event -> createAccount());
        form.add(createButton, 3, 2);

        disableButton.setOnAction(event -> toggleSelectedDisabled());
        resetPasswordButton.setOnAction(event -> resetSelectedPassword());
        deleteButton.setOnAction(event -> deleteSelectedAccount());
        HBox actions = new HBox(8, disableButton, resetPasswordButton, deleteButton);
        HBox.setHgrow(actions, Priority.NEVER);

        setupTable();
        users.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        users.setPlaceholder(new Label("No user accounts found."));
        VBox.setVgrow(users, Priority.ALWAYS);
        users.getSelectionModel().selectedItemProperty().addListener((obs, old, selected) -> {
            boolean none = selected == null;
            disableButton.setDisable(none);
            resetPasswordButton.setDisable(none);
            deleteButton.setDisable(none);
            disableButton.setText(selected != null && selected.disabled() ? "Enable account" : "Disable account");
        });

        getChildren().addAll(heading, description, form, status, actions, users);
        refreshUsers();
    }

    private Label fieldLabel(String text) {
        Label label = new Label(text);
        label.getStyleClass().add("muted");
        return label;
    }

    private void setupTable() {
        TableColumn<UserSummary, String> name = new TableColumn<>("Name");
        name.setCellValueFactory(cell ->
                new javafx.beans.property.SimpleStringProperty(cell.getValue().displayName()));
        TableColumn<UserSummary, String> account = new TableColumn<>("Username");
        account.setCellValueFactory(cell ->
                new javafx.beans.property.SimpleStringProperty(cell.getValue().username()));
        TableColumn<UserSummary, String> userRole = new TableColumn<>("Role");
        userRole.setCellValueFactory(cell -> new javafx.beans.property.SimpleStringProperty(
                UserRole.valueOf(cell.getValue().role()).getDisplayName()));
        TableColumn<UserSummary, String> state = new TableColumn<>("Status");
        state.setCellValueFactory(cell -> new javafx.beans.property.SimpleStringProperty(
                statusOf(cell.getValue())));
        TableColumn<UserSummary, String> created = new TableColumn<>("Created");
        created.setCellValueFactory(cell ->
                new javafx.beans.property.SimpleStringProperty(cell.getValue().createdAt()));
        users.getColumns().setAll(name, account, userRole, state, created);
    }

    private static String statusOf(UserSummary user) {
        if (user.disabled()) {
            return "Disabled";
        }
        String locked = user.lockedUntil();
        if (locked != null && !locked.isBlank()) {
            try {
                if (LocalDateTime.parse(locked).isAfter(LocalDateTime.now())) {
                    return "Locked until " + locked.replace('T', ' ');
                }
            } catch (RuntimeException ignored) {
                // Malformed timestamp: treat as active.
            }
        }
        return "Active";
    }

    private void createAccount() {
        char[] passwordValue = password.getText().toCharArray();
        String enteredName = displayName.getText();
        String enteredUsername = username.getText();
        UserRole selectedRole = role.getValue();
        password.clear();
        createButton.setDisable(true);
        status.setText("Creating account...");

        Task<List<UserSummary>> task = new Task<>() {
            @Override
            protected List<UserSummary> call() throws Exception {
                authenticationService.createUser(
                        enteredName, enteredUsername, selectedRole, passwordValue);
                return authenticationService.listUsers();
            }
        };
        task.setOnSucceeded(event -> {
            users.getItems().setAll(task.getValue());
            displayName.clear();
            username.clear();
            createButton.setDisable(false);
            status.setText("Account created successfully.");
        });
        task.setOnFailed(event -> {
            Arrays.fill(passwordValue, '\0');
            createButton.setDisable(false);
            status.setText("");
            handleFailure("Account not created", task.getException());
        });
        start(task, "hesabudeskpro-user-management");
    }

    private void toggleSelectedDisabled() {
        UserSummary selected = users.getSelectionModel().getSelectedItem();
        if (selected == null) {
            return;
        }
        boolean disable = !selected.disabled();
        if (disable && !AlertUtil.confirm("Disable account",
                "Disable sign-in for " + selected.displayName() + " (" + selected.username() + ")?")) {
            return;
        }
        runUserAction(disable ? "Account disabled." : "Account enabled.",
                () -> authenticationService.setUserDisabled(selected.username(), disable));
    }

    private void deleteSelectedAccount() {
        UserSummary selected = users.getSelectionModel().getSelectedItem();
        if (selected == null) {
            return;
        }
        if (!AlertUtil.confirm("Delete account",
                "Permanently delete " + selected.displayName() + " (" + selected.username() + ")? "
                        + "This cannot be undone.")) {
            return;
        }
        runUserAction("Account deleted.",
                () -> authenticationService.deleteUser(selected.username()));
    }

    private void resetSelectedPassword() {
        UserSummary selected = users.getSelectionModel().getSelectedItem();
        if (selected == null) {
            return;
        }
        PasswordField first = new PasswordField();
        first.setPromptText("12 characters minimum");
        PasswordField second = new PasswordField();
        second.setPromptText("Confirm new password");
        VBox content = new VBox(8,
                new Label("New password for " + selected.displayName()), first,
                new Label("Confirm password"), second);

        Dialog<String> dialog = new Dialog<>();
        com.schaccs.util.DialogTheme.apply(dialog);
        dialog.setTitle("Reset password");
        dialog.setHeaderText("Set a temporary password. The user should change it after signing in.");
        dialog.getDialogPane().setContent(content);
        ButtonType reset = new ButtonType("Reset password", ButtonBar.ButtonData.OK_DONE);
        dialog.getDialogPane().getButtonTypes().addAll(reset, ButtonType.CANCEL);
        dialog.setResultConverter(button -> button == reset ? first.getText() : null);
        dialog.showAndWait().ifPresent(entered -> {
            if (!entered.equals(second.getText())) {
                AlertUtil.warn("Password not reset", "Passwords do not match.");
                return;
            }
            char[] newPassword = entered.toCharArray();
            runUserAction("Password reset.", () -> authenticationService.resetPassword(
                    selected.username(), newPassword));
        });
    }

    private void runUserAction(String successMessage, ThrowingAction action) {
        status.setText("Updating account...");
        Task<List<UserSummary>> task = new Task<>() {
            @Override
            protected List<UserSummary> call() throws Exception {
                action.run();
                return authenticationService.listUsers();
            }
        };
        task.setOnSucceeded(event -> {
            users.getItems().setAll(task.getValue());
            status.setText(successMessage);
        });
        task.setOnFailed(event -> {
            status.setText("");
            handleFailure("Account update failed", task.getException());
        });
        start(task, "hesabudeskpro-user-admin");
    }

    private void handleFailure(String title, Throwable failure) {
        LOG.log(Level.WARNING, title, failure);
        if (failure instanceof IllegalArgumentException && failure.getMessage() != null) {
            AlertUtil.warn(title, failure.getMessage());
        } else if (failure instanceof SecurityException && failure.getMessage() != null) {
            AlertUtil.warn("Access denied", failure.getMessage());
        } else {
            AlertUtil.error(title, "Check the application logs and try again.");
        }
    }

    private static void start(Task<?> task, String threadName) {
        Thread worker = new Thread(task, threadName);
        worker.setDaemon(true);
        worker.start();
    }

    private void refreshUsers() {
        Task<List<UserSummary>> task = new Task<>() {
            @Override
            protected List<UserSummary> call() throws Exception {
                return authenticationService.listUsers();
            }
        };
        task.setOnSucceeded(event -> users.getItems().setAll(task.getValue()));
        task.setOnFailed(event -> {
            LOG.log(Level.SEVERE, "Unable to load user accounts.", task.getException());
            AlertUtil.error("User accounts unavailable",
                    "Could not load user accounts. Check the application logs and try again.");
        });
        start(task, "hesabudeskpro-user-list");
    }

    @FunctionalInterface
    private interface ThrowingAction {
        void run() throws Exception;
    }
}
