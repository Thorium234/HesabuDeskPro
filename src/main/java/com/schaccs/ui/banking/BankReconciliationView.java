package com.schaccs.ui.banking;

import com.schaccs.config.CurrencyConfig;
import com.schaccs.enums.AccountType;
import com.schaccs.model.finance.BankReconciliation;
import com.schaccs.model.finance.BankStatementEntry;
import com.schaccs.repository.PersistenceService;
import com.schaccs.service.Services;
import com.schaccs.service.finance.BankReconciliationService;
import com.schaccs.service.finance.BankStatementImportService;
import com.schaccs.service.finance.BankStatementAllocationService;
import com.schaccs.service.finance.BankStatementMatcher;
import com.schaccs.model.student.Student;
import com.schaccs.store.StudentStore;
import com.schaccs.store.BankReconciliationStore;
import com.schaccs.store.BankStatementStore;
import com.schaccs.ui.component.Chip;
import com.schaccs.ui.layout.MainLayout;
import com.schaccs.util.AlertUtil;
import com.schaccs.util.CurrencyUtil;
import com.schaccs.util.DateUtil;
import com.schaccs.util.FileDialogMemory;
import com.schaccs.util.FileNamingUtil;
import javafx.beans.property.SimpleStringProperty;
import javafx.collections.FXCollections;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonType;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.DatePicker;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import org.kordamp.ikonli.fontawesome5.FontAwesomeSolid;
import org.kordamp.ikonli.javafx.FontIcon;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.function.Function;

public class BankReconciliationView extends VBox implements MainLayout.Refreshable {

    private static final List<AccountType> BANK_ACCOUNTS = List.of(
            AccountType.BANK_TUITION, AccountType.BANK_BOARDING,
            AccountType.BANK_INFRASTRUCTURE, AccountType.CASH_AT_BANK);

    private final BankReconciliationService service = Services.getInstance().bankReconciliation();
    private final BankReconciliationStore store = BankReconciliationStore.getInstance();

    private final TableView<BankReconciliation> listTable = new TableView<>();
    private final TextField statementBalanceField = new TextField();
    private final TextField bookBalanceField = new TextField();
    private final DatePicker statementDate = new DatePicker(LocalDate.now());
    private final TextArea notesArea = new TextArea();
    private final TableView<BankReconciliation.ReconciliationItem> itemsTable = new TableView<>();
    private final TextField itemTypeField = new TextField();
    private final TextField itemRefField = new TextField();
    private final TextField itemDescField = new TextField();
    private final TextField itemAmountField = new TextField();
    private final ComboBox<AccountType> bankSelector = new ComboBox<>();
    private final TableView<BankStatementEntry> statementTable = new TableView<>();
    private final TableView<BankStatementAllocationService.MismatchRow> mismatchTable = new TableView<>();
    private final BankStatementAllocationService allocationService = new BankStatementAllocationService();
    private final Label mismatchSummary = new Label();
    private final Button assignMismatchBtn = new Button("Assign to Student...");
    private final Button ignoreMismatchBtn = new Button("Ignore Entry...");
    private final Button recheckMismatchBtn = new Button("Re-check Now");
    private final TextField receiptAdmField = new TextField();
    private final TextField receiptAmountField = new TextField();
    private final TextField chargeAmountField = new TextField();
    private final TextField sweepAmountField = new TextField();

    private final Button finalizeBtn = new Button("Finalize Reconciliation");
    private final Button addItemBtn = new Button("Add Item");
    private final Button markClearedBtn = new Button("Mark Selected Cleared");
    private final Button exportCsvBtn = new Button("Export CSV");
    private final Button exportPdfBtn = new Button("Export PDF Statement");

    private final Label listSummary = new Label();
    private final Label itemsSummary = new Label();
    private final Label statementSummary = new Label();
    private final Label selectedChipBox = new Label();
    private final Label reconciledAccountLabel = new Label();

    private final VBox listEmptyState = buildEmptyState(
            FontAwesomeSolid.LANDMARK,
            "No reconciliations yet",
            "Start by creating a new bank reconciliation to match your book balances with bank statements.",
            "New Reconciliation", this::createReconciliation);
    private final VBox itemsEmptyState = buildEmptyState(
            FontAwesomeSolid.LIST_ALT,
            "No reconciliation items yet",
            "Select a reconciliation or create a new one to load uncleared cashbook items. "
                    + "You can also add an item manually below.",
            null, null);
    private final VBox statementEmptyState = buildEmptyState(
            FontAwesomeSolid.FILE_INVOICE,
            "No statement entries yet",
            "Import a bank statement (PDF, Excel or CSV) to match statement lines against your cashbook.",
            null, null);

    public BankReconciliationView() {
        setSpacing(14);
        setPadding(new Insets(4));

        Label heading = new Label("Bank Reconciliation");
        heading.getStyleClass().add("section-title");
        Label sub = new Label("Compare book balances against bank statements, match cashbook items and finalize the period.");
        sub.getStyleClass().add("muted");
        sub.setWrapText(true);

        bankSelector.getItems().setAll(BANK_ACCOUNTS);
        bankSelector.setValue(AccountType.BANK_BOARDING);
        bankSelector.setOnAction(e -> {
            updateBookBalance();
            updateReconciledAccountLabel();
        });

        buildListTable();
        buildItemsTable();
        buildStatementTable();

        listTable.getSelectionModel().selectedItemProperty().addListener((obs, o, rec) -> {
            if (rec != null) {
                itemsTable.getItems().setAll(rec.getItems());
                statementBalanceField.setText(CurrencyUtil.formatPlain(rec.getStatementBalance()));
                bookBalanceField.setText(CurrencyUtil.formatPlain(rec.getBookBalance()));
                if (rec.getStatementDate() != null) {
                    statementDate.setValue(rec.getStatementDate());
                }
                notesArea.setText(rec.getNotes() == null ? "" : rec.getNotes());
                if (rec.getBankAccountType() != null) {
                    try {
                        AccountType at = AccountType.valueOf(rec.getBankAccountType());
                        if (bankSelector.getItems().contains(at)) {
                            bankSelector.setValue(at);
                        }
                    } catch (IllegalArgumentException ignored) {
                        // keep current selection
                    }
                }
            } else {
                itemsTable.getItems().clear();
            }
            updateActionState();
            updateReconciledAccountLabel();
        });

        // ---- Header / toolbar card ----
        reconciledAccountLabel.getStyleClass().add("recon-summary-chip");
        reconciledAccountLabel.setWrapText(true);
        VBox headerCard = new VBox(12, heading, sub, reconciledAccountLabel, buildToolbar());
        headerCard.getStyleClass().addAll("card", "recon-header-card");

        // ---- New Reconciliation card ----
        VBox newCard = buildNewReconciliationCard();

        // ---- Reconciliations list card ----
        listSummary.getStyleClass().add("muted");
        VBox listCard = new VBox(10,
                cardHeader("Reconciliations", listSummary, null),
                listTable);
        listCard.getStyleClass().addAll("card", "recon-card");
        listCard.setMinHeight(260);
        VBox.setVgrow(listTable, Priority.ALWAYS);

        // ---- Reconciliation Items card ----
        itemsSummary.getStyleClass().add("muted");
        itemsSummary.setWrapText(true);
        VBox itemsCard = new VBox(10,
                cardHeader("Reconciliation Items", itemsSummary, null),
                itemsTable,
                buildItemForm());
        itemsCard.getStyleClass().addAll("card", "recon-card");
        itemsCard.setMinHeight(320);
        VBox.setVgrow(itemsTable, Priority.ALWAYS);

        // ---- Statement entries card ----
        statementSummary.getStyleClass().add("muted");
        statementSummary.setWrapText(true);
        Button historyBtn = new Button("Statement History...");
        historyBtn.getStyleClass().add("secondary-button");
        historyBtn.setOnAction(e -> showStatementHistory());
        VBox statementCard = new VBox(10,
                cardHeader("Imported Bank Statement", statementSummary, historyBtn),
                statementTable);
        statementCard.getStyleClass().addAll("card", "recon-card");
        statementCard.setMinHeight(300);
        VBox.setVgrow(statementTable, Priority.ALWAYS);

        // ---- Mismatched / Unallocated card ----
        VBox mismatchCard = buildMismatchCard();

        // ---- Quick actions card (receipt / sweep / charges) ----
        VBox actionsCard = buildQuickActionsCard();

        VBox content = new VBox(14, headerCard, newCard, listCard, itemsCard, statementCard,
                mismatchCard, actionsCard);
        content.setPadding(new Insets(0, 0, 24, 0));
        ScrollPane scrollPane = new ScrollPane(content);
        scrollPane.setFitToWidth(true);
        scrollPane.setPannable(true);
        scrollPane.getStyleClass().add("content-scroll");
        VBox.setVgrow(scrollPane, Priority.ALWAYS);
        getChildren().add(scrollPane);

        refresh();
    }

    // ------------------------------------------------------------------
    // Layout builders
    // ------------------------------------------------------------------

    private FlowPane buildToolbar() {
        Button createBtn = new Button("New Reconciliation");
        createBtn.getStyleClass().add("primary-button");
        createBtn.setGraphic(new FontIcon(FontAwesomeSolid.PLUS));
        createBtn.setOnAction(e -> createReconciliation());

        finalizeBtn.getStyleClass().add("success-button");
        finalizeBtn.setGraphic(new FontIcon(FontAwesomeSolid.CHECK_CIRCLE));
        finalizeBtn.setOnAction(e -> finalizeReconciliation());

        exportCsvBtn.getStyleClass().add("secondary-button");
        exportCsvBtn.setOnAction(e -> exportReconciliation());

        exportPdfBtn.getStyleClass().add("secondary-button");
        exportPdfBtn.setOnAction(e -> exportPdfStatement());

        Button importBtn = new Button("Import Statement");
        importBtn.getStyleClass().add("secondary-button");
        importBtn.setGraphic(new FontIcon(FontAwesomeSolid.FILE_IMPORT));
        importBtn.setOnAction(e -> importStatement());

        Button autoMatchBtn = new Button("Auto-Match");
        autoMatchBtn.getStyleClass().add("secondary-button");
        autoMatchBtn.setGraphic(new FontIcon(FontAwesomeSolid.MAGIC));
        autoMatchBtn.setOnAction(e -> autoMatch());

        Button matchStudentsBtn = new Button("Match Statement to Students");
        matchStudentsBtn.getStyleClass().add("secondary-button");
        matchStudentsBtn.setOnAction(e -> matchStatementToStudents());

        markClearedBtn.getStyleClass().add("secondary-button");
        markClearedBtn.setOnAction(e -> markSelectedCleared());

        FlowPane bar = new FlowPane(8, 8);
        bar.setAlignment(Pos.CENTER_LEFT);
        bar.getChildren().addAll(
                toolbarGroup("Reconciliation", createBtn, finalizeBtn),
                separator(),
                toolbarGroup("Bank Statement", importBtn, autoMatchBtn, matchStudentsBtn),
                separator(),
                toolbarGroup("Matching & Export", markClearedBtn, exportCsvBtn, exportPdfBtn));
        return bar;
    }

    private HBox toolbarGroup(String title, javafx.scene.Node... nodes) {
        Label label = new Label(title.toUpperCase());
        label.getStyleClass().add("toolbar-group-label");
        HBox group = new HBox(8);
        group.setAlignment(Pos.CENTER_LEFT);
        group.getChildren().add(label);
        group.getChildren().addAll(nodes);
        return group;
    }

    private Region separator() {
        Region r = new Region();
        r.getStyleClass().add("toolbar-separator");
        r.setMinWidth(1);
        r.setPrefWidth(1);
        r.setMinHeight(28);
        return r;
    }

    private VBox buildNewReconciliationCard() {
        Label title = new Label("New Reconciliation");
        title.getStyleClass().add("card-title");

        bankSelector.setPrefWidth(220);
        statementDate.setPrefWidth(180);
        statementBalanceField.setPromptText("e.g. 1250000.00");
        statementBalanceField.setPrefWidth(220);
        bookBalanceField.setEditable(false);
        bookBalanceField.setPrefWidth(220);
        notesArea.setPrefRowCount(2);
        notesArea.setPrefWidth(420);
        notesArea.setPromptText("Optional note, e.g. month-end bank statement reference");

        GridPane form = new GridPane();
        form.setHgap(12);
        form.setVgap(10);
        int row = 0;
        form.add(formLabel("Bank Account"), 0, row);
        form.add(bankSelector, 1, row);
        form.add(formLabel("Statement Date"), 2, row);
        form.add(statementDate, 3, row++);
        form.add(formLabel("Statement Balance"), 0, row);
        form.add(statementBalanceField, 1, row);
        form.add(formLabel("Book Balance"), 2, row);
        form.add(bookBalanceField, 3, row++);
        form.add(formLabel("Notes"), 0, row);
        form.add(notesArea, 1, row, 3, 1);

        VBox card = new VBox(10, title, form);
        card.getStyleClass().addAll("card", "recon-card");
        return card;
    }

    private VBox buildItemForm() {
        itemTypeField.setPromptText("DEPOSIT / CHEQUE");
        itemRefField.setPromptText("Reference");
        itemDescField.setPromptText("Description");
        itemAmountField.setPromptText("Amount");
        itemTypeField.setPrefWidth(140);
        itemRefField.setPrefWidth(130);
        itemDescField.setPrefWidth(220);
        itemAmountField.setPrefWidth(120);

        addItemBtn.getStyleClass().add("secondary-button");
        addItemBtn.setOnAction(e -> addItem());
        addItemBtn.setTooltip(new javafx.scene.control.Tooltip(
                "Manual DEPOSIT/CHEQUE items post to the reconciliation's bank account in the ledger."));

        FlowPane form = new FlowPane(8, 8,
                formLabel("Type"), itemTypeField,
                formLabel("Ref"), itemRefField,
                formLabel("Description"), itemDescField,
                formLabel("Amount"), itemAmountField,
                addItemBtn);
        form.setAlignment(Pos.CENTER_LEFT);
        form.getStyleClass().add("inline-form-bar");
        return new VBox(form);
    }

    private VBox buildMismatchCard() {
        Label title = new Label("Mismatched / Unallocated Statement Entries");
        title.getStyleClass().add("card-title");
        Label hint = new Label("Money-in statement rows whose admission number was not found (or could not be "
                + "matched) are imported but NOT allocated to any student and never receipted automatically. "
                + "Assign each one to the right student, re-check after importing new students, or ignore it "
                + "if it is not a fee payment.");
        hint.getStyleClass().add("muted");
        hint.setWrapText(true);
        mismatchSummary.getStyleClass().add("muted");
        mismatchSummary.setWrapText(true);

        assignMismatchBtn.getStyleClass().add("primary-button");
        assignMismatchBtn.setOnAction(e -> assignSelectedMismatch());
        ignoreMismatchBtn.getStyleClass().add("secondary-button");
        ignoreMismatchBtn.setOnAction(e -> ignoreSelectedMismatch());
        recheckMismatchBtn.getStyleClass().add("secondary-button");
        recheckMismatchBtn.setOnAction(e -> recheckMismatches());

        FlowPane bar = new FlowPane(8, 8, assignMismatchBtn, ignoreMismatchBtn, recheckMismatchBtn);
        bar.setAlignment(Pos.CENTER_LEFT);

        TableColumn<BankStatementAllocationService.MismatchRow, String> mDate = new TableColumn<>("Date");
        mDate.setCellValueFactory(c -> new SimpleStringProperty(DateUtil.format(c.getValue().entry().getStatementDate())));
        mDate.setPrefWidth(95);
        TableColumn<BankStatementAllocationService.MismatchRow, String> mAdm = new TableColumn<>("AdmNo");
        mAdm.setCellValueFactory(c -> new SimpleStringProperty(safe(c.getValue().entry().getAdmNo())));
        mAdm.setPrefWidth(80);
        TableColumn<BankStatementAllocationService.MismatchRow, String> mName = new TableColumn<>("Name on Statement");
        mName.setCellValueFactory(c -> new SimpleStringProperty(safe(c.getValue().entry().getHolderName())));
        mName.setPrefWidth(180);
        TableColumn<BankStatementAllocationService.MismatchRow, String> mRef = new TableColumn<>("RefNo");
        mRef.setCellValueFactory(c -> new SimpleStringProperty(safe(c.getValue().entry().getReference())));
        mRef.setPrefWidth(130);
        TableColumn<BankStatementAllocationService.MismatchRow, String> mDesc = new TableColumn<>("Description");
        mDesc.setCellValueFactory(c -> new SimpleStringProperty(safe(c.getValue().entry().getDescription())));
        mDesc.setPrefWidth(260);
        TableColumn<BankStatementAllocationService.MismatchRow, String> mAmt = new TableColumn<>("Amount");
        mAmt.setCellValueFactory(c -> new SimpleStringProperty(money(c.getValue().entry().getCredit())));
        mAmt.setPrefWidth(130);
        rightAlign(mAmt);
        TableColumn<BankStatementAllocationService.MismatchRow, String> mBal = new TableColumn<>("Balance");
        mBal.setCellValueFactory(c -> new SimpleStringProperty(money(c.getValue().entry().getBalance())));
        mBal.setPrefWidth(130);
        rightAlign(mBal);
        TableColumn<BankStatementAllocationService.MismatchRow, String> mReason = new TableColumn<>("Reason / Status");
        mReason.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().reason()));
        mReason.setPrefWidth(240);

        @SuppressWarnings("unchecked")
        var cols = new TableColumn[]{mDate, mAdm, mName, mRef, mDesc, mAmt, mBal, mReason};
        mismatchTable.getColumns().addAll(cols);
        mismatchTable.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        mismatchTable.setPrefHeight(220);
        mismatchTable.setMinHeight(150);
        mismatchTable.setPlaceholder(new Label("No mismatched entries. Every imported credit has a matched student."));
        mismatchTable.getSelectionModel().selectedItemProperty().addListener((obs, o, n) -> {
            boolean none = n == null;
            assignMismatchBtn.setDisable(none);
            ignoreMismatchBtn.setDisable(none);
        });

        VBox card = new VBox(10, title, hint, mismatchSummary, bar, mismatchTable);
        card.getStyleClass().addAll("card", "recon-card");
        return card;
    }

    private void refreshMismatches() {
        List<BankStatementAllocationService.MismatchRow> rows = allocationService.mismatchedEntries();
        mismatchTable.getItems().setAll(rows);
        mismatchSummary.setText(rows.size() + " unallocated statement entr"
                + (rows.size() == 1 ? "y" : "ies")
                + " awaiting manual allocation. Ignored entries are hidden.");
        assignMismatchBtn.setDisable(true);
        ignoreMismatchBtn.setDisable(true);
    }

    private void assignSelectedMismatch() {
        BankStatementAllocationService.MismatchRow row = mismatchTable.getSelectionModel().getSelectedItem();
        if (row == null) {
            AlertUtil.warn("No selection", "Select a mismatched statement entry first.");
            return;
        }
        BankStatementEntry entry = row.entry();
        javafx.scene.control.Dialog<ButtonType> dialog = new javafx.scene.control.Dialog<>();
        com.schaccs.util.DialogTheme.apply(dialog);
        dialog.setTitle("Assign Statement Entry to Student");
        dialog.setHeaderText("Allocate " + money(entry.getCredit()) + " (AdmNo "
                + safe(entry.getAdmNo()) + " / " + safe(entry.getHolderName()) + ") to a student");

        TextField filterField = new TextField();
        filterField.setPromptText("Filter students by admission number or name");
        ComboBox<Student> studentBox = new ComboBox<>();
        List<Student> allStudents = StudentStore.getInstance().getStudents().stream()
                .filter(s -> !s.isDeleted()).toList();
        studentBox.getItems().setAll(allStudents);
        studentBox.setEditable(false);
        studentBox.setMaxWidth(Double.MAX_VALUE);
        studentBox.setConverter(new javafx.util.StringConverter<>() {
            @Override
            public String toString(Student s) {
                return s == null ? "" : safe(s.getAdmissionNumber()) + " - " + safe(s.getName())
                        + " (" + safe(s.getClassLabel()) + ")";
            }

            @Override
            public Student fromString(String text) {
                return null;
            }
        });
        filterField.textProperty().addListener((obs, o, n) -> {
            String q = n == null ? "" : n.trim().toLowerCase();
            List<Student> filtered = allStudents.stream()
                    .filter(s -> q.isEmpty()
                            || safe(s.getAdmissionNumber()).toLowerCase().contains(q)
                            || safe(s.getName()).toLowerCase().contains(q))
                    .toList();
            studentBox.getItems().setAll(filtered);
            if (filtered.size() == 1) {
                studentBox.setValue(filtered.get(0));
            }
        });
        CheckBox generateReceiptBox = new CheckBox("Generate the fee receipt immediately");
        generateReceiptBox.setSelected(true);

        GridPane grid = new GridPane();
        grid.setHgap(12);
        grid.setVgap(10);
        grid.setPadding(new Insets(10));
        grid.add(new Label("Reason"), 0, 0);
        grid.add(new Label(row.reason()), 1, 0);
        grid.add(new Label("Find student"), 0, 1);
        grid.add(filterField, 1, 1);
        grid.add(new Label("Student"), 0, 2);
        grid.add(studentBox, 1, 2);
        grid.add(generateReceiptBox, 1, 3);

        dialog.getDialogPane().setContent(grid);
        dialog.getDialogPane().getButtonTypes().addAll(ButtonType.CANCEL, ButtonType.OK);
        com.schaccs.util.DialogTheme.fitToScreen(dialog, 560, 420);
        dialog.showAndWait().filter(ButtonType.OK::equals).ifPresent(b -> {
            Student student = studentBox.getValue();
            if (student == null) {
                AlertUtil.warn("No student", "Select the student this entry belongs to.");
                return;
            }
            try {
                allocationService.assignToStudent(entry, student, "Manually assigned from statement screen");
                if (generateReceiptBox.isSelected()) {
                    AccountType bank = BankReconciliationService.bankAccountOf(entry, activeReconciliationAccount());
                    String desc = entry.getDescription() == null ? "" : entry.getDescription();
                    var result = service.generateReceiptFromStatement(student, entry.getCredit(),
                            entry.getStatementDate() != null ? entry.getStatementDate() : LocalDate.now(),
                            BankStatementMatcher.receiptReference(entry),
                            "Bank statement: " + (desc.length() > 120 ? desc.substring(0, 120) : desc),
                            bank);
                    if (!result.isSuccess()) {
                        AlertUtil.warn("Allocated, but receipt failed",
                                String.join("\n", result.getErrors()));
                    } else {
                        allocationService.markReceipted(entry, student);
                        AlertUtil.info("Allocated and receipted",
                                "Receipt " + result.getReceipt().getReceiptNumberDisplay()
                                        + " posted for " + student.getName() + " into "
                                        + bank.getDisplayName() + ".");
                    }
                } else {
                    AlertUtil.info("Allocated", "Statement entry assigned to " + student.getName()
                            + ". Generate the receipt later from Match Statement to Students.");
                }
                refresh();
            } catch (RuntimeException ex) {
                AlertUtil.error("Could not allocate", ex.getMessage());
            }
        });
    }

    private void ignoreSelectedMismatch() {
        BankStatementAllocationService.MismatchRow row = mismatchTable.getSelectionModel().getSelectedItem();
        if (row == null) {
            AlertUtil.warn("No selection", "Select a mismatched statement entry first.");
            return;
        }
        javafx.scene.control.TextInputDialog dialog = new javafx.scene.control.TextInputDialog(
                "Not a fee payment");
        com.schaccs.util.DialogTheme.apply(dialog);
        dialog.setTitle("Ignore Statement Entry");
        dialog.setHeaderText("Ignore " + money(row.entry().getCredit()) + " (AdmNo "
                + safe(row.entry().getAdmNo()) + ") — it will not be allocated or receipted.");
        dialog.setContentText("Reason:");
        com.schaccs.util.DialogTheme.fitToScreen(dialog, 460, 240);
        dialog.showAndWait().ifPresent(reason -> {
            try {
                allocationService.ignore(row.entry(), reason);
                refresh();
            } catch (RuntimeException ex) {
                AlertUtil.error("Cannot ignore entry", ex.getMessage());
            }
        });
    }

    private void recheckMismatches() {
        try {
            List<BankStatementEntry> resolved = allocationService.recheckUnmatched();
            refresh();
            AlertUtil.info("Re-check complete", resolved.size()
                    + " statement entr" + (resolved.size() == 1 ? "y" : "ies")
                    + " matched to students and allocated.");
        } catch (RuntimeException ex) {
            AlertUtil.error("Re-check failed", ex.getMessage());
        }
    }

    private VBox buildQuickActionsCard() {
        Label title = new Label("Direct Bank Adjustments");
        title.getStyleClass().add("card-title");
        Label hint = new Label("Raise a receipt from a bank credit, sweep M-Pesa in-transit funds, or post bank charges. "
                + "These post to the ledger using the bank account selected above.");
        hint.getStyleClass().add("muted");
        hint.setWrapText(true);

        receiptAdmField.setPromptText("Admission No");
        receiptAmountField.setPromptText("Amount");
        sweepAmountField.setPromptText("Amount");
        chargeAmountField.setPromptText("Amount");
        receiptAdmField.setPrefWidth(130);
        receiptAmountField.setPrefWidth(110);
        sweepAmountField.setPrefWidth(110);
        chargeAmountField.setPrefWidth(110);

        Button receiptBtn = new Button("Generate Receipt from Statement");
        receiptBtn.getStyleClass().add("secondary-button");
        receiptBtn.setOnAction(e -> generateReceiptFromStatement());

        Button sweepBtn = new Button("M-Pesa In-Transit Sweep");
        sweepBtn.getStyleClass().add("secondary-button");
        sweepBtn.setOnAction(e -> mpesaSweep());

        Button chargeBtn = new Button("Post Bank Charges");
        chargeBtn.getStyleClass().add("secondary-button");
        chargeBtn.setOnAction(e -> postBankCharges());

        FlowPane bars = new FlowPane(16, 8,
                new HBox(6, formLabel("Adm No"), receiptAdmField, formLabel("Amt"), receiptAmountField, receiptBtn),
                new HBox(6, formLabel("Sweep Amt"), sweepAmountField, sweepBtn),
                new HBox(6, formLabel("Charge Amt"), chargeAmountField, chargeBtn));
        bars.setAlignment(Pos.CENTER_LEFT);
        for (var n : bars.getChildren()) {
            if (n instanceof HBox hb) {
                hb.setAlignment(Pos.CENTER_LEFT);
            }
        }

        VBox card = new VBox(8, title, hint, bars);
        card.getStyleClass().addAll("card", "recon-card");
        return card;
    }

    private HBox cardHeader(String titleText, Label summary, javafx.scene.Node trailing) {
        Label title = new Label(titleText);
        title.getStyleClass().add("card-title");
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        HBox box = new HBox(10, title, summary, spacer);
        box.setAlignment(Pos.CENTER_LEFT);
        if (trailing != null) {
            box.getChildren().add(trailing);
        }
        return box;
    }

    private Label formLabel(String text) {
        Label l = new Label(text);
        l.getStyleClass().add("pay-label");
        return l;
    }

    private static VBox buildEmptyState(FontAwesomeSolid icon, String title, String message,
                                        String buttonText, Runnable action) {
        VBox box = new VBox(8);
        box.setAlignment(Pos.CENTER);
        box.setPadding(new Insets(24));
        box.getStyleClass().add("empty-state");
        Label iconLabel = new Label();
        iconLabel.setGraphic(new FontIcon(icon));
        iconLabel.getStyleClass().add("empty-state-icon");
        Label titleLabel = new Label(title);
        titleLabel.getStyleClass().add("empty-state-title");
        Label msg = new Label(message);
        msg.getStyleClass().add("empty-state-text");
        msg.setWrapText(true);
        msg.setMaxWidth(420);
        msg.setTextAlignment(javafx.scene.text.TextAlignment.CENTER);
        box.getChildren().addAll(iconLabel, titleLabel, msg);
        if (buttonText != null && action != null) {
            Button btn = new Button(buttonText);
            btn.getStyleClass().add("primary-button");
            btn.setOnAction(e -> action.run());
            box.getChildren().add(btn);
        }
        return box;
    }

    // ------------------------------------------------------------------
    // Tables
    // ------------------------------------------------------------------

    private void buildListTable() {
        TableColumn<BankReconciliation, String> dateCol = new TableColumn<>("Statement Date");
        dateCol.setCellValueFactory(c -> new SimpleStringProperty(DateUtil.format(c.getValue().getStatementDate())));
        dateCol.setPrefWidth(120);
        dateCol.setMinWidth(100);

        TableColumn<BankReconciliation, String> accountCol = new TableColumn<>("Bank Account");
        accountCol.setCellValueFactory(c -> new SimpleStringProperty(accountLabel(c.getValue())));
        accountCol.setPrefWidth(160);

        TableColumn<BankReconciliation, String> bookCol = new TableColumn<>("Book Balance");
        bookCol.setCellValueFactory(c -> new SimpleStringProperty(money(c.getValue().getBookBalance())));
        bookCol.setPrefWidth(150);
        rightAlign(bookCol);

        TableColumn<BankReconciliation, String> stmtCol = new TableColumn<>("Statement Balance");
        stmtCol.setCellValueFactory(c -> new SimpleStringProperty(money(c.getValue().getStatementBalance())));
        stmtCol.setPrefWidth(160);
        rightAlign(stmtCol);

        TableColumn<BankReconciliation, String> diffCol = new TableColumn<>("Difference");
        diffCol.setCellValueFactory(c -> new SimpleStringProperty(money(c.getValue().getDifference())));
        diffCol.setPrefWidth(140);
        rightAlign(diffCol);

        TableColumn<BankReconciliation, String> statusCol = new TableColumn<>("Status");
        statusCol.setCellValueFactory(c -> new SimpleStringProperty(""));
        statusCol.setCellFactory(col -> new TableCell<>() {
            @Override
            protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || getTableRow() == null || getTableRow().getItem() == null) {
                    setGraphic(null);
                    setText(null);
                    return;
                }
                var chip = ReconciliationUiLogic.reconciliationChip(getTableRow().getItem());
                setGraphic(Chip.of(chip.label(), ReconciliationUiLogic.cssClass(chip.tone())));
                setText(null);
            }
        });
        statusCol.setPrefWidth(130);

        @SuppressWarnings("unchecked")
        var columns1 = new TableColumn[]{dateCol, accountCol, bookCol, stmtCol, diffCol, statusCol};
        listTable.getColumns().addAll(columns1);
        listTable.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        listTable.setPrefHeight(220);
        listTable.setMinHeight(180);
        listTable.setPlaceholder(listEmptyState);
    }

    private void buildItemsTable() {
        TableColumn<BankReconciliation.ReconciliationItem, String> itType = new TableColumn<>("Type");
        itType.setCellValueFactory(c -> new SimpleStringProperty(safe(c.getValue().getType())));
        itType.setPrefWidth(95);
        itType.setMinWidth(80);

        TableColumn<BankReconciliation.ReconciliationItem, String> itRef = new TableColumn<>("Reference");
        itRef.setCellValueFactory(c -> new SimpleStringProperty(safe(c.getValue().getReference())));
        itRef.setPrefWidth(130);

        TableColumn<BankReconciliation.ReconciliationItem, String> itDesc = new TableColumn<>("Description");
        itDesc.setCellValueFactory(c -> new SimpleStringProperty(safe(c.getValue().getDescription())));
        itDesc.setPrefWidth(260);

        TableColumn<BankReconciliation.ReconciliationItem, String> itDate = new TableColumn<>("Posted");
        itDate.setCellValueFactory(c -> new SimpleStringProperty(DateUtil.format(c.getValue().getPostedDate())));
        itDate.setPrefWidth(95);

        TableColumn<BankReconciliation.ReconciliationItem, String> itAmt = new TableColumn<>("Amount");
        itAmt.setCellValueFactory(c -> new SimpleStringProperty(money(c.getValue().getAmount())));
        itAmt.setPrefWidth(140);
        rightAlign(itAmt);

        TableColumn<BankReconciliation.ReconciliationItem, String> itStatus = new TableColumn<>("Status");
        itStatus.setCellValueFactory(c -> new SimpleStringProperty(""));
        itStatus.setCellFactory(col -> new TableCell<>() {
            @Override
            protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || getTableRow() == null || getTableRow().getItem() == null) {
                    setGraphic(null);
                    setText(null);
                    return;
                }
                var chip = ReconciliationUiLogic.itemChip(getTableRow().getItem());
                setGraphic(Chip.of(chip.label(), ReconciliationUiLogic.cssClass(chip.tone())));
                setText(null);
            }
        });
        itStatus.setPrefWidth(120);

        @SuppressWarnings("unchecked")
        var columns2 = new TableColumn[]{itType, itRef, itDesc, itDate, itAmt, itStatus};
        itemsTable.getColumns().addAll(columns2);
        itemsTable.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        itemsTable.setPrefHeight(240);
        itemsTable.setMinHeight(180);
        itemsTable.setPlaceholder(itemsEmptyState);
        itemsTable.getSelectionModel().selectedItemProperty().addListener((obs, o, n) -> updateActionState());
    }

    private void buildStatementTable() {
        TableColumn<BankStatementEntry, String> sd = new TableColumn<>("Date");
        sd.setCellValueFactory(c -> new SimpleStringProperty(DateUtil.format(c.getValue().getStatementDate())));
        sd.setPrefWidth(95);

        TableColumn<BankStatementEntry, String> sadm = new TableColumn<>("AdmNo");
        sadm.setCellValueFactory(c -> new SimpleStringProperty(safe(c.getValue().getAdmNo())));
        sadm.setPrefWidth(80);

        TableColumn<BankStatementEntry, String> sname = new TableColumn<>("Student / Name");
        sname.setCellValueFactory(c -> {
            BankStatementEntry e = c.getValue();
            if (e.getMatchedStudentId() != null) {
                Student s = StudentStore.getInstance().findById(e.getMatchedStudentId()).orElse(null);
                if (s != null) {
                    return new SimpleStringProperty(s.getName() + " (" + safe(s.getAdmissionNumber()) + ")");
                }
            }
            return new SimpleStringProperty(safe(e.getHolderName()));
        });
        sname.setPrefWidth(160);

        TableColumn<BankStatementEntry, String> sdesc = new TableColumn<>("Description");
        sdesc.setCellValueFactory(c -> new SimpleStringProperty(safe(c.getValue().getDescription())));
        sdesc.setPrefWidth(280);

        TableColumn<BankStatementEntry, String> sref = new TableColumn<>("Reference");
        sref.setCellValueFactory(c -> new SimpleStringProperty(safe(c.getValue().getReference())));
        sref.setPrefWidth(120);

        TableColumn<BankStatementEntry, String> sout = new TableColumn<>("Withdrawal");
        sout.setCellValueFactory(c -> new SimpleStringProperty(money(c.getValue().getDebit())));
        sout.setPrefWidth(130);
        rightAlign(sout);

        TableColumn<BankStatementEntry, String> sin = new TableColumn<>("Deposit");
        sin.setCellValueFactory(c -> new SimpleStringProperty(money(c.getValue().getCredit())));
        sin.setPrefWidth(130);
        rightAlign(sin);

        TableColumn<BankStatementEntry, String> sstatus = new TableColumn<>("Status");
        sstatus.setCellValueFactory(c -> new SimpleStringProperty(""));
        sstatus.setCellFactory(col -> new TableCell<>() {
            @Override
            protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || getTableRow() == null || getTableRow().getItem() == null) {
                    setGraphic(null);
                    setText(null);
                    return;
                }
                BankStatementEntry e = getTableRow().getItem();
                if (e.isIgnored()) {
                    setGraphic(Chip.of("Ignored", "chip-neutral"));
                } else if (e.isAllocated()) {
                    setGraphic(Chip.of("Allocated", "chip-success"));
                } else {
                    BankStatementMatcher.Match m = new BankStatementMatcher().match(e);
                    String label;
                    String css;
                    if (m.status == BankStatementMatcher.Status.ADMISSION_NOT_FOUND
                            || m.status == BankStatementMatcher.Status.NO_MATCH) {
                        label = "Not found";
                        css = "chip-danger";
                    } else if (m.status == BankStatementMatcher.Status.AMBIGUOUS) {
                        label = "Discrepancy";
                        css = "chip-warning";
                    } else if (m.status == BankStatementMatcher.Status.READY
                            || m.status == BankStatementMatcher.Status.NAME_MATCH
                            || m.status == BankStatementMatcher.Status.ALREADY_RECEIPTED
                            || m.status == BankStatementMatcher.Status.POSSIBLE_DUPLICATE) {
                        label = "Matched";
                        css = "chip-success";
                    } else {
                        var chip = ReconciliationUiLogic.statementChip(e);
                        label = chip.label();
                        css = ReconciliationUiLogic.cssClass(chip.tone());
                    }
                    setGraphic(Chip.of(label, css));
                }
                setText(null);
            }
        });
        sstatus.setPrefWidth(120);

        TableColumn<BankStatementEntry, String> sbank = new TableColumn<>("Bank Account");
        sbank.setCellValueFactory(c -> new SimpleStringProperty(
                bankTypeLabel(c.getValue().getBankAccountType())));
        sbank.setPrefWidth(170);

        @SuppressWarnings("unchecked")
        var stmtCols = new TableColumn[]{sd, sadm, sname, sdesc, sref, sbank, sout, sin, sstatus};
        statementTable.getColumns().addAll(stmtCols);
        statementTable.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        statementTable.setPrefHeight(220);
        statementTable.setMinHeight(160);
        statementTable.setPlaceholder(statementEmptyState);
        statementTable.getSelectionModel().selectedItemProperty().addListener((obs, o, n) -> updateActionState());
    }

    private static <T> void rightAlign(TableColumn<T, String> column) {
        column.getStyleClass().add("numeric-column");
        column.setStyle("-fx-alignment: CENTER-RIGHT;");
    }

    private static String money(BigDecimal amount) {
        return "KES " + CurrencyUtil.formatPlain(amount == null ? CurrencyConfig.zero() : amount);
    }

    private static String safe(String v) {
        return v == null ? "" : v;
    }

    private String accountLabel(BankReconciliation rec) {
        if (rec != null && rec.getBankAccountType() != null) {
            try {
                return AccountType.valueOf(rec.getBankAccountType()).getDisplayName();
            } catch (IllegalArgumentException ignored) {
                return rec.getBankAccountType();
            }
        }
        return "";
    }

    // ------------------------------------------------------------------
    // State
    // ------------------------------------------------------------------

    private BankReconciliation selectedRec() {
        return listTable.getSelectionModel().getSelectedItem();
    }

    private static String bankTypeLabel(String typeName) {
        if (typeName == null || typeName.isBlank()) {
            return "(not set)";
        }
        try {
            return AccountType.valueOf(typeName).getDisplayName();
        } catch (IllegalArgumentException e) {
            return typeName;
        }
    }

    private AccountType activeReconciliationAccount() {
        BankReconciliation rec = selectedRec();
        if (rec != null && rec.getBankAccountType() != null) {
            try {
                return AccountType.valueOf(rec.getBankAccountType());
            } catch (IllegalArgumentException ignored) {
                // fall through
            }
        }
        AccountType bank = bankSelector.getValue();
        return bank != null ? bank : AccountType.BANK_BOARDING;
    }

    private void updateReconciledAccountLabel() {
        BankReconciliation rec = selectedRec();
        AccountType account = activeReconciliationAccount();
        String accountName = account.getDisplayName();
        String balance = money(com.schaccs.store.LedgerStore.getInstance().getAccountBalance(account));
        if (rec != null) {
            reconciledAccountLabel.setText("Reconciling " + accountName
                    + " (statement " + DateUtil.format(rec.getStatementDate()) + ")"
                    + "  ·  Live book balance " + balance
                    + "  ·  Receipts, charges and sweeps raised here post to this account's cashbook and School Accounts balance.");
        } else {
            reconciledAccountLabel.setText("New reconciliation account: " + accountName
                    + "  ·  Live book balance " + balance
                    + "  ·  Postings update this account's cashbook and School Accounts balance.");
        }
    }

    private void updateBookBalance() {
        AccountType bank = bankSelector.getValue();
        if (bank == null) {
            bank = AccountType.BANK_BOARDING;
        }
        BigDecimal bookBalance = com.schaccs.store.LedgerStore.getInstance().getAccountBalance(bank);
        bookBalanceField.setText(CurrencyUtil.formatPlain(bookBalance));
    }

    private void updateActionState() {
        BankReconciliation rec = selectedRec();
        boolean locked = rec != null && service.isLocked(rec);
        finalizeBtn.setDisable(!service.canFinalize(rec));
        exportCsvBtn.setDisable(rec == null);
        exportPdfBtn.setDisable(rec == null);
        addItemBtn.setDisable(locked);
        itemTypeField.setDisable(locked);
        itemRefField.setDisable(locked);
        itemDescField.setDisable(locked);
        itemAmountField.setDisable(locked);
        markClearedBtn.setDisable(rec == null || locked
                || itemsTable.getSelectionModel().getSelectedItem() == null);

        if (rec != null) {
            var chip = ReconciliationUiLogic.reconciliationChip(rec);
            itemsSummary.setText("Selected: " + DateUtil.format(rec.getStatementDate())
                    + " \u00b7 Book " + money(rec.getBookBalance())
                    + " \u00B7 Statement " + money(rec.getStatementBalance())
                    + " \u00B7 Adjusted " + money(rec.getAdjustedBalance())
                    + " \u00B7 Difference " + money(rec.getDifference())
                    + (locked ? " \u00B7 Locked after finalization (read-only)" : ""));
        } else {
            itemsSummary.setText("Select a reconciliation above to view its items.");
        }
    }

    private void refreshSummaries() {
        long open = store.getReconciliations().stream()
                .filter(r -> !service.isLocked(r)).count();
        long finalized = store.getReconciliations().size() - open;
        listSummary.setText(store.getReconciliations().size() + " reconciliation(s) \u00B7 "
                + open + " open \u00B7 " + finalized + " finalized");

        List<BankStatementEntry> entries = BankStatementStore.getInstance().activeEntries();
        long matched = entries.stream().filter(BankStatementEntry::isReconciled).count();
        int history = BankStatementStore.getInstance().archivedEntries().size();
        statementSummary.setText(entries.size() + " active statement row(s) \u00B7 " + matched
                + " matched \u00B7 " + (entries.size() - matched) + " pending"
                + (history > 0 ? " \u00B7 " + history + " in Statement History" : ""));
    }

    // ------------------------------------------------------------------
    // Actions
    // ------------------------------------------------------------------

    private void createReconciliation() {
        LocalDate date = statementDate.getValue();
        if (date == null) {
            AlertUtil.warn("Missing date", "Select a statement date.");
            return;
        }
        BigDecimal stmtBal;
        try {
            String text = statementBalanceField.getText() == null ? "" : statementBalanceField.getText().trim();
            if (text.isEmpty()) {
                throw new NumberFormatException("empty");
            }
            stmtBal = CurrencyConfig.money(text.replace(",", ""));
        } catch (Exception e) {
            AlertUtil.warn("Invalid balance", "Enter a valid statement balance.");
            return;
        }
        AccountType account = bankSelector.getValue();
        if (account == null) {
            AlertUtil.warn("Select account", "Choose a bank account to reconcile.");
            return;
        }
        try {
            BankReconciliation rec = service.createReconciliation(
                    account, date, stmtBal, notesArea.getText() == null ? "" : notesArea.getText().trim());
            rec.getItems().clear();
            rec.getItems().addAll(service.calculateUnclearedItems(rec, account));
            rec.calculate();
            PersistenceService.getInstance().saveAll();
            itemsTable.getItems().setAll(rec.getItems());
            bookBalanceField.setText(CurrencyUtil.formatPlain(rec.getBookBalance()));
            listTable.getItems().setAll(store.getReconciliations());
            listTable.getSelectionModel().select(rec);
            refreshSummaries();
            updateActionState();
            AlertUtil.info("Created", "Reconciliation created with " + rec.getItems().size() + " uncleared items.");
        } catch (Exception e) {
            AlertUtil.error("Cannot create reconciliation", e.getMessage());
        }
    }

    private void addItem() {
        BankReconciliation rec = selectedRec();
        if (rec == null) {
            AlertUtil.warn("Select reconciliation", "Select a reconciliation first.");
            return;
        }
        if (service.isLocked(rec)) {
            AlertUtil.warn("Reconciliation locked", "Finalized reconciliations are read-only.");
            return;
        }
        try {
            BankReconciliation.ReconciliationItem item = new BankReconciliation.ReconciliationItem();
            item.setType(itemTypeField.getText().trim().toUpperCase());
            item.setReference(itemRefField.getText().trim());
            item.setDescription(itemDescField.getText().trim());
            item.setAmount(CurrencyConfig.money(itemAmountField.getText().trim().replace(",", "")));
            item.setPostedDate(LocalDate.now());
            item.setSource("MANUAL");
            service.addItem(rec, item);
            itemsTable.getItems().setAll(rec.getItems());
            listTable.refresh();
            bookBalanceField.setText(CurrencyUtil.formatPlain(rec.getBookBalance()));
            updateActionState();
            itemTypeField.clear();
            itemRefField.clear();
            itemDescField.clear();
            itemAmountField.clear();
            updateActionState();
        } catch (Exception e) {
            AlertUtil.warn("Invalid item", "Check item fields. " + (e.getMessage() == null ? "" : e.getMessage()));
        }
    }

    private void finalizeReconciliation() {
        BankReconciliation rec = selectedRec();
        if (rec == null) {
            AlertUtil.warn("Select reconciliation", "Select a reconciliation first.");
            return;
        }
        try {
            service.finalizeReconciliation(rec);
            itemsTable.getItems().setAll(rec.getItems());
            listTable.refresh();
            refreshSummaries();
            updateActionState();
            AlertUtil.info("Finalized", "Reconciliation finalized with difference "
                    + money(rec.getDifference()) + ". The period is now locked.");
        } catch (Exception e) {
            AlertUtil.error("Cannot finalize", e.getMessage());
        }
    }

    private void exportReconciliation() {
        BankReconciliation rec = selectedRec();
        if (rec == null) {
            AlertUtil.warn("Select reconciliation", "Select a reconciliation first.");
            return;
        }
        javafx.stage.FileChooser chooser = new javafx.stage.FileChooser();
        FileDialogMemory.applyTo(chooser);
        chooser.setTitle("Export Reconciliation");
        chooser.getExtensionFilters().addAll(
                new javafx.stage.FileChooser.ExtensionFilter("CSV files", "*.csv"),
                new javafx.stage.FileChooser.ExtensionFilter("Excel files", "*.xlsx"));
        chooser.setInitialFileName(FileNamingUtil.suggest("reconciliation-" + rec.getId() + ".csv"));
        java.io.File file = chooser.showSaveDialog(getScene() != null ? getScene().getWindow() : null);
        if (file == null) return;
        FileDialogMemory.remember(file);
        try {
            com.schaccs.service.export.SpreadsheetExportService exportService = new com.schaccs.service.export.SpreadsheetExportService();
            java.util.List<String> headers = java.util.List.of("Type", "Reference", "Description", "Amount", "Status");
            java.util.List<java.util.List<String>> rows = rec.getItems().stream().map(item -> java.util.List.of(
                    safe(item.getType()), safe(item.getReference()), safe(item.getDescription()),
                    CurrencyUtil.formatPlain(item.getAmount()),
                    ReconciliationUiLogic.itemChip(item).label())).toList();
            exportService.export(file.toPath(), "Reconciliation", headers, rows);
            AlertUtil.info("Export complete", "Reconciliation exported to:\n" + file.getAbsolutePath());
        } catch (Exception e) {
            AlertUtil.error("Export failed", e.getMessage());
        }
    }

    private void importStatement() {
        javafx.stage.FileChooser chooser = new javafx.stage.FileChooser();
        FileDialogMemory.applyTo(chooser);
        chooser.setTitle("Import Bank Statement");
        chooser.getExtensionFilters().addAll(
                new javafx.stage.FileChooser.ExtensionFilter("Bank statements (PDF, Excel, CSV)", "*.pdf", "*.xlsx", "*.csv"),
                new javafx.stage.FileChooser.ExtensionFilter("PDF files", "*.pdf"),
                new javafx.stage.FileChooser.ExtensionFilter("Excel files", "*.xlsx"),
                new javafx.stage.FileChooser.ExtensionFilter("CSV files", "*.csv"));
        java.io.File file = chooser.showOpenDialog(getScene() != null ? getScene().getWindow() : null);
        if (file == null) return;
        FileDialogMemory.remember(file);
        AccountType importAccount = activeReconciliationAccount();
        String importUser = com.schaccs.config.AppConfig.getInstance().getCurrentUser();
        // Confirm the bank account that receipts will post to before importing
        if (!confirmImportAccount(importAccount)) {
            return;
        }
        if (getScene() != null) {
            getScene().setCursor(javafx.scene.Cursor.WAIT);
        }
        javafx.concurrent.Task<BankStatementImportService.ImportOutcome> task = new javafx.concurrent.Task<>() {
            @Override
            protected BankStatementImportService.ImportOutcome call() throws Exception {
                return new BankStatementImportService().importChecked(file.toPath(), importAccount, importUser);
            }
        };
        task.setOnSucceeded(ev -> {
            if (getScene() != null) {
                getScene().setCursor(javafx.scene.Cursor.DEFAULT);
            }
            BankStatementImportService.ImportOutcome outcome = task.getValue();
            refresh();
            if (!outcome.success()) {
                AlertUtil.warn(outcome.duplicateFile() ? "Duplicate statement file" : "Import refused",
                        outcome.message());
                return;
            }
            AlertUtil.info("Imported", outcome.message() + "\nFor " + importAccount.getDisplayName()
                    + " from:\n" + file.getAbsolutePath());
        });
        task.setOnFailed(ev -> {
            if (getScene() != null) {
                getScene().setCursor(javafx.scene.Cursor.DEFAULT);
            }
            Throwable ex = task.getException();
            AlertUtil.error("Import failed", ex == null ? "Unknown error" : ex.getMessage());
        });
        Thread worker = new Thread(task, "statement-import");
        worker.setDaemon(true);
        worker.start();
    }

    private void matchStatementToStudents() {
        List<BankStatementEntry> entries = new java.util.ArrayList<>(BankStatementStore.getInstance().activeEntries());
        if (entries.isEmpty()) {
            AlertUtil.warn("No statement", "Import a bank statement (PDF, Excel or CSV) first.");
            return;
        }
        int generated = BankStatementReceiptDialog.show(getScene() != null ? getScene().getWindow() : null,
                entries, activeReconciliationAccount());
        // Clear resolved rows from the active statement tab; they stay in Statement History.
        int archived = allocationService.archiveResolvedEntries(entries);
        refresh();
        long remainingMismatched = allocationService.countMismatched();
        if (generated > 0 || archived > 0) {
            AlertUtil.info("Statement processed",
                    "Receipted " + generated + " row(s); " + archived
                            + " row(s) moved to Statement History. The active statement tab is cleared for the "
                            + "next import" + (remainingMismatched > 0
                            ? "; " + remainingMismatched + " mismatched row(s) still need allocation." : "."));
        }
    }

    private void showStatementHistory() {
        List<BankStatementEntry> archived = allocationService.historyEntries();
        javafx.scene.control.Dialog<ButtonType> dialog = new javafx.scene.control.Dialog<>();
        com.schaccs.util.DialogTheme.apply(dialog);
        dialog.setTitle("Statement History");
        dialog.setHeaderText("Previously imported statement entries (kept for reference; restore to work on them again)");

        TextField search = new TextField();
        search.setPromptText("Search by reference, AdmNo, name or description");
        TableView<BankStatementEntry> table = new TableView<>();
        javafx.collections.ObservableList<BankStatementEntry> rows =
                javafx.collections.FXCollections.observableArrayList(archived);
        table.setItems(rows);
        table.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        table.setPrefHeight(320);
        table.setPlaceholder(new Label("No archived statement entries yet."));

        TableColumn<BankStatementEntry, String> hDate = new TableColumn<>("Date");
        hDate.setCellValueFactory(c -> new SimpleStringProperty(DateUtil.format(c.getValue().getStatementDate())));
        hDate.setPrefWidth(95);
        TableColumn<BankStatementEntry, String> hRef = new TableColumn<>("Reference");
        hRef.setCellValueFactory(c -> new SimpleStringProperty(safe(c.getValue().getReference())));
        hRef.setPrefWidth(140);
        TableColumn<BankStatementEntry, String> hAdm = new TableColumn<>("AdmNo");
        hAdm.setCellValueFactory(c -> new SimpleStringProperty(safe(c.getValue().getAdmNo())));
        hAdm.setPrefWidth(80);
        TableColumn<BankStatementEntry, String> hName = new TableColumn<>("Student / Name");
        hName.setCellValueFactory(c -> new SimpleStringProperty(
                c.getValue().getMatchedStudentId() != null
                        ? StudentStore.getInstance().findById(c.getValue().getMatchedStudentId())
                                .map(Student::getName).orElse(safe(c.getValue().getHolderName()))
                        : safe(c.getValue().getHolderName())));
        hName.setPrefWidth(170);
        TableColumn<BankStatementEntry, String> hAmt = new TableColumn<>("Amount");
        hAmt.setCellValueFactory(c -> new SimpleStringProperty(money(c.getValue().getCredit())));
        hAmt.setPrefWidth(120);
        rightAlign(hAmt);
        TableColumn<BankStatementEntry, String> hStatus = new TableColumn<>("Status");
        hStatus.setCellValueFactory(c -> {
            BankStatementEntry e = c.getValue();
            if (e.isIgnored()) return new SimpleStringProperty("Ignored");
            if (e.isReceipted()) return new SimpleStringProperty("Receipted");
            if (e.isAllocated()) return new SimpleStringProperty("Allocated");
            return new SimpleStringProperty("Unallocated");
        });
        hStatus.setPrefWidth(110);
        @SuppressWarnings("unchecked")
        var hCols = new TableColumn[]{hDate, hRef, hAdm, hName, hAmt, hStatus};
        table.getColumns().addAll(hCols);

        search.textProperty().addListener((obs, o, n) -> {
            String q = n == null ? "" : n.trim().toLowerCase();
            rows.setAll(archived.stream()
                    .filter(e -> q.isEmpty()
                            || safe(e.getReference()).toLowerCase().contains(q)
                            || safe(e.getAdmNo()).toLowerCase().contains(q)
                            || safe(e.getHolderName()).toLowerCase().contains(q)
                            || safe(e.getDescription()).toLowerCase().contains(q))
                    .toList());
        });

        Button restoreSelected = new Button("Restore Selected");
        restoreSelected.getStyleClass().add("primary-button");
        restoreSelected.setOnAction(e -> {
            List<BankStatementEntry> selected = new java.util.ArrayList<>(table.getSelectionModel().getSelectedItems());
            if (selected.isEmpty()) {
                AlertUtil.warn("No selection", "Select history rows to restore to the active statement tab.");
                return;
            }
            try {
                int restored = allocationService.restoreEntries(selected);
                dialog.close();
                refresh();
                AlertUtil.info("Restored", restored + " statement row(s) restored to the active statement tab.");
            } catch (RuntimeException ex) {
                AlertUtil.error("Cannot restore", ex.getMessage());
            }
        });
        Button restoreAll = new Button("Restore All");
        restoreAll.getStyleClass().add("secondary-button");
        restoreAll.setOnAction(e -> {
            try {
                int restored = allocationService.restoreEntries(new java.util.ArrayList<>(archived));
                dialog.close();
                refresh();
                AlertUtil.info("Restored", restored + " statement row(s) restored to the active statement tab.");
            } catch (RuntimeException ex) {
                AlertUtil.error("Cannot restore", ex.getMessage());
            }
        });
        Button close = new Button("Close");
        close.getStyleClass().add("secondary-button");
        close.setOnAction(e -> dialog.close());

        VBox box = new VBox(10, search, table, new HBox(8, restoreSelected, restoreAll, close));
        box.setPadding(new Insets(10));
        box.setPrefWidth(900);
        dialog.getDialogPane().setContent(box);
        dialog.getDialogPane().getButtonTypes().add(ButtonType.CLOSE);
        com.schaccs.util.DialogTheme.fitToScreen(dialog, 920, 500);
        dialog.showAndWait();
    }

    private void autoMatch() {
        BankReconciliation rec = selectedRec();
        if (rec == null) {
            AlertUtil.warn("Select reconciliation", "Select a reconciliation first.");
            return;
        }
        AccountType account = bankSelector.getValue();
        if (account == null) account = AccountType.BANK_BOARDING;
        try {
            List<BankStatementEntry> entries = service.currentStatementEntries();
            int matched = service.autoMatchFromStatement(rec, account, entries);
            itemsTable.getItems().setAll(rec.getItems());
            statementTable.getItems().setAll(entries);
            listTable.refresh();
            refreshSummaries();
            updateActionState();
            AlertUtil.info("Auto-match complete", "Matched " + matched + " items against the statement.");
        } catch (Exception e) {
            AlertUtil.error("Auto-match failed", e.getMessage());
        }
    }

    private void markSelectedCleared() {
        BankReconciliation rec = selectedRec();
        if (rec == null) {
            AlertUtil.warn("Select reconciliation", "Select a reconciliation first.");
            return;
        }
        if (service.isLocked(rec)) {
            AlertUtil.warn("Reconciliation locked", "Finalized reconciliations are read-only.");
            return;
        }
        BankReconciliation.ReconciliationItem item = itemsTable.getSelectionModel().getSelectedItem();
        if (item == null) {
            AlertUtil.warn("Select item", "Select a cashbook item to mark cleared.");
            return;
        }
        BankStatementEntry stmt = statementTable.getSelectionModel().getSelectedItem();
        try {
            String user = com.schaccs.config.AppConfig.getInstance().getCurrentUser();
            if (stmt != null) {
                if (stmt.isReconciled()) {
                    AlertUtil.warn("Already matched", "That statement entry is already matched to another item.");
                    return;
                }
                service.pairItemToStatement(rec, item.getId(), stmt,
                        LocalDate.now().toString());
            } else {
                service.markItemCleared(rec, item, LocalDate.now(), "MANUAL", null, user);
                PersistenceService.getInstance().saveAll();
            }
            itemsTable.getItems().setAll(rec.getItems());
            if (stmt != null) statementTable.getItems().setAll(BankStatementStore.getInstance().activeEntries());
            listTable.refresh();
            refreshSummaries();
            updateActionState();
        } catch (Exception e) {
            AlertUtil.error("Could not clear item", e.getMessage());
        }
    }

    private void generateReceiptFromStatement() {
        String adm = receiptAdmField.getText() == null ? "" : receiptAdmField.getText().trim();
        if (adm.isEmpty()) {
            AlertUtil.warn("Missing admission", "Enter the student admission number.");
            return;
        }
        var maybe = com.schaccs.store.StudentStore.getInstance().findByAdmissionNumber(adm);
        if (maybe.isEmpty()) {
            AlertUtil.warn("Student not found", "No student with admission number " + adm);
            return;
        }
        try {
            String text = receiptAmountField.getText() == null ? "" : receiptAmountField.getText().trim();
            if (text.isEmpty()) {
                AlertUtil.warn("Missing amount", "Enter the amount received from the bank statement.");
                return;
            }
            BigDecimal amt = CurrencyConfig.money(text.replace(",", ""));
            BankStatementEntry selectedStmt = statementTable.getSelectionModel().getSelectedItem();
            AccountType bank = BankReconciliationService.bankAccountOf(selectedStmt, activeReconciliationAccount());
            var result = service.generateReceiptFromStatement(maybe.get(), amt, LocalDate.now(),
                    "STMT-" + System.currentTimeMillis(), "Direct bank credit from statement", bank);
            if (result.isSuccess()) {
                if (selectedStmt != null) {
                    selectedStmt.setBankAccountType(bank.name());
                    PersistenceService.getInstance().saveAll();
                    statementTable.refresh();
                }
                receiptAdmField.clear();
                receiptAmountField.clear();
                refresh();
                AlertUtil.info("Receipt posted", "Receipt raised for " + adm + " of " + money(amt)
                        + " into " + bank.getDisplayName() + ".");
            } else {
                AlertUtil.error("Could not post receipt", String.join("\n", result.getErrors()));
            }
        } catch (Exception e) {
            AlertUtil.error("Receipt failed", e.getMessage());
        }
    }

    private void mpesaSweep() {
        AccountType bank = bankSelector.getValue();
        if (bank == null) bank = AccountType.BANK_BOARDING;
        try {
            String text = sweepAmountField.getText() == null ? "" : sweepAmountField.getText().trim();
            if (text.isEmpty()) {
                AlertUtil.warn("Missing amount", "Enter the M-Pesa sweep amount.");
                return;
            }
            BigDecimal amt = CurrencyConfig.money(text.replace(",", ""));
            service.sweepMpesaClearing(bank, LocalDate.now(), "SWEEP-" + System.currentTimeMillis(),
                    amt, "M-Pesa Pay Bill bulk transfer");
            sweepAmountField.clear();
            refresh();
            AlertUtil.info("Sweep posted", "M-Pesa in-transit cleared into " + bank.getDisplayName());
        } catch (Exception e) {
            AlertUtil.error("Sweep failed", e.getMessage());
        }
    }

    private void postBankCharges() {
        AccountType bank = bankSelector.getValue();
        if (bank == null) bank = AccountType.BANK_BOARDING;
        try {
            String text = chargeAmountField.getText() == null ? "" : chargeAmountField.getText().trim();
            if (text.isEmpty()) {
                AlertUtil.warn("Missing amount", "Enter the bank charge amount.");
                return;
            }
            BigDecimal amt = CurrencyConfig.money(text.replace(",", ""));
            service.postBankCharges(bank, LocalDate.now(), "BCH-" + System.currentTimeMillis(),
                    "Ledger fees (direct debit)", amt);
            chargeAmountField.clear();
            refresh();
            AlertUtil.info("Charge posted", "Bank charges of " + money(amt) + " posted.");
        } catch (Exception e) {
            AlertUtil.error("Charge failed", e.getMessage());
        }
    }

    private void exportPdfStatement() {
        BankReconciliation rec = selectedRec();
        if (rec == null) {
            AlertUtil.warn("Select reconciliation", "Select a reconciliation first.");
            return;
        }
        javafx.stage.FileChooser chooser = new javafx.stage.FileChooser();
        FileDialogMemory.applyTo(chooser);
        chooser.setTitle("Export Bank Reconciliation Statement (PDF)");
        chooser.getExtensionFilters().add(new javafx.stage.FileChooser.ExtensionFilter("PDF files", "*.pdf"));
        chooser.setInitialFileName(FileNamingUtil.suggest("bank-reconciliation-statement.pdf"));
        java.io.File file = chooser.showSaveDialog(getScene() != null ? getScene().getWindow() : null);
        if (file == null) return;
        FileDialogMemory.remember(file);
        try {
            BigDecimal deposits = service.getDepositsInTransit(rec);
            BigDecimal cheques = service.getUnpresentedCheques(rec);
            com.schaccs.service.export.BankReconciliationPdfExporter exporter =
                    new com.schaccs.service.export.BankReconciliationPdfExporter();
            exporter.export(file.toPath(), rec, bankName(rec), deposits, cheques);
            AlertUtil.info("PDF exported", "Bank Reconciliation Statement saved to:\n" + file.getAbsolutePath());
        } catch (Exception e) {
            AlertUtil.error("PDF export failed", e.getMessage());
        }
    }

    private String bankName(BankReconciliation rec) {
        try {
            if (rec.getBankAccountType() != null) {
                return AccountType.valueOf(rec.getBankAccountType()).getDisplayName();
            }
        } catch (Exception ignored) {
        }
        return null;
    }

    private boolean confirmImportAccount(AccountType account) {
        javafx.scene.control.Alert alert = new javafx.scene.control.Alert(
                javafx.scene.control.Alert.AlertType.CONFIRMATION);
        com.schaccs.util.DialogTheme.apply(alert);
        com.schaccs.util.DialogTheme.fitToScreen(alert, 460, 260);
        alert.setTitle("Confirm Bank Account");
        alert.setHeaderText("Import statement into " + (account != null ? account.getDisplayName() : "the selected account") + "?");
        alert.setContentText("All receipts raised from this import will post to this school bank account. "
                + "Check that this is the correct account before continuing.\n\n"
                + "If you import into the wrong account, you can restore the entries from "
                + "Statement History and re-import with the correct account.");
        java.util.Optional<javafx.scene.control.ButtonType> result = alert.showAndWait();
        return result.isPresent() && result.get() == javafx.scene.control.ButtonType.OK;
    }

    @Override
    public void refresh() {
        List<BankReconciliation> recs = FXCollections.observableArrayList(store.getReconciliations());
        BankReconciliation selected = selectedRec();
        listTable.getItems().setAll(recs);
        if (selected != null && recs.contains(selected)) {
            listTable.getSelectionModel().select(selected);
            itemsTable.getItems().setAll(selected.getItems());
        }
        updateBookBalance();
        statementTable.getItems().setAll(BankStatementStore.getInstance().activeEntries());
        refreshSummaries();
        updateActionState();
        updateReconciledAccountLabel();
        refreshMismatches();
    }
}
