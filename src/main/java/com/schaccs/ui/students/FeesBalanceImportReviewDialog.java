package com.schaccs.ui.students;

import com.schaccs.config.CurrencyConfig;
import com.schaccs.enums.BoardingStatus;
import com.schaccs.service.importer.FeesBalanceImportService;
import com.schaccs.service.importer.FeesBalanceRow;
import com.schaccs.service.school.SchoolCustomService;
import com.schaccs.store.SchoolCustomStore;
import com.schaccs.util.AlertUtil;
import javafx.beans.property.SimpleStringProperty;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.Spinner;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.Tooltip;
import javafx.scene.control.cell.CheckBoxTableCell;
import javafx.scene.control.cell.ComboBoxTableCell;
import javafx.scene.control.cell.TextFieldTableCell;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.stage.Modality;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Fees-balance import review: nothing is committed until the user clicks
 * Confirm & Import. Rows are shown with their derived workbook year and table
 * provenance; sheets with more than one side-by-side table require choosing a
 * table before their rows can be imported. Rows that carry a blocking mistake
 * stay in the Clean Data table with the reason shown.
 */
public class FeesBalanceImportReviewDialog extends Dialog<ButtonType> {

    private static final String ALREADY_IMPORTED =
            "Admission number was already imported in this batch - change it to a unique number or uncheck to skip";

    private static final ButtonType CLOSE_TYPE =
            new ButtonType("Close", ButtonBar.ButtonData.CANCEL_CLOSE);
    private static final String SCOPE_FILL_BLANKS = "Fill blank cells only";
    private static final String SCOPE_OVERWRITE = "Overwrite all rows";

    private final FeesBalanceImportService importService;
    private final FeesBalanceImportService.ImportContext importContext;
    private final SchoolCustomService schoolCustomService = new SchoolCustomService();
    private final ObservableList<FeesBalanceRow> cleanData = FXCollections.observableArrayList();
    private final TableView<FeesBalanceRow> table = new TableView<>();
    private final Label summaryLabel = new Label();
    private final Set<String> committedAdmissionNumbers = new HashSet<>();
    private final List<FeesBalanceRow> allRows = new ArrayList<>();
    private final Map<String, Integer> chosenTableBySheet = new LinkedHashMap<>();
    private final Set<FeesBalanceRow> listenedRows = new HashSet<>();
    private final VBox tableSelectorPanel = new VBox(4);
    private boolean confirmed;

    // Batch context: year first, then the class (Form/Grade) and stream.
    private final Spinner<Integer> contextYear =
            new Spinner<>(1990, 2100, LocalDate.now().getYear());
    private final ComboBox<String> contextClassType = new ComboBox<>();
    private final ComboBox<Integer> contextLevel = new ComboBox<>();
    private final ComboBox<String> contextStream = new ComboBox<>();
    private final ComboBox<String> contextScope =
            new ComboBox<>(FXCollections.observableArrayList(SCOPE_FILL_BLANKS, SCOPE_OVERWRITE));
    private final Button applyContextButton = new Button("Apply to rows");
    private final Label contextStatusLabel = new Label();

    private int imported;

    public FeesBalanceImportReviewDialog(FeesBalanceImportService importService, List<FeesBalanceRow> rows) {
        this(importService, rows, null);
    }

    public FeesBalanceImportReviewDialog(FeesBalanceImportService importService, List<FeesBalanceRow> rows,
                                         FeesBalanceImportService.ImportContext importContext) {
        this.importService = importService;
        this.importContext = importContext;

        setTitle("Import Fees Balance - Review");
        initModality(Modality.APPLICATION_MODAL);
        com.schaccs.util.DialogTheme.apply(this);
        getDialogPane().getButtonTypes().addAll(CLOSE_TYPE);

        allRows.addAll(rows);
        for (FeesBalanceRow row : allRows) {
            if (row.getSheetTableCount() > 1) {
                row.setTableSelected(false);
            }
            attachIncludeListener(row);
        }
        cleanData.setAll(allRows);

        buildTable();
        buildBatchContextPanel();
        buildTableSelectorPanel();
        if (importContext != null) {
            contextYear.getValueFactory().setValue(importContext.year());
            String label = importContext.defaultClassLabel();
            if (label != null) {
                String type = label.matches("(?i)form\\s+.*") ? "Form" : "Grade";
                contextClassType.getSelectionModel().select(type);
                java.util.regex.Matcher m = java.util.regex.Pattern
                        .compile("(?i)(?:form|grade)\\s*(\\d+)").matcher(label);
                if (m.find()) {
                    contextLevel.getSelectionModel().select(Integer.valueOf(m.group(1)));
                }
            }
            if (importContext.defaultStream() != null) {
                contextStream.getSelectionModel().select(importContext.defaultStream());
            }
        }
        updateHeader();
        updateSummary();

        summaryLabel.getStyleClass().add("muted");
        summaryLabel.setWrapText(true);
        summaryLabel.setMaxWidth(Double.MAX_VALUE);
        Label hint = new Label("Nothing is imported until you click Confirm & Import. "
                + "Each sheet is booked into its own derived workbook year (the Year column).\n"
                + "Fix any held rows inline (or uncheck a row to skip it); informational notes "
                + "(credit balance, penalty, totals mismatch) do not block import.");
        hint.getStyleClass().add("muted");
        hint.setWrapText(true);
        hint.setPrefWidth(200);
        hint.setMaxWidth(Double.MAX_VALUE);
        hint.setMinHeight(javafx.scene.layout.Region.USE_PREF_SIZE);

        Button confirmBtn = new Button("Confirm & Import");
        confirmBtn.getStyleClass().add("primary-button");
        confirmBtn.setOnAction(e -> confirmImport());
        HBox.setHgrow(summaryLabel, Priority.ALWAYS);
        HBox toolbar = new HBox(10, summaryLabel, confirmBtn);
        toolbar.setAlignment(Pos.CENTER_LEFT);

        VBox.setVgrow(table, Priority.ALWAYS);
        VBox content = new VBox(10, buildBatchContextPanel(), buildTableSelectorPanel(), toolbar, table, hint);
        content.setPadding(new Insets(8));
        getDialogPane().setContent(content);
        com.schaccs.util.DialogTheme.fitToScreen(this, 1560, 680);
    }

    /**
     * Batch panel for rows whose Form column could not be inferred: pick the
     * class (Form 1-6 or Grade 8-12) and optionally a stream, then Apply -
     * the matching held rows fill in and import automatically.
     */
    private VBox buildBatchContextPanel() {
        contextClassType.getItems().addAll("Form", "Grade");
        contextClassType.setPromptText("Form / Grade");
        contextClassType.setPrefWidth(130);
        contextLevel.setPromptText("Level");
        contextLevel.setPrefWidth(90);
        contextLevel.setDisable(true);
        contextClassType.setOnAction(e -> {
            String type = contextClassType.getValue();
            if ("Form".equals(type)) {
                contextLevel.getItems().setAll(1, 2, 3, 4, 5, 6);
            } else if ("Grade".equals(type)) {
                contextLevel.getItems().setAll(8, 9, 10, 11, 12);
            } else {
                contextLevel.getItems().clear();
            }
            contextLevel.getSelectionModel().clearSelection();
            contextLevel.setDisable(type == null);
        });

        contextStream.setEditable(true);
        contextStream.setPromptText("Stream (optional)");
        contextStream.setPrefWidth(150);
        ObservableList<String> streamItems = FXCollections.observableArrayList();
        if (!SchoolCustomStore.getInstance().getStreams().isEmpty()) {
            SchoolCustomStore.getInstance().getStreams().forEach(s -> streamItems.add(s.getName()));
        } else {
            streamItems.addAll("A", "B", "C");
        }
        contextStream.setItems(streamItems);

        contextScope.getSelectionModel().selectFirst();
        contextScope.setPrefWidth(170);
        applyContextButton.getStyleClass().add("primary-button");
        applyContextButton.setOnAction(e -> applyBatchContext());

        contextStatusLabel.getStyleClass().add("muted");
        contextStatusLabel.setWrapText(true);
        contextStatusLabel.setPrefWidth(200);
        contextStatusLabel.setMaxWidth(Double.MAX_VALUE);
        contextStatusLabel.setMinHeight(javafx.scene.layout.Region.USE_PREF_SIZE);
        contextStatusLabel.setText("Rows showing \"Class not inferred\" stay held here. Pick the class this "
                + "workbook covers and Apply - their Form column is filled automatically and they import at once.");

        HBox row = new HBox(8,
                new Label("Year"), contextYear,
                new Label("Class"), contextClassType, contextLevel,
                new Label("Stream"), contextStream,
                contextScope, applyContextButton);
        row.setAlignment(Pos.CENTER_LEFT);

        VBox panel = new VBox(4, row, contextStatusLabel);
        panel.getStyleClass().add("card");
        panel.setPadding(new Insets(10));
        return panel;
    }

    /**
     * Fill the chosen batch class/stream into the held rows, register them in
     * the school registry, then re-validate so every fixed row imports.
     */
    private void applyBatchContext() {
        String type = contextClassType.getValue();
        Integer level = contextLevel.getValue();
        String stream = contextStream.getValue();

        boolean typeChosen = type != null;
        boolean levelChosen = level != null;
        if (typeChosen != levelChosen) {
            AlertUtil.warn("Class incomplete",
                    "Choose both the class type and its level - for example \"Grade 10\" or \"Form 3\".");
            return;
        }

        String classLabel = typeChosen ? type + " " + level : null;
        int changed = importService.applyWorkbookDefaults(cleanData, classLabel, stream,
                SCOPE_OVERWRITE.equals(contextScope.getValue()));
        if (classLabel != null) {
            schoolCustomService.ensureFormClass(classLabel);
        }
        if (stream != null && !stream.isBlank()) {
            schoolCustomService.ensureStream(stream);
        }
        if (changed == 0 && cleanData.stream().noneMatch(FeesBalanceRow::requiresCleaning)) {
            contextStatusLabel.setText("Nothing to change - no held rows are missing a class.");
            return;
        }

        afterEdit();
        updateHeader();
        contextStatusLabel.setText((classLabel == null ? "Stream " + stream : classLabel)
                + " applied to " + changed + " row(s). Click Confirm & Import to apply.");
    }

    private VBox buildTableSelectorPanel() {
        tableSelectorPanel.getChildren().clear();
        tableSelectorPanel.getStyleClass().add("card");
        tableSelectorPanel.setPadding(new Insets(8));
        Set<String> multiSheets = new java.util.LinkedHashSet<>();
        for (FeesBalanceRow row : allRows) {
            if (row.getSheetTableCount() > 1) {
                multiSheets.add(row.getSheetName());
            }
        }
        if (multiSheets.isEmpty()) {
            tableSelectorPanel.setVisible(false);
            tableSelectorPanel.setManaged(false);
            return tableSelectorPanel;
        }
        Label title = new Label("Sheets with multiple side-by-side tables - choose which table to import:");
        tableSelectorPanel.getChildren().add(title);
        for (String sheet : multiSheets) {
            List<FeesBalanceRow> sheetRows = allRows.stream()
                    .filter(r -> sheet != null && sheet.equals(r.getSheetName()))
                    .toList();
            int count = sheetRows.stream().mapToInt(FeesBalanceRow::getSheetTableCount).max().orElse(1);
            ComboBox<String> combo = new ComboBox<>();
            List<String> labels = new ArrayList<>();
            for (int ti = 1; ti <= count; ti++) {
                int idx = ti;
                String label = sheetRows.stream().filter(r -> r.getTableIndex() == idx)
                        .map(FeesBalanceRow::getTableLabel).filter(l -> l != null && !l.isBlank())
                        .findFirst().orElse("Table " + ti);
                labels.add("Table " + ti + ": " + label);
            }
            combo.getItems().setAll(labels);
            combo.setPromptText("Select the table for " + sheet + " (required)");
            combo.setPrefWidth(520);
            combo.setOnAction(e -> {
                int idx = combo.getSelectionModel().getSelectedIndex() + 1;
                if (idx > 0) {
                    selectTable(sheet, idx);
                }
            });
            HBox row = new HBox(8, new Label(sheet), combo);
            row.setAlignment(Pos.CENTER_LEFT);
            tableSelectorPanel.getChildren().add(row);
        }
        return tableSelectorPanel;
    }

    private void selectTable(String sheet, int tableIndex) {
        chosenTableBySheet.put(sheet, tableIndex);
        for (FeesBalanceRow row : allRows) {
            if (sheet != null && sheet.equals(row.getSheetName()) && row.getSheetTableCount() > 1) {
                boolean chosen = row.getTableIndex() == tableIndex;
                row.setTableSelected(chosen);
                row.setInclude(chosen);
            }
        }
        List<FeesBalanceRow> visible = new ArrayList<>();
        for (FeesBalanceRow row : allRows) {
            Integer chosen = chosenTableBySheet.get(row.getSheetName());
            if (row.getSheetTableCount() > 1 && chosen != null && row.getTableIndex() != chosen) {
                continue;
            }
            visible.add(row);
        }
        cleanData.setAll(visible);
        for (FeesBalanceRow row : cleanData) {
            attachIncludeListener(row);
        }
        revalidateCleanData();
        updateHeader();
        updateSummary();
        table.refresh();
    }

    private void attachIncludeListener(FeesBalanceRow row) {
        if (listenedRows.add(row)) {
            row.includeProperty().addListener((obs, oldValue, newValue) -> {
                revalidateCleanData();
                updateSummary();
            });
        }
    }

    private void buildTable() {
        table.setEditable(true);

        TableColumn<FeesBalanceRow, Boolean> include = new TableColumn<>("Incl.");
        include.setCellValueFactory(c -> c.getValue().includeProperty());
        include.setCellFactory(CheckBoxTableCell.forTableColumn(include));
        include.setEditable(true);
        include.setPrefWidth(50);

        TableColumn<FeesBalanceRow, String> sheet = new TableColumn<>("Sheet");
        sheet.setCellValueFactory(c -> c.getValue().sheetNameProperty());
        sheet.setPrefWidth(70);

        TableColumn<FeesBalanceRow, String> yearCol = new TableColumn<>("Year");
        yearCol.setCellValueFactory(c -> new SimpleStringProperty(
                c.getValue().getSheetYear() == null ? "" : String.valueOf(c.getValue().getSheetYear())));
        yearCol.setPrefWidth(55);

        TableColumn<FeesBalanceRow, String> tableCol = new TableColumn<>("Tbl");
        tableCol.setCellValueFactory(c -> new SimpleStringProperty(
                c.getValue().getSheetTableCount() > 1
                        ? "Table " + c.getValue().getTableIndex() + "/" + c.getValue().getSheetTableCount()
                        : ""));
        tableCol.setPrefWidth(50);

        TableColumn<FeesBalanceRow, String> rowNo = new TableColumn<>("#");
        rowNo.setCellValueFactory(c -> new SimpleStringProperty(
                c.getValue().getRowNumber() == 0 ? "" : String.valueOf(c.getValue().getRowNumber())));
        rowNo.setPrefWidth(40);

        TableColumn<FeesBalanceRow, String> adm = new TableColumn<>("Adm No");
        adm.setCellValueFactory(c -> c.getValue().admissionNumberProperty());
        adm.setCellFactory(c -> new TextFieldTableCell<>());
        adm.setOnEditCommit(e -> {
            e.getRowValue().setAdmissionNumber(e.getNewValue());
            afterEdit();
        });
        adm.setPrefWidth(75);

        TableColumn<FeesBalanceRow, String> name = new TableColumn<>("Name");
        name.setCellValueFactory(c -> c.getValue().nameProperty());
        name.setCellFactory(c -> new TextFieldTableCell<>());
        name.setOnEditCommit(e -> {
            e.getRowValue().setName(e.getNewValue());
            afterEdit();
        });
        name.setPrefWidth(125);

        TableColumn<FeesBalanceRow, String> form = new TableColumn<>("Form");
        form.setCellValueFactory(c -> c.getValue().formClassProperty());
        form.setCellFactory(c -> new TextFieldTableCell<>());
        form.setOnEditCommit(e -> {
            e.getRowValue().setFormClass(e.getNewValue());
            afterEdit();
        });
        form.setPrefWidth(60);

        TableColumn<FeesBalanceRow, String> stream = new TableColumn<>("Stream");
        stream.setCellValueFactory(c -> c.getValue().streamProperty());
        stream.setCellFactory(c -> new TextFieldTableCell<>());
        stream.setOnEditCommit(e -> {
            e.getRowValue().setStream(e.getNewValue());
            afterEdit();
        });
        stream.setPrefWidth(70);

        TableColumn<FeesBalanceRow, BoardingStatus> boarding = new TableColumn<>("Boarding");
        boarding.setCellValueFactory(c -> c.getValue().boardingStatusProperty());
        boarding.setCellFactory(c -> new ComboBoxTableCell<>(BoardingStatus.values()));
        boarding.setOnEditCommit(e -> {
            e.getRowValue().setBoardingStatus(e.getNewValue());
            afterEdit();
        });
        boarding.setPrefWidth(90);

        TableColumn<FeesBalanceRow, String> cfees = moneyColumn("C/FEES", r -> r.getCurrentFees(), false);
        TableColumn<FeesBalanceRow, String> arrears = moneyColumn("Arrears", r -> r.getArrears(), false);
        TableColumn<FeesBalanceRow, String> penalty = moneyColumn("Penalty", r -> r.getPenalty(), false);
        TableColumn<FeesBalanceRow, String> balance = moneyColumn("Balance", FeesBalanceRow::getBalance, true);
        balance.setPrefWidth(100);
        balance.setOnEditCommit(e -> {
            BigDecimal value = parseAmount(e.getNewValue());
            if (value != null) {
                FeesBalanceRow row = e.getRowValue();
                row.setTotalFees(CurrencyConfig.money(value.subtract(row.getPenalty())));
                afterEdit();
            }
        });

        TableColumn<FeesBalanceRow, String> status = new TableColumn<>("Match");
        status.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().getMatchStatus()));
        status.setPrefWidth(70);

        TableColumn<FeesBalanceRow, String> notes = new TableColumn<>("Warnings / Notes");
        notes.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().getWarningText()));
        notes.setCellFactory(c -> new TableCell<>() {
            @Override
            protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                getStyleClass().removeAll("import-error-text", "import-ok-text");
                setTooltip(null);
                if (empty || item == null || item.isBlank()) {
                    setText(empty ? null : "OK");
                    if (!empty) {
                        getStyleClass().add("import-ok-text");
                    }
                } else {
                    setText(item);
                    getStyleClass().add("import-error-text");
                    setTooltip(new Tooltip(item));
                }
            }
        });
        notes.setPrefWidth(145);

        @SuppressWarnings("unchecked")
        var columns = new TableColumn[]{include, sheet, yearCol, tableCol, rowNo, adm, name, form, stream, boarding,
                cfees, arrears, penalty, balance, status, notes};
        table.getColumns().addAll(columns);
        table.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        table.setPlaceholder(new Label("No rows to review."));
        table.setItems(cleanData);
    }

    private TableColumn<FeesBalanceRow, String> moneyColumn(String title,
                                                            java.util.function.Function<FeesBalanceRow, BigDecimal> value,
                                                            boolean editable) {
        TableColumn<FeesBalanceRow, String> column = new TableColumn<>(title);
        column.setCellValueFactory(c -> new SimpleStringProperty(
                value.apply(c.getValue()) == null ? "" : CurrencyConfig.formatPlain(value.apply(c.getValue()))));
        column.setCellFactory(c -> new TextFieldTableCell<>());
        column.setEditable(editable);
        column.setPrefWidth(80);
        return column;
    }

    private void afterEdit() {
        revalidateCleanData();
        updateSummary();
        table.refresh();
    }

    /**
     * A row can be imported right away when it is ticked, not a sheet-level
     * skip, has a student name and carries no blocking mistake.
     */
    private boolean isAutoImportable(FeesBalanceRow row) {
        if (!row.isInclude() || "Skipped".equals(row.getMatchStatus())) {
            return false;
        }
        if (row.getName() == null || row.getName().isBlank()) {
            return false;
        }
        return !row.requiresCleaning();
    }

    /**
     * Recompute the scrutiny notes for the held rows and re-flag admission
     * numbers that were already committed in this session so duplicates cannot
     * silently overwrite a balance.
     */
    private void revalidateCleanData() {
        if (cleanData.isEmpty()) {
            return;
        }
        importService.scrutinize(cleanData);
        for (FeesBalanceRow row : cleanData) {
            String key = commitKey(row);
            if (!key.isEmpty() && committedAdmissionNumbers.contains(key)
                    && !row.getWarnings().contains(ALREADY_IMPORTED)) {
                row.getWarnings().add(ALREADY_IMPORTED);
            }
        }
    }

    /**
     * Explicit user confirmation: commit every included, clean row now. Nothing
     * is imported before this method runs.
     */
    private void confirmImport() {
        List<FeesBalanceRow> ready = new ArrayList<>();
        for (FeesBalanceRow row : cleanData) {
            String key = commitKey(row);
            if (isAutoImportable(row) && !committedAdmissionNumbers.contains(key)) {
                ready.add(row);
            }
        }
        if (ready.isEmpty()) {
            updateSummary();
            table.refresh();
            return;
        }
        confirmed = true;
        importNow(ready, cleanData);
        revalidateCleanData();
        updateHeader();
        updateSummary();
        table.refresh();
    }

    private String commitKey(FeesBalanceRow row) {
        String adm = normalizeAdm(row.getAdmissionNumber());
        if (adm.isEmpty()) {
            return "";
        }
        return adm + "|" + effectiveYear(row);
    }

    private int effectiveYear(FeesBalanceRow row) {
        if (row.getSheetYear() != null) {
            return row.getSheetYear();
        }
        return importContext != null ? importContext.year() : LocalDate.now().getYear();
    }

    /**
     * Apply the given rows in one pass and record them as committed. Rows that
     * failed to apply (warnings starting with "Skipped") are returned to the
     * held list with the reason shown.
     */
    private void importNow(List<FeesBalanceRow> toImport, List<FeesBalanceRow> held) {
        if (toImport.isEmpty()) {
            return;
        }
        FeesBalanceImportService.ApplyResult result = importContext != null
                ? importService.apply(toImport, importContext)
                : importService.apply(toImport);
        imported += result.getCreated() + result.getExisting();

        Set<String> skippedLabels = result.getWarnings().stream()
                .filter(w -> w.startsWith("Skipped "))
                .map(w -> w.substring("Skipped ".length()))
                .map(w -> w.indexOf(':') >= 0 ? w.substring(0, w.indexOf(':')).trim() : w.trim())
                .collect(Collectors.toSet());

        for (FeesBalanceRow row : toImport) {
            if (skippedLabels.contains(label(row))) {
                if (!held.contains(row)) {
                    held.add(row);
                }
                for (String warning : result.getWarnings()) {
                    if (warning.startsWith("Skipped " + label(row) + ":")
                            && !row.getWarnings().contains(warning)) {
                        row.getWarnings().add(warning);
                    }
                }
            } else {
                committedAdmissionNumbers.add(commitKey(row));
                held.remove(row);
                allRows.remove(row);
            }
        }
    }

    private void updateHeader() {
        String yearInfo = importContext != null
                ? " (fallback year " + importContext.year() + ", batch " + importContext.batchId() + ")"
                : "";
        Map<Integer, Integer> byYear = new java.util.TreeMap<>();
        for (FeesBalanceRow row : allRows) {
            if ("Skipped".equals(row.getMatchStatus())) {
                continue;
            }
            byYear.merge(effectiveYear(row), 1, Integer::sum);
        }
        StringBuilder years = new StringBuilder();
        for (Map.Entry<Integer, Integer> e : byYear.entrySet()) {
            if (years.length() > 0) years.append(", ");
            years.append(e.getKey()).append(": ").append(e.getValue());
        }
        long multi = allRows.stream().filter(r -> r.getSheetTableCount() > 1)
                .map(FeesBalanceRow::getSheetName).distinct().count();
        setHeaderText("Fees balance import" + yearInfo + ": " + cleanData.size()
                + " row(s) staged"
                + (imported > 0 ? " (" + imported + " already imported)" : "")
                + ". Rows by year: " + (years.length() == 0 ? "none" : years)
                + (multi > 0 ? ". " + multi + " sheet(s) have multiple tables - choose a table." : "")
                + " Nothing is imported until you click Confirm & Import.");
    }

    private void updateSummary() {
        long ready = cleanData.stream().filter(r -> isAutoImportable(r)
                && !committedAdmissionNumbers.contains(commitKey(r))).count();
        summaryLabel.setText("Imported: " + imported
                + "   |   Staged: " + cleanData.size()
                + "   |   Ready to import: " + ready
                + (cleanData.isEmpty() ? "   |   All rows processed."
                : "   |   Fix any held rows, then click Confirm & Import."));
        summaryLabel.setAlignment(Pos.CENTER_LEFT);
    }

    private String label(FeesBalanceRow row) {
        return row.getName() + (row.getAdmissionNumber().isBlank() ? "" : " (" + row.getAdmissionNumber() + ")");
    }

    private String normalizeAdm(String value) {
        return value == null ? "" : value.trim().toLowerCase(Locale.ROOT);
    }

    private BigDecimal parseAmount(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return new BigDecimal(value.trim().replaceAll(",", ""));
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /** True once the user clicked Confirm & Import at least once. */
    public boolean wasConfirmed() {
        return confirmed;
    }

    public int getImportedCount() {
        return imported;
    }

    public int getRemainingCount() {
        return cleanData.size();
    }

    /**
     * The rows still held for cleaning when the dialog closes. Used to persist
     * Clean Data so a later session can continue fixing them.
     */
    public List<FeesBalanceRow> getHeldRows() {
        return new ArrayList<>(cleanData);
    }
}
