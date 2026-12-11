package com.schaccs.ui.accounts;

import com.schaccs.enums.AccountType;
import com.schaccs.model.finance.Account;
import com.schaccs.model.finance.FundSource;
import com.schaccs.service.Services;
import com.schaccs.service.finance.SchoolAccountService;
import com.schaccs.store.AccountStore;
import com.schaccs.ui.layout.MainLayout;
import com.schaccs.util.AlertUtil;
import javafx.beans.property.SimpleStringProperty;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonType;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.Tab;
import javafx.scene.control.TabPane;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableRow;
import javafx.scene.control.TableView;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.util.StringConverter;

/**
 * School accounts management. Lets the bursar maintain the bank and income
 * accounts used by the school (including the accounts that receive government
 * capitation for tuition, operations and infrastructure) and the sources of
 * funds behind them: capitation, fund raising and donors.
 */
public class SchoolAccountsView extends VBox implements MainLayout.Refreshable {

    private final SchoolAccountService service = Services.getInstance().schoolAccount();
    private final AccountStore store = AccountStore.getInstance();

    private final TableView<Account> accountTable = new TableView<>();
    private final TableView<FundSource> fundSourceTable = new TableView<>();
    private final TabPane tabPane = new TabPane();

    /** Sentinel shown in the fund-source combo box to clear the link. */
    private final FundSource noFundSource = FundSource.withId("");

    public SchoolAccountsView() {
        setSpacing(14);
        setPadding(new Insets(4));

        noFundSource.setCode("");
        noFundSource.setName("— None —");

        Label heading = new Label("School Accounts & Sources of Funds");
        heading.getStyleClass().add("section-title");

        Tab accountsTab = new Tab("Bank & Income Accounts");
        Tab sourcesTab = new Tab("Sources of Funds");
        tabPane.getTabs().addAll(accountsTab, sourcesTab);
        tabPane.setTabClosingPolicy(TabPane.TabClosingPolicy.UNAVAILABLE);

        accountsTab.setContent(buildAccountsPanel());
        sourcesTab.setContent(buildFundSourcesPanel());

        VBox.setVgrow(tabPane, Priority.ALWAYS);
        getChildren().addAll(heading, tabPane);
    }

    private VBox buildAccountsPanel() {
        Label badge = new Label("School Accounts");
        badge.getStyleClass().add("student-header-badge");
        Label sub = new Label("Manage the school bank and income accounts. Tuition, operations and "
                + "infrastructure accounts receive government capitation; each account can be linked "
                + "to its source of funds.");
        sub.setWrapText(true);
        sub.getStyleClass().add("muted");

        Button addBtn = new Button("Add Account");
        addBtn.getStyleClass().add("primary-button");
        addBtn.setOnAction(e -> showAccountDialog(null));

        Button editBtn = new Button("Edit");
        editBtn.getStyleClass().add("secondary-button");
        editBtn.setOnAction(e -> {
            Account selected = accountTable.getSelectionModel().getSelectedItem();
            if (selected == null) {
                AlertUtil.warn("No selection", "Select an account to edit.");
                return;
            }
            showAccountDialog(selected);
        });

        Button toggleBtn = new Button("Activate / Deactivate");
        toggleBtn.getStyleClass().add("secondary-button");
        toggleBtn.setOnAction(e -> toggleSelectedAccount());

        Button refreshBtn = new Button("Refresh");
        refreshBtn.getStyleClass().add("secondary-button");
        refreshBtn.setOnAction(e -> refresh());

        HBox toolbar = new HBox(10, addBtn, editBtn, toggleBtn, refreshBtn);
        toolbar.setAlignment(Pos.CENTER_LEFT);

        setupAccountTable();

        VBox card = new VBox(10, badge, sub, toolbar, accountTable);
        card.getStyleClass().add("card");
        VBox.setVgrow(accountTable, Priority.ALWAYS);
        return card;
    }

    private VBox buildFundSourcesPanel() {
        Label badge = new Label("Sources of Funds");
        badge.getStyleClass().add("student-header-badge");
        Label sub = new Label("Maintain the funding streams behind school accounts: government "
                + "capitation, fund raising and donors/grants.");
        sub.setWrapText(true);
        sub.getStyleClass().add("muted");

        Button addBtn = new Button("Add Source");
        addBtn.getStyleClass().add("primary-button");
        addBtn.setOnAction(e -> showFundSourceDialog(null));

        Button editBtn = new Button("Edit");
        editBtn.getStyleClass().add("secondary-button");
        editBtn.setOnAction(e -> {
            FundSource selected = fundSourceTable.getSelectionModel().getSelectedItem();
            if (selected == null) {
                AlertUtil.warn("No selection", "Select a source of funds to edit.");
                return;
            }
            showFundSourceDialog(selected);
        });

        Button toggleBtn = new Button("Activate / Deactivate");
        toggleBtn.getStyleClass().add("secondary-button");
        toggleBtn.setOnAction(e -> toggleSelectedFundSource());

        Button refreshBtn = new Button("Refresh");
        refreshBtn.getStyleClass().add("secondary-button");
        refreshBtn.setOnAction(e -> refresh());

        HBox toolbar = new HBox(10, addBtn, editBtn, toggleBtn, refreshBtn);
        toolbar.setAlignment(Pos.CENTER_LEFT);

        setupFundSourceTable();

        VBox card = new VBox(10, badge, sub, toolbar, fundSourceTable);
        card.getStyleClass().add("card");
        VBox.setVgrow(fundSourceTable, Priority.ALWAYS);
        return card;
    }

    private void setupAccountTable() {
        TableColumn<Account, String> codeCol = new TableColumn<>("Code");
        codeCol.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().getCode()));
        codeCol.setPrefWidth(90);

        TableColumn<Account, String> nameCol = new TableColumn<>("Account Name");
        nameCol.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().getName()));
        nameCol.setPrefWidth(230);

        TableColumn<Account, String> typeCol = new TableColumn<>("Type");
        typeCol.setCellValueFactory(c -> new SimpleStringProperty(
                c.getValue().getAccountType() != null
                        ? c.getValue().getAccountType().getDisplayName() : ""));
        typeCol.setPrefWidth(220);

        TableColumn<Account, String> sourceCol = new TableColumn<>("Source of Funds");
        sourceCol.setCellValueFactory(c -> new SimpleStringProperty(
                service.fundSourceLabel(c.getValue().getFundSourceId())));
        sourceCol.setPrefWidth(150);

        TableColumn<Account, String> controlCol = new TableColumn<>("Control");
        controlCol.setCellValueFactory(c -> new SimpleStringProperty(
                c.getValue().isControlAccount() ? "Yes" : "No"));
        controlCol.setPrefWidth(70);

        TableColumn<Account, String> statusCol = new TableColumn<>("Status");
        statusCol.setCellValueFactory(c -> new SimpleStringProperty(
                c.getValue().isActive() ? "Active" : "Inactive"));
        statusCol.setPrefWidth(80);

        @SuppressWarnings("unchecked")
        var columns = new TableColumn[]{codeCol, nameCol, typeCol, sourceCol, controlCol, statusCol};
        accountTable.getColumns().addAll(columns);
        accountTable.setItems(store.getAccounts());
        accountTable.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        accountTable.setPlaceholder(new Label("No school accounts configured."));
        accountTable.setRowFactory(tv -> {
            TableRow<Account> row = new TableRow<>();
            row.setOnMouseClicked(e -> {
                if (e.getClickCount() == 2 && !row.isEmpty()) {
                    showAccountDialog(row.getItem());
                }
            });
            return row;
        });
    }

    private void setupFundSourceTable() {
        TableColumn<FundSource, String> codeCol = new TableColumn<>("Code");
        codeCol.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().getCode()));
        codeCol.setPrefWidth(90);

        TableColumn<FundSource, String> nameCol = new TableColumn<>("Source Name");
        nameCol.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().getName()));
        nameCol.setPrefWidth(200);

        TableColumn<FundSource, String> descriptionCol = new TableColumn<>("Description");
        descriptionCol.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().getDescription()));
        descriptionCol.setPrefWidth(320);

        TableColumn<FundSource, String> statusCol = new TableColumn<>("Status");
        statusCol.setCellValueFactory(c -> new SimpleStringProperty(
                c.getValue().isActive() ? "Active" : "Inactive"));
        statusCol.setPrefWidth(80);

        @SuppressWarnings("unchecked")
        var columns = new TableColumn[]{codeCol, nameCol, descriptionCol, statusCol};
        fundSourceTable.getColumns().addAll(columns);
        fundSourceTable.setItems(store.getFundSources());
        fundSourceTable.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        fundSourceTable.setPlaceholder(new Label("No sources of funds configured."));
        fundSourceTable.setRowFactory(tv -> {
            TableRow<FundSource> row = new TableRow<>();
            row.setOnMouseClicked(e -> {
                if (e.getClickCount() == 2 && !row.isEmpty()) {
                    showFundSourceDialog(row.getItem());
                }
            });
            return row;
        });
    }

    private void showAccountDialog(Account existing) {
        boolean isEdit = existing != null;
        Dialog<ButtonType> dialog = new Dialog<>();
        dialog.setTitle(isEdit ? "Edit School Account" : "Add School Account");
        dialog.setHeaderText(isEdit ? "Update the account details" : "Create a new bank or income account");

        TextField codeField = new TextField(isEdit ? safe(existing.getCode()) : "");
        codeField.setPromptText("e.g. 1000");
        TextField nameField = new TextField(isEdit ? safe(existing.getName()) : "");
        nameField.setPromptText("e.g. Bank - Subsidized Tuition");

        ComboBox<AccountType> typeBox = new ComboBox<>();
        typeBox.getItems().addAll(AccountType.values());
        typeBox.setConverter(new StringConverter<>() {
            @Override
            public String toString(AccountType type) {
                return type == null ? "" : type.getCode() + " - " + type.getDisplayName();
            }

            @Override
            public AccountType fromString(String text) {
                return null;
            }
        });
        typeBox.setMaxWidth(Double.MAX_VALUE);
        typeBox.setValue(isEdit ? existing.getAccountType() : null);
        typeBox.valueProperty().addListener((obs, oldType, newType) -> {
            if (newType != null && !isEdit) {
                if (codeField.getText().isBlank()) {
                    codeField.setText(newType.getCode());
                }
                if (nameField.getText().isBlank()) {
                    nameField.setText(newType.getDisplayName());
                }
            }
        });

        ComboBox<FundSource> sourceBox = new ComboBox<>();
        sourceBox.getItems().add(noFundSource);
        sourceBox.getItems().addAll(store.getFundSources());
        sourceBox.setMaxWidth(Double.MAX_VALUE);
        sourceBox.setConverter(new StringConverter<>() {
            @Override
            public String toString(FundSource source) {
                if (source == null) return "";
                if (source == noFundSource) return noFundSource.getName();
                return source.getCode() + " - " + source.getName();
            }

            @Override
            public FundSource fromString(String text) {
                return null;
            }
        });
        sourceBox.setValue(findFundSource(isEdit ? existing.getFundSourceId() : null));

        CheckBox controlBox = new CheckBox("Control account");
        controlBox.setSelected(isEdit && existing.isControlAccount());

        GridPane grid = new GridPane();
        grid.setHgap(12);
        grid.setVgap(10);
        grid.setPadding(new Insets(10));
        grid.add(new Label("Account code"), 0, 0);
        grid.add(codeField, 1, 0);
        grid.add(new Label("Account name"), 0, 1);
        grid.add(nameField, 1, 1);
        grid.add(new Label("Account type"), 0, 2);
        grid.add(typeBox, 1, 2);
        grid.add(new Label("Source of funds"), 0, 3);
        grid.add(sourceBox, 1, 3);
        grid.add(controlBox, 1, 4);

        dialog.getDialogPane().setContent(grid);
        dialog.getDialogPane().getButtonTypes().addAll(ButtonType.CANCEL, ButtonType.OK);

        dialog.showAndWait().filter(ButtonType.OK::equals).ifPresent(btn -> {
            try {
                FundSource source = sourceBox.getValue();
                String sourceId = source == null || source == noFundSource ? null : source.getId();
                if (isEdit) {
                    service.updateAccount(existing, codeField.getText(), nameField.getText(),
                            typeBox.getValue(), sourceId, existing.isActive(), controlBox.isSelected());
                } else {
                    service.createAccount(codeField.getText(), nameField.getText(),
                            typeBox.getValue(), sourceId, controlBox.isSelected());
                }
                service.save();
                refresh();
            } catch (RuntimeException e) {
                AlertUtil.error("Cannot save account", e.getMessage());
            }
        });
    }

    private void showFundSourceDialog(FundSource existing) {
        boolean isEdit = existing != null;
        Dialog<ButtonType> dialog = new Dialog<>();
        dialog.setTitle(isEdit ? "Edit Source of Funds" : "Add Source of Funds");
        dialog.setHeaderText(isEdit ? "Update the funding source" : "Create a new funding source");

        TextField codeField = new TextField(isEdit ? safe(existing.getCode()) : "");
        codeField.setPromptText("e.g. CAP");
        TextField nameField = new TextField(isEdit ? safe(existing.getName()) : "");
        nameField.setPromptText("e.g. Government Capitation");
        TextArea descriptionField = new TextArea(isEdit ? safe(existing.getDescription()) : "");
        descriptionField.setPromptText("Optional description");
        descriptionField.setPrefRowCount(3);
        descriptionField.setWrapText(true);
        CheckBox activeBox = new CheckBox("Active");
        activeBox.setSelected(!isEdit || existing.isActive());

        GridPane grid = new GridPane();
        grid.setHgap(12);
        grid.setVgap(10);
        grid.setPadding(new Insets(10));
        grid.add(new Label("Source code"), 0, 0);
        grid.add(codeField, 1, 0);
        grid.add(new Label("Source name"), 0, 1);
        grid.add(nameField, 1, 1);
        grid.add(new Label("Description"), 0, 2);
        grid.add(descriptionField, 1, 2);
        grid.add(activeBox, 1, 3);

        dialog.getDialogPane().setContent(grid);
        dialog.getDialogPane().getButtonTypes().addAll(ButtonType.CANCEL, ButtonType.OK);

        dialog.showAndWait().filter(ButtonType.OK::equals).ifPresent(btn -> {
            try {
                if (isEdit) {
                    service.updateFundSource(existing, codeField.getText(), nameField.getText(),
                            descriptionField.getText(), activeBox.isSelected());
                } else {
                    service.createFundSource(codeField.getText(), nameField.getText(),
                            descriptionField.getText());
                }
                service.save();
                refresh();
            } catch (RuntimeException e) {
                AlertUtil.error("Cannot save source of funds", e.getMessage());
            }
        });
    }

    private void toggleSelectedAccount() {
        Account selected = accountTable.getSelectionModel().getSelectedItem();
        if (selected == null) {
            AlertUtil.warn("No selection", "Select an account to activate or deactivate.");
            return;
        }
        try {
            service.setAccountActive(selected, !selected.isActive());
            service.save();
            refresh();
        } catch (RuntimeException e) {
            AlertUtil.error("Cannot update account", e.getMessage());
        }
    }

    private void toggleSelectedFundSource() {
        FundSource selected = fundSourceTable.getSelectionModel().getSelectedItem();
        if (selected == null) {
            AlertUtil.warn("No selection", "Select a source of funds to activate or deactivate.");
            return;
        }
        try {
            service.setFundSourceActive(selected, !selected.isActive());
            service.save();
            refresh();
        } catch (RuntimeException e) {
            AlertUtil.error("Cannot update source of funds", e.getMessage());
        }
    }

    private FundSource findFundSource(String fundSourceId) {
        if (fundSourceId == null || fundSourceId.isBlank()) {
            return noFundSource;
        }
        return store.findFundSourceById(fundSourceId).orElse(noFundSource);
    }

    private static String safe(String value) {
        return value == null ? "" : value;
    }

    @Override
    public void refresh() {
        accountTable.refresh();
        fundSourceTable.refresh();
    }
}
