package com.schaccs.ui.banking;

import com.schaccs.enums.AccountType;
import com.schaccs.model.finance.BankStatementEntry;
import com.schaccs.model.receipt.Receipt;
import com.schaccs.service.Services;
import com.schaccs.service.finance.BankReconciliationService;
import com.schaccs.service.finance.BankStatementAllocationService;
import com.schaccs.service.finance.BankStatementMatcher;
import com.schaccs.service.finance.BankStatementMatcher.Match;
import com.schaccs.service.finance.BankStatementMatcher.Status;
import com.schaccs.service.receipt.ReceiptService;
import com.schaccs.util.AlertUtil;
import com.schaccs.util.CurrencyUtil;
import com.schaccs.util.DateUtil;
import com.schaccs.util.PrintUtil;
import com.schaccs.util.ReceiptPrinter;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.beans.property.SimpleStringProperty;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.geometry.Insets;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.cell.CheckBoxTableCell;
import javafx.scene.control.cell.TextFieldTableCell;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.stage.Modality;
import javafx.stage.Stage;
import javafx.stage.Window;

import java.util.ArrayList;
import java.util.List;

/**
 * Shows the money-in lines of an imported bank statement beside the student each one
 * matched. The bursar reviews them, fixes any admission number, and generates receipts
 * for the ticked rows.
 */
public final class BankStatementReceiptDialog {

    private static final class Row {
        Match match;
        final SimpleBooleanProperty selected = new SimpleBooleanProperty(false);
        final SimpleStringProperty adm = new SimpleStringProperty("");
        final SimpleStringProperty studentName = new SimpleStringProperty("");
        final SimpleStringProperty status = new SimpleStringProperty("");
        final SimpleStringProperty receipt = new SimpleStringProperty("");

        Row(Match m) {
            apply(m);
        }

        void apply(Match m) {
            this.match = m;
            String statementAdm = m.entry.getAdmNo() == null ? "" : m.entry.getAdmNo().trim();
            adm.set(statementAdm.isEmpty()
                    ? (m.student == null ? "" : m.student.getAdmissionNumber())
                    : statementAdm);
            studentName.set(m.student == null
                    ? (m.entry.getHolderName() == null ? "" : m.entry.getHolderName())
                    : m.student.getName());
            status.set(m.status.label() + (m.note.isEmpty() ? "" : " - " + m.note));
            receipt.set(m.receiptNumber);
            selected.set(m.status == Status.READY);
        }
    }

    private BankStatementReceiptDialog() {
    }

    public static int show(Window owner, List<BankStatementEntry> entries) {
        return show(owner, entries, null);
    }

    /**
     * @param defaultAccount the bank account selected on the reconciliation;
     *                       statement rows without their own bank account and
     *                       the receipts generated from them post here unless
     *                       the bursar picks another account.
     */
    public static int show(Window owner, List<BankStatementEntry> entries, AccountType defaultAccount) {
        BankStatementMatcher matcher = new BankStatementMatcher();
        BankReconciliationService service = Services.getInstance().bankReconciliation();
        BankStatementAllocationService allocation = new BankStatementAllocationService();

        final int[] generatedCount = {0};
        final java.util.List<com.schaccs.model.receipt.Receipt> generatedReceipts = new java.util.ArrayList<>();
        ObservableList<Row> rows = FXCollections.observableArrayList();
        for (Match m : matcher.matchAll(entries)) {
            rows.add(new Row(m));
        }

        Label heading = new Label("Match Bank Statement to Students");
        heading.getStyleClass().add("section-title");
        Label hint = new Label("Only money-in lines are listed. Tick the rows to receipt. "
                + "Double-click an Adm No cell to correct it. Rows already receipted are never ticked.");
        hint.getStyleClass().add("muted");
        hint.setWrapText(true);
        Label summary = new Label();
        summary.getStyleClass().add("muted");

        TableView<Row> table = new TableView<>(rows);
        table.setEditable(true);

        TableColumn<Row, Boolean> pick = new TableColumn<>("Receipt");
        pick.setCellValueFactory(c -> c.getValue().selected);
        pick.setCellFactory(CheckBoxTableCell.forTableColumn(pick));
        pick.setEditable(true);
        pick.setPrefWidth(70);

        TableColumn<Row, String> date = new TableColumn<>("Date");
        date.setCellValueFactory(c -> new SimpleStringProperty(DateUtil.format(c.getValue().match.entry.getStatementDate())));
        date.setPrefWidth(95);

        TableColumn<Row, String> narration = new TableColumn<>("Narration");
        narration.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().match.entry.getDescription()));
        narration.setPrefWidth(260);

        TableColumn<Row, String> ref = new TableColumn<>("Reference");
        ref.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().match.entry.getReference()));
        ref.setPrefWidth(110);

        TableColumn<Row, String> amount = new TableColumn<>("Amount");
        amount.setCellValueFactory(c -> new SimpleStringProperty(CurrencyUtil.format(c.getValue().match.entry.getCredit())));
        amount.setPrefWidth(100);

        TableColumn<Row, String> adm = new TableColumn<>("Adm No");
        adm.setCellValueFactory(c -> c.getValue().adm);
        adm.setCellFactory(TextFieldTableCell.forTableColumn());
        adm.setEditable(true);
        adm.setPrefWidth(95);
        adm.setOnEditCommit(ev -> {
            Row r = ev.getRowValue();
            r.apply(matcher.matchWithAdmission(r.match.entry, ev.getNewValue()));
            table.refresh();
            summary.setText(summaryText(rows));
        });

        TableColumn<Row, String> name = new TableColumn<>("Student");
        name.setCellValueFactory(c -> c.getValue().studentName);
        name.setPrefWidth(150);

        TableColumn<Row, String> status = new TableColumn<>("Status");
        status.setCellValueFactory(c -> c.getValue().status);
        status.setPrefWidth(250);

        TableColumn<Row, String> rcpt = new TableColumn<>("Receipt No");
        rcpt.setCellValueFactory(c -> c.getValue().receipt);
        rcpt.setPrefWidth(90);

        ComboBox<AccountType> bankAccountBox = new ComboBox<>();
        bankAccountBox.getItems().addAll(
                AccountType.BANK_TUITION, AccountType.BANK_OPERATIONS,
                AccountType.BANK_INFRASTRUCTURE, AccountType.BANK_BOARDING,
                AccountType.CASH_AT_BANK, AccountType.MPESA_CLEARING);
        AccountType initialAccount = defaultAccount != null ? defaultAccount : AccountType.BANK_TUITION;
        bankAccountBox.setValue(initialAccount);
        bankAccountBox.setPrefWidth(280);

        TableColumn<Row, String> bankCol = new TableColumn<>("Bank Account");
        bankCol.setCellValueFactory(c -> new SimpleStringProperty(
                BankReconciliationService.bankAccountOf(c.getValue().match.entry, bankAccountBox.getValue())
                        .getDisplayName()));
        bankCol.setPrefWidth(190);
        bankAccountBox.setOnAction(e -> {
            table.refresh();
            summary.setText(summaryText(rows));
        });

        @SuppressWarnings("unchecked")
        TableColumn<Row, ?>[] cols = new TableColumn[]{pick, date, narration, ref, amount, adm, name, bankCol, status, rcpt};
        table.getColumns().addAll(cols);
        table.setPlaceholder(new Label("No money-in lines found in the imported statement."));
        table.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        VBox.setVgrow(table, Priority.ALWAYS);

        Button selectReady = new Button("Select All Ready");
        selectReady.getStyleClass().add("secondary-button");
        selectReady.setOnAction(e -> {
            for (Row r : rows) {
                r.selected.set(r.match.status == Status.READY);
            }
        });

        Button generate = new Button("Generate Receipts for Selected");
        generate.getStyleClass().add("success-button");
        generate.setOnAction(e -> {
            List<Row> chosen = new ArrayList<>();
            List<String> blocked = new ArrayList<>();
            for (Row r : rows) {
                if (!r.selected.get()) {
                    continue;
                }
                if (r.match.canReceipt() && allocation.canGenerateReceipt(r.match.entry)
                        && r.match.status != Status.ALREADY_RECEIPTED) {
                    chosen.add(r);
                } else {
                    blocked.add((r.match.entry.getAdmNo() == null || r.match.entry.getAdmNo().isBlank()
                            ? "Row " + r.match.entry.getReference() : "AdmNo " + r.match.entry.getAdmNo())
                            + ": " + (r.match.note.isEmpty() ? r.match.status.label() : r.match.note));
                }
            }
            if (!blocked.isEmpty()) {
                AlertUtil.warn("Mismatched rows not receipted",
                        "These rows have no matched student and were skipped (allocate them in "
                                + "Mismatched / Unallocated first):\n" + String.join("\n", blocked));
            }
            if (chosen.isEmpty()) {
                AlertUtil.warn("Nothing selected", "Tick at least one row that has a matched student.");
                return;
            }
            if (!AlertUtil.confirm("Generate receipts", "Generate " + chosen.size()
                    + " receipt(s) from this bank statement?")) {
                return;
            }
            int ok = 0;
            List<String> problems = new ArrayList<>();
            AccountType selectedBank = bankAccountBox.getValue();
            for (Row r : chosen) {
                BankStatementEntry en = r.match.entry;
                try {
                    AccountType entryBank = BankReconciliationService.bankAccountOf(en, selectedBank);
                    en.setBankAccountType(entryBank.name());
                    String desc = en.getDescription() == null ? "" : en.getDescription();
                    ReceiptService.Result res = service.generateReceiptFromStatement(
                            r.match.student, en.getCredit(), en.getStatementDate(),
                            BankStatementMatcher.receiptReference(en),
                            "Bank statement: " + (desc.length() > 120 ? desc.substring(0, 120) : desc),
                            entryBank);
                    if (res.isSuccess()) {
                        ok++;
                        if (res.getReceipt() != null) {
                            generatedReceipts.add(res.getReceipt());
                        }
                        allocation.markReceipted(en, r.match.student);
                        r.match.status = Status.RECEIPTED;
                        r.match.note = "";
                        r.match.receiptNumber = res.getReceipt().getReceiptNumberDisplay();
                        r.status.set(Status.RECEIPTED.label());
                        r.receipt.set(r.match.receiptNumber);
                        r.selected.set(false);
                    } else {
                        r.match.status = Status.FAILED;
                        r.status.set(Status.FAILED.label() + " - " + String.join("; ", res.getErrors()));
                        problems.add(r.match.student.getAdmissionNumber() + ": " + String.join("; ", res.getErrors()));
                    }
                } catch (Exception ex) {
                    r.match.status = Status.FAILED;
                    r.status.set(Status.FAILED.label() + " - " + ex.getMessage());
                    problems.add(r.match.student.getAdmissionNumber() + ": " + ex.getMessage());
                }
            }
            table.refresh();
            summary.setText(summaryText(rows));
            generatedCount[0] += ok;
            if (problems.isEmpty()) {
                AlertUtil.info("Receipts generated", ok + " receipt(s) generated into "
                        + selectedBank.getDisplayName() + ".");
            } else {
                AlertUtil.warn("Some receipts failed", ok + " generated, " + problems.size()
                        + " failed:\n" + String.join("\n", problems));
            }
        });

        Stage stage = new Stage();
        Button close = new Button("Close");
        close.getStyleClass().add("secondary-button");
        close.setOnAction(e -> stage.close());

        Button printAll = new Button("Print All Receipts");
        printAll.getStyleClass().add("secondary-button");
        printAll.setOnAction(e -> {
            if (generatedReceipts.isEmpty()) {
                AlertUtil.info("Nothing to print", "No receipts have been generated in this session yet.");
                return;
            }
            int printed = 0;
            for (Receipt rc : new java.util.ArrayList<>(generatedReceipts)) {
                boolean ok = PrintUtil.printReceipt(
                        "Official Fee Receipt - " + rc.getReceiptNumberDisplay(),
                        ReceiptPrinter.format(rc),
                        stage.getOwner());
                if (ok) {
                    printed++;
                }
            }
            AlertUtil.info("Print complete", printed + " of " + generatedReceipts.size()
                    + " receipt(s) sent to the printer.");
        });

        Label bankHint = new Label("Receipts post into:");
        HBox bankBar = new HBox(8, bankHint, bankAccountBox);
        bankBar.setAlignment(javafx.geometry.Pos.CENTER_LEFT);
        summary.setText(summaryText(rows));
        VBox root = new VBox(10, heading, hint, bankBar, summary, table, new HBox(10, selectReady, generate, printAll, close));
        root.setPadding(new Insets(14));
        javafx.geometry.Rectangle2D bounds = javafx.stage.Screen.getPrimary().getVisualBounds();
        double prefW = Math.min(1220, Math.max(720, bounds.getWidth() - 80));
        double prefH = Math.min(580, Math.max(420, bounds.getHeight() - 100));
        Scene scene = new Scene(root, prefW, prefH);
        com.schaccs.util.DialogTheme.apply(scene, owner);
        stage.setTitle("Match Bank Statement to Students");
        stage.initModality(Modality.APPLICATION_MODAL);
        if (owner != null) {
            stage.initOwner(owner);
        }
        stage.setScene(scene);
        stage.showAndWait();
        return generatedCount[0];
    }

    private static String summaryText(List<Row> rows) {
        long ready = rows.stream().filter(r -> r.match.status == Status.READY).count();
        long done = rows.stream().filter(r -> r.match.status == Status.RECEIPTED).count();
        long dup = rows.stream().filter(r -> r.match.status == Status.ALREADY_RECEIPTED
                || r.match.status == Status.POSSIBLE_DUPLICATE).count();
        long review = rows.stream().filter(r -> r.match.status == Status.NO_MATCH
                || r.match.status == Status.AMBIGUOUS || r.match.status == Status.NAME_MATCH).count();
        return rows.size() + " money-in line(s): " + ready + " ready, " + done + " receipted, "
                + dup + " already receipted / duplicate, " + review + " need review.";
    }
}
