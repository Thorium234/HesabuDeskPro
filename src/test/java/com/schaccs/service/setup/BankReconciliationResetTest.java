package com.schaccs.service.setup;

import com.schaccs.AuthenticatedTestSession;
import com.schaccs.config.AppConfig;
import com.schaccs.config.CurrencyConfig;
import com.schaccs.enums.AccountType;
import com.schaccs.enums.UserRole;
import com.schaccs.model.finance.BankReconciliation;
import com.schaccs.model.finance.BankStatementEntry;
import com.schaccs.model.finance.StatementImport;
import com.schaccs.repository.Database;
import com.schaccs.repository.PersistenceService;
import com.schaccs.service.finance.BankReconciliationService;
import com.schaccs.service.finance.BankStatementImportService;
import com.schaccs.store.BankReconciliationStore;
import com.schaccs.store.BankStatementStore;
import com.schaccs.store.LedgerStore;
import com.schaccs.store.StatementImportStore;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.ResultSet;
import java.sql.Statement;
import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Dedicated purge test for bank reconciliation data: reconciliations, items,
 * imported statement entries (active + archived history) and statement file
 * imports (SHA-256 fingerprints) must all be wiped from SQLite and from every
 * in-memory store by SystemResetService.reset(), and the same statement file
 * must be importable again afterwards.
 */
class BankReconciliationResetTest {

    @TempDir
    Path tempDir;

    private AuthenticatedTestSession session;

    @BeforeEach
    void setUp() {
        session = AuthenticatedTestSession.as("Test Bursar", UserRole.BURSAR);
        PersistenceService.getInstance().clearAll();
        BankReconciliationStore.getInstance().clear();
        BankStatementStore.getInstance().clear();
        StatementImportStore.getInstance().clear();
        LedgerStore.getInstance().clear();
        AppConfig.getInstance().getSchoolProfile().setAcademicYear(2026);
    }

    @AfterEach
    void tearDown() {
        try {
            session.close();
        } catch (Exception ignored) {
            // already closed by the test
        }
        PersistenceService.getInstance().clearAll();
        BankReconciliationStore.getInstance().clear();
        BankStatementStore.getInstance().clear();
        StatementImportStore.getInstance().clear();
        LedgerStore.getInstance().clear();
        Database.getInstance().close();
    }

    private Path statementFile() throws Exception {
        Path file = tempDir.resolve("postbank-reset-test.csv");
        Files.write(file, List.of(
                "Date,Narration,Reference,Withdrawal,Deposit,Balance",
                "16/02/2026,Fees 4617 GODGIVER WEKESA,PBK26021610450,,2000.00,127400.00",
                "17/02/2026,Fees 4620 GRIFFIN NDIWA,PBK26021710464,,2000.00,131400.00"));
        return file;
    }

    @Test
    @DisplayName("System reset wipes bank reconciliation, statement entries, statement imports and allows re-import")
    void resetWipesBankReconciliationAndImports() throws Exception {
        Path file = statementFile();
        BankStatementImportService importService = new BankStatementImportService();
        String fileHash = BankStatementImportService.fileFingerprint(file);

        // 1. Import a real statement file (file fingerprint + active statement entries)
        var firstImport = importService.importChecked(file, AccountType.BANK_TUITION, "Test Bursar");
        assertTrue(firstImport.success(), firstImport.message());
        assertEquals(2, firstImport.entries().size());
        assertEquals(2, BankStatementStore.getInstance().activeEntries().size());

        // 2. Archived/history statement row (mismatched/unallocated + receipted flags)
        BankStatementEntry archived = new BankStatementEntry();
        archived.setStatementDate(LocalDate.of(2026, 2, 16));
        archived.setDescription("Fees 9999 UNKNOWN");
        archived.setReference("PBK-UNKNOWN-1");
        archived.setCredit(CurrencyConfig.money("2000"));
        archived.setAdmNo("9999");
        archived.setMatchingStatus(BankStatementEntry.IGNORED);
        archived.setArchived(true);
        BankStatementStore.getInstance().add(archived);
        assertEquals(1, BankStatementStore.getInstance().archivedEntries().size());

        // 3. Bank reconciliation with a manual item posted to the ledger
        BankReconciliationService reconService = new BankReconciliationService();
        BankReconciliation rec = reconService.createReconciliation(AccountType.BANK_TUITION,
                LocalDate.of(2026, 2, 28), CurrencyConfig.money("131400"), "reset test");
        BankReconciliation.ReconciliationItem item = new BankReconciliation.ReconciliationItem();
        item.setType("DEPOSIT");
        item.setReference("REC-RESET-1");
        item.setDescription("Fees deposit reset test");
        item.setAmount(CurrencyConfig.money("5000"));
        item.setPostedDate(LocalDate.of(2026, 2, 20));
        item.setSource("MANUAL");
        reconService.addItem(rec, item);
        assertTrue(item.isPosted());
        assertEquals(1, BankReconciliationStore.getInstance().getReconciliations().size());
        assertFalse(rec.getItems().isEmpty());
        assertFalse(LedgerStore.getInstance().getTransactions().isEmpty());

        // 4. Persist and verify the data exists in DB and stores before reset
        PersistenceService.getInstance().saveAll();
        assertTrue(count("bank_reconciliation") > 0);
        assertTrue(count("bank_reconciliation_items") > 0);
        assertEquals(3, count("bank_statement_entry"));
        assertEquals(1, count("statement_imports"));
        assertTrue(count("transactions") > 0);
        assertFalse(StatementImportStore.getInstance().getImports().isEmpty());
        assertEquals(1, StatementImportStore.getInstance().getImports().size());

        // Re-importing the same file is refused before reset
        var refused = importService.importChecked(file, AccountType.BANK_TUITION, "Test Bursar");
        assertFalse(refused.success());
        assertTrue(refused.duplicateFile(), refused.message());
        assertTrue(StatementImportStore.getInstance().findByHash(fileHash).isPresent());

        // Ensure an admin login exists to be preserved across reset
        try (Statement st = Database.getInstance().getConnection().createStatement()) {
            st.execute("DELETE FROM app_users");
            st.execute("INSERT INTO app_users (username, display_name, role, password_salt, password_hash, "
                    + "password_iterations, initial_admin) VALUES ('resetadmin', 'Reset Administrator', 'ADMIN', "
                    + "X'0102', X'0304', 100000, 1)");
        }

        // 5. Run the purge as Administrator
        try (AuthenticatedTestSession admin = AuthenticatedTestSession.as("Reset Administrator", UserRole.ADMIN)) {
            assertDoesNotThrow(SystemResetService::reset);
        }

        // 6. Database tables are empty
        assertEquals(0, count("bank_reconciliation"));
        assertEquals(0, count("bank_reconciliation_items"));
        assertEquals(0, count("bank_statement_entry"));
        assertEquals(0, count("statement_imports"));
        assertEquals(0, count("transactions"));
        assertEquals(0, count("ledger_entries"));

        // 7. In-memory stores are empty (active and archived)
        assertTrue(BankReconciliationStore.getInstance().getReconciliations().isEmpty());
        assertTrue(BankStatementStore.getInstance().getEntries().isEmpty());
        assertTrue(BankStatementStore.getInstance().activeEntries().isEmpty());
        assertTrue(BankStatementStore.getInstance().archivedEntries().isEmpty());
        assertTrue(StatementImportStore.getInstance().getImports().isEmpty());
        assertTrue(StatementImportStore.getInstance().findByHash(fileHash).isEmpty());
        assertTrue(LedgerStore.getInstance().getTransactions().isEmpty());
        assertTrue(LedgerStore.getInstance().getLedgerEntries().isEmpty());

        // 8. App remains usable: defaults seeded, fiscal year present, admin preserved
        assertTrue(count("accounts") > 0, "Default chart of accounts must be re-seeded");
        assertTrue(count("fiscal_years") > 0, "Current fiscal year must exist");
        assertEquals(1, count("app_users"), "Admin login must be preserved");

        // 9. The same statement file can be imported again after reset
        try (AuthenticatedTestSession bursar = AuthenticatedTestSession.as("Test Bursar", UserRole.BURSAR)) {
            var reimport = importService.importChecked(file, AccountType.BANK_TUITION, "Test Bursar");
            assertTrue(reimport.success(), "Same statement file must be importable after reset: " + reimport.message());
            assertFalse(reimport.duplicateFile());
            assertEquals(2, reimport.entries().size());
            assertEquals(2, BankStatementStore.getInstance().activeEntries().size());
            assertEquals(1, StatementImportStore.getInstance().getImports().size());
            assertTrue(StatementImportStore.getInstance().findByHash(fileHash).isPresent());

            // And the bank reconciliation store accepts new data again
            BankReconciliation fresh = reconService.createReconciliation(AccountType.BANK_TUITION,
                    LocalDate.of(2026, 3, 31), CurrencyConfig.money("1000"), "after reset");
            assertNotNull(fresh);
            assertEquals(1, BankReconciliationStore.getInstance().getReconciliations().size());
        }
    }

    private static int count(String table) throws Exception {
        try (Statement st = Database.getInstance().getConnection().createStatement();
             ResultSet rs = st.executeQuery("SELECT COUNT(*) FROM " + table)) {
            rs.next();
            return rs.getInt(1);
        }
    }
}
