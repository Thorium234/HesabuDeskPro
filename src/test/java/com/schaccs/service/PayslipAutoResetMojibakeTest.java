package com.schaccs.service;

import com.schaccs.AuthenticatedTestSession;
import com.schaccs.config.AppConfig;
import com.schaccs.config.CurrencyConfig;
import com.schaccs.enums.AccountType;
import com.schaccs.enums.UserRole;
import com.schaccs.model.finance.BankReconciliation;
import com.schaccs.model.finance.BankStatementEntry;
import com.schaccs.model.finance.StatementImport;
import com.schaccs.model.payroll.Employee;
import com.schaccs.model.payroll.PayrollRun;
import com.schaccs.model.payroll.SalaryStructure;
import com.schaccs.repository.Database;
import com.schaccs.repository.PersistenceService;
import com.schaccs.service.payroll.PayrollService;
import com.schaccs.service.setup.SystemResetService;
import com.schaccs.store.BankReconciliationStore;
import com.schaccs.store.BankStatementStore;
import com.schaccs.store.EmployeeStore;
import com.schaccs.store.PayrollStore;
import com.schaccs.store.StatementImportStore;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.ResultSet;
import java.sql.Statement;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class PayslipAutoResetMojibakeTest {

    @TempDir
    Path tempDir;

    private AuthenticatedTestSession session;

    @BeforeEach
    void setUp() {
        session = AuthenticatedTestSession.as("Test Bursar", UserRole.BURSAR);
        PersistenceService.getInstance().clearAll();
        PayrollStore.getInstance().clear();
        EmployeeStore.getInstance().clear();
        BankStatementStore.getInstance().clear();
        BankReconciliationStore.getInstance().clear();
        StatementImportStore.getInstance().clear();
        AppConfig.getInstance().getSchoolProfile().setAcademicYear(2026);
    }

    @AfterEach
    void tearDown() {
        PersistenceService.getInstance().clearAll();
        PayrollStore.getInstance().clear();
        EmployeeStore.getInstance().clear();
        BankStatementStore.getInstance().clear();
        BankReconciliationStore.getInstance().clear();
        StatementImportStore.getInstance().clear();
        session.close();
    }

    private Employee addEmployee(String number, String first, String last) {
        Employee e = new Employee();
        e.setEmployeeNumber(number);
        e.setFirstName(first);
        e.setLastName(last);
        e.setDepartment("Admin");
        e.setBankName("KCB");
        e.setBankBranch("Main");
        e.setBankAccountNumber("1234567890");
        e.setEmploymentDate(LocalDate.of(2024, 1, 1));
        e.setEmploymentStatus(Employee.EmploymentStatus.ACTIVE);
        EmployeeStore.getInstance().getEmployees().add(e);
        SalaryStructure s = new SalaryStructure();
        s.setEmployeeId(e.getId());
        s.setBasicSalary(CurrencyConfig.money("40000"));
        s.setHouseAllowance(CurrencyConfig.money("10000"));
        s.setEffectiveDate(LocalDate.of(2024, 1, 1));
        EmployeeStore.getInstance().getSalaryStructures().add(s);
        return e;
    }

    @Test
    @DisplayName("posting a payroll run issues one payslip PDF per employee and sets payslipsGenerated")
    void postingGeneratesPayslips() throws Exception {
        Employee e1 = addEmployee("EMP-101", "Jane", "Wanjiku");
        Employee e2 = addEmployee("EMP-102", "Peter", "Otieno");
        PayrollService service = new PayrollService();
        PayrollRun run = service.generatePayroll(3, 2026);
        assertFalse(run.isPayslipsGenerated());
        service.approvePayroll(run.getId());
        service.postPayroll(run.getId());

        assertTrue(run.isPayslipsGenerated());
        assertNotNull(run.getPayslipsGeneratedAt());
        List<com.schaccs.model.payroll.PayrollItem> items = service.findItemsByRunId(run.getId());
        assertEquals(2, items.size());
        for (var item : items) {
            Path pdf = service.payslipFile(run, item);
            assertTrue(Files.exists(pdf), "Payslip PDF missing: " + pdf);
            assertTrue(Files.size(pdf) > 0);
            try (PDDocument doc = Loader.loadPDF(pdf.toFile())) {
                String text = new PDFTextStripper().getText(doc);
                assertTrue(text.contains(item.getEmployeeName()), "Payslip should contain employee name");
                assertTrue(text.contains(run.getRunNumber()), "Payslip should contain run number");
            }
        }
        // Retry is idempotent and overwrites
        int again = service.generatePayslipsForRun(run.getId());
        assertEquals(2, again);
        assertTrue(run.isPayslipsGenerated());
    }

    @Test
    @DisplayName("payslipsGenerated flag persists across save/load and clears on reversal")
    void flagPersistenceAndReversal() {
        addEmployee("EMP-103", "Mary", "Achieng");
        PayrollService service = new PayrollService();
        PayrollRun run = service.generatePayroll(4, 2026);
        service.approvePayroll(run.getId());
        service.postPayroll(run.getId());
        assertTrue(run.isPayslipsGenerated());

        PersistenceService.getInstance().saveAll();
        PayrollStore.getInstance().clear();
        PersistenceService.getInstance().loadAll();
        PayrollRun reloaded = PayrollStore.getInstance().findRunById(run.getId()).orElseThrow();
        assertTrue(reloaded.isPayslipsGenerated(), "payslipsGenerated must round-trip");
        assertNotNull(reloaded.getPayslipsGeneratedAt());

        service.reversePayroll(reloaded.getId());
        assertFalse(reloaded.isPayslipsGenerated());
        assertThrows(IllegalStateException.class, () -> service.generatePayslipsForRun(reloaded.getId()));
    }

    @Test
    @DisplayName("System Reset clears bank reconciliation, statement imports and allows re-import")
    void resetClearsBankReconciliationAndImports() throws Exception {
        BankReconciliation rec = new BankReconciliation();
        rec.setStatus("DRAFT");
        rec.setBankAccountType(AccountType.BANK_TUITION.name());
        rec.setStatementDate(LocalDate.of(2026, 2, 24));
        rec.setStatementBalance(CurrencyConfig.money("1000"));
        BankReconciliationStore.getInstance().add(rec);

        BankStatementEntry entry = new BankStatementEntry();
        entry.setStatementDate(LocalDate.of(2026, 2, 16));
        entry.setReference("PBK-1");
        entry.setCredit(CurrencyConfig.money("2000"));
        entry.setArchived(true);
        BankStatementStore.getInstance().add(entry);

        StatementImport imp = new StatementImport();
        imp.setFileHash("abc123hash");
        imp.setFileName("statement.pdf");
        imp.setImportedAt(LocalDateTime.now());
        imp.setImportedBy("Bursar");
        StatementImportStore.getInstance().add(imp);
        PersistenceService.getInstance().saveAll();

        try (AuthenticatedTestSession admin = AuthenticatedTestSession.as("Reset Admin", UserRole.ADMIN)) {
            SystemResetService.reset();
        }

        assertTrue(BankReconciliationStore.getInstance().getReconciliations().isEmpty());
        assertTrue(BankStatementStore.getInstance().getEntries().isEmpty());
        assertTrue(StatementImportStore.getInstance().getImports().isEmpty(),
                "Statement import hashes must be cleared so the same file can be imported again");

        try (Statement st = Database.getInstance().getConnection().createStatement()) {
            assertEquals(0, count(st, "bank_reconciliation"));
            assertEquals(0, count(st, "bank_reconciliation_items"));
            assertEquals(0, count(st, "bank_statement_entry"));
            assertEquals(0, count(st, "statement_imports"));
        }
        // Same hash allowed again
        assertTrue(StatementImportStore.getInstance().findByHash("abc123hash").isEmpty());
    }

    @Test
    @DisplayName("stored mojibake text is cleaned by the data migration")
    void storedMojibakeCleaned() throws Exception {
        String bad = "Cash/Bank \u00e2\u20ac\u201d Fee receipt 1001 \u00e2\u20ac\u201d Outstanding \u00e2\u20ac\u201c x";
        try (var ps = Database.getInstance().getConnection().prepareStatement(
                "INSERT INTO transactions (id, date, type, account_type, votehead_code, reference, description, "
                        + "debit, credit, created_by, created_at) VALUES (?,?,?,?,?,?,?,?,?,?,?)")) {
            ps.setString(1, "tx-moji-1");
            ps.setString(2, "2026-02-16");
            ps.setString(3, "FEE_RECEIPT");
            ps.setString(4, "BANK_TUITION");
            ps.setString(5, "TUITION");
            ps.setString(6, "RCPT-1001");
            ps.setString(7, bad);
            ps.setString(8, "100.00");
            ps.setString(9, "0.00");
            ps.setString(10, "tester");
            ps.setString(11, "2026-02-16T10:00:00");
            ps.executeUpdate();
        }

        new com.schaccs.repository.migration.MigrationV44CleanStoredMojibake()
                .apply(Database.getInstance().getConnection());

        try (Statement st = Database.getInstance().getConnection().createStatement();
             ResultSet rs = st.executeQuery("SELECT description FROM transactions WHERE id = 'tx-moji-1'")) {
            assertTrue(rs.next());
            assertEquals("Cash/Bank \u2014 Fee receipt 1001 \u2014 Outstanding \u2013 x", rs.getString(1));
        }
    }

    private static int count(Statement st, String table) throws Exception {
        try (ResultSet rs = st.executeQuery("SELECT COUNT(*) FROM " + table)) {
            rs.next();
            return rs.getInt(1);
        }
    }
}
