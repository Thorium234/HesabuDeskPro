package com.schaccs.service;

import com.schaccs.model.finance.BankReconciliation;
import com.schaccs.model.finance.BankStatementEntry;
import com.schaccs.service.finance.BankReconciliationService;
import com.schaccs.ui.banking.ReconciliationUiLogic;
import com.schaccs.ui.banking.ReconciliationUiLogic.ChipTone;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.*;

class ReconciliationUiLogicTest {

    @Test
    @DisplayName("reconciliation chip shows Open / Discrepancy / Finalized")
    void reconciliationChip() {
        BankReconciliation rec = new BankReconciliation();
        rec.setStatementBalance(new BigDecimal("1000"));
        rec.setBookBalance(new BigDecimal("1000"));
        rec.calculate();
        var open = ReconciliationUiLogic.reconciliationChip(rec);
        assertEquals("Open", open.label());
        assertEquals(ChipTone.INFO, open.tone());

        rec.setStatementBalance(new BigDecimal("1200"));
        rec.calculate();
        var disc = ReconciliationUiLogic.reconciliationChip(rec);
        assertEquals("Discrepancy", disc.label());
        assertEquals(ChipTone.WARNING, disc.tone());
        assertEquals("chip-warning", ReconciliationUiLogic.cssClass(disc.tone()));

        rec.setStatus("RECONCILED");
        var done = ReconciliationUiLogic.reconciliationChip(rec);
        assertEquals("Finalized", done.label());
        assertEquals(ChipTone.SUCCESS, done.tone());
    }

    @Test
    @DisplayName("item chip shows Matched / Pending / Discrepancy")
    void itemChip() {
        BankReconciliation.ReconciliationItem item = new BankReconciliation.ReconciliationItem();
        item.setType("DEPOSIT");
        item.setAmount(new BigDecimal("500"));
        assertEquals("Pending", ReconciliationUiLogic.itemChip(item).label());

        item.setCleared(true);
        assertEquals("Matched", ReconciliationUiLogic.itemChip(item).label());
        assertEquals(ChipTone.SUCCESS, ReconciliationUiLogic.itemChip(item).tone());

        BankReconciliation.ReconciliationItem bad = new BankReconciliation.ReconciliationItem();
        bad.setType("DEPOSIT");
        bad.setAmount(BigDecimal.ZERO);
        assertEquals("Discrepancy", ReconciliationUiLogic.itemChip(bad).label());
        assertEquals(ChipTone.DANGER, ReconciliationUiLogic.itemChip(bad).tone());
    }

    @Test
    @DisplayName("statement chip shows Matched / Pending / Discrepancy")
    void statementChip() {
        BankStatementEntry entry = new BankStatementEntry();
        entry.setDebit(BigDecimal.ZERO);
        entry.setCredit(new BigDecimal("2500"));
        assertEquals("Pending", ReconciliationUiLogic.statementChip(entry).label());

        entry.setReconciled(true);
        assertEquals("Matched", ReconciliationUiLogic.statementChip(entry).label());

        BankStatementEntry zero = new BankStatementEntry();
        zero.setDebit(BigDecimal.ZERO);
        zero.setCredit(BigDecimal.ZERO);
        assertEquals("Discrepancy", ReconciliationUiLogic.statementChip(zero).label());
    }

    @Test
    @DisplayName("canFinalize requires an unlocked reconciliation with items and zero difference")
    void canFinalize() {
        BankReconciliationService service = new BankReconciliationService();
        BankReconciliation rec = new BankReconciliation();
        rec.setStatementBalance(new BigDecimal("1000"));
        rec.setBookBalance(new BigDecimal("1000"));
        rec.calculate();
        assertFalse(service.canFinalize(rec), "No items yet");

        BankReconciliation.ReconciliationItem item = new BankReconciliation.ReconciliationItem();
        item.setType("DEPOSIT");
        item.setAmount(new BigDecimal("500"));
        item.setCleared(true);
        rec.addItem(item);
        rec.calculate();
        assertTrue(service.canFinalize(rec));

        rec.setStatementBalance(new BigDecimal("1500"));
        rec.calculate();
        assertFalse(service.canFinalize(rec), "Non-zero difference cannot be finalized");

        rec.setStatus("RECONCILED");
        assertFalse(service.canFinalize(rec), "Finalized reconciliations are locked");
    }
}
