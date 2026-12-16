package com.schaccs.service.finance;

import com.schaccs.enums.AccountType;
import com.schaccs.model.finance.BankStatementEntry;
import com.schaccs.model.student.Student;
import com.schaccs.repository.PersistenceService;
import com.schaccs.service.audit.AuditService;
import com.schaccs.service.finance.BankStatementMatcher.Match;
import com.schaccs.service.finance.BankStatementMatcher.Status;
import com.schaccs.store.BankStatementStore;
import com.schaccs.util.RoleGuard;

import java.util.ArrayList;
import java.util.List;

/**
 * Mismatched / unallocated statement workflow. Imported credits whose
 * admission number is unknown (or cannot be matched) stay in the statement
 * store with matchingStatus UNMATCHED; staff can assign them to a student,
 * re-run matching after importing new students, or ignore them with a reason.
 */
public class BankStatementAllocationService {

    public record MismatchRow(BankStatementEntry entry, Match match, String reason) {
    }

    private final BankStatementMatcher matcher = new BankStatementMatcher();
    private final AuditService auditService = new AuditService();

    /** All money-in statement entries that still have no student allocated. */
    public List<MismatchRow> mismatchedEntries() {
        List<MismatchRow> rows = new ArrayList<>();
        for (BankStatementEntry e : BankStatementStore.getInstance().getEntries()) {
            if (!e.isCredit() || e.isIgnored() || e.isAllocated()) {
                continue;
            }
            Match m = matcher.match(e);
            boolean resolved = m.student != null
                    && (m.status == Status.READY || m.status == Status.NAME_MATCH
                        || m.status == Status.ALREADY_RECEIPTED
                        || m.status == Status.POSSIBLE_DUPLICATE);
            if (!resolved) {
                String reason = m.note == null || m.note.isBlank()
                        ? m.status.label() : m.note;
                rows.add(new MismatchRow(e, m, reason));
            }
        }
        return rows;
    }

    public int countMismatched() {
        return mismatchedEntries().size();
    }

    /**
     * Manually allocates an unmatched statement entry to a student.
     * Finance-admin role required; persisted and audited.
     */
    public void assignToStudent(BankStatementEntry entry, Student student, String note) {
        RoleGuard.requireFinanceAdmin();
        if (entry == null) {
            throw new IllegalArgumentException("Select a statement entry to allocate.");
        }
        if (student == null || student.isDeleted()) {
            throw new IllegalArgumentException("Select a student to allocate this entry to.");
        }
        entry.setMatchedStudentId(student.getId());
        entry.setMatchingStatus(BankStatementEntry.ALLOCATED);
        entry.setResolutionNote(note == null || note.isBlank()
                ? "Manually assigned to " + student.getAdmissionNumber() : note.trim());
        PersistenceService.getInstance().saveAll();
        auditService.log("STATEMENT_ENTRY_ALLOCATED", "BankStatementEntry", entry.getId(),
                "{\"admNo\":\"" + safe(entry.getAdmNo()) + "\",\"student\":\""
                        + safe(student.getAdmissionNumber()) + "\",\"amount\":" + entry.getCredit()
                        + ",\"reference\":\"" + safe(entry.getReference()) + "\"}");
    }

    /** Marks a statement entry as ignored (not a fee payment) with a reason. */
    public void ignore(BankStatementEntry entry, String reason) {
        RoleGuard.requireFinanceAdmin();
        if (entry == null) {
            throw new IllegalArgumentException("Select a statement entry to ignore.");
        }
        if (reason == null || reason.isBlank()) {
            throw new IllegalArgumentException("A reason is required to ignore a statement entry.");
        }
        entry.setMatchingStatus(BankStatementEntry.IGNORED);
        entry.setResolutionNote(reason.trim());
        PersistenceService.getInstance().saveAll();
        auditService.log("STATEMENT_ENTRY_IGNORED", "BankStatementEntry", entry.getId(),
                "{\"admNo\":\"" + safe(entry.getAdmNo()) + "\",\"amount\":" + entry.getCredit()
                        + ",\"reason\":\"" + reason.trim().replace("\"", "'") + "\"}");
    }

    /** Marks an entry allocated once a receipt has been generated for a student. */
    public void markReceipted(BankStatementEntry entry, Student student) {
        if (entry == null) {
            return;
        }
        if (student != null) {
            entry.setMatchedStudentId(student.getId());
        }
        entry.setMatchingStatus(BankStatementEntry.ALLOCATED);
        if (entry.getResolutionNote() == null || entry.getResolutionNote().isBlank()) {
            entry.setResolutionNote("Receipt generated");
        }
        PersistenceService.getInstance().saveAll();
    }

    /**
     * Re-runs admission-number matching on all UNMATCHED entries (for example
     * after importing new students). Entries whose admission number now exists
     * become ALLOCATED and are returned.
     */
    public List<BankStatementEntry> recheckUnmatched() {
        RoleGuard.requireFinanceAdmin();
        List<BankStatementEntry> resolved = new ArrayList<>();
        for (BankStatementEntry e : BankStatementStore.getInstance().getEntries()) {
            if (!e.isCredit() || e.isIgnored() || e.isAllocated()) {
                continue;
            }
            Match m = matcher.match(e);
            boolean matched = m.student != null
                    && (m.status == Status.READY || m.status == Status.NAME_MATCH);
            if (matched) {
                e.setMatchedStudentId(m.student.getId());
                e.setMatchingStatus(BankStatementEntry.ALLOCATED);
                e.setResolutionNote("Auto-matched on re-check: " + m.student.getAdmissionNumber());
                resolved.add(e);
            }
        }
        if (!resolved.isEmpty()) {
            PersistenceService.getInstance().saveAll();
            auditService.log("STATEMENT_ENTRIES_RECHECKED", "BankStatementEntry", "ALL",
                    "{\"resolved\":" + resolved.size() + "}");
        }
        return resolved;
    }

    /**
     * True when the entry may be receipted: either allocated manually, or the
     * matcher found a student and the entry is not ignored.
     */
    public boolean canGenerateReceipt(BankStatementEntry entry) {
        if (entry == null || entry.isIgnored() || !entry.isCredit()) {
            return false;
        }
        if (entry.isAllocated()) {
            return entry.getMatchedStudentId() != null;
        }
        Match m = matcher.match(entry);
        return m.student != null && (m.status == Status.READY || m.status == Status.NAME_MATCH);
    }

    private static String safe(String v) {
        return v == null ? "" : v.replace("\\", "\\\\").replace("\"", "'");
    }
}
