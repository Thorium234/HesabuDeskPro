package com.schaccs.service;

import com.schaccs.AuthenticatedTestSession;
import com.schaccs.config.AppConfig;
import com.schaccs.config.CurrencyConfig;
import com.schaccs.enums.AccountType;
import com.schaccs.enums.BoardingStatus;
import com.schaccs.enums.PaymentMode;
import com.schaccs.enums.StudentStatus;
import com.schaccs.enums.UserRole;
import com.schaccs.model.fee.FeeStructure;
import com.schaccs.model.fee.FeeStructureItem;
import com.schaccs.model.finance.Votehead;
import com.schaccs.model.student.Student;
import com.schaccs.model.student.StudentFeeLedger;
import com.schaccs.repository.PersistenceService;
import com.schaccs.accounting.AccountingEngine;
import com.schaccs.accounting.ReceiptAllocationEngine;
import com.schaccs.service.receipt.ReceiptNumberService;
import com.schaccs.service.receipt.ReceiptService;
import com.schaccs.validation.ReceiptValidator;
import com.schaccs.service.report.DashboardStatsService;
import com.schaccs.service.report.ReportService;
import com.schaccs.enums.AcademicTerm;
import com.schaccs.model.finance.BankReconciliation;
import com.schaccs.service.finance.CapitationService;
import com.schaccs.service.finance.SchoolAccountsPositionService;
import com.schaccs.store.AccountStore;
import com.schaccs.store.BankReconciliationStore;
import com.schaccs.store.CapitationStore;
import java.util.List;
import com.schaccs.store.FeeStructureStore;
import com.schaccs.store.LedgerStore;
import com.schaccs.store.ReceiptStore;
import com.schaccs.store.StudentStore;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.*;

class DashboardStatsServiceTest {

    private AuthenticatedTestSession session;

    @BeforeEach
    void setUp() {
        session = AuthenticatedTestSession.as("Test Admin", UserRole.ADMIN);
        PersistenceService.getInstance().clearAll();
        AccountStore.getInstance().clear();
        LedgerStore.getInstance().clear();
        StudentStore.getInstance().clear();
        FeeStructureStore.getInstance().clear();
        ReceiptStore.getInstance().clear();
        AppConfig.getInstance().getSchoolProfile().setAcademicYear(2026);
        AppConfig.getInstance().getSchoolProfile().setNextReceiptNumber(80000);
    }

    @AfterEach
    void tearDown() {
        PersistenceService.getInstance().clearAll();
        AccountStore.getInstance().clear();
        LedgerStore.getInstance().clear();
        StudentStore.getInstance().clear();
        FeeStructureStore.getInstance().clear();
        ReceiptStore.getInstance().clear();
        session.close();
    }

    private Student addStudent(String adm, StudentStatus status) {
        Student s = new Student();
        s.setAdmissionNumber(adm);
        s.setName("Student " + adm);
        s.setFormClass("Form 2");
        s.setStream("A");
        s.setBoardingStatus(BoardingStatus.DAY);
        s.setStatus(status);
        s.setAcademicYear(2026);
        StudentStore.getInstance().add(s);
        return s;
    }

    private void addStructure() {
        FeeStructureStore store = FeeStructureStore.getInstance();
        store.addVotehead(new Votehead("TUITION", "Tuition", AccountType.TUITION_FEES, 1));
        FeeStructure fs = new FeeStructure(2026, "ALL", BoardingStatus.DAY, "Day 2026");
        fs.addItem(new FeeStructureItem("TUITION", "Tuition", BoardingStatus.DAY,
                CurrencyConfig.money("3000"), CurrencyConfig.money("3000"), CurrencyConfig.money("4000")));
        store.addStructure(fs);
    }

    @Test
    @DisplayName("dashboard stats aggregate billed, collected, outstanding, rate and defaulters")
    void computesStatistics() {
        addStructure();
        Student paid = addStudent("ADM-D1", StudentStatus.ACTIVE);
        Student owing = addStudent("ADM-D2", StudentStatus.ACTIVE);
        addStudent("ADM-D3", StudentStatus.INACTIVE);
        StudentStore.getInstance().getLedger(paid.getId()).charge("TUITION", CurrencyConfig.money("6000"));
        StudentStore.getInstance().getLedger(owing.getId()).charge("TUITION", CurrencyConfig.money("9000"));

        ReceiptService service = new ReceiptService(ReceiptStore.getInstance(), StudentStore.getInstance(),
                FeeStructureStore.getInstance(), new ReceiptValidator(), new ReceiptAllocationEngine(),
                new AccountingEngine(), new ReceiptNumberService(), () -> {});
        LocalDate today = LocalDate.of(2026, 3, 10);
        ReceiptService.Result r1 = service.receivePayment(paid, CurrencyConfig.money("6000"), PaymentMode.BANK_SLIP,
                "D1-1", today, null);
        assertTrue(r1.isSuccess(), String.valueOf(r1.getErrors()));
        ReceiptService.Result r2 = service.receivePayment(owing, CurrencyConfig.money("1000"), PaymentMode.BANK_SLIP,
                "D2-1", today, null);
        assertTrue(r2.isSuccess(), String.valueOf(r2.getErrors()));

        DashboardStatsService.DashboardStats stats = new DashboardStatsService().compute(today);
        assertEquals(2, stats.activeStudents(), "Only ACTIVE students are counted");
        assertEquals(0, stats.feesBilled().compareTo(CurrencyConfig.money("15000")));
        assertEquals(0, stats.feesCollected().compareTo(CurrencyConfig.money("7000")));
        assertEquals(0, stats.outstandingBalance().compareTo(CurrencyConfig.money("8000")));
        assertEquals(0, stats.collectionRatePercent().compareTo(new BigDecimal("46.67")));
        assertEquals(1, stats.defaultersCount());
        assertEquals(2, stats.todayReceiptsCount());
        assertEquals(0, stats.todayReceiptsAmount().compareTo(CurrencyConfig.money("7000")));
        assertEquals(2, stats.recentReceiptsCount());
        assertEquals(2026, stats.academicYear());
    }

    @Test
    @DisplayName("dashboard stats include needs-attention items, cash position and capitation snapshot")
    void includesAttentionCashPositionAndCapitation() {
        AccountStore.getInstance().seedDefaultAccounts();
        CapitationService cap = new CapitationService();
        cap.setExpected(2026, AcademicTerm.TERM_1, "CAP-TUITION", "Tuition",
                CurrencyConfig.money("100000"), "Circular");
        var rec = CapitationStore.getInstance().getRecords().get(0);
        cap.recordTranche(rec, CurrencyConfig.money("40000"), LocalDate.of(2026, 2, 10),
                AccountType.BANK_TUITION, "CAP-1", "tranche 1");

        // Open reconciliation with a difference
        BankReconciliation recon = new BankReconciliation();
        recon.setStatus("DRAFT");
        recon.setStatementBalance(CurrencyConfig.money("5000"));
        recon.setBookBalance(CurrencyConfig.money("3000"));
        recon.calculate();
        BankReconciliationStore.getInstance().add(recon);

        DashboardStatsService.DashboardStats stats =
                new DashboardStatsService().compute(LocalDate.of(2026, 3, 15), "BURSAR");

        // Capitation snapshot
        assertEquals(2026, stats.capitation().academicYear());
        assertEquals("Term 1", stats.capitation().termLabel());
        assertEquals(0, stats.capitation().expected().compareTo(CurrencyConfig.money("100000")));
        assertEquals(0, stats.capitation().received().compareTo(CurrencyConfig.money("40000")));
        assertEquals(0, stats.capitation().variance().compareTo(CurrencyConfig.money("60000")));
        assertEquals(LocalDate.of(2026, 2, 10), stats.capitation().lastReceiptDate());
        assertTrue(stats.capitation().shortfall());

        // Cash position includes the bank accounts with the tuition balance
        assertFalse(stats.cashPosition().isEmpty());
        var tuition = stats.cashPosition().stream()
                .filter(r -> r.accountType() == AccountType.BANK_TUITION).findFirst().orElse(null);
        assertNotNull(tuition);
        assertEquals(0, tuition.balance().compareTo(CurrencyConfig.money("40000")));

        // Needs attention has both the reconciliation difference and the capitation shortfall
        assertTrue(stats.attentionItems().size() >= 2);
        assertTrue(stats.attentionItems().stream()
                .anyMatch(a -> a.message().contains("open bank reconciliation")));
        assertTrue(stats.attentionItems().stream()
                .anyMatch(a -> a.message().contains("Capitation shortfall")));
        assertTrue(stats.attentionItems().stream()
                .anyMatch(a -> "Bank Reconciliation".equals(a.targetKey())));
    }

    @Test
    @DisplayName("needs-attention items are role aware: viewer does not get operational follow-ups")
    void attentionItemsRoleAware() {
        AccountStore.getInstance().seedDefaultAccounts();
        // unallocated bank deposit (no vote head, non-receipt reference)
        com.schaccs.model.finance.LedgerEntry e = new com.schaccs.model.finance.LedgerEntry();
        e.setDate(LocalDate.of(2026, 3, 1));
        e.setAccountType(AccountType.BANK_TUITION);
        e.setReference("DEP-UNKNOWN");
        e.setDescription("Unidentified deposit");
        e.setDebit(CurrencyConfig.money("5000"));
        e.setCredit(CurrencyConfig.zero());
        LedgerStore.getInstance().addLedgerEntry(e);

        DashboardStatsService service = new DashboardStatsService();
        List<DashboardStatsService.AttentionItem> bursar =
                service.compute(LocalDate.of(2026, 3, 15), "BURSAR").attentionItems();
        List<DashboardStatsService.AttentionItem> viewer =
                service.compute(LocalDate.of(2026, 3, 15), "VIEWER").attentionItems();

        assertTrue(bursar.stream().anyMatch(a -> a.message().contains("not yet allocated")));
        assertTrue(viewer.stream().noneMatch(a -> a.message().contains("not yet allocated")));
    }

    @Test
    @DisplayName("dashboard stats handle an empty school without dividing by zero")
    void emptySchool() {
        DashboardStatsService.DashboardStats stats = new DashboardStatsService().compute(LocalDate.of(2026, 3, 10));
        assertEquals(0, stats.activeStudents());
        assertEquals(0, stats.feesBilled().compareTo(CurrencyConfig.zero()));
        assertEquals(0, stats.collectionRatePercent().compareTo(CurrencyConfig.zero()));
        assertEquals(0, stats.defaultersCount());
        assertEquals(0, stats.todayReceiptsCount());
    }
}
