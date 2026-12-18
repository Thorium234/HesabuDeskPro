package com.schaccs.ui.payroll;

import com.schaccs.config.CurrencyConfig;
import com.schaccs.enums.AccountType;
import com.schaccs.model.payroll.Employee;
import com.schaccs.model.payroll.PayrollItem;
import com.schaccs.model.payroll.PayrollRun;
import com.schaccs.service.Services;
import com.schaccs.service.export.PdfExportService;
import com.schaccs.service.payroll.PayrollService;
import com.schaccs.ui.layout.MainLayout;
import com.schaccs.util.FileDialogMemory;
import com.schaccs.util.FileNamingUtil;
import javafx.beans.property.SimpleStringProperty;
import javafx.collections.FXCollections;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.Tab;
import javafx.scene.control.TabPane;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableRow;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.control.TextInputDialog;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.stage.FileChooser;

import java.io.File;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.LocalDate;
import java.time.Month;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;

public class PayrollView extends VBox implements MainLayout.Refreshable {

    private final PayrollService service;
    private final PdfExportService pdfExportService = new PdfExportService();
    private final TabPane tabPane = new TabPane();
    private final TableView<PayrollRun> runsTable = new TableView<>();
    private final TableView<PayrollItem> itemsTable = new TableView<>();
    private final Label overrunBanner = new Label();
    private PayrollRun activeItemsRun;

    public PayrollView() {
        this(Services.getInstance().payroll());
    }

    public PayrollView(PayrollService service) {
        this.service = service;
        setSpacing(12);
        setPadding(new Insets(16));

        Label title = new Label("Payroll Management");
        title.getStyleClass().add("section-title");

        Label sub = new Label("Pick a month and year, generate the payroll (Draft), approve it, then post it "
                + "to the General Ledger. Export payslips or bank remittance once posted.");
        sub.getStyleClass().add("muted");
        sub.setWrapText(true);

        overrunBanner.setWrapText(true);
        overrunBanner.setManaged(false);
        overrunBanner.setVisible(false);

        tabPane.getTabs().addAll(createProcessingTab(), createItemsTab());
        tabPane.setTabClosingPolicy(TabPane.TabClosingPolicy.UNAVAILABLE);
        VBox.setVgrow(tabPane, Priority.ALWAYS);

        getChildren().addAll(title, sub, overrunBanner, tabPane);
    }

    private Tab createProcessingTab() {
        Tab tab = new Tab("Process Payroll");

        ComboBox<Month> monthBox = new ComboBox<>();
        monthBox.getItems().addAll(Month.values());
        monthBox.setValue(LocalDate.now().getMonth());
        monthBox.setPrefWidth(140);

        ComboBox<Integer> yearBox = new ComboBox<>();
        int currentYear = LocalDate.now().getYear();
        yearBox.getItems().addAll(currentYear - 1, currentYear, currentYear + 1);
        yearBox.setValue(currentYear);
        yearBox.setPrefWidth(100);

        Button generateBtn = new Button("Generate Payroll");
        generateBtn.getStyleClass().add("primary-button");
        generateBtn.setOnAction(e -> generate(monthBox.getValue(), yearBox.getValue()));

        HBox periodBox = new HBox(10, new Label("Month:"), monthBox,
                new Label("Year:"), yearBox, generateBtn);
        periodBox.setAlignment(Pos.CENTER_LEFT);

        setupRunsTable();
        runsTable.getSelectionModel().selectedItemProperty().addListener((obs, o, n) -> updateOverrunBanner(n));

        Button approveBtn = new Button("Approve Selected");
        approveBtn.getStyleClass().add("success-button");
        approveBtn.setOnAction(e -> {
            PayrollRun run = selectedRun();
            if (run == null) return;
            try {
                service.approvePayroll(run.getId());
                refresh();
                showAlert(Alert.AlertType.INFORMATION, "Approved",
                        "Payroll " + run.getRunNumber() + " approved.");
            } catch (Exception ex) {
                showAlert(Alert.AlertType.ERROR, "Error", ex.getMessage());
            }
        });

        Button postBtn = new Button("Post & Issue Payslips");
        postBtn.getStyleClass().add("primary-button");
        postBtn.setOnAction(e -> {
            PayrollRun run = selectedRun();
            if (run == null) return;
            try {
                service.postPayroll(run.getId());
                refresh();
                updateOverrunBanner(run);
                int issued = run.isPayslipsGenerated() ? service.findItemsByRunId(run.getId()).size() : 0;
                showAlert(Alert.AlertType.INFORMATION, "Posted",
                        "Payroll " + run.getRunNumber() + " posted to General Ledger. "
                                + issued + " payslip(s) generated.");
            } catch (Exception ex) {
                showAlert(Alert.AlertType.ERROR, "Error", ex.getMessage());
            }
        });

        Button authorizeOverrunBtn = new Button("Authorize Budget Overrun");
        authorizeOverrunBtn.getStyleClass().add("secondary-button");
        authorizeOverrunBtn.setOnAction(e -> authorizeBudgetOverrun());

        Button remittanceBtn = new Button("Bank Remittance (CSV)");
        remittanceBtn.getStyleClass().add("secondary-button");
        remittanceBtn.setOnAction(e -> exportBankRemittance());

        Button batchPayslipsBtn = new Button("Batch Payslips (PDF)");
        batchPayslipsBtn.getStyleClass().add("secondary-button");
        batchPayslipsBtn.setOnAction(e -> exportBatchPayslips());

        Button generatePayslipsBtn = new Button("Generate / Re-generate Payslips");
        generatePayslipsBtn.getStyleClass().add("secondary-button");
        generatePayslipsBtn.setOnAction(e -> generatePayslips());

        Button reverseBtn = new Button("Reverse");
        reverseBtn.getStyleClass().add("danger-button");
        reverseBtn.setOnAction(e -> {
            PayrollRun run = selectedRun();
            if (run == null) return;
            Alert confirm = new Alert(Alert.AlertType.CONFIRMATION,
                    "Reverse payroll " + run.getRunNumber() + "?\nThis will create reversal journal entries.",
                    ButtonType.YES, ButtonType.NO);
            com.schaccs.util.DialogTheme.apply(confirm);
            confirm.showAndWait().ifPresent(btn -> {
                if (btn == ButtonType.YES) {
                    try {
                        service.reversePayroll(run.getId());
                        refresh();
                        showAlert(Alert.AlertType.INFORMATION, "Reversed",
                                "Payroll " + run.getRunNumber() + " reversed.");
                    } catch (Exception ex) {
                        showAlert(Alert.AlertType.ERROR, "Error", ex.getMessage());
                    }
                }
            });
        });

        Button recalcBtn = new Button("Recalculate");
        recalcBtn.getStyleClass().add("secondary-button");
        recalcBtn.setOnAction(e -> {
            PayrollRun run = selectedRun();
            if (run == null) return;
            try {
                service.recalculatePayroll(run.getId());
                refresh();
                showAlert(Alert.AlertType.INFORMATION, "Recalculated",
                        "Payroll " + run.getRunNumber() + " recalculated.");
            } catch (Exception ex) {
                showAlert(Alert.AlertType.ERROR, "Error", ex.getMessage());
            }
        });

        Button viewItemsBtn = new Button("View Items");
        viewItemsBtn.getStyleClass().add("secondary-button");
        viewItemsBtn.setOnAction(e -> {
            PayrollRun run = selectedRun();
            if (run == null) return;
            loadItems(run);
            tabPane.getSelectionModel().select(1);
        });

        FlowPane actions = new FlowPane(8, 8, approveBtn, postBtn, authorizeOverrunBtn,
                remittanceBtn, batchPayslipsBtn, generatePayslipsBtn, reverseBtn, recalcBtn, viewItemsBtn);
        actions.setAlignment(Pos.CENTER_LEFT);

        VBox content = new VBox(12, periodBox, runsTable, actions);
        content.setPadding(new Insets(12));
        VBox.setVgrow(runsTable, Priority.ALWAYS);

        tab.setContent(content);
        return tab;
    }

    private Tab createItemsTab() {
        Tab tab = new Tab("Payroll Items");
        setupItemsTable();

        Button unpaidLeaveBtn = new Button("Set Unpaid Leave Days");
        unpaidLeaveBtn.getStyleClass().add("secondary-button");
        unpaidLeaveBtn.setOnAction(e -> setUnpaidLeaveForSelected());

        Button payslipBtn = new Button("Export Payslip (PDF)");
        payslipBtn.getStyleClass().add("primary-button");
        payslipBtn.setOnAction(e -> exportSinglePayslip());

        HBox itemActions = new HBox(10, unpaidLeaveBtn, payslipBtn);
        itemActions.setAlignment(Pos.CENTER_LEFT);

        VBox box = new VBox(12, itemsTable, itemActions);
        box.setPadding(new Insets(12));
        VBox.setVgrow(itemsTable, Priority.ALWAYS);
        tab.setContent(box);
        return tab;
    }

    private void updateOverrunBanner(PayrollRun run) {
        if (run != null && run.isBudgetOverrun() && !run.isBudgetAuthorized()) {
            overrunBanner.setText("PE Budget Overrun: Gross payroll (" + CurrencyConfig.format(run.getTotalGrossPay())
                    + ") exceeds PE votehead balance (" + CurrencyConfig.format(run.getPeAvailableBalance())
                    + ") by " + CurrencyConfig.format(run.getOverrunVariance())
                    + ". Click 'Authorize Budget Overrun' before generating bank remittance.");
            overrunBanner.getStyleClass().add("warning-banner");
            overrunBanner.setManaged(true);
            overrunBanner.setVisible(true);
        } else {
            overrunBanner.setManaged(false);
            overrunBanner.setVisible(false);
        }
    }

    private void authorizeBudgetOverrun() {
        PayrollRun run = selectedRun();
        if (run == null) return;
        service.checkBudgetOverrun(run.getId());
        if (!run.isBudgetOverrun()) {
            showAlert(Alert.AlertType.INFORMATION, "No Overrun", "This payroll run is within the PE votehead budget.");
            return;
        }
        Dialog<ButtonType> dialog = new Dialog<>();
        com.schaccs.util.DialogTheme.apply(dialog);
        dialog.setTitle("Inter-Votehead Authorization");
        dialog.setHeaderText("Authorize PE budget overrun of " + CurrencyConfig.format(run.getOverrunVariance()));

        ComboBox<AccountType> sourceBox = new ComboBox<>();
        sourceBox.getItems().addAll(AccountType.SCHOOL_FUND, AccountType.TUITION_FEES, AccountType.BOARDING_FEES, AccountType.OTHER_INCOME);
        sourceBox.setValue(AccountType.SCHOOL_FUND);

        TextField amountField = new TextField(run.getOverrunVariance().toPlainString());
        TextField noteField = new TextField("BOM approved inter-votehead transfer for " + run.getPeriodLabel());

        GridPane grid = new GridPane();
        grid.setHgap(10);
        grid.setVgap(8);
        grid.setPadding(new Insets(12));
        grid.add(new Label("Source Account:"), 0, 0);
        grid.add(sourceBox, 1, 0);
        grid.add(new Label("Amount (KES):"), 0, 1);
        grid.add(amountField, 1, 1);
        grid.add(new Label("Authorization Note:"), 0, 2);
        grid.add(noteField, 1, 2);

        dialog.getDialogPane().setContent(grid);
        ButtonType okBtn = new ButtonType("Authorize", ButtonBar.ButtonData.OK_DONE);
        dialog.getDialogPane().getButtonTypes().addAll(okBtn, ButtonType.CANCEL);

        dialog.showAndWait().ifPresent(btn -> {
            if (btn == okBtn) {
                try {
                    BigDecimal amt = CurrencyConfig.money(amountField.getText().trim());
                    String jId = service.authorizeBudgetOverrun(run.getId(), sourceBox.getValue(), amt, noteField.getText());
                    refresh();
                    updateOverrunBanner(run);
                    showAlert(Alert.AlertType.INFORMATION, "Authorized",
                            "Inter-Votehead Authorization logged (Journal ID: " + jId + ").");
                } catch (Exception ex) {
                    showAlert(Alert.AlertType.ERROR, "Authorization Failed", ex.getMessage());
                }
            }
        });
    }

    private void exportBankRemittance() {
        PayrollRun run = selectedRun();
        if (run == null) return;
        try {
            String csv = service.generateBankRemittance(run.getId());
            FileChooser chooser = new FileChooser();
            FileDialogMemory.applyTo(chooser);
            chooser.setTitle("Save Bank Remittance CSV");
            chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("CSV files", "*.csv"));
            chooser.setInitialFileName(FileNamingUtil.suggest("remittance-" + run.getRunNumber() + ".csv"));
            File file = chooser.showSaveDialog(getScene() != null ? getScene().getWindow() : null);
            if (file == null) return;
            FileDialogMemory.remember(file);
            Files.writeString(file.toPath(), csv, StandardCharsets.UTF_8);
            showAlert(Alert.AlertType.INFORMATION, "Exported", "Bank remittance saved to:\n" + file.getAbsolutePath());
        } catch (Exception ex) {
            String msg = ex.getMessage() == null ? "Bank remittance could not be generated." : ex.getMessage();
            showAlert(Alert.AlertType.ERROR, "Remittance Blocked", msg);
        }
    }

    private void generatePayslips() {
        PayrollRun run = selectedRun();
        if (run == null) return;
        try {
            int count = service.generatePayslipsForRun(run.getId());
            refresh();
            showAlert(Alert.AlertType.INFORMATION, "Payslips issued",
                    count + " payslip(s) generated for " + run.getRunNumber()
                            + ".\nFolder: " + service.payslipDirectory(run));
        } catch (Exception ex) {
            showAlert(Alert.AlertType.ERROR, "Payslip generation failed", ex.getMessage());
        }
    }

    private void exportBatchPayslips() {
        PayrollRun run = selectedRun();
        if (run == null) return;
        List<PayrollItem> items = service.findItemsByRunId(run.getId());
        if (items.isEmpty()) {
            showAlert(Alert.AlertType.WARNING, "No Items", "No payroll items found in this run.");
            return;
        }
        FileChooser chooser = new FileChooser();
        FileDialogMemory.applyTo(chooser);
        chooser.setTitle("Export Batch Payslips PDF");
        chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("PDF files", "*.pdf"));
        chooser.setInitialFileName(FileNamingUtil.suggest("payslips-" + run.getRunNumber() + ".pdf"));
        File file = chooser.showSaveDialog(getScene() != null ? getScene().getWindow() : null);
        if (file == null) return;
        FileDialogMemory.remember(file);
        try {
            Map<String, Employee> empMap = Services.getInstance().employee().getStore().getEmployees().stream()
                    .collect(Collectors.toMap(Employee::getId, Function.identity(), (a, b) -> a));
            pdfExportService.exportPayslipsBatch(file.toPath(), run, items, empMap);
            showAlert(Alert.AlertType.INFORMATION, "Exported",
                    "Generated " + items.size() + " payslip(s) to:\n" + file.getAbsolutePath());
        } catch (Exception ex) {
            showAlert(Alert.AlertType.ERROR, "Export Failed", ex.getMessage());
        }
    }

    private void setUnpaidLeaveForSelected() {
        if (activeItemsRun == null) return;
        PayrollItem item = itemsTable.getSelectionModel().getSelectedItem();
        if (item == null) {
            showAlert(Alert.AlertType.WARNING, "No Selection", "Select an employee row first.");
            return;
        }
        TextInputDialog dialog = new TextInputDialog(
                item.getUnpaidLeaveDays() != null ? item.getUnpaidLeaveDays().toPlainString() : "0");
        com.schaccs.util.DialogTheme.apply(dialog);
        dialog.setTitle("Unpaid Leave Adjustment");
        dialog.setHeaderText("Set unpaid leave days for " + item.getEmployeeName());
        dialog.setContentText("Days (0 to clear):");
        Optional<String> res = dialog.showAndWait();
        if (res.isEmpty()) return;
        try {
            BigDecimal days = new BigDecimal(res.get().trim());
            service.applyUnpaidLeave(activeItemsRun.getId(), item.getEmployeeId(), days);
            loadItems(activeItemsRun);
            refresh();
        } catch (Exception ex) {
            showAlert(Alert.AlertType.ERROR, "Adjustment Failed", ex.getMessage());
        }
    }

    private void exportSinglePayslip() {
        if (activeItemsRun == null) return;
        PayrollItem item = itemsTable.getSelectionModel().getSelectedItem();
        if (item == null) {
            showAlert(Alert.AlertType.WARNING, "No Selection", "Select an employee row first.");
            return;
        }
        if (activeItemsRun.getStatus() != PayrollRun.PayrollStatus.POSTED
                && activeItemsRun.getStatus() != PayrollRun.PayrollStatus.APPROVED) {
            showAlert(Alert.AlertType.WARNING, "Payslip not available",
                    "Payslips can be exported or re-printed only for approved or posted runs. Current status: "
                            + activeItemsRun.getStatus());
            return;
        }
        FileChooser chooser = new FileChooser();
        FileDialogMemory.applyTo(chooser);
        chooser.setTitle("Export / Re-print Payslip PDF");
        chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("PDF files", "*.pdf"));
        java.nio.file.Path stored = service.payslipFile(activeItemsRun, item);
        chooser.setInitialFileName(FileNamingUtil.suggest(stored.getFileName().toString()));
        if (java.nio.file.Files.exists(stored)) {
            chooser.setInitialDirectory(stored.getParent().toFile());
        }
        File file = chooser.showSaveDialog(getScene() != null ? getScene().getWindow() : null);
        if (file == null) return;
        FileDialogMemory.remember(file);
        try {
            Employee emp = Services.getInstance().employee().findById(item.getEmployeeId()).orElse(null);
            pdfExportService.exportPayslip(file.toPath(), activeItemsRun, item, emp);
            showAlert(Alert.AlertType.INFORMATION, "Exported", "Payslip saved to:\n" + file.getAbsolutePath());
        } catch (Exception ex) {
            showAlert(Alert.AlertType.ERROR, "Export Failed", ex.getMessage());
        }
    }

    private void setupRunsTable() {
        TableColumn<PayrollRun, String> runNoCol = new TableColumn<>("Run #");
        runNoCol.setCellValueFactory(d -> new SimpleStringProperty(d.getValue().getRunNumber()));
        runNoCol.setPrefWidth(140);

        TableColumn<PayrollRun, String> periodCol = new TableColumn<>("Period");
        periodCol.setCellValueFactory(d -> new SimpleStringProperty(d.getValue().getPeriodLabel()));
        periodCol.setPrefWidth(80);

        TableColumn<PayrollRun, String> statusCol = new TableColumn<>("Status");
        statusCol.setCellValueFactory(d -> new SimpleStringProperty(
                d.getValue().getStatus() != null ? d.getValue().getStatus().getDisplayName() : ""));
        statusCol.setPrefWidth(130);

        TableColumn<PayrollRun, String> empCountCol = new TableColumn<>("Employees");
        empCountCol.setCellValueFactory(d -> new SimpleStringProperty(String.valueOf(d.getValue().getEmployeeCount())));
        empCountCol.setPrefWidth(90);

        TableColumn<PayrollRun, String> grossCol = new TableColumn<>("Gross Pay");
        grossCol.setCellValueFactory(d -> new SimpleStringProperty(CurrencyConfig.format(d.getValue().getTotalGrossPay())));
        grossCol.setPrefWidth(130);

        TableColumn<PayrollRun, String> deductionsCol = new TableColumn<>("Deductions");
        deductionsCol.setCellValueFactory(d -> new SimpleStringProperty(CurrencyConfig.format(d.getValue().getTotalDeductions())));
        deductionsCol.setPrefWidth(130);

        TableColumn<PayrollRun, String> netCol = new TableColumn<>("Net Pay");
        netCol.setCellValueFactory(d -> new SimpleStringProperty(CurrencyConfig.format(d.getValue().getTotalNetPay())));
        netCol.setPrefWidth(130);

        TableColumn<PayrollRun, String> preparedCol = new TableColumn<>("Prepared By");
        preparedCol.setCellValueFactory(d -> new SimpleStringProperty(d.getValue().getPreparedBy()));
        preparedCol.setPrefWidth(110);

        TableColumn<PayrollRun, String> postedCol = new TableColumn<>("Posted By");
        postedCol.setCellValueFactory(d -> new SimpleStringProperty(d.getValue().getPostedBy()));
        postedCol.setPrefWidth(110);

        TableColumn<PayrollRun, String> payslipsCol = new TableColumn<>("Payslips");
        payslipsCol.setCellValueFactory(d -> {
            PayrollRun r = d.getValue();
            if (r.getStatus() != PayrollRun.PayrollStatus.POSTED) return new SimpleStringProperty("—");
            return new SimpleStringProperty(r.isPayslipsGenerated() ? "Issued" : "Not issued");
        });
        payslipsCol.setPrefWidth(95);

        runsTable.getColumns().addAll(runNoCol, periodCol, statusCol, empCountCol,
                grossCol, deductionsCol, netCol, preparedCol, postedCol, payslipsCol);
        runsTable.setItems(service.getStore().getPayrollRuns());
        runsTable.setPlaceholder(new Label("No payroll runs yet. Pick a month/year above and press Generate."));
        runsTable.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        runsTable.setPrefHeight(220);
        runsTable.setRowFactory(tv -> {
            TableRow<PayrollRun> row = new TableRow<>();
            row.setOnMouseClicked(e -> {
                if (e.getClickCount() == 2 && !row.isEmpty()) {
                    loadItems(row.getItem());
                    tabPane.getSelectionModel().select(1);
                }
            });
            return row;
        });
    }

    private void setupItemsTable() {
        TableColumn<PayrollItem, String> empNoCol = new TableColumn<>("Emp #");
        empNoCol.setCellValueFactory(d -> new SimpleStringProperty(d.getValue().getEmployeeNumber()));
        empNoCol.setPrefWidth(85);

        TableColumn<PayrollItem, String> nameCol = new TableColumn<>("Employee");
        nameCol.setCellValueFactory(d -> new SimpleStringProperty(d.getValue().getEmployeeName()));
        nameCol.setPrefWidth(150);

        TableColumn<PayrollItem, String> deptCol = new TableColumn<>("Department");
        deptCol.setCellValueFactory(d -> new SimpleStringProperty(d.getValue().getDepartment()));
        deptCol.setPrefWidth(110);

        TableColumn<PayrollItem, String> basicCol = new TableColumn<>("Basic Salary");
        basicCol.setCellValueFactory(d -> new SimpleStringProperty(CurrencyConfig.format(d.getValue().getBasicSalary())));
        basicCol.setPrefWidth(115);

        TableColumn<PayrollItem, String> allowancesCol = new TableColumn<>("Allowances");
        allowancesCol.setCellValueFactory(d -> new SimpleStringProperty(CurrencyConfig.format(d.getValue().getTotalAllowances())));
        allowancesCol.setPrefWidth(110);

        TableColumn<PayrollItem, String> grossCol = new TableColumn<>("Gross Pay");
        grossCol.setCellValueFactory(d -> new SimpleStringProperty(CurrencyConfig.format(d.getValue().getGrossPay())));
        grossCol.setPrefWidth(115);

        TableColumn<PayrollItem, String> payeCol = new TableColumn<>("PAYE");
        payeCol.setCellValueFactory(d -> new SimpleStringProperty(CurrencyConfig.format(d.getValue().getPaye())));
        payeCol.setPrefWidth(95);

        TableColumn<PayrollItem, String> nssfCol = new TableColumn<>("NSSF");
        nssfCol.setCellValueFactory(d -> new SimpleStringProperty(CurrencyConfig.format(d.getValue().getNssf())));
        nssfCol.setPrefWidth(95);

        TableColumn<PayrollItem, String> shifCol = new TableColumn<>("SHIF");
        shifCol.setCellValueFactory(d -> new SimpleStringProperty(CurrencyConfig.format(d.getValue().getShif())));
        shifCol.setPrefWidth(95);

        TableColumn<PayrollItem, String> ahlCol = new TableColumn<>("AHL");
        ahlCol.setCellValueFactory(d -> new SimpleStringProperty(CurrencyConfig.format(d.getValue().getAhl())));
        ahlCol.setPrefWidth(90);

        TableColumn<PayrollItem, String> totalDedCol = new TableColumn<>("Total Deductions");
        totalDedCol.setCellValueFactory(d -> new SimpleStringProperty(CurrencyConfig.format(d.getValue().getTotalDeductions())));
        totalDedCol.setPrefWidth(125);

        TableColumn<PayrollItem, String> netCol = new TableColumn<>("Net Pay");
        netCol.setCellValueFactory(d -> new SimpleStringProperty(CurrencyConfig.format(d.getValue().getNetPay())));
        netCol.setPrefWidth(125);

        itemsTable.getColumns().addAll(empNoCol, nameCol, deptCol, basicCol, allowancesCol,
                grossCol, payeCol, nssfCol, shifCol, ahlCol, totalDedCol, netCol);
        itemsTable.setPlaceholder(new Label("Select a payroll run and press \"View Items\" to see line items."));
        itemsTable.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        itemsTable.setPrefHeight(260);
    }

    private PayrollRun selectedRun() {
        PayrollRun run = runsTable.getSelectionModel().getSelectedItem();
        if (run == null) {
            showAlert(Alert.AlertType.WARNING, "No Selection", "Select a payroll run first.");
        }
        return run;
    }

    private void generate(Month month, Integer year) {
        if (month == null || year == null) return;
        try {
            PayrollRun run = service.generatePayroll(month.getValue(), year);
            refresh();
            updateOverrunBanner(run);
            showAlert(Alert.AlertType.INFORMATION, "Success",
                    "Payroll generated: " + run.getRunNumber()
                            + "\nEmployees: " + run.getEmployeeCount()
                            + "\nTotal Net Pay: " + CurrencyConfig.format(run.getTotalNetPay()));
        } catch (IllegalStateException ex) {
            showAlert(Alert.AlertType.WARNING, "Error", ex.getMessage());
        }
    }

    private void loadItems(PayrollRun run) {
        activeItemsRun = run;
        itemsTable.setItems(FXCollections.observableArrayList(service.findItemsByRunId(run.getId())));
    }

    private void showAlert(Alert.AlertType type, String title, String message) {
        Alert alert = new Alert(type, message, ButtonType.OK);
        com.schaccs.util.DialogTheme.apply(alert);
        alert.setTitle(title);
        alert.setHeaderText(null);
        alert.showAndWait();
    }

    @Override
    public void refresh() {
        runsTable.refresh();
        itemsTable.refresh();
    }
}
