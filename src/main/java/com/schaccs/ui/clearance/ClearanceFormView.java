package com.schaccs.ui.clearance;

import com.schaccs.config.AppConfig;
import com.schaccs.enums.BoardingStatus;
import com.schaccs.model.finance.FiscalYear;
import com.schaccs.model.student.Student;
import com.schaccs.service.export.PdfExportService;
import com.schaccs.service.fee.FeeClearanceService;
import com.schaccs.store.AccountStore;
import com.schaccs.store.FeeStructureStore;
import com.schaccs.store.SchoolCustomStore;
import com.schaccs.store.StudentStore;
import com.schaccs.ui.component.SearchBar;
import com.schaccs.ui.layout.MainLayout;
import com.schaccs.util.AlertUtil;
import com.schaccs.util.CurrencyUtil;
import com.schaccs.util.FileDialogMemory;
import com.schaccs.util.FileNamingUtil;
import com.schaccs.util.PrintUtil;
import javafx.beans.property.SimpleStringProperty;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.stage.FileChooser;

import java.io.File;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;

/**
 * Sidebar view listing students who have cleared their yearly fee for a chosen
 * year (billed fee structure fully paid, balance zero or in credit). Only
 * cleared students appear; each row can export/print a Fee Clearance Form, and
 * all cleared students can be exported or printed as one batch.
 */
public class ClearanceFormView extends VBox implements MainLayout.Refreshable {

    private static final String ALL = "All";

    private final FeeClearanceService clearanceService = new FeeClearanceService();
    private final PdfExportService pdfExportService = new PdfExportService();

    private final ComboBox<Integer> yearBox = new ComboBox<>();
    private final ComboBox<String> formBox = new ComboBox<>();
    private final ComboBox<String> streamBox = new ComboBox<>();
    private final SearchBar searchBar = new SearchBar("Search cleared students by name, adm no or class...");
    private final TableView<FeeClearanceService.Clearance> table = new TableView<>();
    private final Label summary = new Label();

    public ClearanceFormView() {
        setSpacing(14);
        setPadding(new Insets(4));

        Label heading = new Label("Print Clearance Form");
        heading.getStyleClass().add("section-title");
        Label subtitle = new Label("Students who have cleared their full yearly fee (billed fee structure fully paid, "
                + "balance zero or in credit). Pick a year, filter, then print or export a clearance form per student "
                + "or all cleared students at once.");
        subtitle.getStyleClass().add("muted");
        subtitle.setWrapText(true);

        setupFilters();
        setupTable();

        Button refreshBtn = new Button("Refresh");
        refreshBtn.getStyleClass().add("secondary-button");
        refreshBtn.setOnAction(e -> load());

        Button exportSelected = new Button("Export Selected PDF");
        exportSelected.getStyleClass().add("primary-button");
        exportSelected.setOnAction(e -> exportSelectedPdf());

        Button printSelected = new Button("Print Selected");
        printSelected.getStyleClass().add("secondary-button");
        printSelected.setOnAction(e -> printSelected());

        Button exportAll = new Button("Export All Cleared (PDF)");
        exportAll.getStyleClass().add("secondary-button");
        exportAll.setOnAction(e -> exportAllPdf());

        Button printAll = new Button("Print All Cleared");
        printAll.getStyleClass().add("secondary-button");
        printAll.setOnAction(e -> printAll());

        FlowPane bar = new FlowPane(10, 10, refreshBtn, exportSelected, printSelected, exportAll, printAll);
        bar.setAlignment(Pos.CENTER_LEFT);

        summary.getStyleClass().add("muted");
        VBox.setVgrow(table, Priority.ALWAYS);

        VBox filterCard = new VBox(8,
                new Label("Year & Filters:"),
                new HBox(10, new Label("Academic Year:"), yearBox,
                        new Label("Form/Grade:"), formBox,
                        new Label("Stream:"), streamBox),
                searchBar);
        filterCard.getStyleClass().add("card");
        filterCard.setPadding(new Insets(10));

        getChildren().addAll(heading, subtitle, filterCard, bar, summary, table);
        load();
    }

    private void setupFilters() {
        yearBox.setEditable(true);
        yearBox.setPrefWidth(110);
        formBox.setPrefWidth(140);
        streamBox.setPrefWidth(120);

        yearBox.setOnAction(e -> load());
        formBox.setOnAction(e -> load());
        streamBox.setOnAction(e -> load());
        searchBar.textProperty().addListener((obs, o, n) -> load());
    }

    private void populateYearChoices() {
        Integer current = yearBox.getValue();
        Set<Integer> years = new TreeSet<>(java.util.Comparator.reverseOrder());
        years.add(AppConfig.getInstance().getAcademicYear());
        years.add(LocalDate.now().getYear());
        for (var fs : FeeStructureStore.getInstance().getStructures()) {
            years.add(fs.getAcademicYear());
        }
        for (FiscalYear fy : AccountStore.getInstance().getFiscalYears()) {
            years.add(fy.getYear());
        }
        yearBox.getItems().setAll(years);
        if (current == null || !yearBox.getItems().contains(current)) {
            yearBox.setValue(AppConfig.getInstance().getAcademicYear());
        } else {
            yearBox.setValue(current);
        }
    }

    private void populateStudentFilters() {
        String currentForm = formBox.getValue();
        String currentStream = streamBox.getValue();

        Set<String> forms = new TreeSet<>();
        Set<String> streams = new TreeSet<>();
        for (Student s : StudentStore.getInstance().getStudents()) {
            if (s.getFormClass() != null && !s.getFormClass().isBlank()) forms.add(s.getFormClass().trim());
            if (s.getStream() != null && !s.getStream().isBlank()) streams.add(s.getStream().trim());
        }
        SchoolCustomStore scs = SchoolCustomStore.getInstance();
        scs.getFormClasses().forEach(fc -> {
            if (fc.getName() != null && !fc.getName().isBlank()) forms.add(fc.getName().trim());
        });
        scs.getStreams().forEach(st -> {
            if (st.getName() != null && !st.getName().isBlank()) streams.add(st.getName().trim());
        });

        formBox.getItems().setAll(ALL);
        formBox.getItems().addAll(forms);
        streamBox.getItems().setAll(ALL);
        streamBox.getItems().addAll(streams);
        formBox.setValue(currentForm != null && formBox.getItems().contains(currentForm) ? currentForm : ALL);
        streamBox.setValue(currentStream != null && streamBox.getItems().contains(currentStream) ? currentStream : ALL);
    }

    private void setupTable() {
        TableColumn<FeeClearanceService.Clearance, String> adm = new TableColumn<>("Adm No");
        adm.setCellValueFactory(c -> new SimpleStringProperty(safe(c.getValue().student().getAdmissionNumber())));
        adm.setPrefWidth(100);

        TableColumn<FeeClearanceService.Clearance, String> name = new TableColumn<>("Student Name");
        name.setCellValueFactory(c -> new SimpleStringProperty(safe(c.getValue().student().getName())));
        name.setPrefWidth(200);

        TableColumn<FeeClearanceService.Clearance, String> cls = new TableColumn<>("Class");
        cls.setCellValueFactory(c -> new SimpleStringProperty(safe(c.getValue().student().getClassLabel())));
        cls.setPrefWidth(100);

        TableColumn<FeeClearanceService.Clearance, String> board = new TableColumn<>("Boarding");
        board.setCellValueFactory(c -> new SimpleStringProperty(
                c.getValue().student().getBoardingStatus() != null
                        ? c.getValue().student().getBoardingStatus().getDisplayName() : ""));
        board.setPrefWidth(90);

        TableColumn<FeeClearanceService.Clearance, String> billed = new TableColumn<>("Billed");
        billed.setCellValueFactory(c -> new SimpleStringProperty(CurrencyUtil.format(c.getValue().billed())));
        billed.setPrefWidth(110);

        TableColumn<FeeClearanceService.Clearance, String> paid = new TableColumn<>("Paid");
        paid.setCellValueFactory(c -> new SimpleStringProperty(CurrencyUtil.format(c.getValue().paid())));
        paid.setPrefWidth(110);

        TableColumn<FeeClearanceService.Clearance, String> bal = new TableColumn<>("Balance");
        bal.setCellValueFactory(c -> new SimpleStringProperty(CurrencyUtil.format(c.getValue().balance())));
        bal.setPrefWidth(100);

        TableColumn<FeeClearanceService.Clearance, String> status = new TableColumn<>("Status");
        status.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().statusText()));
        status.setPrefWidth(110);

        @SuppressWarnings("unchecked")
        var columns = new TableColumn[]{adm, name, cls, board, billed, paid, bal, status};
        table.getColumns().addAll(columns);
        table.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        table.setPlaceholder(new Label("No students have cleared the yearly fee for this selection."));
    }

    private int selectedYear() {
        Object value = yearBox.getValue();
        if (value instanceof Integer i) {
            return i;
        }
        if (value != null) {
            try {
                return Integer.parseInt(value.toString().trim());
            } catch (NumberFormatException ignored) {
                // fall through
            }
        }
        return AppConfig.getInstance().getAcademicYear();
    }

    private void load() {
        populateYearChoices();
        populateStudentFilters();
        int year = selectedYear();
        String form = formBox.getValue();
        String stream = streamBox.getValue();
        String query = searchBar.getText();
        String q = query == null ? "" : query.trim().toLowerCase();

        List<FeeClearanceService.Clearance> cleared = clearanceService.clearedStudents(
                year,
                form == null || ALL.equals(form) ? null : form,
                stream == null || ALL.equals(stream) ? null : stream);
        if (!q.isEmpty()) {
            cleared = cleared.stream()
                    .filter(c -> safe(c.student().getAdmissionNumber()).toLowerCase().contains(q)
                            || safe(c.student().getName()).toLowerCase().contains(q)
                            || safe(c.student().getClassLabel()).toLowerCase().contains(q))
                    .collect(Collectors.toList());
        }
        table.getItems().setAll(cleared);
        summary.setText(cleared.size() + " student(s) cleared the " + year
                + " yearly fee. Only cleared students are listed.");
    }

    private List<FeeClearanceService.Clearance> selectedRows() {
        List<FeeClearanceService.Clearance> selected =
                new ArrayList<>(table.getSelectionModel().getSelectedItems());
        if (selected.isEmpty()) {
            FeeClearanceService.Clearance current = table.getSelectionModel().getSelectedItem();
            if (current != null) {
                selected.add(current);
            }
        }
        return selected;
    }

    private void exportSelectedPdf() {
        List<FeeClearanceService.Clearance> selected = selectedRows();
        if (selected.isEmpty()) {
            AlertUtil.warn("Select a student", "Select one or more cleared students to export a clearance form.");
            return;
        }
        int year = selectedYear();
        if (selected.size() == 1) {
            Student student = selected.get(0).student();
            FileChooser chooser = new FileChooser();
            FileDialogMemory.applyTo(chooser);
            chooser.setTitle("Save Fee Clearance Form");
            chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("PDF files", "*.pdf"));
            String adm = safe(student.getAdmissionNumber()).replaceAll("[^A-Za-z0-9]+", "-");
            chooser.setInitialFileName(FileNamingUtil.suggest(
                    "fee-clearance-" + (adm.isBlank() ? "student" : adm) + "-" + year + ".pdf"));
            File file = chooser.showSaveDialog(getScene() != null ? getScene().getWindow() : null);
            if (file == null) {
                return;
            }
            FileDialogMemory.remember(file);
            File target = ensurePdf(file);
            try {
                pdfExportService.exportFeeClearancePdf(target.toPath(), student, year);
                AlertUtil.info("Clearance form saved", "Fee Clearance Form exported to:\n" + target.getAbsolutePath());
            } catch (Exception e) {
                AlertUtil.error("Export failed", "The clearance form could not be generated.\n\n" + e.getMessage());
            }
            return;
        }
        List<Student> students = selected.stream().map(FeeClearanceService.Clearance::student).toList();
        exportBatch(students, year);
    }

    private void exportAllPdf() {
        List<Student> students = table.getItems().stream()
                .map(FeeClearanceService.Clearance::student).toList();
        if (students.isEmpty()) {
            AlertUtil.warn("No cleared students", "No students have cleared the yearly fee for this selection.");
            return;
        }
        exportBatch(students, selectedYear());
    }

    private void exportBatch(List<Student> students, int year) {
        FileChooser chooser = new FileChooser();
        FileDialogMemory.applyTo(chooser);
        chooser.setTitle("Save Fee Clearance Forms");
        chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("PDF files", "*.pdf"));
        chooser.setInitialFileName(FileNamingUtil.suggest("fee-clearance-forms-" + year + ".pdf"));
        File file = chooser.showSaveDialog(getScene() != null ? getScene().getWindow() : null);
        if (file == null) {
            return;
        }
        FileDialogMemory.remember(file);
        File target = ensurePdf(file);
        try {
            pdfExportService.exportFeeClearanceBatchPdf(target.toPath(), students, year);
            AlertUtil.info("Clearance forms saved",
                    students.size() + " clearance form(s) exported to:\n" + target.getAbsolutePath());
        } catch (Exception e) {
            AlertUtil.error("Export failed", "The clearance forms could not be generated.\n\n" + e.getMessage());
        }
    }

    private void printSelected() {
        List<FeeClearanceService.Clearance> selected = selectedRows();
        if (selected.isEmpty()) {
            AlertUtil.warn("Select a student", "Select one or more cleared students to print a clearance form.");
            return;
        }
        StringBuilder text = new StringBuilder();
        for (FeeClearanceService.Clearance c : selected) {
            if (text.length() > 0) {
                text.append("\n\n");
            }
            text.append(formatClearanceText(c));
        }
        boolean printed = PrintUtil.printText("Fee Clearance Form",
                text.toString(), getScene() != null ? getScene().getWindow() : null);
        if (!printed) {
            AlertUtil.warn("Print cancelled", "No clearance form was printed.");
        }
    }

    private void printAll() {
        List<FeeClearanceService.Clearance> all = table.getItems();
        if (all.isEmpty()) {
            AlertUtil.warn("No cleared students", "No students have cleared the yearly fee for this selection.");
            return;
        }
        StringBuilder text = new StringBuilder();
        for (FeeClearanceService.Clearance c : all) {
            if (text.length() > 0) {
                text.append("\n\n");
            }
            text.append(formatClearanceText(c));
        }
        boolean printed = PrintUtil.printText("Fee Clearance Forms",
                text.toString(), getScene() != null ? getScene().getWindow() : null);
        if (!printed) {
            AlertUtil.warn("Print cancelled", "No clearance forms were printed.");
        }
    }

    private String formatClearanceText(FeeClearanceService.Clearance c) {
        Student s = c.student();
        var school = AppConfig.getInstance().getSchoolProfile();
        StringBuilder sb = new StringBuilder();
        sb.append(safe(school.getSchoolName())).append("\n");
        if (school.getLocation() != null && !school.getLocation().isBlank()) {
            sb.append(school.getLocation()).append("\n");
        }
        sb.append("========================================\n");
        sb.append("FEE CLEARANCE FORM\n");
        sb.append("========================================\n");
        sb.append("Student:      ").append(safe(s.getName())).append("\n");
        sb.append("Admission No: ").append(safe(s.getAdmissionNumber())).append("\n");
        sb.append("Class:        ").append(safe(s.getClassLabel())).append("\n");
        if (s.getBoardingStatus() != null) {
            sb.append("Boarding:     ").append(s.getBoardingStatus().getDisplayName()).append("\n");
        }
        sb.append("Year:         ").append(c.year()).append("\n");
        sb.append("Date Issued:  ").append(com.schaccs.util.DateUtil.format(LocalDate.now())).append("\n");
        sb.append("----------------------------------------\n");
        sb.append(String.format("Billed:       %s%n", CurrencyUtil.formatPlain(c.billed())));
        sb.append(String.format("Paid:         %s%n", CurrencyUtil.formatPlain(c.paid())));
        sb.append(String.format("Balance:      %s%n", CurrencyUtil.formatPlain(c.balance())));
        sb.append("STATUS:       ").append(c.statusText()).append("\n");
        if (c.derived()) {
            sb.append("(Paid derived from fee structure minus imported balance)\n");
        }
        sb.append("----------------------------------------\n");
        sb.append("Receipts:\n");
        if (c.receipts().isEmpty()) {
            sb.append("  (none)\n");
        } else {
            for (var r : c.receipts()) {
                sb.append("  ").append(r.getReceiptNumberDisplay()).append("  ")
                        .append(com.schaccs.util.DateUtil.format(r.getDate())).append("  ")
                        .append(CurrencyUtil.formatPlain(r.getAmount())).append("  ")
                        .append(safe(r.getBankReference())).append("\n");
            }
        }
        sb.append("\nBursar: ____________________   Principal: ____________________\n");
        return sb.toString();
    }

    private static File ensurePdf(File file) {
        return file.getName().toLowerCase().endsWith(".pdf")
                ? file : new File(file.getParentFile(), file.getName() + ".pdf");
    }

    private static String safe(String v) {
        return v == null ? "" : v;
    }

    @Override
    public void refresh() {
        load();
    }
}
