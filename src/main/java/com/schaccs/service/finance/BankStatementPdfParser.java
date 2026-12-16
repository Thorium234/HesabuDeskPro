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
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reads a bank statement PDF (text layer or OCR) and turns every transaction
 * line into a {@link BankStatementEntry}.
 *
 * <p>The parser is column-driven and format-agnostic: it finds the statement's
 * header row, maps columns by synonym (date, time, AdmNo/Reg No, name,
 * reference, description, debit, credit, single amount, balance) in any order,
 * then parses each row using those columns. Split debit/credit columns and a
 * single amount column (CR/DR marker, sign, parentheses or running-balance
 * change) are both supported. Descriptions that wrap are joined; page headers,
 * footers, opening/closing balances and totals are skipped.</p>
 *
 * <p>When no header can be identified the generic date-line parser is used as
 * a last resort (a line starting with a date and ending with amount/balance).</p>
 */
public final class BankStatementPdfParser {

    private enum Col { ROW, DATE, TIME, ADM, NAME, REF, DESC, DEBIT, CREDIT, AMOUNT, BALANCE }

    private static final String MONTHS = "(?:jan|feb|mar|apr|may|jun|jul|aug|sep|sept|oct|nov|dec)[a-z]*";

    private static final Pattern LEADING_DATE = Pattern.compile(
            "^(\\d{4}-\\d{2}-\\d{2}|\\d{1,2}[/.\\-]\\d{1,2}[/.\\-]\\d{2,4}"
                    + "|\\d{1,2}[ \\-]" + MONTHS + "[ \\-,]*\\d{2,4})[.,;:|]*(?=\\s|$)",
            Pattern.CASE_INSENSITIVE);

    private static final Pattern LEADING_TIME = Pattern.compile(
            "^(\\d{1,2}:\\d{2}(?::\\d{2})?)\\s+");

    private static final Pattern MONEY = Pattern.compile(
            "(?<![\\d.,])(\\(?)(-?)((?:\\d{1,3}(?:[,\\u00A0 ]\\d{3})+(?:\\.\\d{2})?|\\d+\\.\\d{2}))(\\)?)(?!\\d|[.,]\\d)"
                    + "(?:\\s?(CR|DR)\\b)?",
            Pattern.CASE_INSENSITIVE);

    private static final Pattern OPENING_BALANCE = Pattern.compile(
            "(?i)opening\\s*balance[^0-9\\-]*(-?[\\d,]+\\.\\d{2})");

    private static final Pattern PAGE_LINE = Pattern.compile("(?i)^page\\s*\\d+(\\s*(of|/)\\s*\\d+)?$");

    private static final Pattern SKIP_DESCRIPTION = Pattern.compile(
            "(?i)\\b(opening balance|closing balance|balance b/?f|balance c/?f|brought forward|"
                    + "carried forward|total|b/f|c/f)\\b");

    private static final Pattern SKIP_ROW = Pattern.compile(
            "(?i)^(page\\s*\\d+|total\\b|grand\\s+total|statement\\b|postbank\\b|equity\\b|co-?op\\b|"
                    + "kcb\\b|account\\s+(name|number|type|no)|branch\\b|opening\\s+balance|closing\\s+balance|"
                    + "currency\\b|statement\\s+(date|period)|printed\\b|generated\\b|this\\s+is\\s+a\\s+computer)");

    private static final Pattern REF_ALNUM = Pattern.compile(
            "\\b(?=[A-Z0-9]*[A-Z])(?=[A-Z0-9]*\\d)[A-Z0-9]{6,}\\b");

    private static final Pattern REF_TOKEN = Pattern.compile(
            "^(?=[A-Z0-9\\-/]*[A-Z])(?=[A-Z0-9\\-/]*\\d)[A-Z0-9\\-/]{5,}$");

    private static final Pattern REF_KEYWORD = Pattern.compile(
            "(?i)\\b(?:slip|ref|reference|chq|cheque|trx|txn)\\.?\\s*(?:no\\.?|number|#)?[:\\-\\s]*"
                    + "((?=[A-Z0-9]*\\d)[A-Z0-9]{4,})");

    private static final Pattern DEBIT_WORDS = Pattern.compile(
            "(?i)\\b(withdraw\\w*|charge\\w*|commission|excise|atm|cheque paid|payment to|transfer to|"
                    + "debit|fee on|ledger fee|tax|sms alert|payment|purchase)\\b");
    private static final Pattern CREDIT_WORDS = Pattern.compile(
            "(?i)\\b(deposit\\w*|credit|cash dep\\w*|slip|received|transfer from|inward|mpesa|m-pesa|"
                    + "paybill|rtgs|eft|fees?|collection)\\b");

    private static final Pattern ADM_PATTERN = Pattern.compile(
            "(?i)\\bADM(?:ISSION)?\\.?\\s*(?:NO\\.?|NUMBER|#)?\\s*[:\\-#]?\\s*([A-Z0-9][A-Z0-9/\\-]{1,})");
    private static final Pattern REG_PATTERN = Pattern.compile(
            "(?i)\\bREG(?:ISTRATION)?\\.?\\s*(?:NO\\.?|NUMBER|#)?\\s*[:\\-#]?\\s*([A-Z0-9][A-Z0-9/\\-]{1,})");
    private static final Pattern FEES_ADM_PATTERN = Pattern.compile(
            "(?i)\\bFEES?\\s+(?:FOR\\s+)?(?:ADM\\.?\\s*(?:NO\\.?)?\\s*)?([A-Z]{0,4}\\d{1,6}(?:/\\d{1,4})?)\\b");
    private static final Pattern SLASH_ADM_PATTERN = Pattern.compile("\\b(\\d{4}/\\d{2,4})\\b");

    private static final List<DateTimeFormatter> DATE_FORMATS = new ArrayList<>();

    static {
        for (String p : new String[]{"yyyy-MM-dd", "d/M/yyyy", "d-M-yyyy", "d/M/yy", "d-M-yy",
                "d MMM yyyy", "d-MMM-yyyy", "d MMM yy", "d-MMM-yy", "d MMMM yyyy"}) {
            DATE_FORMATS.add(new DateTimeFormatterBuilder().parseCaseInsensitive()
                    .appendPattern(p).toFormatter(Locale.ENGLISH));
        }
    }

    // Header synonym table: phrase (uppercase words) -> column. Longest phrases first.
    private static final List<Object[]> HEADER_SYNONYMS = new ArrayList<>();

    static {
        addSyn(Col.DATE, "TRANSACTION DATE", "TRAN DATE", "TXN DATE", "POSTING DATE", "VALUE DATE", "TRANS DATE", "DATE");
        addSyn(Col.TIME, "TRANSACTION TIME", "TIME");
        addSyn(Col.ROW, "#", "SN", "S/N", "S NO", "SR NO", "SR. NO.", "ITEM NO", "ITEM");
        addSyn(Col.ADM, "ADMISSION NUMBER", "ADMISSION NO.", "ADMISSION NO", "ADM NO.", "ADM. NO.", "ADM NO", "ADMNO",
                "REGISTRATION NO.", "REGISTRATION NO", "REG. NO.", "REG. NO", "REG NO.", "REG NO", "REGNO",
                "STUDENT NO.", "STUDENT NO", "STUDENT ID", "STUDENT REF", "STUDENT NUMBER");
        addSyn(Col.NAME, "STUDENT NAME", "HOLDER NAME", "ACCOUNT NAME", "PAYER NAME", "NAMES", "NAME", "HOLDER", "PAYER");
        addSyn(Col.REF, "REFERENCE NO.", "REFERENCE NO", "REFERENCE NUMBER", "REFERENCE", "REF. NO.", "REF. NO", "REF NO.",
                "REFNO", "REF", "CHEQUE NO.", "CHEQUE NO", "CHQ NO.", "CHQ NO", "CHQ. NO.", "INSTRUMENT NO.",
                "INSTRUMENT NO", "RECEIPT NO.", "RECEIPT NO", "TXN REF", "TRANSACTION REF", "DOC NO", "SLIP NO");
        addSyn(Col.DESC, "TRANSACTION DETAILS", "DESC", "TRANS DETAILS", "TRANSACTION DESCRIPTION", "TRANSACTION NARRATION", "DESCRIPTION",
                "NARRATION", "PARTICULARS", "PARTICULAR", "DETAILS", "REMARKS", "MEMO");
        addSyn(Col.DEBIT, "WITHDRAWAL AMOUNT", "DEBIT AMOUNT", "WITHDRAWALS", "WITHDRAWAL", "MONEY OUT", "PAID OUT",
                "DEBITS", "DEBIT", "DR.", "DR");
        addSyn(Col.CREDIT, "CREDIT AMOUNT", "DEPOSIT AMOUNT", "DEPOSITS", "DEPOSIT", "MONEY IN", "PAID IN",
                "CREDITS", "CREDIT", "CR.", "CR");
        addSyn(Col.AMOUNT, "TRANSACTION AMOUNT", "AMOUNT (KES)", "AMOUNT(KES)", "AMOUNT", "AMNT", "AMT.", "AMT", "VALUE");
        addSyn(Col.BALANCE, "RUNNING BALANCE", "BALANCE (KES)", "BALANCE(KES)", "BALANCE", "BAL.", "BAL");
        // longest phrase first so "VALUE DATE" beats "DATE", "ADM NO" beats "NO"
        HEADER_SYNONYMS.sort((a, b) -> Integer.compare(((String[]) b[1]).length, ((String[]) a[1]).length));
    }

    private static void addSyn(Col col, String... phrases) {
        for (String p : phrases) {
            HEADER_SYNONYMS.add(new Object[]{col, p.toUpperCase(Locale.ROOT).split("\\s+")});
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
                    + "Expected a statement table with a date column, a description and amount/balance columns, "
                    + "or lines starting with a date and ending with the amount and balance.");
        }
        return entries;
    }

    /** Parses already-extracted statement text (also used by tests). */
    public List<BankStatementEntry> parseText(String text) {
        if (text == null || text.isBlank()) {
            return new ArrayList<>();
        }
        List<String> lines = new ArrayList<>();
        for (String raw : text.split("\\R")) {
            lines.add(normalizeLine(raw));
        }
        Map<Col, Integer> header = null;
        for (String line : lines) {
            Map<Col, Integer> h = detectHeader(line);
            if (h != null) {
                header = h;
                break;
            }
        }
        if (header != null) {
            List<BankStatementEntry> columnar = parseColumnar(lines, header);
            if (!columnar.isEmpty()) {
                return columnar;
            }
        }
        return parseGeneric(text);
    }

    // ------------------------------------------------------------------
    // Header detection
    // ------------------------------------------------------------------

    private static String normalizeLine(String raw) {
        String line = raw.replace('\u00A0', ' ').replace('|', ' ')
                .replaceAll("\\s+", " ").trim();
        return line.replaceAll("(?<=^|\\s)[.,;:'`_~]+(?=\\s|$)", " ")
                .replaceAll("\\s+", " ").trim();
    }

    private static String cleanToken(String token) {
        return token == null ? "" : token.replaceAll("^[^A-Za-z0-9#]+|[^A-Za-z0-9#]+$", "");
    }

    private Map<Col, Integer> detectHeader(String line) {
        if (line == null || line.isBlank() || PAGE_LINE.matcher(line).matches()
                || SKIP_ROW.matcher(line).find()) {
            return null;
        }
        String[] rawTokens = line.split("\\s+");
        List<String> tokens = new ArrayList<>();
        for (String t : rawTokens) {
            String c = cleanToken(t);
            if (!c.isEmpty()) {
                tokens.add(c.toUpperCase(Locale.ROOT));
            }
        }
        if (tokens.isEmpty() || LEADING_DATE.matcher(line).find()) {
            return null;
        }
        Map<Col, Integer> cols = new LinkedHashMap<>();
        int i = 0;
        int order = 0;
        while (i < tokens.size()) {
            Object[] match = matchPhrase(tokens, i);
            if (match != null) {
                Col col = (Col) match[0];
                int len = (Integer) match[1];
                cols.putIfAbsent(col, order++);
                i += len;
            } else {
                i++;
            }
        }
        boolean hasDate = cols.containsKey(Col.DATE) || cols.containsKey(Col.TIME);
        boolean hasAmount = cols.containsKey(Col.AMOUNT) || cols.containsKey(Col.DEBIT) || cols.containsKey(Col.CREDIT);
        boolean hasBalanceOrAmount = cols.containsKey(Col.BALANCE) || cols.containsKey(Col.AMOUNT);
        boolean hasText = cols.containsKey(Col.DESC) || cols.containsKey(Col.NAME) || cols.containsKey(Col.REF);
        if (hasDate && hasAmount && hasBalanceOrAmount && hasText) {
            return cols;
        }
        return null;
    }

    private Object[] matchPhrase(List<String> tokens, int start) {
        for (Object[] entry : HEADER_SYNONYMS) {
            String[] phrase = (String[]) entry[1];
            if (start + phrase.length > tokens.size()) {
                continue;
            }
            boolean ok = true;
            for (int k = 0; k < phrase.length; k++) {
                if (!tokens.get(start + k).equals(phrase[k])) {
                    ok = false;
                    break;
                }
            }
            if (ok) {
                return new Object[]{entry[0], phrase.length};
            }
        }
        return null;
    }

    // ------------------------------------------------------------------
    // Column-driven row parsing
    // ------------------------------------------------------------------

    private List<BankStatementEntry> parseColumnar(List<String> lines, Map<Col, Integer> header) {
        List<BankStatementEntry> out = new ArrayList<>();
        BankStatementEntry last = null;
        BigDecimal prevBalance = null;
        LocalDate pendingDate = null;
        String pendingPrefix = null;
        boolean afterHeader = false;

        for (String line : lines) {
            if (line.isEmpty()) {
                continue;
            }
            Matcher opening = OPENING_BALANCE.matcher(line);
            if (opening.find()) {
                prevBalance = parseMoneyValue(opening.group(1));
                continue;
            }
            Map<Col, Integer> h = detectHeader(line);
            if (h != null) {
                header = h;
                afterHeader = true;
                last = null;
                continue;
            }
            if (!afterHeader) {
                continue;
            }
            if (PAGE_LINE.matcher(line).matches() || SKIP_ROW.matcher(line).find()) {
                continue;
            }

            String candidate = line;
            // optional leading row number
            Matcher rn = Pattern.compile("^(\\d{1,4})\\s+(?=\\d{1,2}[/.\\-]\\d{1,2}[/.\\-]\\d{2,4}|\\d{4}-\\d{2}-\\d{2}|\\d{1,2}[ \\-]" + MONTHS + ")")
                    .matcher(candidate);
            if (rn.find()) {
                candidate = candidate.substring(rn.end()).trim();
            }
            Matcher dm = LEADING_DATE.matcher(candidate);
            LocalDate date = null;
            String rest = null;
            if (dm.find()) {
                date = parseDate(dm.group(1));
                if (date != null) {
                    rest = candidate.substring(dm.end()).trim();
                    Matcher tm = LEADING_TIME.matcher(rest);
                    if (tm.find()) {
                        rest = rest.substring(tm.end()).trim();
                    }
                    // optional second (value) date column
                    Matcher second = LEADING_DATE.matcher(rest);
                    if (second.find() && parseDate(second.group(1)) != null) {
                        rest = rest.substring(second.end()).trim();
                        Matcher tm2 = LEADING_TIME.matcher(rest);
                        if (tm2.find()) {
                            rest = rest.substring(tm2.end()).trim();
                        }
                    }
                }
            }

            if (date == null || rest == null) {
                // continuation of a wrapped description
                if (pendingDate != null && !line.matches("(?i).*\\b(total|balance|statement|account|branch|date)\\b.*")) {
                    // amounts may be on this line: retry as pending row
                    date = pendingDate;
                    rest = (pendingPrefix + " " + line).trim();
                    pendingDate = null;
                    pendingPrefix = null;
                } else {
                    if (last != null && line.length() <= 120 && !SKIP_DESCRIPTION.matcher(line).find()
                            && !line.matches("(?i).*\\b(total|balance|statement|account|branch|date)\\b.*")) {
                        last.setDescription((last.getDescription() + " " + line).trim());
                    }
                    continue;
                }
            }

            List<Token> tokens = new ArrayList<>();
            Matcher mm = MONEY.matcher(rest);
            while (mm.find()) {
                tokens.add(new Token(mm));
            }
            if (tokens.isEmpty()) {
                pendingDate = date;
                pendingPrefix = rest;
                last = null;
                continue;
            }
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
            pendingDate = null;
            pendingPrefix = null;

            final Map<Col, Integer> hdr = header;
            List<Col> numericCols = new ArrayList<>();
            for (Col c : new Col[]{Col.DEBIT, Col.CREDIT, Col.AMOUNT, Col.BALANCE}) {
                if (hdr.containsKey(c)) {
                    numericCols.add(c);
                }
            }
            numericCols.sort((a, b) -> Integer.compare(hdr.get(a), hdr.get(b)));

            BigDecimal balance = null;
            Token amountToken = null;
            Boolean credit = null;
            List<Token> remaining = new ArrayList<>(block);
            if (numericCols.contains(Col.BALANCE) && !remaining.isEmpty()) {
                Token balTok = remaining.remove(remaining.size() - 1);
                balance = balTok.signedValue();
            }
            List<Col> amountCols = new ArrayList<>(numericCols);
            amountCols.remove(Col.BALANCE);

            if (amountCols.contains(Col.AMOUNT)) {
                if (!remaining.isEmpty()) {
                    amountToken = remaining.get(remaining.size() - 1);
                }
            } else if (amountCols.contains(Col.DEBIT) || amountCols.contains(Col.CREDIT)) {
                if (remaining.size() >= 2) {
                    // map in header order
                    List<Col> ordered = new ArrayList<>();
                    if (amountCols.contains(Col.DEBIT)) ordered.add(Col.DEBIT);
                    if (amountCols.contains(Col.CREDIT)) ordered.add(Col.CREDIT);
                    ordered.sort((a, b) -> Integer.compare(hdr.get(a), hdr.get(b)));
                    for (int k = 0; k < ordered.size() && k < remaining.size(); k++) {
                        Token t = remaining.get(k);
                        if (t.value.signum() == 0) {
                            continue;
                        }
                        if (ordered.get(k) == Col.CREDIT) {
                            amountToken = t;
                            credit = Boolean.TRUE;
                        } else {
                            amountToken = t;
                            credit = Boolean.FALSE;
                        }
                    }
                } else if (remaining.size() == 1) {
                    amountToken = remaining.get(0);
                }
            } else if (!remaining.isEmpty()) {
                amountToken = remaining.get(remaining.size() - 1);
            }
            if (amountToken == null || amountToken.value.signum() == 0) {
                last = null;
                continue;
            }
            BigDecimal amount = amountToken.value;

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

            // Text columns from the prefix
            String[] parts = prefix.isBlank() ? new String[0] : prefix.split("\\s+");
            List<String> textTokens = new ArrayList<>();
            for (String p : parts) {
                textTokens.add(p);
            }
            String admNo = "";
            String holder = "";
            String ref = "";
            String desc = "";

            if (header.containsKey(Col.ADM) && !textTokens.isEmpty()) {
                admNo = cleanAdm(textTokens.remove(0));
            }
            if (header.containsKey(Col.REF)) {
                int refIdx = -1;
                for (int i = 0; i < textTokens.size(); i++) {
                    String up = textTokens.get(i).toUpperCase(Locale.ROOT);
                    if (REF_TOKEN.matcher(up).matches()) {
                        refIdx = i;
                        break;
                    }
                }
                if (refIdx >= 0) {
                    ref = textTokens.remove(refIdx);
                } else if (!textTokens.isEmpty()) {
                    String lastTok = textTokens.get(textTokens.size() - 1);
                    if (lastTok.matches("\\d{4,}")) {
                        ref = textTokens.remove(textTokens.size() - 1);
                    }
                }
            }
            boolean hasNameCol = header.containsKey(Col.NAME);
            boolean hasDescCol = header.containsKey(Col.DESC);
            if (hasNameCol && hasDescCol && textTokens.size() >= 3) {
                int nameCount = Math.min(2, textTokens.size() - 1);
                holder = String.join(" ", textTokens.subList(0, nameCount));
                desc = String.join(" ", textTokens.subList(nameCount, textTokens.size()));
            } else if (hasNameCol && !textTokens.isEmpty()) {
                holder = String.join(" ", textTokens);
                desc = holder;
            } else if (!textTokens.isEmpty()) {
                desc = String.join(" ", textTokens);
            }
            if (ref.isBlank()) {
                ref = extractReference((desc + " " + holder).trim());
            }
            if (admNo.isBlank()) {
                admNo = extractAdmission((desc + " " + holder + " " + ref).trim());
            }
            String fullDesc = (desc + " " + holder + " " + ref).replaceAll("\\s+", " ").trim();
            if (fullDesc.isBlank()) {
                fullDesc = ref;
            }
            if (credit == null) {
                boolean debitWord = DEBIT_WORDS.matcher(fullDesc).find();
                boolean creditWord = CREDIT_WORDS.matcher(fullDesc).find();
                credit = !(debitWord && !creditWord);
            }

            BankStatementEntry e = new BankStatementEntry();
            e.setStatementDate(date);
            e.setAdmNo(admNo);
            e.setHolderName(holder);
            e.setReference(ref);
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

    private static String cleanAdm(String token) {
        String t = token == null ? "" : token.trim().replaceAll("[^A-Za-z0-9/\\-]", "");
        return t;
    }

    private static BigDecimal parseMoneyValue(String raw) {
        try {
            return new BigDecimal(raw.replace(",", "").trim());
        } catch (Exception e) {
            return null;
        }
    }

    /** Extracts an admission number from free text when there is no AdmNo column. */
    static String extractAdmission(String text) {
        if (text == null || text.isBlank()) {
            return "";
        }
        Matcher m = ADM_PATTERN.matcher(text);
        if (m.find()) {
            String v = m.group(1);
            if (v.matches(".*\\d.*")) {
                return v;
            }
        }
        m = REG_PATTERN.matcher(text);
        if (m.find()) {
            String v = m.group(1);
            if (v.matches(".*\\d.*")) {
                return v;
            }
        }
        m = FEES_ADM_PATTERN.matcher(text);
        if (m.find()) {
            return m.group(1);
        }
        m = SLASH_ADM_PATTERN.matcher(text);
        if (m.find()) {
            return m.group(1);
        }
        return "";
    }

    // ------------------------------------------------------------------
    // Generic date-line fallback
    // ------------------------------------------------------------------

    private List<BankStatementEntry> parseGeneric(String text) {
        List<BankStatementEntry> out = new ArrayList<>();
        BankStatementEntry last = null;
        BigDecimal prevBalance = null;

        LocalDate pendingDate = null;
        String pendingDesc = null;

        for (String raw : text.split("\\R")) {
            String line = normalizeLine(raw);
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
                Matcher tm = LEADING_TIME.matcher(rest);
                if (tm.find()) {
                    rest = rest.substring(tm.end()).trim();
                }
                Matcher second = LEADING_DATE.matcher(rest); // value date column
                if (second.find()) {
                    rest = rest.substring(second.end()).trim();
                }
                pendingDate = null;
                pendingDesc = null;
            } else if (pendingDate != null && isContinuation(line)) {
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
            e.setAdmNo(extractAdmission(description));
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
            this.value = new BigDecimal(m.group(3).replace(",", "").replace("\u00A0", "").replace(" ", ""));
            this.negative = !m.group(2).isEmpty() || !m.group(1).isEmpty();
            this.marker = m.group(5) == null ? null : m.group(5).toUpperCase(Locale.ROOT);
        }

        BigDecimal signedValue() {
            return (negative || "DR".equals(marker)) ? value.negate() : value;
        }
    }
}
