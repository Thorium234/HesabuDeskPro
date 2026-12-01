package com.schaccs.service.finance;

import com.schaccs.model.finance.BankStatementEntry;
import com.schaccs.model.receipt.Receipt;
import com.schaccs.model.student.Student;
import com.schaccs.store.ReceiptStore;
import com.schaccs.store.StudentStore;

import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Matches imported bank-statement credits to students and to receipts that already
 * exist, using regular expressions over the narration and reference:
 * admission number (e.g. 2026/001, written with or without separators), a receipt
 * number quoted on the slip, the bank reference, and finally the student's full name.
 */
public final class BankStatementMatcher {

    public enum Status {
        READY("Ready"),
        NAME_MATCH("Name match - verify"),
        AMBIGUOUS("Several students match"),
        NO_MATCH("No student found"),
        ALREADY_RECEIPTED("Already receipted"),
        POSSIBLE_DUPLICATE("Possible duplicate"),
        RECEIPTED("Receipt generated"),
        FAILED("Failed");

        private final String label;

        Status(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }
    }

    public static final class Match {
        public final BankStatementEntry entry;
        public Student student;
        public Status status;
        public String note = "";
        public String receiptNumber = "";

        Match(BankStatementEntry entry) {
            this.entry = entry;
        }

        public boolean canReceipt() {
            return student != null && (status == Status.READY || status == Status.NAME_MATCH);
        }
    }

    private static final Pattern RECEIPT_NO = Pattern.compile(
            "(?i)\\b(?:rcpt|receipt|rct)\\s*(?:no\\.?|number|#)?[\\s#:.\\-]*(\\d{1,10})\\b");

    private static final DateTimeFormatter DATE = DateTimeFormatter.ISO_LOCAL_DATE;

    private final List<Student> students = new ArrayList<>();
    private final List<Pattern> admissionPatterns = new ArrayList<>();

    public BankStatementMatcher() {
        for (Student s : StudentStore.getInstance().getStudents()) {
            if (s.isDeleted() || s.getAdmissionNumber() == null || s.getAdmissionNumber().isBlank()) {
                continue;
            }
            students.add(s);
            admissionPatterns.add(admissionPattern(s.getAdmissionNumber()));
        }
    }

    /** Admission number as a regex that tolerates spaces, slashes, dashes or none between its parts. */
    static Pattern admissionPattern(String admission) {
        String[] parts = admission.trim().split("[^A-Za-z0-9]+");
        StringBuilder sb = new StringBuilder("(?<![A-Za-z0-9])");
        boolean first = true;
        for (String p : parts) {
            if (p.isEmpty()) {
                continue;
            }
            if (!first) {
                sb.append("[\\s/\\-_.]*");
            }
            sb.append(Pattern.quote(p));
            first = false;
        }
        sb.append("(?![A-Za-z0-9])");
        return Pattern.compile(sb.toString(), Pattern.CASE_INSENSITIVE);
    }

    /** Matches every money-in line of the statement. */
    public List<Match> matchAll(List<BankStatementEntry> entries) {
        List<Match> out = new ArrayList<>();
        for (BankStatementEntry e : entries) {
            if (e.isCredit()) {
                out.add(match(e));
            }
        }
        return out;
    }

    public Match match(BankStatementEntry entry) {
        Match m = new Match(entry);
        String text = ((entry.getDescription() == null ? "" : entry.getDescription()) + " "
                + (entry.getReference() == null ? "" : entry.getReference())).trim();

        Optional<Receipt> existing = findExistingReceipt(entry, text);
        if (existing.isPresent()) {
            Receipt r = existing.get();
            m.status = Status.ALREADY_RECEIPTED;
            m.receiptNumber = r.getReceiptNumberDisplay();
            m.note = "Receipt " + r.getReceiptNumberDisplay() + " already exists for "
                    + r.getAdmissionNumber();
            return m;
        }

        List<Student> hits = new ArrayList<>();
        for (int i = 0; i < students.size(); i++) {
            if (admissionPatterns.get(i).matcher(text).find()) {
                hits.add(students.get(i));
            }
        }
        String upperText = text.toUpperCase(Locale.ROOT);
        // a very short admission number (e.g. "3" in "Term 3") counts only when the name is on the line too
        hits.removeIf(s -> alnumLength(s.getAdmissionNumber()) < 3 && nameOverlap(s.getName(), upperText) < 2);
        if (hits.size() > 1) {
            List<Student> confirmed = new ArrayList<>();
            for (Student s : hits) {
                if (nameOverlap(s.getName(), upperText) >= 2) {
                    confirmed.add(s);
                }
            }
            if (confirmed.size() == 1) {
                hits = confirmed;
            }
        }
        if (hits.size() > 1) {
            // otherwise the longest (most specific) admission number wins if it is unique
            int longest = 0;
            for (Student s : hits) {
                longest = Math.max(longest, alnumLength(s.getAdmissionNumber()));
            }
            List<Student> best = new ArrayList<>();
            for (Student s : hits) {
                if (alnumLength(s.getAdmissionNumber()) == longest) {
                    best.add(s);
                }
            }
            if (best.size() == 1 && longest >= 3) {
                hits = best;
            }
        }
        if (hits.size() == 1) {
            m.student = hits.get(0);
            applyDuplicateCheck(m);
            if (m.status == Status.READY) {
                // safety: the statement carries a different student's name than the admission number says
                for (Student s : students) {
                    if (s != m.student && nameOverlap(s.getName(), upperText) >= 2
                            && nameOverlap(m.student.getName(), upperText) < 2) {
                        m.status = Status.NAME_MATCH;
                        m.note = "Admission no. is " + m.student.getName() + " but the statement names "
                                + s.getName() + "; verify";
                        break;
                    }
                }
            }
            return m;
        }
        if (hits.size() > 1) {
            m.status = Status.AMBIGUOUS;
            m.note = "Matches " + hits.size() + " admission numbers; type the right one";
            return m;
        }

        List<Student> byName = new ArrayList<>();
        for (Student s : students) {
            if (nameOverlap(s.getName(), upperText) >= 2) {
                byName.add(s);
            }
        }
        if (byName.size() == 1) {
            m.student = byName.get(0);
            applyDuplicateCheck(m);
            if (m.status == Status.READY) {
                m.status = Status.NAME_MATCH;
                m.note = "Matched by name only; confirm before receipting";
            }
            return m;
        }
        m.status = Status.NO_MATCH;
        m.note = "Type the admission number to match";
        return m;
    }

    /** Re-matches a row after the bursar typed an admission number. */
    public Match matchWithAdmission(BankStatementEntry entry, String admission) {
        Match m = new Match(entry);
        String adm = admission == null ? "" : admission.trim();
        Optional<Student> found = adm.isEmpty() ? Optional.empty()
                : StudentStore.getInstance().findByAdmissionNumber(adm);
        if (found.isEmpty() || found.get().isDeleted()) {
            m.status = Status.NO_MATCH;
            m.note = "No student with admission number " + adm;
            return m;
        }
        m.student = found.get();
        applyDuplicateCheck(m);
        return m;
    }

    private void applyDuplicateCheck(Match m) {
        m.status = Status.READY;
        BankStatementEntry e = m.entry;
        for (Receipt r : ReceiptStore.getInstance().getReceipts()) {
            if (r.isReversed() || !m.student.getId().equals(r.getStudentId())) {
                continue;
            }
            if (r.getDate() != null && r.getDate().equals(e.getStatementDate())
                    && r.getAmount() != null && r.getAmount().compareTo(e.getCredit()) == 0) {
                m.status = Status.POSSIBLE_DUPLICATE;
                m.receiptNumber = r.getReceiptNumberDisplay();
                m.note = "Receipt " + r.getReceiptNumberDisplay() + " has the same student, date and amount";
                return;
            }
        }
    }

    private Optional<Receipt> findExistingReceipt(BankStatementEntry e, String text) {
        Matcher rn = RECEIPT_NO.matcher(text);
        while (rn.find()) {
            try {
                Optional<Receipt> r = ReceiptStore.getInstance().findByNumber(Long.parseLong(rn.group(1)));
                if (r.isPresent() && !r.get().isReversed()) {
                    return r;
                }
            } catch (NumberFormatException ignored) {
                // not a usable number
            }
        }
        String ref = e.getReference();
        if (ref != null && !ref.isBlank()) {
            for (Receipt r : ReceiptStore.getInstance().getReceipts()) {
                if (!r.isReversed() && r.getBankReference() != null
                        && r.getBankReference().trim().equalsIgnoreCase(ref.trim())) {
                    return Optional.of(r);
                }
            }
        }
        return Optional.empty();
    }

    private static int alnumLength(String value) {
        return value == null ? 0 : value.replaceAll("[^A-Za-z0-9]", "").length();
    }

    /** Number of the student's name parts that appear as whole words on the statement line. */
    private static int nameOverlap(String name, String upperText) {
        if (name == null) {
            return 0;
        }
        int count = 0;
        for (String part : name.trim().toUpperCase(Locale.ROOT).split("\\s+")) {
            if (part.length() >= 2 && Pattern.compile("(?<![A-Z0-9])" + Pattern.quote(part) + "(?![A-Z0-9])")
                    .matcher(upperText).find()) {
                count++;
            }
        }
        return count;
    }

    private static boolean nameInText(String name, String upperText) {
        if (name == null) {
            return false;
        }
        String[] parts = name.trim().toUpperCase(Locale.ROOT).split("\\s+");
        if (parts.length < 2) {
            return false;
        }
        for (String p : parts) {
            if (p.length() < 2 || !Pattern.compile("(?<![A-Z0-9])" + Pattern.quote(p) + "(?![A-Z0-9])")
                    .matcher(upperText).find()) {
                return false;
            }
        }
        return true;
    }

    /** Reference stored on the receipt; the bank's own reference when present. */
    public static String receiptReference(BankStatementEntry e) {
        if (e.getReference() != null && !e.getReference().isBlank()) {
            return e.getReference().trim();
        }
        String date = e.getStatementDate() == null ? "NODATE" : e.getStatementDate().format(DATE).replace("-", "");
        return "STMT-" + date + "-" + e.getId().substring(0, 6).toUpperCase(Locale.ROOT);
    }
}
