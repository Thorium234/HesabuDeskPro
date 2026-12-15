package com.schaccs.service.export;

import com.schaccs.enums.AcademicTerm;
import com.schaccs.model.fee.FeeStructure;
import com.schaccs.model.fee.FeeStructureItem;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Exports fee structures to CSV/XLSX (and generates a blank fill-in template).
 * Header layout: Term, Code, Vote Head, Amount â€” the same layout the
 * {@link com.schaccs.service.importer.FeeStructureImportService} reads back.
 */
public class FeeStructureExportService {

    private static final List<String> HEADERS = List.of("Term", "Code", "Vote Head", "Amount");

    private static final List<String> MULTI_YEAR_HEADERS = List.of(
            "Academic Year", "Student Category", "Votehead / Account",
            "Term 1 Fee", "Term 2 Fee", "Term 3 Fee", "Total Annual");

    private final SpreadsheetExportService exportService;

    public FeeStructureExportService() {
        this(new SpreadsheetExportService());
    }

    public FeeStructureExportService(SpreadsheetExportService exportService) {
        this.exportService = exportService;
    }

    public void exportStructure(Path path, FeeStructure structure) throws IOException {
        com.schaccs.util.RoleGuard.requireDataEntry();
        exportService.export(path, sheetName(structure), HEADERS, rowsFor(structure));
    }

    /**
     * Export several structures. For .xlsx each structure becomes its own sheet;
     * a single structure is written as a plain single-sheet export.
     */
    public void exportStructures(Path path, List<FeeStructure> structures) throws IOException {
        com.schaccs.util.RoleGuard.requireDataEntry();
        if (structures.size() == 1) {
            exportStructure(path, structures.get(0));
            return;
        }
        List<SpreadsheetExportService.SheetData> sheets = structures.stream()
                .map(s -> new SpreadsheetExportService.SheetData(sheetName(s), HEADERS, rowsFor(s)))
                .toList();
        exportService.exportWorkbook(path, sheets);
    }

    public void generateTemplate(Path path) throws IOException {
        com.schaccs.util.RoleGuard.requireDataEntry();
        exportService.export(path, "Fee Structure Template", HEADERS, List.of(
                List.of("Term 1", "BOARD", "Boarding", "5000"),
                List.of("Term 2", "BOARD", "Boarding", "5000"),
                List.of("Term 3", "BOARD", "Boarding", "4500")));
    }

    private String sheetName(FeeStructure structure) {
        String base = structure.getName() == null ? "Fee Structure" : structure.getName();
        return base.length() > 28 ? base.substring(0, 28) : base;
    }

    /**
     * One output row per votehead per term with a non-zero amount, so a
     * structure stored as Term 1/2/3 columns keeps every term amount and can
     * be imported back into the same layout.
     */
    private List<List<String>> rowsFor(FeeStructure structure) {
        List<List<String>> rows = new ArrayList<>();
        for (FeeStructureItem item : structure.getItems()) {
            boolean wroteTerm = false;
            for (AcademicTerm term : AcademicTerm.values()) {
                BigDecimal amount = item.amountForTerm(term);
                if (amount != null && amount.compareTo(BigDecimal.ZERO) > 0) {
                    rows.add(rowFor(term, item, amount));
                    wroteTerm = true;
                }
            }
            if (!wroteTerm) {
                // Legacy per-term item that only carries term + amount.
                AcademicTerm legacyTerm = item.getTerm();
                BigDecimal legacyAmount = item.getAmount() != null
                        ? item.getAmount() : BigDecimal.ZERO;
                if (legacyTerm != null || legacyAmount.compareTo(BigDecimal.ZERO) != 0) {
                    rows.add(rowFor(legacyTerm, item, legacyAmount));
                }
            }
        }
        return rows;
    }

    private List<String> rowFor(AcademicTerm term, FeeStructureItem item, BigDecimal amount) {
        return List.of(
                term != null ? term.getDisplayName() : "",
                safe(item.getVoteheadCode()),
                safe(item.getVoteheadName()),
                amount.toPlainString());
    }

    public void exportMultiYear(Path path, List<FeeStructure> structures) throws IOException {
        com.schaccs.util.RoleGuard.requireDataEntry();
        List<List<String>> rows = new java.util.ArrayList<>();
        for (FeeStructure s : structures) {
            String category = s.getBoardingStatus() != null
                    ? s.getBoardingStatus().getDisplayName() : "";
            for (FeeStructureItem item : s.getItems()) {
                rows.add(List.of(
                        String.valueOf(s.getAcademicYear()),
                        category,
                        safe(item.getVoteheadCode()),
                        item.getTerm1Amount().toPlainString(),
                        item.getTerm2Amount().toPlainString(),
                        item.getTerm3Amount().toPlainString(),
                        item.annualTotal().toPlainString()));
            }
        }
        exportService.export(path, "Multi-Year Fee Matrix", MULTI_YEAR_HEADERS, rows);
    }

    private String safe(String value) {
        return value == null ? "" : value;
    }
}
