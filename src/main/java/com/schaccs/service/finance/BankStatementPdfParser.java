package com.schaccs.service.finance;

import com.schaccs.model.finance.BankStatementEntry;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.encryption.InvalidPasswordException;
import org.apache.pdfbox.text.PDFTextStripper;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeFormatterBuilder;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reads a bank statement PDF with Apache PDFBox and turns every transaction line
 * into a {@link BankStatementEntry} using regular expressions.
 *
 * <p>A transaction line starts with a date and ends with one to three money amounts
 * (amount and running balance, or debit / credit / balance). The direction of the
 * movement (money in or out) is worked out from, in order: a CR/DR marker, the debit /
 * credit column, the change in running balance, and finally keywords in the narration.
 * Narration lines that wrap onto the next line are joined to the transaction above.</p>
 *
 * <p>Scanned (image-only) PDFs contain no text and cannot be read.</p>
 */
public final class BankStatementPdfParser {

    private static final String MONTHS = "(?:jan|feb|mar|apr|may|jun|jul|aug|sep|sept|oct|nov|dec)[a-z]*";

    private static final Pattern LEADING_DATE = Pattern.compile(
            "^(\\d{4}-\\d{2}-\\d{2}|\\d{1,2}[/.\\-]\\d{1,2}[/.\\-]\\d{2,4}"
                    + "|\\d{1,2}[ \\-]" + MONTHS + "[ \\-,]*\\d{2,4})[.,;:|]*(?=\\s|$)",
            Pattern.CASE_INSENSITIVE);

    private static final Pattern MONEY = Pattern.compile(
            "(?<![\\d.,])(\\(?)(-?)((?:\\d{1,3}(?:,\\d{3})+|\\d+)\\.\\d{2})(\\)?)(?!\\d|[.,]\\d)"
                    + "(?:\\s?(CR|DR)\\b)?",
            Pattern.CASE_INSENSITIVE);

    private static final Pattern TAB_HEADER = Pattern.compile(
            "(?i)(adm\\s*no|admno|admission).*name.*(ref|refno|reference).*(amnt|amount).*balance");
    private static final Pattern TAB_ROW = Pattern.compile(
            "^(\\d{1,4})\\s+(\\d{1,2}[/.\\-]\\d{1,2}[/.\\-]\\d{2,4})\\s+"
                    + "(?:(\\d{1,2}:\\d{2}(?::\\d{2})?)\\s+)?(.*)$");
    private static final Pattern TAB_ROW_DATE_FIRST = Pattern.compile(
            "^(\\d{1,2}[/.\\-]\\d{1,2}[/.\\-]\\d{2,4})\\s+"
                    + "(?:(\\d{1,2}:\\d{2}(?::\\d{2})?)\\s+)?(.*)$");
    private static final Pattern TAB_MONEY = Pattern.compile(
            "(?<![\\d.,])(\\(?)(-?)((?:\\d{1,3}(?:,\\d{3})+(?:\\.\\d{2})?|\\d+\\.\\d{2}))(\\)?)(?!\\d|[.,]\\d)"
                    + "(?:\\s?(CR|DR)\\b)?", Pattern.CASE_INSENSITIVE);
    private static final Pattern OPENING_BALANCE = Pattern.compile(
            "(?i)opening\\s*balance[^0-9\\-]*(-?[\\d,]+\\.\\d{2})");
    private static final Pattern TAB_SKIP = Pattern.compile(
            "(?i)^(page\\s*\\d+|#|\\d{1,4}\\s+time\\s+adm|total\\b|statement\\b|"
                    + "postbank\\b|account\\s+(name|number|type)|branch\\b|opening\\s+balance|"
                    + "closing\\s+balance|currency\\b|statement\\s+(date|period))");

    private static final Pattern SKIP_DESCRIPTION = Pattern.compile(
            "(?i)\\b(opening balance|closing balance|balance b/?f|balance c/?f|brought forward|"
                    + "carried forward|total|b/f|c/f)\\b");

    private static final Pattern PAGE_LINE = Pattern.compile("(?i)^page\\s*\\d+(\\s*(of|/)\\s*\\d+)?$");

    private static final Pattern REF_ALNUM = Pattern.compile(
            "\\b(?=[A-Z0-9]*[A-Z])(?=[A-Z0-9]*\\d)[A-Z0-9]{6,}\\b");

    private static final Pattern REF_KEYWORD = Pattern.compile(
            "(?i)\\b(?:slip|ref|reference|chq|cheque|trx|txn)\\.?\\s*(?:no\\.?|number|#)?[:\\-\\s]*"
                    + "((?=[A-Z0-9]*\\d)[A-Z0-9]{4,})");

    private static final Pattern DEBIT_WORDS = Pattern.compile(
            "(?i)\\b(withdraw\\w*|charge\\w*|commission|excise|atm|cheque paid|payment to|transfer to|"
                    + "debit|fee on|ledger fee|tax|sms alert)\\b");
    private static final Pattern CREDIT_WORDS = Pattern.compile(
            "(?i)\\b(deposit\\w*|credit|cash dep\\w*|slip|received|transfer from|inward|mpesa|m-pesa|"
                    + "paybill|rtgs|eft|fees?)\\b");

    private static final List<DateTimeFormatter> DATE_FORMATS = new ArrayList<>();

    static {
        for (String p : new String[]{"yyyy-MM-dd", "d/M/yyyy", "d-M-yyyy", "d/M/yy", "d-M-yy",
                "d MMM yyyy", "d-MMM-yyyy", "d MMM yy", "d-MMM-yy", "d MMMM yyyy"}) {
            DATE_FORMATS.add(new DateTimeFormatterBuilder().parseCaseInsensitive()
                    .appendPattern(p).toFormatter(Locale.ENGLISH));
        }
    }

    /**
     * Opens the PDF with PDFBox and parses it. If the PDF has no readable text (a scanned
     * image) the pages are read with Tesseract OCR instead.
     */
    public List<BankStatementEntry> parse(Path path) throws IOException {
        List<BankStatementEntry> entries = new ArrayList<>();
        try (PDDocument doc = Loader.loadPDF(path.toFile())) {
            PDFTextStripper stripper = new PDFTextStripper();
            stripper.setSortByPosition(true);
            String text = stripper.getText(doc);
            if (text != null && !text.isBlank()) {
                entries = parseText(text);
            }
            if (entries.isEmpty()) {
                entries = parseText(TesseractOcr.read(doc));
            }
        } catch (InvalidPasswordException e) {
            throw new IOException("This PDF is password protected. Save an unprotected copy and try again.", e);
        }
        if (entries.isEmpty()) {
            throw new IOException("No transaction lines were recognised in this PDF. "
                    + "Each line must start with a date and end with the amount and balance.");
        }
        return entries;
    }

    /** Parses already-extracted statement text (also used by tests). */
    public List<BankStatementEntry> parseText(String text) {
        if (text != null && isTabularStatement(text)) {
            List<BankStatementEntry> tabular = parseTabular(text);
            if (!tabular.isEmpty()) {
                return tabular;
            }
        }
        return parseGeneric(text);
    }

    private boolean isTabularStatement(String text) {
        for (String raw : text.split("\\R")) {
            String line = normalizeLine(raw);
            if (TAB_HEADER.matcher(line).find()) {
                return true;
            }
        }
        return false;
    }

    private static String normalizeLine(String raw) {
        String line = raw.replace('\u00A0', ' ').replace('|', ' ')
                .replaceAll("\\s+", " ").trim();
        // OCR often adds stray marks between columns and at the end of a line
        return line.replaceAll("(?<=^|\\s)[.,;:'`_~]+(?=\\s|$)", " ")
                .replaceAll("\\s+", " ").trim();
    }

    /**
     * Parses a tabular statement whose header carries AdmNo / Name / RefNo /
     * Desc / Amnt / Balance columns (e.g. Postbank Kenya school-fees
     * statements). Rows start with a row number followed by date and time.
     */
    private List<BankStatementEntry> parseTabular(String text) {
        List<BankStatementEntry> out = new ArrayList<>();
        BankStatementEntry last = null;
        BigDecimal prevBalance = null;
        boolean headerSeen = false;
        LocalDate pendingDate = null;
        String pendingRest = null;

        for (String raw : text.split("\\R")) {
            String line = normalizeLine(raw);
            if (line.isEmpty()) {
                continue;
            }
            Matcher opening = OPENING_BALANCE.matcher(line);
            if (opening.find()) {
                prevBalance = parseMoneyValue(opening.group(1));
                continue;
            }
            if (TAB_HEADER.matcher(line).find()) {
                headerSeen = true;
                continue;
            }
            if (PAGE_LINE.matcher(line).matches() || TAB_SKIP.matcher(line).find()) {
                continue;
            }
            if (!headerSeen) {
                continue;
            }

            Matcher row = TAB_ROW.matcher(line);
            LocalDate date = null;
            String rest = null;
            if (row.matches()) {
                date = parseDate(row.group(2));
                rest = row.group(4);
            } else {
                Matcher row2 = TAB_ROW_DATE_FIRST.matcher(line);
                if (row2.matches()) {
                    date = parseDate(row2.group(1));
                    rest = row2.group(3);
                }
            }
            if (date == null || rest == null) {
                if (pendingDate != null && !line.matches("(?i).*\\b(total|balance|statement|account|branch|date)\\b.*")) {
                    // amounts arrived on the next line after a wrapped description
                    date = pendingDate;
                    rest = (pendingRest + " " + line).trim();
                    pendingDate = null;
                    pendingRest = null;
                } else {
                    // continuation of the previous row's description / name
                    if (last != null && line.length() <= 100 && !SKIP_DESCRIPTION.matcher(line).find()
                            && !line.matches("(?i).*\\b(total|balance|statement|account|branch|date)\\b.*")) {
                        last.setDescription((last.getDescription() + " " + line).trim());
                    }
                    continue;
                }
            }

            List<Token> tokens = new ArrayList<>();
            Matcher mm = TAB_MONEY.matcher(rest);
            while (mm.find()) {
                tokens.add(new Token(mm));
            }
            if (tokens.isEmpty()) {
                // row description wraps before the amounts on the next line
                pendingDate = date;
                pendingRest = rest;
                last = null;
                continue;
            }
            pendingDate = null;
            pendingRest = null;
            int first = tokens.size() - 1;
            while (first > 0 && rest.substring(tokens.get(first - 1).end, tokens.get(first).start).isBlank()) {
                first--;
            }
            List<Token> block = tokens.subList(first, tokens.size());
            String prefix = rest.substring(0, block.get(0).start).trim();
            String trailing = rest.substring(block.get(block.size() - 1).end).trim();
            if (!trailing.isBlank()) {
                prefix = (prefix + " " + trailing).trim();
            }

            // Column semantics: AdmNo | Name | RefNo | Desc
            String[] parts = prefix.split("\\s+");
            String admNo = "";
            String name = "";
            String ref = "";
            String desc = "";
            if (parts.length > 0) {
                admNo = parts[0].replaceAll("[^A-Za-z0-9/\\-]", "");
                int refIdx = -1;
                for (int i = 1; i < parts.length; i++) {
                    String tok = parts[i].toUpperCase(Locale.ROOT);
                    if (tok.length() >= 6 && tok.matches("(?=[A-Z0-9]*[A-Z])(?=[A-Z0-9]*\\d)[A-Z0-9]+")) {
                        refIdx = i;
                        break;
                    }
                }
                int nameEnd = refIdx > 0 ? refIdx : Math.min(parts.length, 1 + 3);
                StringBuilder nb = new StringBuilder();
                for (int i = 1; i < nameEnd; i++) {
                    if (nb.length() > 0) nb.append(' ');
                    nb.append(parts[i]);
                }
                name = nb.toString().trim();
                if (refIdx > 0) {
                    ref = parts[refIdx];
                    StringBuilder db = new StringBuilder();
                    for (int i = refIdx + 1; i < parts.length; i++) {
                        if (db.length() > 0) db.append(' ');
                        db.append(parts[i]);
                    }
                    desc = db.toString().trim();
                } else {
                    desc = name;
                }
            }
            if (admNo.matches("\\d+") && parts.length > 1 && parts[1].matches("[A-Za-z].*")) {
                // normal
            } else if (!admNo.matches("[A-Za-z0-9/\\-]+")) {
                admNo = "";
            }

            BigDecimal balance = null;
            Boolean credit = null;
            Token amountToken;
            if (block.size() == 1) {
                amountToken = block.get(0);
            } else if (block.size() == 2) {
                amountToken = block.get(0);
                balance = block.get(1).signedValue();
            } else {
                balance = block.get(block.size() - 1).signedValue();
                Token credCol = block.get(block.size() - 2);
                Token debCol = block.get(block.size() - 3);
                if (credCol.value.signum() != 0 && debCol.value.signum() == 0) {
                    amountToken = credCol;
                    credit = Boolean.TRUE;
                } else if (debCol.value.signum() != 0 && credCol.value.signum() == 0) {
                    amountToken = debCol;
                    credit = Boolean.FALSE;
                } else {
                    amountToken = credCol;
                }
            }
            BigDecimal amount = amountToken.value;
            if (amount.signum() == 0) {
                last = null;
                continue;
            }
            if (credit == null && amountToken.marker != null) {
                credit = "CR".equals(amountToken.marker);
            }
            if (credit == null && amountToken.negative) {
                credit = Boolean.FALSE;
            }
            if (credit == null && balance != null && prevBalance != null) {
                BigDecimal tolerance = new BigDecimal("0.005");
                if (balance.subtract(prevBalance.add(amount)).abs().compareTo(tolerance) < 0) {
                    credit = Boolean.TRUE;
                } else if (balance.subtract(prevBalance.subtract(amount)).abs().compareTo(tolerance) < 0) {
                    credit = Boolean.FALSE;
                }
            }
            String fullDesc = (desc + " " + name + " " + ref).replaceAll("\\s+", " ").trim();
            if (credit == null) {
                boolean debitWord = DEBIT_WORDS.matcher(fullDesc).find();
                boolean creditWord = CREDIT_WORDS.matcher(fullDesc).find();
                credit = !(debitWord && !creditWord);
            }

            BankStatementEntry e = new BankStatementEntry();
            e.setStatementDate(date);
            e.setAdmNo(admNo);
            e.setHolderName(name);
            e.setReference(ref.isBlank() ? extractReference(fullDesc) : ref);
            e.setDescription(fullDesc);
            if (credit) {
                e.setCredit(amount);
            } else {
                e.setDebit(amount);
            }
            if (balance != null) {
                e.setBalance(balance);
                prevBalance = balance;
            } else if (prevBalance != null) {
                prevBalance = credit ? prevBalance.add(amount) : prevBalance.subtract(amount);
            }
            out.add(e);
            last = e;
        }
        return out;
    }

    private static BigDecimal parseMoneyValue(String raw) {
        try {
            return new BigDecimal(raw.replace(",", "").trim());
        } catch (Exception e) {
            return null;
        }
    }

    private List<BankStatementEntry> parseGeneric(String text) {
        List<BankStatementEntry> out = new ArrayList<>();
        BankStatementEntry last = null;
        BigDecimal prevBalance = null;

        LocalDate pendingDate = null;
        String pendingDesc = null;

        for (String raw : text.split("\\R")) {
            String line = raw.replace('\u00A0', ' ').replaceAll("\\s+", " ").trim();
            // OCR often adds stray marks between columns and at the end of a line
            line = line.replaceAll("(?<=^|\\s)[.,;:|'`_~]+(?=\\s|$)", " ").replaceAll("\\s+", " ").trim();
            if (line.isEmpty()) {
                continue;
            }
            LocalDate date;
            String rest;
            String candidate = line;
            Matcher rn = Pattern.compile("^(\\d{1,4})\\s+(?=\\d{1,2}[/.\\-]\\d{1,2}[/.\\-]\\d{2,4}|\\d{4}-\\d{2}-\\d{2})").matcher(candidate);
            if (rn.find()) {
                candidate = candidate.substring(rn.end()).trim();
            }
            Matcher dm = LEADING_DATE.matcher(candidate);
            if (dm.find() && parseDate(dm.group(1)) != null) {
                date = parseDate(dm.group(1));
                rest = candidate.substring(dm.end()).trim();
                Matcher second = LEADING_DATE.matcher(rest); // value date column
                if (second.find()) {
                    rest = rest.substring(second.end()).trim();
                }
                pendingDate = null;
                pendingDesc = null;
            } else if (pendingDate != null && isContinuation(line)) {
                // narration wrapped before the amounts: complete the pending transaction
                date = pendingDate;
                rest = pendingDesc + " " + line;
            } else {
                if (last != null && isContinuation(line)) {
                    last.setDescription((last.getDescription() + " " + line).trim());
                    if (last.getReference() == null || last.getReference().isBlank()) {
                        last.setReference(extractReference(last.getDescription()));
                    }
                }
                continue;
            }

            List<Token> tokens = new ArrayList<>();
            Matcher mm = MONEY.matcher(rest);
            while (mm.find()) {
                tokens.add(new Token(mm));
            }
            if (tokens.isEmpty()) {
                // dated line without amounts: the amounts may follow on the next line
                if (!SKIP_DESCRIPTION.matcher(rest).find()) {
                    pendingDate = date;
                    pendingDesc = rest;
                } else {
                    pendingDate = null;
                    pendingDesc = null;
                }
                last = null;
                continue;
            }
            pendingDate = null;
            pendingDesc = null;

            // The trailing run of amounts separated only by spaces
            int first = tokens.size() - 1;
            boolean endsAtEnd = rest.substring(tokens.get(first).end).isBlank();
            if (endsAtEnd) {
                while (first > 0 && rest.substring(tokens.get(first - 1).end, tokens.get(first).start).isBlank()) {
                    first--;
                }
            } else {
                first = 0;
            }
            List<Token> block = tokens.subList(first, tokens.size());
            String description = (rest.substring(0, block.get(0).start) + " "
                    + rest.substring(block.get(block.size() - 1).end)).replaceAll("\\s+", " ").trim();
            description = description.replaceFirst("^\\d{1,2}:\\d{2}(:\\d{2})?\\s*", "");
            if (SKIP_DESCRIPTION.matcher(description).find()) {
                prevBalance = block.get(block.size() - 1).signedValue();
                last = null;
                continue;
            }

            int n = block.size();
            BigDecimal balance = null;
            Boolean credit = null;
            Token amountToken;
            if (n == 1) {
                amountToken = block.get(0);
            } else if (n == 2) {
                amountToken = block.get(0);
                balance = block.get(1).signedValue();
            } else {
                balance = block.get(n - 1).signedValue();
                Token credCol = block.get(n - 2);
                Token debCol = block.get(n - 3);
                if (credCol.value.signum() != 0 && debCol.value.signum() == 0) {
                    amountToken = credCol;
                    credit = Boolean.TRUE;
                } else if (debCol.value.signum() != 0 && credCol.value.signum() == 0) {
                    amountToken = debCol;
                    credit = Boolean.FALSE;
                } else {
                    amountToken = credCol;
                }
            }
            BigDecimal amount = amountToken.value;
            if (amount.signum() == 0) {
                last = null;
                continue;
            }

            if (credit == null && amountToken.marker != null) {
                credit = "CR".equals(amountToken.marker);
            }
            if (credit == null && amountToken.negative) {
                credit = Boolean.FALSE;
            }
            if (credit == null && balance != null && prevBalance != null) {
                BigDecimal tolerance = new BigDecimal("0.005");
                if (balance.subtract(prevBalance.add(amount)).abs().compareTo(tolerance) < 0) {
                    credit = Boolean.TRUE;
                } else if (balance.subtract(prevBalance.subtract(amount)).abs().compareTo(tolerance) < 0) {
                    credit = Boolean.FALSE;
                }
            }
            if (credit == null) {
                boolean debitWord = DEBIT_WORDS.matcher(description).find();
                boolean creditWord = CREDIT_WORDS.matcher(description).find();
                credit = !(debitWord && !creditWord);
            }

            BankStatementEntry e = new BankStatementEntry();
            e.setStatementDate(date);
            e.setDescription(description);
            e.setReference(extractReference(description));
            if (credit) {
                e.setCredit(amount);
            } else {
                e.setDebit(amount);
            }
            if (balance != null) {
                e.setBalance(balance);
                prevBalance = balance;
            } else if (prevBalance != null) {
                prevBalance = credit ? prevBalance.add(amount) : prevBalance.subtract(amount);
            }
            out.add(e);
            last = e;
        }
        return out;
    }

    // ---- helpers -------------------------------------------------------------------

    private static boolean isContinuation(String line) {
        if (line.length() > 100 || PAGE_LINE.matcher(line).matches()) {
            return false;
        }
        String l = line.toLowerCase(Locale.ROOT);
        int headerWords = 0;
        for (String w : new String[]{"date", "description", "narration", "debit", "credit", "balance",
                "particulars", "withdrawals", "deposits", "statement", "account", "branch", "printed"}) {
            if (l.contains(w)) {
                headerWords++;
            }
        }
        return headerWords < 2;
    }

    static String extractReference(String description) {
        if (description == null) {
            return "";
        }
        Matcher m = REF_ALNUM.matcher(description.toUpperCase(Locale.ROOT));
        while (m.find()) {
            String token = m.group();
            if (!token.matches("\\d{4}[/\\-]\\d{1,5}")) {
                return token;
            }
        }
        Matcher k = REF_KEYWORD.matcher(description);
        if (k.find()) {
            return k.group(1).toUpperCase(Locale.ROOT);
        }
        return "";
    }

    static LocalDate parseDate(String s) {
        String t = s.trim().replace('.', '/').replace(',', ' ').replaceAll("\\s+", " ");
        for (DateTimeFormatter f : DATE_FORMATS) {
            try {
                return LocalDate.parse(t, f);
            } catch (Exception ignored) {
                // try next format
            }
        }
        return null;
    }

    private static final class Token {
        final int start;
        final int end;
        final BigDecimal value;   // always positive
        final boolean negative;
        final String marker;      // "CR", "DR" or null

        Token(Matcher m) {
            this.start = m.start();
            this.end = m.end();
            this.value = new BigDecimal(m.group(3).replace(",", ""));
            this.negative = !m.group(2).isEmpty() || !m.group(1).isEmpty();
            this.marker = m.group(5) == null ? null : m.group(5).toUpperCase(Locale.ROOT);
        }

        BigDecimal signedValue() {
            return (negative || "DR".equals(marker)) ? value.negate() : value;
        }
    }
}
