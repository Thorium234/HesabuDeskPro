package com.schaccs.ui.banking;

import com.schaccs.model.finance.BankReconciliation;
import com.schaccs.model.finance.BankStatementEntry;

import java.math.BigDecimal;

/**
 * Pure presentation-state helpers for the Bank Reconciliation screen so chip
 * labels and tones can be unit-tested without launching JavaFX.
 */
public final class ReconciliationUiLogic {

    private ReconciliationUiLogic() {
    }

    public enum ChipTone { SUCCESS, WARNING, DANGER, INFO, NEUTRAL }

    public record Chip(String label, ChipTone tone) {
    }

    public static Chip reconciliationChip(BankReconciliation rec) {
        if (rec == null) {
            return new Chip("Open", ChipTone.INFO);
        }
        if ("RECONCILED".equalsIgnoreCase(rec.getStatus())) {
            return new Chip("Finalized", ChipTone.SUCCESS);
        }
        BigDecimal diff = rec.getDifference();
        if (diff != null && diff.compareTo(BigDecimal.ZERO) != 0) {
            return new Chip("Discrepancy", ChipTone.WARNING);
        }
        return new Chip("Open", ChipTone.INFO);
    }

    public static Chip itemChip(BankReconciliation.ReconciliationItem item) {
        if (item == null) {
            return new Chip("Pending", ChipTone.NEUTRAL);
        }
        if (item.isCleared()) {
            return new Chip("Matched", ChipTone.SUCCESS);
        }
        if (item.getAmount() == null || item.getAmount().compareTo(BigDecimal.ZERO) <= 0
                || item.getType() == null || item.getType().isBlank()) {
            return new Chip("Discrepancy", ChipTone.DANGER);
        }
        return new Chip("Pending", ChipTone.WARNING);
    }

    public static Chip statementChip(BankStatementEntry entry) {
        if (entry == null) {
            return new Chip("Pending", ChipTone.NEUTRAL);
        }
        if (entry.isReconciled()) {
            return new Chip("Matched", ChipTone.SUCCESS);
        }
        BigDecimal debit = entry.getDebit() == null ? BigDecimal.ZERO : entry.getDebit();
        BigDecimal credit = entry.getCredit() == null ? BigDecimal.ZERO : entry.getCredit();
        if (debit.signum() <= 0 && credit.signum() <= 0) {
            return new Chip("Discrepancy", ChipTone.DANGER);
        }
        return new Chip("Pending", ChipTone.WARNING);
    }

    /** CSS class name for a tone (chip-success, chip-warning, ...). */
    public static String cssClass(ChipTone tone) {
        return switch (tone) {
            case SUCCESS -> "chip-success";
            case WARNING -> "chip-warning";
            case DANGER -> "chip-danger";
            case INFO -> "chip-info";
            case NEUTRAL -> "chip-neutral";
        };
    }
}
