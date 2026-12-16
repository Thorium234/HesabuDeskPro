package com.schaccs.service.sms;

import com.schaccs.enums.AcademicTerm;
import com.schaccs.model.student.StudentBalance;
import com.schaccs.service.Services;
import com.schaccs.service.report.ReportService;
import com.schaccs.util.CurrencyUtil;
import com.schaccs.util.MailMergeEngine;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Automated group fee-reminder SMS builder. Uses the same defaulter selection
 * and message template as Fee Reminder -> Copy SMS Template, so the recipients
 * and message text match exactly, but produces ready-to-send rows directly for
 * the SMS gateway without copy/paste.
 */
public class SmsReminderService {

    /** Default reminder template, identical to FeeReminderView.copySmsTemplate. */
    public static final String DEFAULT_TEMPLATE =
            "Dear {Guardian_Name}, this is a reminder that KSh {Total_Due} in school fees for "
                    + "{Student_Name} ({Adm_No} - {Class}) remains unpaid. Kindly clear the balance "
                    + "to avoid disruption. Thank you.";

    public enum Scope {
        ENTIRE_SCHOOL("Entire School"),
        BY_FORM("By Form/Grade"),
        BY_STREAM("By Stream"),
        INDIVIDUAL("Individual Student");

        private final String label;

        Scope(String label) { this.label = label; }

        public String label() { return label; }

        public static Scope fromLabel(String label) {
            if (label == null) return ENTIRE_SCHOOL;
            for (Scope s : values()) {
                if (s.label.equalsIgnoreCase(label.trim())) {
                    return s;
                }
            }
            return ENTIRE_SCHOOL;
        }
    }

    /** Selection matching the Fee Reminder filters. */
    public record Selection(AcademicTerm term, Scope scope, String form, String stream, String search) {
        public static Selection of(AcademicTerm term, String scopeLabel, String form, String stream, String search) {
            return new Selection(term, Scope.fromLabel(scopeLabel), form, stream, search);
        }
    }

    public record Recipient(String studentId,
                            String admissionNumber,
                            String studentName,
                            String classLabel,
                            String rawPhone,
                            String phone,
                            String message,
                            BigDecimal balance,
                            boolean validPhone,
                            String status) {
        public boolean sendable() {
            return validPhone && "Ready".equals(status);
        }
    }

    public record LoadResult(List<Recipient> recipients,
                             int total,
                             int validPhones,
                             int invalidPhones,
                             BigDecimal totalOutstanding) {
    }

    private final ReportService reportService;

    public SmsReminderService() {
        this(Services.getInstance().report());
    }

    public SmsReminderService(ReportService reportService) {
        this.reportService = reportService;
    }

    /**
     * Applies the Fee Reminder form/stream/individual filters to a defaulter
     * list. Shared with FeeReminderView so both screens always show the same
     * recipients.
     */
    public static List<StudentBalance> filterBalances(List<StudentBalance> all, Selection selection) {
        if (all == null) {
            return new ArrayList<>();
        }
        Selection sel = selection == null ? new Selection(null, Scope.ENTIRE_SCHOOL, null, null, null) : selection;
        List<StudentBalance> filtered = new ArrayList<>(all);
        switch (sel.scope() == null ? Scope.ENTIRE_SCHOOL : sel.scope()) {
            case INDIVIDUAL -> {
                String q = sel.search();
                if (q != null && !q.isBlank()) {
                    String query = q.trim().toLowerCase();
                    filtered = filtered.stream()
                            .filter(b -> safe(b.getAdmissionNumber()).toLowerCase().contains(query)
                                    || safe(b.getStudentName()).toLowerCase().contains(query))
                            .collect(Collectors.toList());
                }
            }
            case BY_FORM -> {
                String form = sel.form();
                if (form != null && !form.isBlank()) {
                    filtered = filtered.stream()
                            .filter(b -> matchesForm(b, form))
                            .collect(Collectors.toList());
                }
            }
            case BY_STREAM -> {
                String form = sel.form();
                String stream = sel.stream();
                if (form != null && !form.isBlank()) {
                    filtered = filtered.stream().filter(b -> matchesForm(b, form)).collect(Collectors.toList());
                }
                if (stream != null && !stream.isBlank()) {
                    filtered = filtered.stream()
                            .filter(b -> b.getStream() != null
                                    ? b.getStream().equalsIgnoreCase(stream)
                                    : b.getClassLabel() != null && b.getClassLabel().endsWith(" " + stream))
                            .collect(Collectors.toList());
                }
            }
            default -> {
                // Entire school: no further filtering
            }
        }
        return filtered;
    }

    private static boolean matchesForm(StudentBalance b, String form) {
        if (b.getFormClass() != null) {
            return b.getFormClass().equalsIgnoreCase(form);
        }
        return b.getClassLabel() != null
                && (b.getClassLabel().equalsIgnoreCase(form)
                    || b.getClassLabel().toLowerCase().startsWith(form.toLowerCase() + " "));
    }

    /** Defaulters for the selection using the same term-scoped query as Fee Reminder. */
    public List<StudentBalance> defaulters(Selection selection) {
        Selection sel = selection == null ? new Selection(null, Scope.ENTIRE_SCHOOL, null, null, null) : selection;
        List<StudentBalance> all = reportService.defaulters(sel.term(), null);
        return filterBalances(all, sel);
    }

    /** Builds recipients and messages for the selection and template. */
    public LoadResult loadRecipients(Selection selection, String template) {
        String tpl = template == null || template.isBlank() ? DEFAULT_TEMPLATE : template;
        List<StudentBalance> balances = defaulters(selection);
        List<Recipient> recipients = new ArrayList<>();
        int valid = 0;
        int invalid = 0;
        BigDecimal outstanding = BigDecimal.ZERO;
        for (StudentBalance b : balances) {
            Map<String, String> fields = MailMergeEngine.resolveFields(b);
            String raw = fields.get("Student_Phone");
            if (raw == null) {
                raw = "";
            }
            String rawTrimmed = raw.trim();
            String normalized = SmsParser.normalizeKenyan(rawTrimmed);
            String message = MailMergeEngine.merge(tpl, fields);
            boolean validPhone = normalized != null;
            String status;
            if (rawTrimmed.isEmpty()) {
                status = "NO-PHONE";
                validPhone = false;
            } else if (normalized == null) {
                status = "Invalid number";
                validPhone = false;
            } else {
                status = "Ready";
            }
            if (validPhone) {
                valid++;
            } else {
                invalid++;
            }
            if (b.getBalance() != null) {
                outstanding = outstanding.add(b.getBalance());
            }
            recipients.add(new Recipient(b.getStudentId(), b.getAdmissionNumber(), b.getStudentName(),
                    b.getClassLabel(), rawTrimmed, normalized == null ? rawTrimmed : normalized, message,
                    b.getBalance(), validPhone, status));
        }
        return new LoadResult(recipients, recipients.size(), valid, invalid, outstanding);
    }

    /** Recipients formatted like the copied template (used for tests/preview). */
    public static String toCopyTemplateText(List<Recipient> recipients) {
        StringBuilder sb = new StringBuilder();
        sb.append("FEE REMINDER BULK SMS\n");
        sb.append("=====================\n\n");
        for (Recipient r : recipients) {
            String phone = r.rawPhone() == null || r.rawPhone().isBlank() ? "NO-PHONE" : r.rawPhone();
            sb.append("To: ").append(phone).append("\n");
            sb.append(r.message());
            sb.append("\n\n");
        }
        return sb.toString();
    }

    public static String formatOutstanding(BigDecimal amount) {
        return CurrencyUtil.formatPlain(amount == null ? BigDecimal.ZERO : amount);
    }

    private static String safe(String value) {
        return value == null ? "" : value;
    }
}
