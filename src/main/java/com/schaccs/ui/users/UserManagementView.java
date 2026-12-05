package com.schaccs.ui.users;

import com.schaccs.enums.UserRole;
import com.schaccs.repository.auth.UserAccountRepository.UserSummary;
import com.schaccs.service.auth.AuthenticationService;
import com.schaccs.util.AlertUtil;
import javafx.concurrent.Task;
import javafx.geometry.Insets;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.PasswordField;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;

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
    private final Label status = new Label();
    private final TableView<UserSummary> users = new TableView<>();

    public UserManagementView() {
        com.schaccs.util.RoleGuard.requireAdministrator();
        setSpacing(14);
        setPadding(new Insets(4));

        Label heading = new Label("User Accounts");
        heading.getStyleClass().add("section-title");
        Label description = new Label(
                "Create sign-in accounts for school staff. Passwords must be at least 12 characters.");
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

        setupTable();
        users.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        users.setPlaceholder(new Label("No user accounts found."));
        VBox.setVgrow(users, Priority.ALWAYS);

        getChildren().addAll(heading, description, form, status, users);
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
        TableColumn<UserSummary, String> created = new TableColumn<>("Created");
        created.setCellValueFactory(cell ->
                new javafx.beans.property.SimpleStringProperty(cell.getValue().createdAt()));
        users.getColumns().setAll(name, account, userRole, created);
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
            Throwable failure = task.getException();
            LOG.log(Level.WARNING, "Unable to create a user account.", failure);
            status.setText("");
            if (failure instanceof IllegalArgumentException && failure.getMessage() != null) {
                AlertUtil.warn("Account not created", failure.getMessage());
            } else if (failure instanceof SecurityException && failure.getMessage() != null) {
                AlertUtil.warn("Access denied", failure.getMessage());
            } else {
                AlertUtil.error("Account not created",
                        "Could not create the account. Check the application logs and try again.");
            }
        });
        Thread worker = new Thread(task, "hesabudeskpro-user-management");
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
            Throwable failure = task.getException();
            LOG.log(Level.SEVERE, "Unable to load user accounts.", failure);
            AlertUtil.error("User accounts unavailable",
                    "Could not load user accounts. Check the application logs and try again.");
        });
        Thread worker = new Thread(task, "hesabudeskpro-user-list");
        worker.setDaemon(true);
        worker.start();
    }
}
