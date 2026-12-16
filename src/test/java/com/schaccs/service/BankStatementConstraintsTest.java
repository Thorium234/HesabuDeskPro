package com.schaccs.service;

import com.schaccs.AuthenticatedTestSession;
import com.schaccs.config.CurrencyConfig;
import com.schaccs.enums.AccountType;
import com.schaccs.enums.UserRole;
import com.schaccs.model.finance.BankStatementEntry;
import com.schaccs.repository.Database;
import com.schaccs.repository.PersistenceService;
import com.schaccs.service.finance.BankStatementImportService;
import com.schaccs.store.BankStatementStore;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.sql.ResultSet;
import java.sql.Statement;
import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class BankStatementConstraintsTest {

    private AuthenticatedTestSession session;

    @BeforeEach
    void setUp() {
        session = AuthenticatedTestSession.as("Test Bursar", UserRole.BURSAR);
        PersistenceService.getInstance().clearAll();
        BankStatementStore.getInstance().clear();
    }

    @AfterEach
    void tearDown() {
        PersistenceService.getInstance().clearAll();
        BankStatementStore.getInstance().clear();
        session.close();
    }

    private BankStatementEntry entry(String ref, String amount, String adm) {
        BankStatementEntry e = new BankStatementEntry();
        e.setStatementDate(LocalDate.of(2026, 2, 16));
        e.setDescription("Fees deposit " + adm);
        e.setReference(ref);
        e.setCredit(CurrencyConfig.money(amount));
        e.setBalance(CurrencyConfig.money("100000"));
        e.setAdmNo(adm);
        e.setBankAccountType(AccountType.BANK_TUITION.name());
        return e;
    }

    @Test
    @DisplayName("duplicate statement lines are rejected by the unique index and skipped on save")
    void duplicateStatementLinePrevented() throws Exception {
        BankStatementEntry a = entry("PBK-1", "2000", "4617");
        BankStatementEntry duplicate = entry("PBK-1", "2000", "4617");
        BankStatementStore.getInstance().add(a);
        BankStatementStore.getInstance().add(duplicate);

        PersistenceService.getInstance().saveAll();

        try (Statement st = Database.getInstance().getConnection().createStatement();
             ResultSet rs = st.executeQuery("SELECT COUNT(*) FROM bank_statement_entry")) {
            assertTrue(rs.next());
            assertEquals(1, rs.getInt(1), "Only one row with the same statement line key may exist");
        }
    }

    @Test
    @DisplayName("re-importing the same statement skips duplicate rows")
    void reimportSkipsDuplicates() {
        List<BankStatementEntry> firstImport = List.of(
                entry("PBK-1", "2000", "4617"),
                entry("PBK-2", "2000", "4619"));
        firstImport.forEach(BankStatementStore.getInstance()::add);

        List<BankStatementEntry> reimport = List.of(
                entry("PBK-1", "2000", "4617"),
                entry("PBK-2", "2000", "4619"),
                entry("PBK-3", "2000", "4620"));
        List<BankStatementEntry> fresh = BankStatementImportService.filterNewEntries(
                BankStatementStore.getInstance().getEntries(), reimport);
        assertEquals(1, fresh.size());
        assertEquals("PBK-3", fresh.get(0).getReference());

        // duplicate within the same batch is also skipped
        List<BankStatementEntry> batch = List.of(
                entry("PBK-9", "1000", "1"), entry("PBK-9", "1000", "1"));
        assertEquals(1, BankStatementImportService.filterNewEntries(List.of(), batch).size());
    }

    @Test
    @DisplayName("statement matching fields round-trip on the current schema")
    void matchingFieldsRoundTrip() {
        BankStatementEntry e = entry("PBK-7", "3000", "4617");
        e.setHolderName("GODGIVER WEKESA");
        e.setMatchingStatus(BankStatementEntry.ALLOCATED);
        e.setMatchedStudentId("student-123");
        e.setResolutionNote("Assigned manually");
        BankStatementStore.getInstance().add(e);

        PersistenceService.getInstance().saveAll();
        BankStatementStore.getInstance().clear();
        PersistenceService.getInstance().loadAll();

        BankStatementEntry r = BankStatementStore.getInstance().getEntries().stream()
                .filter(x -> "PBK-7".equals(x.getReference())).findFirst().orElse(null);
        assertNotNull(r);
        assertEquals("4617", r.getAdmNo());
        assertEquals("GODGIVER WEKESA", r.getHolderName());
        assertEquals(BankStatementEntry.ALLOCATED, r.getMatchingStatus());
        assertEquals("student-123", r.getMatchedStudentId());
        assertEquals("Assigned manually", r.getResolutionNote());
        assertEquals("BANK_TUITION", r.getBankAccountType());
        assertEquals(e.getId(), r.getId(), "Entry id must be preserved across save/load");
    }

    @Test
    @DisplayName("fresh database has all statement/reconciliation columns and the unique index")
    void freshSchemaHasAllColumnsAndIndex() throws Exception {
        try (Statement st = Database.getInstance().getConnection().createStatement()) {
            java.util.Set<String> cols = new java.util.HashSet<>();
            try (ResultSet rs = st.executeQuery("PRAGMA table_info(bank_statement_entry)")) {
                while (rs.next()) cols.add(rs.getString("name"));
            }
            for (String expected : List.of("bank_account_type", "adm_no", "holder_name",
                    "matching_status", "matched_student_id", "resolution_note")) {
                assertTrue(cols.contains(expected), "Missing column " + expected);
            }
            java.util.Set<String> itemCols = new java.util.HashSet<>();
            try (ResultSet rs = st.executeQuery("PRAGMA table_info(bank_reconciliation_items)")) {
                while (rs.next()) itemCols.add(rs.getString("name"));
            }
            assertTrue(itemCols.contains("ledger_tx_id"));
            assertTrue(itemCols.contains("posted"));
            try (ResultSet rs = st.executeQuery(
                    "SELECT name FROM sqlite_master WHERE type='index' AND name='idx_bse_unique_line'")) {
                assertTrue(rs.next(), "Unique statement line index must exist");
            }
        }
    }
}
