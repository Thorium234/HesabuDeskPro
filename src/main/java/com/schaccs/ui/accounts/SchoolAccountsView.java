package com.schaccs.ui.accounts;

import com.schaccs.config.AppConfig;
import com.schaccs.config.CurrencyConfig;
import com.schaccs.enums.AcademicTerm;
import com.schaccs.enums.AccountType;
import com.schaccs.model.finance.Account;
import com.schaccs.model.finance.CapitationRecord;
import com.schaccs.model.finance.FundSource;
import com.schaccs.service.Services;
import com.schaccs.service.export.PdfExportService;
import com.schaccs.service.export.SpreadsheetExportService;
import com.schaccs.service.finance.CapitationService;
import com.schaccs.service.finance.SchoolAccountService;
import com.schaccs.service.finance.SchoolAccountsPositionService;
import com.schaccs.store.AccountStore;
import com.schaccs.ui.component.Chip;
import com.schaccs.ui.layout.MainLayout;
import com.schaccs.util.AlertUtil;
import com.schaccs.util.CurrencyUtil;
import com.schaccs.util.DateUtil;
import com.schaccs.util.FileDialogMemory;
import com.schaccs.util.FileNamingUtil;
import javafx.beans.property.SimpleStringProperty;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonType;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.DatePicker;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.Tab;
import javafx.scene.control.TabPane;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableRow;
import javafx.scene.control.TableView;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.stage.FileChooser;
import javafx.util.StringConverter;

import java.io.File;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Live school funding and cash position module. Tabs:
 * <ul>
 *   <li>Cash Position — per bank account live balance, last movement, fund source, status.</li>
 *   <li>Capitation — expected vs received by year/term/vote head with tranche posting.</li>
 *   <li>Cashbook — per-account inflows/outflows with running balance and date filter.</li>
 *   <li>Reports — cash position by account, capitation utilisation, vote-head spending.</li>
 *   <li>Sources of Funds — fund source master data.</li>
 * </ul>
 */
public class SchoolAccountsView extends VBox implements MainLayout.Refreshable {

    private final SchoolAccountService service = Services.getInstance().schoolAccount();
    private final SchoolAccountsPositionService positionService = Services.getInstance().schoolAccountsPosition();
    private final CapitationService capitationService = Services.getInstance().capitation();
    private final AccountStore store = AccountStore.getInstance();

    private final TableView<SchoolAccountsPositionService.AccountPosition> accountTable = new TableView<>();
    private final TableView<FundSource> fundSourceTable = new TableView<>();
    private final TableView<CapitationRecord> capitationTable = new TableView<>();
    private final TableView<SchoolAccountsPositionService.CashbookLine> cashbookTable = new TableView<>();
    private final TableView<SchoolAccountsPositionService.CashPositionRow> cashPositionTable = new TableView<>();
    private final TableView<SchoolAccountsPositionService.CapitationUtilisationRow> utilisationTable = new TableView<>();
    private final TableView<SchoolAccountsPositionService.VoteheadSpendRow> spendTable = new TableView<>();
    private final TabPane tabPane = new TabPane();

    private final Label balanceCards = new Label();
    private final Label unallocatedBanner = new Label();
    private final Label capitationSummary = new Label();
    private final Label cashbookSummary = new Label();

    private final ComboBox<Integer> capYearBox = new ComboBox<>();
    private final ComboBox<Integer> reportYearBox = new ComboBox<>();
    private final ComboBox<AccountType> cashbookAccountBox = new ComboBox<>();
    private final DatePicker cashbookFrom = new DatePicker(LocalDate.now().withDayOfYear(1));
    private final DatePicker cashbookTo = new DatePicker(LocalDate.now());

    /** Sentinel shown in the fund-source combo box to clear the link. */
    private final FundSource noFundSource = FundSource.withId("");

    public SchoolAccountsView() {
        setSpacing(14);
        setPadding(new Insets(4));

        noFundSource.setCode("");
        noFundSource.setName("— None —");

        Label heading = new Label("School Accounts — Funding & Cash Position");
        heading.getStyleClass().add("section-title");
        Label sub = new Label("Live balances per school bank account, government capitation expected vs received, "
                + "per-account cashbooks and funding reports.");
        sub.getStyleClass().add("muted");
        sub.setWrapText(true);

        Tab accountsTab = new Tab("Cash Position");
        Tab capitationTab = new Tab("Capitation Tracking");
        Tab cashbookTab = new Tab("Account Cashbook");
        Tab reportsTab = new Tab("Reports");
        Tab sourcesTab = new Tab("Sources of Funds");
        tabPane.getTabs().addAll(accountsTab, capitationTab, cashbookTab, reportsTab, sourcesTab);
        tabPane.setTabClosingPolicy(TabPane.TabClosingPolicy.UNAVAILABLE);

        accountsTab.setContent(buildAccountsPanel());
        capitationTab.setContent(buildCapitationPanel());
        cashbookTab.setContent(buildCashbookPanel());
        reportsTab.setContent(buildReportsPanel());
        sourcesTab.setContent(buildFundSourcesPanel());

        VBox.setVgrow(tabPane, Priority.ALWAYS);
        getChildren().addAll(heading, sub, tabPane);
        refresh();
    }

    // ------------------------------------------------------------------
    // Cash position dashboard
    // ------------------------------------------------------------------

    private VBox buildAccountsPanel() {
        Label badge = new Label("Live School Accounts");
        badge.getStyleClass().add("student-header-badge");
        Label desc = new Label("Each school account is linked to its ledger account type; balances are computed "
                + "live from posted journals, fee receipts, capitation and vouchers.");
        desc.setWrapText(true);
        desc.getStyleClass().add("muted");

        balanceCards.getStyleClass().add("recon-summary-chip");
        unallocatedBanner.getStyleClass().add("warning-banner");
        unallocatedBanner.setWrapText(true);
        unallocatedBanner.setVisible(false);
        unallocatedBanner.setManaged(false);

        Button addBtn = new Button("Add Account");
        addBtn.getStyleClass().add("primary-button");
        addBtn.setOnAction(e -> showAccountDialog(null));
        Button editBtn = new Button("Edit");
        editBtn.getStyleClass().add("secondary-button");
        editBtn.setOnAction(e -> {
            var selected = accountTable.getSelectionModel().getSelectedItem();
            if (selected == null) {
                AlertUtil.warn("No selection", "Select an account to edit.");
                return;
            }
            showAccountDialog(selected.account());
        });
        Button toggleBtn = new Button("Activate / Deactivate");
        toggleBtn.getStyleClass().add("secondary-button");
        toggleBtn.setOnAction(e -> toggleSelectedAccount());
        Button cashbookBtn = new Button("Open Cashbook");
        cashbookBtn.getStyleClass().add("secondary-button");
        cashbookBtn.setOnAction(e -> openCashbookForSelected());
        Button adjustBtn = new Button("Adjust / Opening Balance...");
        adjustBtn.getStyleClass().add("secondary-button");
        adjustBtn.setOnAction(e -> showAdjustBalanceDialog());
        Button refreshBtn = new Button("Refresh");
        refreshBtn.getStyleClass().add("secondary-button");
        refreshBtn.setOnAction(e -> refresh());

        FlowPane toolbar = new FlowPane(10, 10, addBtn, editBtn, toggleBtn, cashbookBtn, adjustBtn, refreshBtn);
        toolbar.setAlignment(Pos.CENTER_LEFT);
        toolbar.getStyleClass().add("toolbar");

        setupAccountTable();

        VBox card = new VBox(10, badge, desc, balanceCards, unallocatedBanner, toolbar, accountTable);
        card.getStyleClass().add("card");
        VBox.setVgrow(accountTable, Priority.ALWAYS);
        return card;
    }

    private void setupAccountTable() {
        TableColumn<SchoolAccountsPositionService.AccountPosition, String> codeCol = new TableColumn<>("Code");
        codeCol.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().account().getCode()));
        codeCol.setPrefWidth(80);

        TableColumn<SchoolAccountsPositionService.AccountPosition, String> nameCol = new TableColumn<>("Account Name");
        nameCol.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().account().getName()));
        nameCol.setPrefWidth(220);

        TableColumn<SchoolAccountsPositionService.AccountPosition, String> typeCol = new TableColumn<>("Ledger Type");
        typeCol.setCellValueFactory(c -> new SimpleStringProperty(
                c.getValue().ledgerType() == null ? "" : c.getValue().ledgerType().getDisplayName()));
        typeCol.setPrefWidth(200);

        TableColumn<SchoolAccountsPositionService.AccountPosition, String> sourceCol = new TableColumn<>("Source of Funds");
        sourceCol.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().fundSourceName()));
        sourceCol.setPrefWidth(150);

        TableColumn<SchoolAccountsPositionService.AccountPosition, String> balanceCol = new TableColumn<>("Book Balance");
        balanceCol.setCellValueFactory(c -> new SimpleStringProperty(money(c.getValue().balance())));
        balanceCol.setPrefWidth(150);
        rightAlign(balanceCol);

        TableColumn<SchoolAccountsPositionService.AccountPosition, String> lastCol = new TableColumn<>("Last Movement");
        lastCol.setCellValueFactory(c -> new SimpleStringProperty(DateUtil.format(c.getValue().lastMovementDate())));
        lastCol.setPrefWidth(110);

        TableColumn<SchoolAccountsPositionService.AccountPosition, String> statusCol = new TableColumn<>("Status");
        statusCol.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().statusLabel()));
        statusCol.setPrefWidth(90);
        statusCol.setCellFactory(col -> new TableCell<>() {
            @Override
            protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) {
                    setGraphic(null);
                    setText(null);
                    return;
                }
                setGraphic("Active".equals(item) ? Chip.success(item) : Chip.neutral(item));
                setText(null);
            }
        });

        @SuppressWarnings("unchecked")
        var columns = new TableColumn[]{codeCol, nameCol, typeCol, sourceCol, balanceCol, lastCol, statusCol};
        accountTable.getColumns().addAll(columns);
        accountTable.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        accountTable.setPrefHeight(300);
        accountTable.setPlaceholder(new Label("No school accounts configured. Add a bank or income account to start tracking balances."));
        accountTable.setRowFactory(tv -> {
            TableRow<SchoolAccountsPositionService.AccountPosition> row = new TableRow<>();
            row.setOnMouseClicked(e -> {
                if (e.getClickCount() == 2 && !row.isEmpty()) {
                    showAccountDialog(row.getItem().account());
                }
            });
            return row;
        });
        accountTable.getSelectionModel().selectedItemProperty().addListener((obs, o, n) -> {
            if (n != null && n.bankAccount()) {
                cashbookAccountBox.setValue(n.ledgerType());
            }
        });
    }

    private void openCashbookForSelected() {
        var selected = accountTable.getSelectionModel().getSelectedItem();
        if (selected == null) {
            AlertUtil.warn("No selection", "Select an account to open its cashbook.");
            return;
        }
        cashbookAccountBox.setValue(selected.ledgerType());
        tabPane.getSelectionModel().select(2);
        refreshCashbook();
    }

    // ------------------------------------------------------------------
    // Capitation tracking
    // ------------------------------------------------------------------

    private VBox buildCapitationPanel() {
        Label badge = new Label("Government Capitation");
        badge.getStyleClass().add("student-header-badge");
        Label desc = new Label("Track expected capitation per academic year, term and vote head against received "
                + "tranches. Recording a tranche posts a balanced journal (Dr bank account / Cr capitation income) "
                + "and updates the account balance.");
        desc.setWrapText(true);
        desc.getStyleClass().add("muted");

        capYearBox.setPrefWidth(110);
        capYearBox.setOnAction(e -> refreshCapitation());
        populateYearBox(capYearBox);

        Button addExpectedBtn = new Button("Set Expected");
        addExpectedBtn.getStyleClass().add("primary-button");
        addExpectedBtn.setOnAction(e -> showExpectedDialog());

        Button trancheBtn = new Button("Record Received Tranche");
        trancheBtn.getStyleClass().add("success-button");
        trancheBtn.setOnAction(e -> showTrancheDialog());

        Button refreshBtn = new Button("Refresh");
        refreshBtn.getStyleClass().add("secondary-button");
        refreshBtn.setOnAction(e -> refreshCapitation());

        FlowPane toolbar = new FlowPane(10, 10, new Label("Academic Year:"), capYearBox,
                addExpectedBtn, trancheBtn, refreshBtn);
        toolbar.setAlignment(Pos.CENTER_LEFT);
        toolbar.getStyleClass().add("toolbar");

        capitationSummary.getStyleClass().add("muted");
        capitationSummary.setWrapText(true);

        setupCapitationTable();

        VBox card = new VBox(10, badge, desc, toolbar, capitationSummary, capitationTable);
        card.getStyleClass().add("card");
        VBox.setVgrow(capitationTable, Priority.ALWAYS);
        return card;
    }

    private void setupCapitationTable() {
        TableColumn<CapitationRecord, String> yearCol = new TableColumn<>("Year");
        yearCol.setCellValueFactory(c -> new SimpleStringProperty(String.valueOf(c.getValue().getAcademicYear())));
        yearCol.setPrefWidth(70);

        TableColumn<CapitationRecord, String> termCol = new TableColumn<>("Term");
        termCol.setCellValueFactory(c -> new SimpleStringProperty(
                c.getValue().getTerm() == null ? "" : c.getValue().getTerm().getDisplayName()));
        termCol.setPrefWidth(80);

        TableColumn<CapitationRecord, String> voteheadCol = new TableColumn<>("Vote Head");
        voteheadCol.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().getVoteheadName()));
        voteheadCol.setPrefWidth(150);

        TableColumn<CapitationRecord, String> expectedCol = new TableColumn<>("Expected");
        expectedCol.setCellValueFactory(c -> new SimpleStringProperty(money(c.getValue().getExpectedAmount())));
        expectedCol.setPrefWidth(140);
        rightAlign(expectedCol);

        TableColumn<CapitationRecord, String> receivedCol = new TableColumn<>("Received");
        receivedCol.setCellValueFactory(c -> new SimpleStringProperty(money(c.getValue().getReceivedAmount())));
        receivedCol.setPrefWidth(140);
        rightAlign(receivedCol);

        TableColumn<CapitationRecord, String> varianceCol = new TableColumn<>("Variance");
        varianceCol.setCellValueFactory(c -> new SimpleStringProperty(money(capitationService.variance(c.getValue()))));
        varianceCol.setPrefWidth(130);
        rightAlign(varianceCol);

        TableColumn<CapitationRecord, String> pctCol = new TableColumn<>("Received %");
        pctCol.setCellValueFactory(c -> new SimpleStringProperty(
                capitationService.variancePercent(c.getValue()).stripTrailingZeros().toPlainString() + "%"));
        pctCol.setPrefWidth(90);
        rightAlign(pctCol);

        TableColumn<CapitationRecord, String> statusCol = new TableColumn<>("Status");
        statusCol.setCellValueFactory(c -> new SimpleStringProperty(""));
        statusCol.setPrefWidth(120);
        statusCol.setCellFactory(col -> new TableCell<>() {
            @Override
            protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || getTableRow() == null || getTableRow().getItem() == null) {
                    setGraphic(null);
                    setText(null);
                    return;
                }
                CapitationService.Status status = capitationService.status(getTableRow().getItem());
                setGraphic(Chip.of(CapitationService.statusLabel(status),
                        CapitationService.statusCssClass(status)));
                setText(null);
            }
        });

        TableColumn<CapitationRecord, String> bankCol = new TableColumn<>("Bank / Reference");
        bankCol.setCellValueFactory(c -> new SimpleStringProperty(
                (c.getValue().getBankAccountType() == null ? "" : bankTypeLabel(c.getValue().getBankAccountType()))
                        + (c.getValue().getReference() == null ? "" : " / " + c.getValue().getReference())));
        bankCol.setPrefWidth(180);

        @SuppressWarnings("unchecked")
        var columns = new TableColumn[]{yearCol, termCol, voteheadCol, expectedCol, receivedCol,
                varianceCol, pctCol, statusCol, bankCol};
        capitationTable.getColumns().addAll(columns);
        capitationTable.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        capitationTable.setPrefHeight(320);
        capitationTable.setPlaceholder(new Label("No capitation records for this year. Click Set Expected to begin."));
    }

    private void showExpectedDialog() {
        int year = capYearBox.getValue() == null ? AppConfig.getInstance().getAcademicYear() : capYearBox.getValue();
        Dialog<ButtonType> dialog = new Dialog<>();
        com.schaccs.util.DialogTheme.apply(dialog);
        dialog.setTitle("Set Expected Capitation");
        dialog.setHeaderText("Enter expected government capitation for a term and vote head");

        ComboBox<Integer> yearBox = new ComboBox<>();
        yearBox.getItems().addAll(year - 1, year, year + 1);
        yearBox.setValue(year);
        ComboBox<AcademicTerm> termBox = new ComboBox<>();
        termBox.getItems().addAll(AcademicTerm.values());
        termBox.setValue(AcademicTerm.TERM_1);
        ComboBox<String> voteheadBox = new ComboBox<>();
        Map<String, String> voteheads = CapitationService.defaultVoteheads();
        for (Map.Entry<String, String> e : voteheads.entrySet()) {
            voteheadBox.getItems().add(e.getKey() + " - " + e.getValue());
        }
        voteheadBox.setValue(voteheadBox.getItems().get(0));
        TextField expectedField = new TextField();
        expectedField.setPromptText("e.g. 450000.00");
        TextField enrolmentField = new TextField();
        enrolmentField.setPromptText("Optional: learners");
        TextField rateField = new TextField();
        rateField.setPromptText("Optional: rate per learner");
        Button suggestBtn = new Button("Suggest = Enrolment × Rate");
        suggestBtn.getStyleClass().add("secondary-button");
        suggestBtn.setOnAction(e -> {
            try {
                int enrolment = Integer.parseInt(enrolmentField.getText().trim());
                BigDecimal rate = CurrencyConfig.money(rateField.getText().trim().replace(",", ""));
                expectedField.setText(CurrencyConfig.formatPlain(
                        CapitationService.suggestExpected(enrolment, rate)).replace(",", ""));
            } catch (Exception ex) {
                AlertUtil.warn("Invalid suggestion inputs", "Enter a whole number of learners and a valid rate.");
            }
        });
        TextField notesField = new TextField();

        GridPane grid = new GridPane();
        grid.setHgap(12);
        grid.setVgap(10);
        grid.setPadding(new Insets(10));
        grid.add(new Label("Academic year"), 0, 0);
        grid.add(yearBox, 1, 0);
        grid.add(new Label("Term"), 0, 1);
        grid.add(termBox, 1, 1);
        grid.add(new Label("Vote head"), 0, 2);
        grid.add(voteheadBox, 1, 2);
        grid.add(new Label("Expected amount"), 0, 3);
        grid.add(expectedField, 1, 3);
        grid.add(new Label("Enrolment (optional)"), 0, 4);
        grid.add(enrolmentField, 1, 4);
        grid.add(new Label("Rate per learner (optional)"), 0, 5);
        grid.add(rateField, 1, 5);
        grid.add(suggestBtn, 1, 6);
        grid.add(new Label("Notes"), 0, 7);
        grid.add(notesField, 1, 7);

        dialog.getDialogPane().setContent(grid);
        dialog.getDialogPane().getButtonTypes().addAll(ButtonType.CANCEL, ButtonType.OK);
        dialog.showAndWait().filter(ButtonType.OK::equals).ifPresent(b -> {
            try {
                String selected = voteheadBox.getValue();
                String code = selected == null ? "" : selected.split(" - ")[0];
                String name = selected == null ? code : selected.substring(selected.indexOf(" - ") + 3);
                BigDecimal expected = CurrencyConfig.money(expectedField.getText().trim().replace(",", ""));
                capitationService.setExpected(yearBox.getValue(), termBox.getValue(), code, name, expected,
                        notesField.getText().trim());
                capYearBox.setValue(yearBox.getValue());
                refreshCapitation();
            } catch (RuntimeException ex) {
                AlertUtil.error("Cannot save expected capitation", ex.getMessage());
            }
        });
    }

    private void showTrancheDialog() {
        CapitationRecord selected = capitationTable.getSelectionModel().getSelectedItem();
        if (selected == null) {
            AlertUtil.warn("No selection", "Select a capitation record first.");
            return;
        }
        Dialog<ButtonType> dialog = new Dialog<>();
        com.schaccs.util.DialogTheme.apply(dialog);
        dialog.setTitle("Record Received Capitation Tranche");
        dialog.setHeaderText("Record tranche for " + selected.getVoteheadName() + " ("
                + (selected.getTerm() == null ? "" : selected.getTerm().getDisplayName()) + " "
                + selected.getAcademicYear() + ")");

        TextField amountField = new TextField();
        amountField.setPromptText("Amount received");
        DatePicker datePicker = new DatePicker(LocalDate.now());
        ComboBox<AccountType> bankBox = new ComboBox<>();
        for (AccountType type : List.of(AccountType.BANK_TUITION, AccountType.BANK_OPERATIONS,
                AccountType.BANK_INFRASTRUCTURE, AccountType.CASH_AT_BANK)) {
            bankBox.getItems().add(type);
        }
        AccountType suggested = CapitationService.capitationIncomeAccount(
                selected.getVoteheadCode(), selected.getVoteheadName()) == AccountType.GOVT_CAPITATION_OPERATIONS
                ? AccountType.BANK_OPERATIONS
                : CapitationService.capitationIncomeAccount(selected.getVoteheadCode(), selected.getVoteheadName())
                        == AccountType.INFRASTRUCTURE_GRANT
                        ? AccountType.BANK_INFRASTRUCTURE : AccountType.BANK_TUITION;
        bankBox.setValue(suggested);
        TextField refField = new TextField();
        refField.setPromptText("Circular / reference (optional)");
        TextField notesField = new TextField();

        GridPane grid = new GridPane();
        grid.setHgap(12);
        grid.setVgap(10);
        grid.setPadding(new Insets(10));
        grid.add(new Label("Amount received"), 0, 0);
        grid.add(amountField, 1, 0);
        grid.add(new Label("Date received"), 0, 1);
        grid.add(datePicker, 1, 1);
        grid.add(new Label("Bank account credited"), 0, 2);
        grid.add(bankBox, 1, 2);
        grid.add(new Label("Circular / reference"), 0, 3);
        grid.add(refField, 1, 3);
        grid.add(new Label("Notes"), 0, 4);
        grid.add(notesField, 1, 4);

        dialog.getDialogPane().setContent(grid);
        dialog.getDialogPane().getButtonTypes().addAll(ButtonType.CANCEL, ButtonType.OK);
        dialog.showAndWait().filter(ButtonType.OK::equals).ifPresent(b -> {
            try {
                BigDecimal amount = CurrencyConfig.money(amountField.getText().trim().replace(",", ""));
                capitationService.recordTranche(selected, amount, datePicker.getValue(),
                        bankBox.getValue(), refField.getText(), notesField.getText());
                refreshCapitation();
                refreshAccounts();
                AlertUtil.info("Tranche recorded",
                        "Posted " + money(amount) + " to " + bankBox.getValue().getDisplayName() + ".");
            } catch (RuntimeException ex) {
                AlertUtil.error("Cannot record tranche", ex.getMessage());
            }
        });
    }

    // ------------------------------------------------------------------
    // Cashbook
    // ------------------------------------------------------------------

    private VBox buildCashbookPanel() {
        Label badge = new Label("Account Cashbook");
        badge.getStyleClass().add("student-header-badge");

        cashbookAccountBox.getItems().setAll(AccountType.values());
        cashbookAccountBox.setConverter(new StringConverter<>() {
            @Override
            public String toString(AccountType type) {
                return type == null ? "" : type.getCode() + " - " + type.getDisplayName();
            }

            @Override
            public AccountType fromString(String text) {
                return null;
            }
        });
        cashbookAccountBox.setPrefWidth(260);
        cashbookAccountBox.setValue(AccountType.BANK_TUITION);
        cashbookAccountBox.setOnAction(e -> refreshCashbook());
        cashbookFrom.setPrefWidth(140);
        cashbookTo.setPrefWidth(140);

        Button filterBtn = new Button("Apply Filter");
        filterBtn.getStyleClass().add("primary-button");
        filterBtn.setOnAction(e -> refreshCashbook());
        Button exportCsvBtn = new Button("Export CSV");
        exportCsvBtn.getStyleClass().add("secondary-button");
        exportCsvBtn.setOnAction(e -> exportCashbookCsv());
        Button exportPdfBtn = new Button("Export PDF");
        exportPdfBtn.getStyleClass().add("secondary-button");
        exportPdfBtn.setOnAction(e -> exportCashbookPdf());

        FlowPane toolbar = new FlowPane(10, 10, new Label("Account:"), cashbookAccountBox,
                new Label("From:"), cashbookFrom, new Label("To:"), cashbookTo,
                filterBtn, exportCsvBtn, exportPdfBtn);
        toolbar.setAlignment(Pos.CENTER_LEFT);
        toolbar.getStyleClass().add("toolbar");

        cashbookSummary.getStyleClass().add("muted");
        cashbookSummary.setWrapText(true);
        setupCashbookTable();

        VBox card = new VBox(10, badge, toolbar, cashbookSummary, cashbookTable);
        card.getStyleClass().add("card");
        VBox.setVgrow(cashbookTable, Priority.ALWAYS);
        return card;
    }

    private void setupCashbookTable() {
        TableColumn<SchoolAccountsPositionService.CashbookLine, String> dateCol = new TableColumn<>("Date");
        dateCol.setCellValueFactory(c -> new SimpleStringProperty(DateUtil.format(c.getValue().date())));
        dateCol.setPrefWidth(100);

        TableColumn<SchoolAccountsPositionService.CashbookLine, String> refCol = new TableColumn<>("Reference");
        refCol.setCellValueFactory(c -> new SimpleStringProperty(safe(c.getValue().reference())));
        refCol.setPrefWidth(150);

        TableColumn<SchoolAccountsPositionService.CashbookLine, String> descCol = new TableColumn<>("Description");
        descCol.setCellValueFactory(c -> new SimpleStringProperty(safe(c.getValue().description())));
        descCol.setPrefWidth(300);

        TableColumn<SchoolAccountsPositionService.CashbookLine, String> debitCol = new TableColumn<>("Debit (In)");
        debitCol.setCellValueFactory(c -> new SimpleStringProperty(
                c.getValue().inflow() ? money(c.getValue().amount()) : ""));
        debitCol.setPrefWidth(130);
        rightAlign(debitCol);

        TableColumn<SchoolAccountsPositionService.CashbookLine, String> creditCol = new TableColumn<>("Credit (Out)");
        creditCol.setCellValueFactory(c -> new SimpleStringProperty(
                !c.getValue().inflow() ? money(c.getValue().amount()) : ""));
        creditCol.setPrefWidth(130);
        rightAlign(creditCol);

        TableColumn<SchoolAccountsPositionService.CashbookLine, String> runningCol = new TableColumn<>("Running Balance");
        runningCol.setCellValueFactory(c -> new SimpleStringProperty(money(c.getValue().runningBalance())));
        runningCol.setPrefWidth(150);
        rightAlign(runningCol);

        @SuppressWarnings("unchecked")
        var columns = new TableColumn[]{dateCol, refCol, descCol, debitCol, creditCol, runningCol};
        cashbookTable.getColumns().addAll(columns);
        cashbookTable.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        cashbookTable.setPrefHeight(360);
        cashbookTable.setPlaceholder(new Label("No movements for this account in the selected period."));
    }

    private void refreshCashbook() {
        AccountType type = cashbookAccountBox.getValue();
        List<SchoolAccountsPositionService.CashbookLine> lines =
                positionService.cashbook(type, cashbookFrom.getValue(), cashbookTo.getValue());
        cashbookTable.getItems().setAll(lines);
        BigDecimal closing = lines.isEmpty() ? CurrencyConfig.zero()
                : lines.get(lines.size() - 1).runningBalance();
        cashbookSummary.setText((type == null ? "" : type.getDisplayName()) + " — " + lines.size()
                + " movement(s), closing balance " + money(closing)
                + (cashbookFrom.getValue() != null || cashbookTo.getValue() != null
                ? " for selected dates" : " (all dates)"));
    }

    private void exportCashbookCsv() {
        AccountType type = cashbookAccountBox.getValue();
        if (type == null) {
            AlertUtil.warn("Select account", "Choose an account to export.");
            return;
        }
        FileChooser chooser = new FileChooser();
        FileDialogMemory.applyTo(chooser);
        chooser.setTitle("Export Account Cashbook");
        chooser.getExtensionFilters().addAll(
                new FileChooser.ExtensionFilter("CSV files", "*.csv"),
                new FileChooser.ExtensionFilter("Excel files", "*.xlsx"));
        chooser.setInitialFileName(FileNamingUtil.suggest("cashbook-" + type.getCode() + ".csv"));
        File file = chooser.showSaveDialog(getScene() != null ? getScene().getWindow() : null);
        if (file == null) return;
        FileDialogMemory.remember(file);
        try {
            List<String> headers = List.of("Date", "Reference", "Description", "Debit", "Credit", "Running Balance");
            List<List<String>> rows = cashbookTable.getItems().stream().map(l -> List.of(
                    DateUtil.format(l.date()), safe(l.reference()), safe(l.description()),
                    l.inflow() ? CurrencyUtil.formatPlain(l.amount()) : "",
                    !l.inflow() ? CurrencyUtil.formatPlain(l.amount()) : "",
                    CurrencyUtil.formatPlain(l.runningBalance()))).toList();
            new SpreadsheetExportService().export(file.toPath(), "Cashbook " + type.getDisplayName(), headers, rows);
            AlertUtil.info("Export complete", "Cashbook exported to:\n" + file.getAbsolutePath());
        } catch (Exception e) {
            AlertUtil.error("Export failed", e.getMessage());
        }
    }

    private void exportCashbookPdf() {
        AccountType type = cashbookAccountBox.getValue();
        if (type == null) {
            AlertUtil.warn("Select account", "Choose an account to export.");
            return;
        }
        FileChooser chooser = new FileChooser();
        FileDialogMemory.applyTo(chooser);
        chooser.setTitle("Export Account Cashbook PDF");
        chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("PDF files", "*.pdf"));
        chooser.setInitialFileName(FileNamingUtil.suggest("cashbook-" + type.getCode() + ".pdf"));
        File file = chooser.showSaveDialog(getScene() != null ? getScene().getWindow() : null);
        if (file == null) return;
        FileDialogMemory.remember(file);
        try {
            List<String> headers = List.of("Date", "Reference", "Description", "Debit", "Credit", "Balance");
            List<List<String>> rows = cashbookTable.getItems().stream().map(l -> List.of(
                    DateUtil.format(l.date()), safe(l.reference()), safe(l.description()),
                    l.inflow() ? CurrencyUtil.formatPlain(l.amount()) : "",
                    !l.inflow() ? CurrencyUtil.formatPlain(l.amount()) : "",
                    CurrencyUtil.formatPlain(l.runningBalance()))).toList();
            new PdfExportService().exportTable(file.toPath(), "Account Cashbook — " + type.getDisplayName(),
                    headers, rows);
            AlertUtil.info("PDF exported", "Cashbook saved to:\n" + file.getAbsolutePath());
        } catch (Exception e) {
            AlertUtil.error("PDF export failed", e.getMessage());
        }
    }

    // ------------------------------------------------------------------
    // Reports
    // ------------------------------------------------------------------

    private VBox buildReportsPanel() {
        Label badge = new Label("Funding & Cash Reports");
        badge.getStyleClass().add("student-header-badge");
        Label desc = new Label("Board/audit-ready reports: cash position by account, capitation utilisation "
                + "(expected vs received) and vote-head spending against source. Export to CSV or PDF.");
        desc.setWrapText(true);
        desc.getStyleClass().add("muted");

        reportYearBox.setPrefWidth(110);
        reportYearBox.setOnAction(e -> refreshReports());
        populateYearBox(reportYearBox);

        Button refreshBtn = new Button("Refresh");
        refreshBtn.getStyleClass().add("secondary-button");
        refreshBtn.setOnAction(e -> refreshReports());
        Button cashPdf = new Button("Cash Position PDF");
        cashPdf.getStyleClass().add("secondary-button");
        cashPdf.setOnAction(e -> exportReportPdf("Cash Position by Account", cashPositionHeaders(), cashPositionRows()));
        Button cashCsv = new Button("Cash Position CSV");
        cashCsv.getStyleClass().add("secondary-button");
        cashCsv.setOnAction(e -> exportReportCsv("cash-position", "Cash Position by Account",
                cashPositionHeaders(), cashPositionRows()));
        Button capPdf = new Button("Capitation Utilisation PDF");
        capPdf.getStyleClass().add("secondary-button");
        capPdf.setOnAction(e -> exportReportPdf("Capitation Utilisation " + reportYear(),
                capitationHeaders(), capitationRows()));
        Button capCsv = new Button("Capitation Utilisation CSV");
        capCsv.getStyleClass().add("secondary-button");
        capCsv.setOnAction(e -> exportReportCsv("capitation-utilisation", "Capitation Utilisation " + reportYear(),
                capitationHeaders(), capitationRows()));

        FlowPane toolbar = new FlowPane(10, 10, new Label("Year:"), reportYearBox,
                refreshBtn, cashPdf, cashCsv, capPdf, capCsv);
        toolbar.setAlignment(Pos.CENTER_LEFT);
        toolbar.getStyleClass().add("toolbar");

        setupReportTables();

        VBox cashCard = new VBox(8, new Label("Cash Position by Account"), cashPositionTable);
        cashCard.getStyleClass().add("card");
        VBox.setVgrow(cashPositionTable, Priority.ALWAYS);

        VBox capCard = new VBox(8, new Label("Capitation Utilisation (Expected vs Received)"), utilisationTable);
        capCard.getStyleClass().add("card");
        VBox.setVgrow(utilisationTable, Priority.ALWAYS);

        VBox spendCard = new VBox(8, new Label("Vote-head Spending"), spendTable);
        spendCard.getStyleClass().add("card");
        VBox.setVgrow(spendTable, Priority.ALWAYS);

        VBox box = new VBox(12, badge, desc, toolbar, cashCard, capCard, spendCard);
        return box;
    }

    private void setupReportTables() {
        TableColumn<SchoolAccountsPositionService.CashPositionRow, String> acctCol = new TableColumn<>("Account");
        acctCol.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().accountName()));
        acctCol.setPrefWidth(220);
        TableColumn<SchoolAccountsPositionService.CashPositionRow, String> srcCol = new TableColumn<>("Source of Funds");
        srcCol.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().fundSourceName()));
        srcCol.setPrefWidth(150);
        TableColumn<SchoolAccountsPositionService.CashPositionRow, String> inCol = new TableColumn<>("Inflows");
        inCol.setCellValueFactory(c -> new SimpleStringProperty(money(c.getValue().totalInflows())));
        inCol.setPrefWidth(130);
        rightAlign(inCol);
        TableColumn<SchoolAccountsPositionService.CashPositionRow, String> outCol = new TableColumn<>("Outflows");
        outCol.setCellValueFactory(c -> new SimpleStringProperty(money(c.getValue().totalOutflows())));
        outCol.setPrefWidth(130);
        rightAlign(outCol);
        TableColumn<SchoolAccountsPositionService.CashPositionRow, String> balCol = new TableColumn<>("Balance");
        balCol.setCellValueFactory(c -> new SimpleStringProperty(money(c.getValue().balance())));
        balCol.setPrefWidth(140);
        rightAlign(balCol);
        TableColumn<SchoolAccountsPositionService.CashPositionRow, String> lastCol = new TableColumn<>("Last Movement");
        lastCol.setCellValueFactory(c -> new SimpleStringProperty(DateUtil.format(c.getValue().lastMovementDate())));
        lastCol.setPrefWidth(110);
        @SuppressWarnings("unchecked")
        var cpCols = new TableColumn[]{acctCol, srcCol, inCol, outCol, balCol, lastCol};
        cashPositionTable.getColumns().addAll(cpCols);
        cashPositionTable.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        cashPositionTable.setPrefHeight(220);
        cashPositionTable.setPlaceholder(new Label("No bank accounts to report."));

        TableColumn<SchoolAccountsPositionService.CapitationUtilisationRow, String> termCol = new TableColumn<>("Term");
        termCol.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().term()));
        termCol.setPrefWidth(90);
        TableColumn<SchoolAccountsPositionService.CapitationUtilisationRow, String> vhCol = new TableColumn<>("Vote Head");
        vhCol.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().voteheadName()));
        vhCol.setPrefWidth(160);
        TableColumn<SchoolAccountsPositionService.CapitationUtilisationRow, String> expCol = new TableColumn<>("Expected");
        expCol.setCellValueFactory(c -> new SimpleStringProperty(money(c.getValue().expected())));
        expCol.setPrefWidth(140);
        rightAlign(expCol);
        TableColumn<SchoolAccountsPositionService.CapitationUtilisationRow, String> recCol = new TableColumn<>("Received");
        recCol.setCellValueFactory(c -> new SimpleStringProperty(money(c.getValue().received())));
        recCol.setPrefWidth(140);
        rightAlign(recCol);
        TableColumn<SchoolAccountsPositionService.CapitationUtilisationRow, String> varCol = new TableColumn<>("Variance");
        varCol.setCellValueFactory(c -> new SimpleStringProperty(money(c.getValue().variance())));
        varCol.setPrefWidth(130);
        rightAlign(varCol);
        TableColumn<SchoolAccountsPositionService.CapitationUtilisationRow, String> statCol = new TableColumn<>("Status");
        statCol.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().status()));
        statCol.setPrefWidth(130);
        @SuppressWarnings("unchecked")
        var cuCols = new TableColumn[]{termCol, vhCol, expCol, recCol, varCol, statCol};
        utilisationTable.getColumns().addAll(cuCols);
        utilisationTable.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        utilisationTable.setPrefHeight(220);
        utilisationTable.setPlaceholder(new Label("No capitation records for the selected year."));

        TableColumn<SchoolAccountsPositionService.VoteheadSpendRow, String> spCode = new TableColumn<>("Vote Head");
        spCode.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().voteheadCode()));
        spCode.setPrefWidth(160);
        TableColumn<SchoolAccountsPositionService.VoteheadSpendRow, String> spAcct = new TableColumn<>("Expense Account");
        spAcct.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().expenseAccount() == null
                ? "" : c.getValue().expenseAccount().getDisplayName()));
        spAcct.setPrefWidth(220);
        TableColumn<SchoolAccountsPositionService.VoteheadSpendRow, String> spSpent = new TableColumn<>("Spent");
        spSpent.setCellValueFactory(c -> new SimpleStringProperty(money(c.getValue().spent())));
        spSpent.setPrefWidth(140);
        rightAlign(spSpent);
        TableColumn<SchoolAccountsPositionService.VoteheadSpendRow, String> spBudget = new TableColumn<>("Budget");
        spBudget.setCellValueFactory(c -> new SimpleStringProperty(money(c.getValue().budget())));
        spBudget.setPrefWidth(140);
        rightAlign(spBudget);
        TableColumn<SchoolAccountsPositionService.VoteheadSpendRow, String> spRem = new TableColumn<>("Remaining");
        spRem.setCellValueFactory(c -> new SimpleStringProperty(money(c.getValue().remaining())));
        spRem.setPrefWidth(140);
        rightAlign(spRem);
        @SuppressWarnings("unchecked")
        var spCols = new TableColumn[]{spCode, spAcct, spSpent, spBudget, spRem};
        spendTable.getColumns().addAll(spCols);
        spendTable.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        spendTable.setPrefHeight(200);
        spendTable.setPlaceholder(new Label("No vote-head spending posted yet."));
    }

    private List<String> cashPositionHeaders() {
        return List.of("Account", "Source of Funds", "Inflows", "Outflows", "Balance", "Last Movement");
    }

    private List<List<String>> cashPositionRows() {
        List<List<String>> rows = new ArrayList<>();
        for (var r : cashPositionTable.getItems()) {
            rows.add(List.of(r.accountName(), safe(r.fundSourceName()),
                    CurrencyUtil.formatPlain(r.totalInflows()), CurrencyUtil.formatPlain(r.totalOutflows()),
                    CurrencyUtil.formatPlain(r.balance()), DateUtil.format(r.lastMovementDate())));
        }
        return rows;
    }

    private List<String> capitationHeaders() {
        return List.of("Term", "Vote Head", "Expected", "Received", "Variance", "Status");
    }

    private List<List<String>> capitationRows() {
        List<List<String>> rows = new ArrayList<>();
        for (var r : utilisationTable.getItems()) {
            rows.add(List.of(r.term(), r.voteheadName(),
                    CurrencyUtil.formatPlain(r.expected()), CurrencyUtil.formatPlain(r.received()),
                    CurrencyUtil.formatPlain(r.variance()), r.status()));
        }
        return rows;
    }

    private void exportReportPdf(String title, List<String> headers, List<List<String>> rows) {
        FileChooser chooser = new FileChooser();
        FileDialogMemory.applyTo(chooser);
        chooser.setTitle("Export " + title);
        chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("PDF files", "*.pdf"));
        chooser.setInitialFileName(FileNamingUtil.suggest(title.toLowerCase().replaceAll("[^a-z0-9]+", "-") + ".pdf"));
        File file = chooser.showSaveDialog(getScene() != null ? getScene().getWindow() : null);
        if (file == null) return;
        FileDialogMemory.remember(file);
        try {
            new PdfExportService().exportTable(file.toPath(), title, headers, rows);
            AlertUtil.info("PDF exported", "Saved to:\n" + file.getAbsolutePath());
        } catch (Exception e) {
            AlertUtil.error("PDF export failed", e.getMessage());
        }
    }

    private void exportReportCsv(String slug, String title, List<String> headers, List<List<String>> rows) {
        FileChooser chooser = new FileChooser();
        FileDialogMemory.applyTo(chooser);
        chooser.setTitle("Export " + title);
        chooser.getExtensionFilters().addAll(
                new FileChooser.ExtensionFilter("CSV files", "*.csv"),
                new FileChooser.ExtensionFilter("Excel files", "*.xlsx"));
        chooser.setInitialFileName(FileNamingUtil.suggest(slug + ".csv"));
        File file = chooser.showSaveDialog(getScene() != null ? getScene().getWindow() : null);
        if (file == null) return;
        FileDialogMemory.remember(file);
        try {
            new SpreadsheetExportService().export(file.toPath(), title, headers, rows);
            AlertUtil.info("Export complete", "Saved to:\n" + file.getAbsolutePath());
        } catch (Exception e) {
            AlertUtil.error("Export failed", e.getMessage());
        }
    }

    private int reportYear() {
        return reportYearBox.getValue() == null ? AppConfig.getInstance().getAcademicYear() : reportYearBox.getValue();
    }

    // ------------------------------------------------------------------
    // Sources of funds
    // ------------------------------------------------------------------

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

        FlowPane toolbar = new FlowPane(10, 10, addBtn, editBtn, toggleBtn, refreshBtn);
        toolbar.setAlignment(Pos.CENTER_LEFT);
        toolbar.getStyleClass().add("toolbar");

        setupFundSourceTable();

        VBox card = new VBox(10, badge, sub, toolbar, fundSourceTable);
        card.getStyleClass().add("card");
        VBox.setVgrow(fundSourceTable, Priority.ALWAYS);
        return card;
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
        statusCol.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().isActive() ? "Active" : "Inactive"));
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

    // ------------------------------------------------------------------
    // CRUD dialogs (accounts + fund sources)
    // ------------------------------------------------------------------

    private void showAdjustBalanceDialog() {
        Dialog<ButtonType> dialog = new Dialog<>();
        com.schaccs.util.DialogTheme.apply(dialog);
        dialog.setTitle("Adjust / Opening Balance");
        dialog.setHeaderText("Manually set or adjust a school account's book balance");
        Label hint = new Label("Posts a balanced journal against Opening Balance Equity (positive adds, "
                + "negative reduces). The adjustment appears in the account cashbook and is audited.");
        hint.getStyleClass().add("muted");
        hint.setWrapText(true);

        ComboBox<AccountType> accountBox = new ComboBox<>();
        var selectedPos = accountTable.getSelectionModel().getSelectedItem();
        List<AccountType> types = new ArrayList<>();
        for (var p : positionService.positions()) {
            if (p.ledgerType() != null) {
                types.add(p.ledgerType());
            }
        }
        if (types.isEmpty()) {
            types.addAll(java.util.Arrays.asList(AccountType.values()));
        }
        accountBox.getItems().setAll(types);
        accountBox.setValue(selectedPos != null && selectedPos.ledgerType() != null
                ? selectedPos.ledgerType() : types.get(0));
        TextField amountField = new TextField();
        amountField.setPromptText("e.g. 150000.00 (negative to reduce)");
        DatePicker datePicker = new DatePicker(LocalDate.now());
        TextField reasonField = new TextField();
        reasonField.setPromptText("Required: e.g. opening balance per bank statement");

        GridPane grid = new GridPane();
        grid.setHgap(12);
        grid.setVgap(10);
        grid.setPadding(new Insets(10));
        grid.add(hint, 0, 0, 2, 1);
        grid.add(new Label("Account"), 0, 1);
        grid.add(accountBox, 1, 1);
        grid.add(new Label("Amount (signed)"), 0, 2);
        grid.add(amountField, 1, 2);
        grid.add(new Label("Date"), 0, 3);
        grid.add(datePicker, 1, 3);
        grid.add(new Label("Reason / note"), 0, 4);
        grid.add(reasonField, 1, 4);

        dialog.getDialogPane().setContent(grid);
        dialog.getDialogPane().getButtonTypes().addAll(ButtonType.CANCEL, ButtonType.OK);
        dialog.showAndWait().filter(ButtonType.OK::equals).ifPresent(b -> {
            try {
                BigDecimal amount = CurrencyConfig.money(amountField.getText().trim().replace(",", ""));
                String ref = positionService.adjustBalance(accountBox.getValue(), amount,
                        datePicker.getValue(), reasonField.getText());
                refresh();
                AlertUtil.info("Balance adjusted", "Posted " + money(amount) + " to "
                        + accountBox.getValue().getDisplayName() + " (ref " + ref + ").");
            } catch (RuntimeException ex) {
                AlertUtil.error("Cannot adjust balance", ex.getMessage());
            }
        });
    }

    private void showAccountDialog(Account existing) {
        boolean isEdit = existing != null;
        Dialog<ButtonType> dialog = new Dialog<>();
        com.schaccs.util.DialogTheme.apply(dialog);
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

        TextField openingBalanceField = new TextField();
        openingBalanceField.setPromptText("Optional opening balance (e.g. 125000.00)");
        if (isEdit) {
            openingBalanceField.setDisable(true);
            openingBalanceField.setPromptText("Use Adjust / Opening Balance... after saving");
        }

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
        grid.add(new Label("Opening balance"), 0, 4);
        grid.add(openingBalanceField, 1, 4);
        grid.add(controlBox, 1, 5);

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
                    Account created = service.createAccount(codeField.getText(), nameField.getText(),
                            typeBox.getValue(), sourceId, controlBox.isSelected());
                    String openingText = openingBalanceField.getText() == null
                            ? "" : openingBalanceField.getText().trim();
                    if (!openingText.isEmpty()) {
                        BigDecimal opening = CurrencyConfig.money(openingText.replace(",", ""));
                        if (opening.signum() > 0) {
                            positionService.setOpeningBalance(created.getAccountType(), opening,
                                    LocalDate.now(), "Opening balance for new account");
                        }
                    }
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
        com.schaccs.util.DialogTheme.apply(dialog);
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
        var selected = accountTable.getSelectionModel().getSelectedItem();
        if (selected == null) {
            AlertUtil.warn("No selection", "Select an account to activate or deactivate.");
            return;
        }
        try {
            service.setAccountActive(selected.account(), !selected.account().isActive());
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

    // ------------------------------------------------------------------
    // Refresh helpers
    // ------------------------------------------------------------------

    private void populateYearBox(ComboBox<Integer> box) {
        Integer current = box.getValue();
        int base = AppConfig.getInstance().getAcademicYear();
        List<Integer> years = new ArrayList<>();
        for (int y = base + 1; y >= base - 3; y--) {
            years.add(y);
        }
        box.getItems().setAll(years);
        box.setValue(current != null && years.contains(current) ? current : base);
    }

    private void refreshAccounts() {
        List<SchoolAccountsPositionService.AccountPosition> positions = positionService.positions();
        accountTable.getItems().setAll(positions);

        BigDecimal bankTotal = CurrencyConfig.zero();
        int bankCount = 0;
        for (var p : positions) {
            if (p.bankAccount()) {
                bankTotal = bankTotal.add(p.balance());
                bankCount++;
            }
        }
        balanceCards.setText("Bank accounts: " + bankCount + "  ·  Total cash & bank: " + money(bankTotal));

        BigDecimal unallocated = positionService.unallocatedBankFunds();
        if (unallocated.signum() > 0) {
            unallocatedBanner.setText("⚠ " + money(unallocated)
                    + " received into bank accounts is not yet allocated to a vote head. "
                    + "Review receipts/transactions so every receipt is tagged to its purpose.");
            unallocatedBanner.setVisible(true);
            unallocatedBanner.setManaged(true);
        } else {
            unallocatedBanner.setVisible(false);
            unallocatedBanner.setManaged(false);
        }
    }

    private void refreshCapitation() {
        int year = capYearBox.getValue() == null ? AppConfig.getInstance().getAcademicYear() : capYearBox.getValue();
        List<CapitationRecord> records = capitationService.recordsForYear(year);
        capitationTable.getItems().setAll(records);
        var totals = capitationService.totalsForYear(year);
        capitationSummary.setText("Year " + year + " — Expected " + money(totals.expected())
                + " · Received " + money(totals.received())
                + " · Variance " + money(totals.variance())
                + " · " + totals.receivedPercent().stripTrailingZeros().toPlainString() + "% received");
    }

    private void refreshReports() {
        cashPositionTable.getItems().setAll(positionService.cashPosition());
        utilisationTable.getItems().setAll(positionService.capitationUtilisation(reportYear()));
        spendTable.getItems().setAll(positionService.voteheadSpending());
    }

    private static <T> void rightAlign(TableColumn<T, String> column) {
        column.getStyleClass().add("numeric-column");
        column.setStyle("-fx-alignment: CENTER-RIGHT;");
    }

    private static String money(BigDecimal amount) {
        return "KES " + CurrencyUtil.formatPlain(amount == null ? CurrencyConfig.zero() : amount);
    }

    private static String bankTypeLabel(String typeName) {
        try {
            return AccountType.valueOf(typeName).getDisplayName();
        } catch (Exception e) {
            return typeName;
        }
    }

    private static String safe(String value) {
        return value == null ? "" : value;
    }

    @Override
    public void refresh() {
        populateYearBox(capYearBox);
        populateYearBox(reportYearBox);
        refreshAccounts();
        refreshCapitation();
        refreshCashbook();
        refreshReports();
        fundSourceTable.refresh();
    }
}
