#!/usr/bin/env bash
set -euo pipefail

echo "Applying HesabuDeskPro remaining features expansion patch..."

# ------------------------------------------------------------------------------
# 1. FeeStructureStore.java — Class-aware structure lookup with "ALL" fallback
# ------------------------------------------------------------------------------
python3 - <<'PY'
from pathlib import Path

p = Path("src/main/java/com/schaccs/store/FeeStructureStore.java")
src = p.read_text(encoding="utf-8")

target = """    public Optional<FeeStructure> findStructure(int year, BoardingStatus status) {
        return structures.stream()
                .filter(s -> s.getAcademicYear() == year && s.getBoardingStatus() == status)
                .findFirst();
    }"""

replacement = """    public Optional<FeeStructure> findStructure(int year, BoardingStatus status) {
        return findStructure(year, null, status);
    }

    public Optional<FeeStructure> findStructure(int year, String formClass, BoardingStatus status) {
        if (formClass != null && !formClass.isBlank() && !"ALL".equalsIgnoreCase(formClass.trim())) {
            String normalized = formClass.trim().toLowerCase();
            Optional<FeeStructure> exact = structures.stream()
                    .filter(s -> s.getAcademicYear() == year
                            && s.getBoardingStatus() == status
                            && s.getFormClass() != null
                            && s.getFormClass().trim().toLowerCase().equals(normalized))
                    .findFirst();
            if (exact.isPresent()) {
                return exact;
            }
            // Match base class (e.g. "Form 1 A" -> "Form 1")
            Optional<FeeStructure> prefixMatch = structures.stream()
                    .filter(s -> s.getAcademicYear() == year
                            && s.getBoardingStatus() == status
                            && s.getFormClass() != null
                            && !"all".equalsIgnoreCase(s.getFormClass().trim())
                            && normalized.startsWith(s.getFormClass().trim().toLowerCase()))
                    .findFirst();
            if (prefixMatch.isPresent()) {
                return prefixMatch;
            }
        }
        return structures.stream()
                .filter(s -> s.getAcademicYear() == year
                        && s.getBoardingStatus() == status
                        && (s.getFormClass() == null || s.getFormClass().isBlank()
                            || "ALL".equalsIgnoreCase(s.getFormClass().trim())))
                .findFirst()
                .or(() -> structures.stream()
                        .filter(s -> s.getAcademicYear() == year && s.getBoardingStatus() == status)
                        .findFirst());
    }"""

assert target in src, "Target block not found in FeeStructureStore.java"
p.write_text(src.replace(target, replacement, 1), encoding="utf-8")
print("Patched FeeStructureStore.java")
PY

# ------------------------------------------------------------------------------
# 2. FeeCalculationService.java — Use student's formClass when resolving structure
# ------------------------------------------------------------------------------
python3 - <<'PY'
from pathlib import Path

p = Path("src/main/java/com/schaccs/service/fee/FeeCalculationService.java")
src = p.read_text(encoding="utf-8")

old_struct_for = """    public Optional<FeeStructure> structureFor(Student student) {
        int year = student.getAcademicYear() != null
                ? student.getAcademicYear()
                : AppConfig.getInstance().getAcademicYear();
        return feeStore.findStructure(year, student.getBoardingStatus());
    }"""

new_struct_for = """    public Optional<FeeStructure> structureFor(Student student) {
        int year = student.getAcademicYear() != null
                ? student.getAcademicYear()
                : AppConfig.getInstance().getAcademicYear();
        return feeStore.findStructure(year, student.getFormClass(), student.getBoardingStatus());
    }"""

old_term_amounts = """        feeStore.findStructure(year, status).ifPresent(structure -> {"""
new_term_amounts = """        feeStore.findStructure(year, student.getFormClass(), status).ifPresent(structure -> {"""

assert old_struct_for in src, "structureFor not found"
assert old_term_amounts in src, "termAmountsFor lookup not found"
src = src.replace(old_struct_for, new_struct_for, 1).replace(old_term_amounts, new_term_amounts, 1)
p.write_text(src, encoding="utf-8")
print("Patched FeeCalculationService.java")
PY

# ------------------------------------------------------------------------------
# 3. FeeStructureDialog.java — Populate Form/Grade classes in formClassBox
# ------------------------------------------------------------------------------
python3 - <<'PY'
from pathlib import Path

p = Path("src/main/java/com/schaccs/ui/fees/FeeStructureDialog.java")
src = p.read_text(encoding="utf-8")

old_box = """        formClassBox.getItems().add("ALL");
        formClassBox.setValue("ALL");
        formClassBox.setEditable(true);"""

new_box = """        formClassBox.getItems().add("ALL");
        com.schaccs.store.SchoolCustomStore customStore = com.schaccs.store.SchoolCustomStore.getInstance();
        if (!customStore.getFormClasses().isEmpty()) {
            customStore.getFormClasses().forEach(fc -> formClassBox.getItems().add(fc.getName()));
        } else {
            formClassBox.getItems().addAll("Form 1", "Form 2", "Form 3", "Form 4", "Form 5", "Form 6",
                    "Grade 8", "Grade 9", "Grade 10", "Grade 11", "Grade 12");
        }
        formClassBox.setValue("ALL");
        formClassBox.setEditable(true);"""

assert old_box in src, "formClassBox block not found"
p.write_text(src.replace(old_box, new_box, 1), encoding="utf-8")
print("Patched FeeStructureDialog.java")
PY

# ------------------------------------------------------------------------------
# 4. StudentView.java — Academic Year & Status fields + class-aware fee preview
# ------------------------------------------------------------------------------
python3 - <<'PY'
from pathlib import Path

p = Path("src/main/java/com/schaccs/ui/students/StudentView.java")
src = p.read_text(encoding="utf-8")

old_fields = """    private final ComboBox<String> genderBox = new ComboBox<>();
    private final ComboBox<BoardingStatus> boardingBox = new ComboBox<>();"""

new_fields = """    private final ComboBox<String> genderBox = new ComboBox<>();
    private final ComboBox<BoardingStatus> boardingBox = new ComboBox<>();
    private final ComboBox<Integer> academicYearBox = new ComboBox<>();
    private final ComboBox<StudentStatus> statusBox = new ComboBox<>();"""

old_init = """        boardingBox.getItems().addAll(BoardingStatus.values());
        boardingBox.setValue(BoardingStatus.BOARDING);"""

new_init = """        boardingBox.getItems().addAll(BoardingStatus.values());
        boardingBox.setValue(BoardingStatus.BOARDING);
        int curYear = com.schaccs.config.AppConfig.getInstance().getAcademicYear();
        academicYearBox.getItems().addAll(curYear - 1, curYear, curYear + 1);
        academicYearBox.setEditable(true);
        academicYearBox.setValue(curYear);
        statusBox.getItems().addAll(StudentStatus.values());
        statusBox.setValue(StudentStatus.ACTIVE);"""

old_col2 = """        // Column 2 - Contact & Parent/Guardian
        grid.add(labeled("Phone", phoneField), 1, 0);
        grid.add(labeled("Parent / Guardian Name", parentNameField), 1, 1);"""

new_col2 = """        // Column 2 - Contact, Parent/Guardian & Lifecycle
        grid.add(labeled("Phone", phoneField), 1, 0);
        grid.add(labeled("Parent / Guardian Name", parentNameField), 1, 1);
        grid.add(labeled("Academic Year", academicYearBox), 1, 2);
        grid.add(labeled("Status", statusBox), 1, 3);"""

old_listeners = """        feeStructureLabel.getStyleClass().add("muted");
        boardingBox.setOnAction(e -> updateFeeStructureLabel());
        updateFeeStructureLabel();"""

new_listeners = """        feeStructureLabel.getStyleClass().add("muted");
        boardingBox.setOnAction(e -> updateFeeStructureLabel());
        classBox.setOnAction(e -> updateFeeStructureLabel());
        academicYearBox.setOnAction(e -> updateFeeStructureLabel());
        updateFeeStructureLabel();"""

old_preview = """    private void updateFeeStructureLabel() {
        BoardingStatus bs = boardingBox.getValue();
        if (bs == null) return;
        int year = com.schaccs.config.AppConfig.getInstance().getAcademicYear();
        com.schaccs.store.FeeStructureStore fsStore = com.schaccs.store.FeeStructureStore.getInstance();
        fsStore.findStructure(year, bs).ifPresentOrElse(
                fs -> {
                    java.math.BigDecimal termTotal = fs.totalForTerm(AcademicTerm.TERM_1);
                    feeStructureLabel.setText("Fee structure: " + fs.getName()
                            + " | Term 1 total: KES " + com.schaccs.util.CurrencyUtil.formatPlain(termTotal));
                },
                () -> feeStructureLabel.setText("No fee structure found for " + bs.getDisplayName() + " in " + year)
        );
    }"""

new_preview = """    private void updateFeeStructureLabel() {
        BoardingStatus bs = boardingBox.getValue();
        if (bs == null) return;
        int year = resolveAcademicYear();
        String cls = classBox.getValue();
        com.schaccs.store.FeeStructureStore fsStore = com.schaccs.store.FeeStructureStore.getInstance();
        fsStore.findStructure(year, cls, bs).ifPresentOrElse(
                fs -> {
                    java.math.BigDecimal termTotal = fs.totalForTerm(AcademicTerm.TERM_1);
                    feeStructureLabel.setText("Fee structure: " + fs.getName()
                            + " (" + fs.getFormClass() + ")"
                            + " | Term 1 total: KES " + com.schaccs.util.CurrencyUtil.formatPlain(termTotal));
                },
                () -> feeStructureLabel.setText("No fee structure found for " + bs.getDisplayName() + " in " + year)
        );
    }

    private int resolveAcademicYear() {
        Object val = academicYearBox.getValue();
        if (val instanceof Integer i) return i;
        if (val != null) {
            try {
                return Integer.parseInt(val.toString().trim());
            } catch (NumberFormatException ignored) { }
        }
        return com.schaccs.config.AppConfig.getInstance().getAcademicYear();
    }"""

old_clear = """        boardingBox.setValue(BoardingStatus.BOARDING);
        phoneField.clear();"""

new_clear = """        boardingBox.setValue(BoardingStatus.BOARDING);
        academicYearBox.setValue(com.schaccs.config.AppConfig.getInstance().getAcademicYear());
        statusBox.setValue(StudentStatus.ACTIVE);
        phoneField.clear();"""

old_load = """        boardingBox.setValue(s.getBoardingStatus() != null ? s.getBoardingStatus() : BoardingStatus.BOARDING);
        phoneField.setText(safe(s.getPhone()));"""

new_load = """        boardingBox.setValue(s.getBoardingStatus() != null ? s.getBoardingStatus() : BoardingStatus.BOARDING);
        academicYearBox.setValue(s.getAcademicYear() != null
                ? s.getAcademicYear() : com.schaccs.config.AppConfig.getInstance().getAcademicYear());
        statusBox.setValue(s.getStatus() != null ? s.getStatus() : StudentStatus.ACTIVE);
        phoneField.setText(safe(s.getPhone()));"""

old_save_new = """            s.setStatus(StudentStatus.ACTIVE);
            s.setAcademicYear(com.schaccs.config.AppConfig.getInstance().getAcademicYear());"""

new_save_new = """            s.setStatus(statusBox.getValue() != null ? statusBox.getValue() : StudentStatus.ACTIVE);
            s.setAcademicYear(resolveAcademicYear());"""

old_save_edit = """            editing.setPhone(phone);
            editing.setParentName(parentName);"""

new_save_edit = """            editing.setPhone(phone);
            editing.setParentName(parentName);
            editing.setAcademicYear(resolveAcademicYear());
            if (statusBox.getValue() != null) {
                editing.setStatus(statusBox.getValue());
                editing.setLifecycleStatus(statusBox.getValue().name());
            }"""

for a, b in [
    (old_fields, new_fields),
    (old_init, new_init),
    (old_col2, new_col2),
    (old_listeners, new_listeners),
    (old_preview, new_preview),
    (old_clear, new_clear),
    (old_load, new_load),
    (old_save_new, new_save_new),
    (old_save_edit, new_save_edit),
]:
    assert a in src, f"Block not found in StudentView.java:\n{a}"
    src = src.replace(a, b, 1)

p.write_text(src, encoding="utf-8")
print("Patched StudentView.java")
PY

# ------------------------------------------------------------------------------
# 5. PdfExportService.java — Add single & batch Payslip PDF export methods
# ------------------------------------------------------------------------------
python3 - <<'PY'
from pathlib import Path

p = Path("src/main/java/com/schaccs/service/export/PdfExportService.java")
src = p.read_text(encoding="utf-8")

payslip_methods = """
    public void exportPayslip(Path path,
                              com.schaccs.model.payroll.PayrollRun run,
                              com.schaccs.model.payroll.PayrollItem item,
                              com.schaccs.model.payroll.Employee employee) throws IOException {
        exportPayslipsBatch(path, run, List.of(item),
                employee != null ? Map.of(employee.getId(), employee) : Map.of());
    }

    public void exportPayslipsBatch(Path path,
                                    com.schaccs.model.payroll.PayrollRun run,
                                    List<com.schaccs.model.payroll.PayrollItem> items,
                                    Map<String, com.schaccs.model.payroll.Employee> employeesById) throws IOException {
        try (PDDocument document = new PDDocument()) {
            PDType1Font bold = new PDType1Font(Standard14Fonts.FontName.HELVETICA_BOLD);
            PDType1Font regular = new PDType1Font(Standard14Fonts.FontName.HELVETICA);
            SchoolProfile school = AppConfig.getInstance().getSchoolProfile();

            for (com.schaccs.model.payroll.PayrollItem item : items) {
                PDPage page = new PDPage(PDRectangle.A4);
                document.addPage(page);
                PDRectangle box = page.getMediaBox();
                float width = box.getWidth() - (2 * MARGIN);
                float y = box.getHeight() - MARGIN;

                com.schaccs.model.payroll.Employee emp = employeesById.get(item.getEmployeeId());

                try (PDPageContentStream content = new PDPageContentStream(document, page)) {
                    y = drawSchoolHeader(document, content, school, box, y);
                    y = drawTitle(content, bold,
                            "EMPLOYEE PAYSLIP - " + safe(run.getPeriodLabel()) + " (" + safe(run.getRunNumber()) + ")", y);

                    float[] metaWidths = new float[]{width * 0.5f, width * 0.5f};
                    y = drawRow(content, regular, List.of(
                            "Employee: " + safe(item.getEmployeeName()) + " (" + safe(item.getEmployeeNumber()) + ")",
                            "Department: " + safe(item.getDepartment())), metaWidths, y);
                    y = drawRow(content, regular, List.of(
                            "KRA PIN: " + (emp != null ? safe(emp.getKraPin()) : "-"),
                            "NSSF / SHIF: " + (emp != null ? safe(emp.getNssfNumber()) + " / " + safe(emp.getShifNumber()) : "-")),
                            metaWidths, y);
                    y = drawRow(content, regular, List.of(
                            "Bank: " + (emp != null ? safe(emp.getBankName()) + " " + safe(emp.getBankBranch()) : "-"),
                            "Account No: " + (emp != null ? safe(emp.getBankAccountNumber()) : "-")),
                            metaWidths, y);
                    y -= 10f;

                    float[] cols = new float[]{width * 0.65f, width * 0.35f};
                    y = drawHeader(content, bold, List.of("EARNINGS", "Amount (KES)"), cols, y);
                    y = drawRow(content, regular, List.of("Basic Salary", CurrencyUtil.formatPlain(item.getBasicSalary())), cols, y);
                    if (item.getHouseAllowance().compareTo(BigDecimal.ZERO) > 0)
                        y = drawRow(content, regular, List.of("House Allowance", CurrencyUtil.formatPlain(item.getHouseAllowance())), cols, y);
                    if (item.getResponsibilityAllowance().compareTo(BigDecimal.ZERO) > 0)
                        y = drawRow(content, regular, List.of("Responsibility Allowance", CurrencyUtil.formatPlain(item.getResponsibilityAllowance())), cols, y);
                    if (item.getTransportAllowance().compareTo(BigDecimal.ZERO) > 0)
                        y = drawRow(content, regular, List.of("Transport Allowance", CurrencyUtil.formatPlain(item.getTransportAllowance())), cols, y);
                    if (item.getOvertime().compareTo(BigDecimal.ZERO) > 0)
                        y = drawRow(content, regular, List.of("Overtime", CurrencyUtil.formatPlain(item.getOvertime())), cols, y);
                    if (item.getBonus().compareTo(BigDecimal.ZERO) > 0)
                        y = drawRow(content, regular, List.of("Bonus", CurrencyUtil.formatPlain(item.getBonus())), cols, y);
                    if (item.getOtherEarnings().compareTo(BigDecimal.ZERO) > 0)
                        y = drawRow(content, regular, List.of("Other Earnings", CurrencyUtil.formatPlain(item.getOtherEarnings())), cols, y);
                    if (item.getUnpaidLeaveDeduction().compareTo(BigDecimal.ZERO) > 0)
                        y = drawRow(content, regular, List.of("Unpaid Leave Deduction", "-" + CurrencyUtil.formatPlain(item.getUnpaidLeaveDeduction())), cols, y);
                    y = drawRow(content, bold, List.of("GROSS PAY", CurrencyUtil.formatPlain(item.getGrossPay())), cols, y);
                    y -= 8f;

                    y = drawHeader(content, bold, List.of("DEDUCTIONS", "Amount (KES)"), cols, y);
                    y = drawRow(content, regular, List.of("PAYE (Income Tax)", CurrencyUtil.formatPlain(item.getPaye())), cols, y);
                    y = drawRow(content, regular, List.of("NSSF (Employee)", CurrencyUtil.formatPlain(item.getNssf())), cols, y);
                    y = drawRow(content, regular, List.of("SHIF (2.75%)", CurrencyUtil.formatPlain(item.getShif())), cols, y);
                    y = drawRow(content, regular, List.of("Affordable Housing Levy (1.5%)", CurrencyUtil.formatPlain(item.getAhl())), cols, y);
                    if (item.getPension().compareTo(BigDecimal.ZERO) > 0)
                        y = drawRow(content, regular, List.of("Pension Contribution", CurrencyUtil.formatPlain(item.getPension())), cols, y);
                    if (item.getStaffLoanRepayment().compareTo(BigDecimal.ZERO) > 0)
                        y = drawRow(content, regular, List.of("Staff Loan Repayment", CurrencyUtil.formatPlain(item.getStaffLoanRepayment())), cols, y);
                    if (item.getSalaryAdvanceRecovery().compareTo(BigDecimal.ZERO) > 0)
                        y = drawRow(content, regular, List.of("Salary Advance Recovery", CurrencyUtil.formatPlain(item.getSalaryAdvanceRecovery())), cols, y);
                    if (item.getWelfareContribution().compareTo(BigDecimal.ZERO) > 0)
                        y = drawRow(content, regular, List.of("Welfare Contribution", CurrencyUtil.formatPlain(item.getWelfareContribution())), cols, y);
                    if (item.getCustomDeductions().compareTo(BigDecimal.ZERO) > 0)
                        y = drawRow(content, regular, List.of(
                                item.getCustomDeductionName() != null && !item.getCustomDeductionName().isBlank()
                                        ? item.getCustomDeductionName() : "Other Deductions",
                                CurrencyUtil.formatPlain(item.getCustomDeductions())), cols, y);
                    y = drawRow(content, bold, List.of("TOTAL DEDUCTIONS", CurrencyUtil.formatPlain(item.getTotalDeductions())), cols, y);


                    PdfStampWatermarkOverlay.drawVerificationStamp(document, page, content,
                            safe(item.getEmployeeNumber()), safe(item.getEmployeeName()));
                }
            }
            document.save(path.toFile());
        }
    }
}
"""

idx = src.rfind("}")
assert idx != -1
src = src[:idx] + payslip_methods
p.write_text(src, encoding="utf-8")
print("Patched PdfExportService.java")
PY

# ------------------------------------------------------------------------------
# 6. PayrollView.java — Payslip PDF, Batch Payslips, Bank Remittance, Unpaid Leave & Budget Overrun UI
# ------------------------------------------------------------------------------
cat <<'EOF' > src/main/java/com/schaccs/ui/payroll/PayrollView.java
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

        Button postBtn = new Button("Post to GL");
        postBtn.getStyleClass().add("primary-button");
        postBtn.setOnAction(e -> {
            PayrollRun run = selectedRun();
            if (run == null) return;
            try {
                service.postPayroll(run.getId());
                refresh();
                updateOverrunBanner(run);
                showAlert(Alert.AlertType.INFORMATION, "Posted",
                        "Payroll " + run.getRunNumber() + " posted to General Ledger.");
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

        Button reverseBtn = new Button("Reverse");
        reverseBtn.getStyleClass().add("danger-button");
        reverseBtn.setOnAction(e -> {
            PayrollRun run = selectedRun();
            if (run == null) return;
            Alert confirm = new Alert(Alert.AlertType.CONFIRMATION,
                    "Reverse payroll " + run.getRunNumber() + "?\nThis will create reversal journal entries.",
                    ButtonType.YES, ButtonType.NO);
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
                remittanceBtn, batchPayslipsBtn, reverseBtn, recalcBtn, viewItemsBtn);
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
            overrunBanner.setStyle("-fx-background-color: #fef3c7; -fx-text-fill: #92400e; -fx-padding: 8 12; -fx-background-radius: 6;");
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
                    y = drawHeader(content, bold, List.of("EMPLOYER STATUTORY CONTRIBUTIONS", "Amount (KES)"), cols, y);
                    y = drawRow(content, regular, List.of("Employer NSSF", CurrencyUtil.formatPlain(item.getEmployerNssf())), cols, y);
                    y = drawRow(content, regular, List.of("Employer AHL (1.5%)", CurrencyUtil.formatPlain(item.getEmployerAhl())), cols, y);
        service.checkBudgetOverrun(run.getId());
        if (!run.isBudgetOverrun()) {
            showAlert(Alert.AlertType.INFORMATION, "No Overrun", "This payroll run is within the PE votehead budget.");

            return;
        }
        Dialog<ButtonType> dialog = new Dialog<>();

        dialog.setTitle("Inter-Votehead Authorization");
        dialog.setHeaderText("Authorize PE budget overrun of " + CurrencyConfig.format(run.getOverrunVariance()));


        ComboBox<AccountType> sourceBox = new ComboBox<>();
        sourceBox.getItems().addAll(AccountType.ADMINISTRATION, AccountType.SCHOOL_FUND, AccountType.TUITION);
        sourceBox.setValue(AccountType.ADMINISTRATION);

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
            showAlert(Alert.AlertType.ERROR, "Remittance Blocked", ex.getMessage());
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
        FileChooser chooser = new FileChooser();
        FileDialogMemory.applyTo(chooser);
        chooser.setTitle("Export Payslip PDF");
        chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("PDF files", "*.pdf"));
        chooser.setInitialFileName(FileNamingUtil.suggest(
                "payslip-" + item.getEmployeeNumber() + "-" + activeItemsRun.getRunNumber() + ".pdf"));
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

        runsTable.getColumns().addAll(runNoCol, periodCol, statusCol, empCountCol,
                grossCol, deductionsCol, netCol, preparedCol, postedCol);
        runsTable.setItems(service.getStore().getPayrollRuns());
        runsTable.setPlaceholder(new Label("No payroll runs yet. Pick a month/year above and press Generate."));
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
EOF
echo "Patched PayrollView.java"

echo "Running Maven test suite to verify build..."
mvn test-compile
echo "Done!"
