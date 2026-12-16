package com.schaccs.service.finance;

import com.schaccs.accounting.DoubleEntryEngine;
import com.schaccs.config.AppConfig;
import com.schaccs.config.CurrencyConfig;
import com.schaccs.enums.AcademicTerm;
import com.schaccs.enums.AccountType;
import com.schaccs.enums.TransactionType;
import com.schaccs.model.finance.CapitationRecord;
import com.schaccs.model.finance.JournalEntry;
import com.schaccs.repository.PersistenceService;
import com.schaccs.service.audit.AuditService;
import com.schaccs.store.CapitationStore;
import com.schaccs.store.LedgerStore;
import com.schaccs.util.RoleGuard;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Government capitation tracking: expected amounts per academic year, term and
 * vote head, and received tranches that post a real double-entry journal
 * (Dr school bank account / Cr capitation income vote head).
 */
public class CapitationService {

    public enum Status { FULLY_RECEIVED, PARTIAL, NOT_RECEIVED, OVER }

    public record TermVoteheadKey(int year, AcademicTerm term, String voteheadCode) {}

    public record YearTotals(BigDecimal expected, BigDecimal received, BigDecimal variance,
                             BigDecimal receivedPercent) {}

    private final CapitationStore store;
    private final LedgerStore ledgerStore;
    private final DoubleEntryEngine engine;
    private final AuditService auditService;

    public CapitationService() {
        this(CapitationStore.getInstance(), LedgerStore.getInstance(), new DoubleEntryEngine(), new AuditService());
    }

    public CapitationService(CapitationStore store, LedgerStore ledgerStore,
                             DoubleEntryEngine engine, AuditService auditService) {
        this.store = store;
        this.ledgerStore = ledgerStore;
        this.engine = engine;
        this.auditService = auditService;
    }

    public List<CapitationRecord> records() {
        return store.getRecords();
    }

    public List<CapitationRecord> recordsForYear(int year) {
        return store.getRecords().stream()
                .filter(r -> r.getAcademicYear() == year)
                .sorted(Comparator.comparing((CapitationRecord r) -> r.getTerm() == null ? 0 : r.getTerm().ordinal())
                        .thenComparing(r -> r.getVoteheadName() == null ? "" : r.getVoteheadName()))
                .toList();
    }

    public Optional<CapitationRecord> find(int year, AcademicTerm term, String voteheadCode) {
        String code = normalizeCode(voteheadCode);
        return store.getRecords().stream()
                .filter(r -> r.getAcademicYear() == year && r.getTerm() == term
                        && normalizeCode(r.getVoteheadCode()).equalsIgnoreCase(code))
                .findFirst();
    }

    /** Creates or updates the expected capitation for a year, term and vote head. */
    public CapitationRecord setExpected(int year, AcademicTerm term, String voteheadCode,
                                        String voteheadName, BigDecimal expectedAmount, String notes) {
        RoleGuard.requireFinanceAdmin();
        if (year < 2000 || year > 2100) {
            throw new IllegalArgumentException("Enter a valid academic year.");
        }
        if (term == null) {
            throw new IllegalArgumentException("Select a term.");
        }
        String code = normalizeCode(voteheadCode);
        if (code.isBlank()) {
            throw new IllegalArgumentException("Select a capitation vote head.");
        }
        if (expectedAmount == null || expectedAmount.compareTo(BigDecimal.ZERO) < 0) {
            throw new IllegalArgumentException("Expected amount cannot be negative.");
        }
        CapitationRecord rec = find(year, term, code).orElse(null);
        boolean created = rec == null;
        if (created) {
            rec = new CapitationRecord();
            rec.setAcademicYear(year);
            rec.setTerm(term);
            rec.setVoteheadCode(code);
        }
        rec.setVoteheadName(voteheadName == null || voteheadName.isBlank() ? defaultVoteheadName(code) : voteheadName);
        rec.setExpectedAmount(CurrencyConfig.money(expectedAmount));
        if (notes != null) {
            rec.setNotes(notes);
        }
        if (created) {
            store.add(rec);
        }
        PersistenceService.getInstance().saveAll();
        auditService.log(created ? "CAPITATION_EXPECTED_CREATED" : "CAPITATION_EXPECTED_UPDATED",
                "CapitationRecord", rec.getId(),
                "{\"year\":" + year + ",\"term\":\"" + term.name()
                        + "\",\"votehead\":\"" + escape(code) + "\",\"expected\":" + rec.getExpectedAmount() + "}");
        return rec;
    }

    /**
     * Records a received capitation tranche against a record: posts a balanced
     * journal (Dr bank account / Cr capitation income vote head), increments the
     * received amount and persists + audits the movement.
     */
    public CapitationRecord recordTranche(CapitationRecord record, BigDecimal amount, LocalDate date,
                                          AccountType bankAccount, String reference, String notes) {
        RoleGuard.requireFinanceAdmin();
        if (record == null) {
            throw new IllegalArgumentException("Select a capitation record first.");
        }
        if (amount == null || amount.compareTo(BigDecimal.ZERO) <= 0) {
            throw new IllegalArgumentException("Received amount must be greater than zero.");
        }
        if (bankAccount == null || !isBankAccount(bankAccount)) {
            throw new IllegalArgumentException("Select the school bank account credited.");
        }
        LocalDate receivedDate = date != null ? date : LocalDate.now();
        String fyError = FinancialConstraintService.getInstance().checkFiscalYearOpen(receivedDate);
        if (fyError != null) {
            throw new IllegalStateException(fyError);
        }
        AccountType incomeAccount = capitationIncomeAccount(record.getVoteheadCode(), record.getVoteheadName());
        String ringError = FinancialConstraintService.getInstance().checkRingFencing(incomeAccount, bankAccount);
        if (ringError != null) {
            throw new IllegalStateException(ringError);
        }
        BigDecimal money = CurrencyConfig.money(amount);
        String ref = reference == null || reference.isBlank()
                ? "CAP-" + record.getAcademicYear() + "-" + (record.getTerm() != null ? record.getTerm().name() : "T")
                        + "-" + System.currentTimeMillis() % 100000
                : reference.trim();
        String narration = "Capitation received — " + record.getVoteheadName()
                + " (" + (record.getTerm() != null ? record.getTerm().getDisplayName() : "") + " "
                + record.getAcademicYear() + ")";

        JournalEntry journal = new JournalEntry();
        journal.setDate(receivedDate);
        journal.setReference(ref);
        journal.setNarration(narration);
        journal.addLine(bankAccount, "CAPITATION", money, CurrencyConfig.zero(), "Bank — " + narration);
        journal.addLine(incomeAccount, record.getVoteheadCode() == null ? "CAP" : record.getVoteheadCode(),
                CurrencyConfig.zero(), money, narration);
        engine.postJournal(journal, AppConfig.getInstance().getCurrentUser(),
                null, null, null, TransactionType.JOURNAL);

        record.setReceivedAmount(CurrencyConfig.money(record.getReceivedAmount().add(money)));
        record.setDateReceived(receivedDate);
        record.setBankAccountType(bankAccount.name());
        record.setReference(ref);
        if (notes != null && !notes.isBlank()) {
            record.setNotes(notes);
        }
        PersistenceService.getInstance().saveAll();
        auditService.log("CAPITATION_RECEIVED", "CapitationRecord", record.getId(),
                "{\"year\":" + record.getAcademicYear() + ",\"amount\":" + money
                        + ",\"bank\":\"" + bankAccount.name() + "\",\"reference\":\"" + escape(ref) + "\"}");
        return record;
    }

    public BigDecimal variance(CapitationRecord record) {
        if (record == null) {
            return CurrencyConfig.zero();
        }
        return CurrencyConfig.money(record.getExpectedAmount().subtract(record.getReceivedAmount()));
    }

    public BigDecimal variancePercent(CapitationRecord record) {
        if (record == null || record.getExpectedAmount() == null
                || record.getExpectedAmount().compareTo(BigDecimal.ZERO) == 0) {
            return CurrencyConfig.zero();
        }
        return record.getReceivedAmount().multiply(BigDecimal.valueOf(100))
                .divide(record.getExpectedAmount(), 2, RoundingMode.HALF_UP);
    }

    public Status status(CapitationRecord record) {
        if (record == null) {
            return Status.NOT_RECEIVED;
        }
        BigDecimal expected = record.getExpectedAmount() == null ? CurrencyConfig.zero() : record.getExpectedAmount();
        BigDecimal received = record.getReceivedAmount() == null ? CurrencyConfig.zero() : record.getReceivedAmount();
        if (received.signum() <= 0) {
            return Status.NOT_RECEIVED;
        }
        if (expected.signum() > 0 && received.compareTo(expected) > 0) {
            return Status.OVER;
        }
        if (received.compareTo(expected) >= 0 && expected.signum() > 0) {
            return Status.FULLY_RECEIVED;
        }
        return Status.PARTIAL;
    }

    public static String statusLabel(Status status) {
        if (status == null) return "Not Received";
        return switch (status) {
            case FULLY_RECEIVED -> "Fully Received";
            case PARTIAL -> "Partial";
            case NOT_RECEIVED -> "Not Received";
            case OVER -> "Over";
        };
    }

    public static String statusCssClass(Status status) {
        if (status == null) return "chip-neutral";
        return switch (status) {
            case FULLY_RECEIVED -> "chip-success";
            case PARTIAL -> "chip-warning";
            case NOT_RECEIVED -> "chip-danger";
            case OVER -> "chip-info";
        };
    }

    public YearTotals totalsForYear(int year) {
        BigDecimal expected = CurrencyConfig.zero();
        BigDecimal received = CurrencyConfig.zero();
        for (CapitationRecord r : recordsForYear(year)) {
            expected = expected.add(r.getExpectedAmount());
            received = received.add(r.getReceivedAmount());
        }
        expected = CurrencyConfig.money(expected);
        received = CurrencyConfig.money(received);
        BigDecimal pct = expected.signum() > 0
                ? received.multiply(BigDecimal.valueOf(100)).divide(expected, 2, RoundingMode.HALF_UP)
                : CurrencyConfig.money(BigDecimal.ZERO);
        return new YearTotals(expected, received, CurrencyConfig.money(expected.subtract(received)), pct);
    }

    /** Expected amount suggestion from enrolment and the per-learner rate. */
    public static BigDecimal suggestExpected(int enrolment, BigDecimal ratePerLearner) {
        if (enrolment <= 0 || ratePerLearner == null || ratePerLearner.signum() < 0) {
            return CurrencyConfig.zero();
        }
        return CurrencyConfig.money(ratePerLearner.multiply(BigDecimal.valueOf(enrolment)));
    }

    /** Maps a capitation vote head to the ledger income account credited. */
    public static AccountType capitationIncomeAccount(String voteheadCode, String voteheadName) {
        String text = (normalizeCode(voteheadCode) + " " + (voteheadName == null ? "" : voteheadName))
                .toLowerCase();
        if (text.contains("tuition") || text.contains("tuit") || text.contains("fse")) {
            return AccountType.GOVT_CAPITATION_TUITION;
        }
        if (text.contains("infra") || text.contains("dev") || text.contains("construct")) {
            return AccountType.INFRASTRUCTURE_GRANT;
        }
        if (text.contains("oper") || text.contains("admin") || text.contains("maint")) {
            return AccountType.GOVT_CAPITATION_OPERATIONS;
        }
        return AccountType.GOVT_CAPITATION_TUITION;
    }

    public static boolean isBankAccount(AccountType type) {
        return type == AccountType.BANK_TUITION || type == AccountType.BANK_OPERATIONS
                || type == AccountType.BANK_INFRASTRUCTURE || type == AccountType.BANK_BOARDING
                || type == AccountType.CASH_AT_BANK;
    }

    /** Standard capitation vote heads offered in the UI. */
    public static Map<String, String> defaultVoteheads() {
        Map<String, String> map = new LinkedHashMap<>();
        map.put("CAP-TUITION", "Tuition");
        map.put("CAP-OPERATIONS", "Operations");
        map.put("CAP-INFRASTRUCTURE", "Infrastructure");
        return map;
    }

    private static String defaultVoteheadName(String code) {
        for (Map.Entry<String, String> e : defaultVoteheads().entrySet()) {
            if (e.getKey().equalsIgnoreCase(code)) {
                return e.getValue();
            }
        }
        return code;
    }

    private static String normalizeCode(String value) {
        return value == null ? "" : value.trim();
    }

    private static String escape(String value) {
        return value == null ? "" : value.replace("\\", "\\\\").replace("\"", "'");
    }
}
