package com.schaccs.service.finance;

import com.schaccs.config.CurrencyConfig;
import com.schaccs.model.finance.BankStatementEntry;
import com.schaccs.model.finance.StatementImport;
import com.schaccs.enums.AccountType;
import com.schaccs.repository.PersistenceService;
import com.schaccs.store.BankStatementStore;
import com.schaccs.store.StatementImportStore;
import com.schaccs.util.RoleGuard;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.DataFormatter;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;

/**
 * Parses an exported National Bank statement into {@link BankStatementEntry}
 * rows for the reconciliation workflow. Supports the two formats the Bursar
 * can download: .xlsx (Apache POI) and .csv (manual).
 *
 * <p>Column layout is detected heuristically: {@code date}, {@code narration},
 * {@code reference}, {@code withdrawal} (money out), {@code deposit} (money in)
 * and {@code balance}. A header row of non-parsable text is skipped.</p>
 */
public class BankStatementImportService {

    private static final DataFormatter FORMATTER = new DataFormatter();
    private static final List<DateTimeFormatter> DATE_FORMATS = List.of(
            DateTimeFormatter.ofPattern("dd/MM/yyyy"),
            DateTimeFormatter.ofPattern("yyyy-MM-dd"),
            DateTimeFormatter.ofPattern("dd-MM-yyyy"),
            DateTimeFormatter.ofPattern("d/M/yyyy"),
            DateTimeFormatter.ISO_LOCAL_DATE);

    /** Result of a guarded statement import (file + line dedupe). */
    public record ImportOutcome(boolean success,
                                boolean duplicateFile,
                                String message,
                                List<BankStatementEntry> entries,
                                int skippedDuplicates,
                                StatementImport record) {
    }

    /** SHA-256 fingerprint of a statement file's bytes. */
    public static String fileFingerprint(Path path) throws IOException {
        try {
            java.security.MessageDigest digest = java.security.MessageDigest.getInstance("SHA-256");
            byte[] bytes = Files.readAllBytes(path);
            byte[] hash = digest.digest(bytes);
            StringBuilder sb = new StringBuilder();
            for (byte b : hash) {
                sb.append(String.format("%02x", b));
            }
            return sb.toString();
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 not available", e);
        }
    }

    /**
     * Imports a statement file with duplicate protection:
     * <ol>
     *   <li>File level — the SHA-256 fingerprint is checked against every
     *       previous import; the same file is refused with a clear message.</li>
     *   <li>Line level — lines already stored (active or archived) and duplicate
     *       lines within the file are skipped and counted.</li>
     * </ol>
     * New rows are added to {@link BankStatementStore} (stamped with the bank
     * account) and the import record is persisted.
     */
    public ImportOutcome importChecked(Path path, AccountType bankAccount, String user) throws IOException {
        RoleGuard.requireFinanceAdmin();
        String hash = fileFingerprint(path);
        StatementImportStore importStore = StatementImportStore.getInstance();
        var existingImport = importStore.findByHash(hash);
        if (existingImport.isPresent()) {
            StatementImport old = existingImport.get();
            String when = old.getImportedAt() == null ? "earlier"
                    : old.getImportedAt().toLocalDate() + " " + old.getImportedAt().toLocalTime().withNano(0);
            String by = old.getImportedBy() == null || old.getImportedBy().isBlank() ? "unknown user" : old.getImportedBy();
            return new ImportOutcome(false, true,
                    "This statement file was already imported on " + when + " by " + by
                            + " (" + old.getFileName() + "). Duplicate import refused.",
                    List.of(), 0, old);
        }

        List<BankStatementEntry> parsed = importFile(path);
        for (BankStatementEntry e : parsed) {
            if (bankAccount != null && (e.getBankAccountType() == null || e.getBankAccountType().isBlank())) {
                e.setBankAccountType(bankAccount.name());
            }
        }
        BankStatementStore store = BankStatementStore.getInstance();
        List<BankStatementEntry> existing = new ArrayList<>(store.getEntries());
        List<BankStatementEntry> fresh = filterNewEntries(existing, parsed);
        int skipped = parsed.size() - fresh.size();
        for (BankStatementEntry e : fresh) {
            store.add(e);
        }

        StatementImport record = new StatementImport();
        record.setFileHash(hash);
        record.setFileName(path.getFileName().toString());
        record.setBankAccountType(bankAccount == null ? null : bankAccount.name());
        record.setImportedAt(java.time.LocalDateTime.now());
        record.setImportedBy(user == null || user.isBlank() ? "system" : user);
        record.setLineCount(fresh.size());
        BigDecimal credit = CurrencyConfig.zero();
        BigDecimal debit = CurrencyConfig.zero();
        for (BankStatementEntry e : fresh) {
            credit = credit.add(e.getCredit() == null ? CurrencyConfig.zero() : e.getCredit());
            debit = debit.add(e.getDebit() == null ? CurrencyConfig.zero() : e.getDebit());
        }
        record.setTotalCredit(credit);
        record.setTotalDebit(debit);
        importStore.add(record);
        PersistenceService.getInstance().saveAll();

        String message = "Imported " + fresh.size() + " new statement row(s)"
                + (skipped > 0 ? " (" + skipped + " duplicate row(s) skipped)" : "")
                + ".";
        return new ImportOutcome(true, false, message, fresh, skipped, record);
    }

    public List<BankStatementEntry> importFile(Path path) throws IOException {
        String name = path.getFileName().toString().toLowerCase();
        if (name.endsWith(".pdf")) {
            return new BankStatementPdfParser().parse(path);
        }
        if (name.endsWith(".csv")) {
            List<String[]> grid = readCsv(path);
            return parseGrid(grid);
        }
        return readExcel(path);
    }

    private List<BankStatementEntry> readExcel(Path path) throws IOException {
        List<String[]> grid = new ArrayList<>();
        try (var wb = new XSSFWorkbook(Files.newInputStream(path))) {
            Sheet sheet = wb.getSheetAt(0);
            for (Row row : sheet) {
                if (row == null) continue;
                List<String> cells = new ArrayList<>();
                for (int c = 0; c < row.getLastCellNum(); c++) {
                    Cell cell = row.getCell(c);
                    cells.add(cell == null ? "" : FORMATTER.formatCellValue(cell).trim());
                }
                grid.add(cells.toArray(new String[0]));
            }
        }
        return parseGrid(grid);
    }

    private List<BankStatementEntry> parseGrid(List<String[]> grid) {
        List<BankStatementEntry> out = new ArrayList<>();
        int rows = 0;
        for (String[] row : grid) {
            List<String> values = new ArrayList<>();
            for (String v : row) values.add(v == null ? "" : v.trim());
            while (!values.isEmpty() && values.get(values.size() - 1).isEmpty()) {
                values.remove(values.size() - 1);
            }
            if (values.isEmpty()) continue;

            LocalDate date = parseDate(get(values, 0));
            if (date == null) {
                continue; // header row or total/summary line
            }
            String narration = get(values, 1);
            String reference = get(values, 2);
            BigDecimal withdrawal = moneyOrZero(get(values, 3));
            BigDecimal deposit = moneyOrZero(get(values, 4));
            BigDecimal balance = moneyOrNull(get(values, 5));

            BankStatementEntry e = new BankStatementEntry();
            e.setStatementDate(date);
            e.setDescription(narration);
            e.setReference(reference);
            e.setDebit(withdrawal);
            e.setCredit(deposit);
            if (balance != null) e.setBalance(balance);
            out.add(e);
            rows++;
        }
        return out;
    }

    private BigDecimal moneyOrZero(String s) {
        BigDecimal v = moneyOrNull(s);
        return v == null ? CurrencyConfig.zero() : v;
    }

    private BigDecimal moneyOrNull(String s) {
        if (s == null || s.isBlank()) return null;
        String cleaned = s.replaceAll("[^0-9.\\-]", "");
        if (cleaned.isEmpty() || "-".equals(cleaned) || ".".equals(cleaned)) return null;
        try {
            return new BigDecimal(cleaned);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private LocalDate parseDate(String s) {
        if (s == null || s.isBlank()) return null;
        String clean = s.trim();
        for (DateTimeFormatter fmt : DATE_FORMATS) {
            try {
                return LocalDate.parse(clean, fmt);
            } catch (Exception ignored) {
                // try next format
            }
        }
        return null;
    }

    private List<String[]> readCsv(Path path) throws IOException {
        List<String[]> rows = new ArrayList<>();
        for (String line : Files.readAllLines(path)) {
            if (line.isBlank()) continue;
            rows.add(splitCsv(line));
        }
        return rows;
    }

    private String[] splitCsv(String line) {
        List<String> out = new ArrayList<>();
        StringBuilder cur = new StringBuilder();
        boolean inQuotes = false;
        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);
            if (c == '"') {
                inQuotes = !inQuotes;
            } else if (c == ',' && !inQuotes) {
                out.add(cur.toString());
                cur.setLength(0);
            } else {
                cur.append(c);
            }
        }
        out.add(cur.toString());
        return out.toArray(new String[0]);
    }

    /**
     * Stable key for a statement line used to prevent importing the same line
     * twice (same bank account, date, reference, amounts, balance and AdmNo).
     */
    public static String duplicateKey(BankStatementEntry e) {
        if (e == null) {
            return "";
        }
        return String.join("|",
                e.getBankAccountType() == null ? "" : e.getBankAccountType(),
                e.getStatementDate() == null ? "" : e.getStatementDate().toString(),
                e.getReference() == null ? "" : e.getReference().trim(),
                e.getDebit() == null ? "0" : e.getDebit().stripTrailingZeros().toPlainString(),
                e.getCredit() == null ? "0" : e.getCredit().stripTrailingZeros().toPlainString(),
                e.getBalance() == null ? "0" : e.getBalance().stripTrailingZeros().toPlainString(),
                e.getAdmNo() == null ? "" : e.getAdmNo().trim());
    }

    /** Filters freshly parsed statement rows against already-stored entries. */
    public static List<BankStatementEntry> filterNewEntries(List<BankStatementEntry> existing,
                                                            List<BankStatementEntry> imported) {
        java.util.Set<String> seen = new java.util.HashSet<>();
        if (existing != null) {
            for (BankStatementEntry e : existing) {
                seen.add(duplicateKey(e));
            }
        }
        List<BankStatementEntry> fresh = new ArrayList<>();
        if (imported != null) {
            for (BankStatementEntry e : imported) {
                if (e == null) {
                    continue;
                }
                if (seen.add(duplicateKey(e))) {
                    fresh.add(e);
                }
            }
        }
        return fresh;
    }

    private static String get(List<String> row, int i) {
        return i < row.size() ? row.get(i) : "";
    }
}
