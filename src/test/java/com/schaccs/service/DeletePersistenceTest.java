package com.schaccs.service;

import com.schaccs.config.CurrencyConfig;
import com.schaccs.enums.AcademicTerm;
import com.schaccs.enums.AccountType;
import com.schaccs.enums.BoardingStatus;
import com.schaccs.model.fee.FeeStructure;
import com.schaccs.model.fee.FeeStructureItem;
import com.schaccs.model.fee.StudentCategory;
import com.schaccs.model.finance.Votehead;
import com.schaccs.model.procurement.Supplier;
import com.schaccs.repository.PersistenceService;
import com.schaccs.store.FeeStructureStore;
import com.schaccs.store.ProcurementStore;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Deletions made in the UI must survive a restart. The save path is
 * upsert-only, so {@link PersistenceService#saveAll()} also prunes rows that no
 * longer exist in the in-memory stores.
 */
class DeletePersistenceTest {

    @BeforeEach
    void setUp() {
        PersistenceService.getInstance().clearAll();
    }

    @AfterEach
    void tearDown() {
        PersistenceService.getInstance().clearAll();
    }

    @Test
    void deletedFeeStructureAndVoteheadDoNotReappearAfterReload() {
        FeeStructureStore store = FeeStructureStore.getInstance();
        Votehead votehead = new Votehead("TUITION", "Tuition", AccountType.SCHOOL_FUND, 1);
        store.addVotehead(votehead);

        FeeStructure structure = new FeeStructure(2026, "Form 1",
                BoardingStatus.DAY, "Test Structure");
        structure.addItem(new FeeStructureItem("TUITION", "Tuition", AcademicTerm.TERM_1,
                BoardingStatus.DAY, CurrencyConfig.money("1000")));
        store.addStructure(structure);

        PersistenceService.getInstance().saveAll();
        assertFalse(store.getStructures().isEmpty());

        store.getStructures().remove(structure);
        store.removeVotehead(votehead);
        PersistenceService.getInstance().saveAll();

        // Simulates an application restart: clear the in-memory snapshot and
        // rebuild it from disk.
        PersistenceService.getInstance().loadAll();

        assertTrue(store.getStructures().isEmpty(),
                "Deleted fee structure must not be resurrected from the database");
        assertTrue(store.getVoteheads().isEmpty(),
                "Deleted votehead must not be resurrected from the database");
    }

    @Test
    void numericCategoryIdSurvivesTheDeletionScan() {
        FeeStructureStore store = FeeStructureStore.getInstance();
        store.addCategory(new StudentCategory(7, "Sponsored"));

        PersistenceService.getInstance().saveAll();
        PersistenceService.getInstance().loadAll();

        assertTrue(store.getCategories().stream()
                        .anyMatch(c -> c.getId() == 7 && "Sponsored".equals(c.getName())),
                "Numeric student-category ids must not be pruned by a type mismatch");
    }

    @Test
    void deletedSupplierDoesNotReappearAfterReload() {
        ProcurementStore store = ProcurementStore.getInstance();
        Supplier supplier = new Supplier();
        supplier.setSupplierNumber("SUP-001");
        supplier.setBusinessName("Deleted Supplier Ltd");
        supplier.setCreatedAt(LocalDateTime.now());
        store.addSupplier(supplier);

        PersistenceService.getInstance().saveAll();
        assertTrue(store.getSuppliers().stream()
                .anyMatch(s -> "Deleted Supplier Ltd".equals(s.getBusinessName())));

        store.removeSupplier(supplier);
        PersistenceService.getInstance().saveAll();
        PersistenceService.getInstance().loadAll();

        assertTrue(store.getSuppliers().isEmpty(),
                "Deleted supplier must not be resurrected from the database");
    }
}
