package com.schaccs.service;

import com.schaccs.AuthenticatedTestSession;
import com.schaccs.accounting.AccountingEngine;
import com.schaccs.accounting.ReceiptAllocationEngine;
import com.schaccs.config.AppConfig;
import com.schaccs.config.CurrencyConfig;
import com.schaccs.enums.AcademicTerm;
import com.schaccs.enums.AccountType;
import com.schaccs.enums.BoardingStatus;
import com.schaccs.enums.PaymentMode;
import com.schaccs.enums.StudentStatus;
import com.schaccs.enums.UserRole;
import com.schaccs.model.fee.FeeStructure;
import com.schaccs.model.fee.FeeStructureItem;
import com.schaccs.model.finance.Account;
import com.schaccs.model.finance.CapitationRecord;
import com.schaccs.model.finance.JournalEntry;
import com.schaccs.model.finance.Votehead;
import com.schaccs.model.receipt.Receipt;
import com.schaccs.model.student.Student;
import com.schaccs.repository.PersistenceService;
import com.schaccs.service.finance.BankReconciliationService;
import com.schaccs.service.finance.CapitationService;
import com.schaccs.service.finance.SchoolAccountService;
import com.schaccs.service.finance.SchoolAccountsPositionService;
import com.schaccs.service.receipt.ReceiptNumberService;
import com.schaccs.service.receipt.ReceiptService;
import com.schaccs.store.AccountStore;
import com.schaccs.store.CapitationStore;
import com.schaccs.store.FeeStructureStore;
import com.schaccs.store.LedgerStore;
import com.schaccs.store.ReceiptStore;
import com.schaccs.store.StudentStore;
import com.schaccs.validation.ReceiptValidator;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class SchoolAccountsLiveTest {

    private AuthenticatedTestSession session;

    @BeforeEach
    void setUp() {
        session = AuthenticatedTestSession.as("Test Bursar", UserRole.BURSAR);
        PersistenceService.getInstance().clearAll();
        AccountStore.getInstance().clear();
        LedgerStore.getInstance().clear();
        StudentStore.getInstance().clear();
        FeeStructureStore.getInstance().clear();
        ReceiptStore.getInstance().clear();
        CapitationStore.getInstance().clear();
        AccountStore.getInstance().seedDefaultAccounts();
        AppConfig.getInstance().getSchoolProfile().setAcademicYear(2026);
        AppConfig.getInstance().getSchoolProfile().setNextReceiptNumber(90000);
    }

    @AfterEach
    void tearDown() {
        PersistenceService.getInstance().clearAll();
        AccountStore.getInstance().clear();
        LedgerStore.getInstance().clear();
        StudentStore.getInstance().clear();
        FeeStructureStore.getInstance().clear();
        ReceiptStore.getInstance().clear();
        CapitationStore.getInstance().clear();
        session.close();
    }

    private ReceiptService receiptService() {
        return new ReceiptService(
                ReceiptStore.getInstance(), StudentStore.getInstance(), FeeStructureStore.getInstance(),
                new ReceiptValidator(), new ReceiptAllocationEngine(), new AccountingEngine(),
                new ReceiptNumberService(), () -> {});
    }

    private Student addStudent(String adm) {
        Student s = new Student();
        s.setAdmissionNumber(adm);
        s.setName("Student " + adm);
        s.setFormClass("Form 2");
        s.setStream("A");
        s.setBoardingStatus(BoardingStatus.DAY);
        s.setStatus(StudentStatus.ACTIVE);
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

    // ---- P0.1 live balances ----

    @Test
    @DisplayName("school account position reads live ledger balance and last movement date")
    void accountPositionFromLedger() {
        SchoolAccountService accountService = new SchoolAccountService();
        Account tuition = accountService.createAccount("T-1000", "Bank - Subsidized Tuition",
                AccountType.BANK_TUITION, AccountStore.defaultFundSourceId("CAP"), false);

        // Post a manual journal into BANK_TUITION
        JournalEntry journal = new JournalEntry();
        journal.setDate(LocalDate.of(2026, 2, 10));
        journal.setReference("OPEN-BANK-1");
        journal.setNarration("Seed tuition bank");
        journal.addLine(AccountType.BANK_TUITION, "CAP", CurrencyConfig.money("50000"), CurrencyConfig.zero(), "Bank");
        journal.addLine(AccountType.OPENING_BALANCE_EQUITY, "OBE", CurrencyConfig.zero(), CurrencyConfig.money("50000"), "Equity");
        new com.schaccs.accounting.DoubleEntryEngine().postJournal(journal, "tester", null, null, null,
                com.schaccs.enums.TransactionType.JOURNAL);

        SchoolAccountsPositionService positionService = new SchoolAccountsPositionService();
        List<SchoolAccountsPositionService.AccountPosition> positions = positionService.positions();
        var pos = positions.stream().filter(p -> p.account().getId().equals(tuition.getId())).findFirst().orElseThrow();
        assertEquals(0, pos.balance().compareTo(CurrencyConfig.money("50000")));
        assertEquals(LocalDate.of(2026, 2, 10), pos.lastMovementDate());
        assertEquals("Government Capitation", pos.fundSourceName());
        assertTrue(pos.bankAccount());
        assertTrue(pos.active());

        // Cashbook chronological with running balance
        List<SchoolAccountsPositionService.CashbookLine> lines =
                positionService.cashbook(AccountType.BANK_TUITION, null, null);
        assertEquals(1, lines.size());
        assertEquals(0, lines.get(0).runningBalance().compareTo(CurrencyConfig.money("50000")));
        assertTrue(lines.get(0).inflow());
    }

    @Test
    @DisplayName("cashbook running balance reflects inflows and outflows and date filtering")
    void cashbookRunningBalanceAndFilter() {
        LedgerStore ledger = LedgerStore.getInstance();
        com.schaccs.model.finance.LedgerEntry in1 = new com.schaccs.model.finance.LedgerEntry();
        in1.setDate(LocalDate.of(2026, 1, 5));
        in1.setAccountType(AccountType.BANK_OPERATIONS);
        in1.setReference("CAP-1");
        in1.setDescription("Capitation tranche");
        in1.setDebit(CurrencyConfig.money("20000"));
        in1.setCredit(CurrencyConfig.zero());
        ledger.addLedgerEntry(in1);
        com.schaccs.model.finance.LedgerEntry out1 = new com.schaccs.model.finance.LedgerEntry();
        out1.setDate(LocalDate.of(2026, 2, 5));
        out1.setAccountType(AccountType.BANK_OPERATIONS);
        out1.setReference("PV-1");
        out1.setDescription("Payment voucher");
        out1.setDebit(CurrencyConfig.zero());
        out1.setCredit(CurrencyConfig.money("8000"));
        ledger.addLedgerEntry(out1);

        SchoolAccountsPositionService positionService = new SchoolAccountsPositionService();
        List<SchoolAccountsPositionService.CashbookLine> all =
                positionService.cashbook(AccountType.BANK_OPERATIONS, null, null);
        assertEquals(2, all.size());
        assertEquals(0, all.get(0).runningBalance().compareTo(CurrencyConfig.money("20000")));
        assertEquals(0, all.get(1).runningBalance().compareTo(CurrencyConfig.money("12000")));
        assertFalse(all.get(1).inflow());

        List<SchoolAccountsPositionService.CashbookLine> filtered =
                positionService.cashbook(AccountType.BANK_OPERATIONS, LocalDate.of(2026, 2, 1), LocalDate.of(2026, 2, 28));
        assertEquals(1, filtered.size());
        assertEquals(0, filtered.get(0).runningBalance().compareTo(CurrencyConfig.money("-8000")),
                "Filtered cashbook starts from zero over the selected range");
    }

    // ---- P0.2 capitation ----

    @Test
    @DisplayName("recording a capitation tranche posts a balanced journal and increments the bank balance")
    void capitationTranchePostsJournal() {
        CapitationService service = new CapitationService();
        CapitationRecord rec = service.setExpected(2026, AcademicTerm.TERM_1,
                "CAP-TUITION", "Tuition", CurrencyConfig.money("100000"), "Circular 1/2026");

        BigDecimal before = LedgerStore.getInstance().getAccountBalance(AccountType.BANK_TUITION);
        assertEquals(0, before.compareTo(CurrencyConfig.zero()));

        service.recordTranche(rec, CurrencyConfig.money("50000"), LocalDate.of(2026, 2, 1),
                AccountType.BANK_TUITION, "CIRC-001", "Tranche 1");

        assertEquals(0, rec.getReceivedAmount().compareTo(CurrencyConfig.money("50000")));
        assertEquals(0, rec.getExpectedAmount().compareTo(CurrencyConfig.money("100000")));
        assertEquals(0, service.variance(rec).compareTo(CurrencyConfig.money("50000")));
        assertEquals(0, service.variancePercent(rec).compareTo(new BigDecimal("50.00")));
        assertEquals(CapitationService.Status.PARTIAL, service.status(rec));

        BigDecimal bankAfter = LedgerStore.getInstance().getAccountBalance(AccountType.BANK_TUITION);
        assertEquals(0, bankAfter.compareTo(CurrencyConfig.money("50000")),
                "Bank account balance must increase by the tranche");
        BigDecimal income = LedgerStore.getInstance().getAccountBalance(AccountType.GOVT_CAPITATION_TUITION);
        assertEquals(0, income.compareTo(CurrencyConfig.money("50000")),
                "Capitation income vote head must be credited");

        // Journal is balanced: total debits == total credits
        BigDecimal debits = LedgerStore.getInstance().getLedgerEntries().stream()
                .map(e -> e.getDebit() == null ? BigDecimal.ZERO : e.getDebit())
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal credits = LedgerStore.getInstance().getLedgerEntries().stream()
                .map(e -> e.getCredit() == null ? BigDecimal.ZERO : e.getCredit())
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        assertEquals(0, debits.compareTo(credits));

        // Second tranche reaches fully received; third goes over
        service.recordTranche(rec, CurrencyConfig.money("50000"), LocalDate.of(2026, 5, 1),
                AccountType.BANK_TUITION, "CIRC-002", "Tranche 2");
        assertEquals(CapitationService.Status.FULLY_RECEIVED, service.status(rec));
        service.recordTranche(rec, CurrencyConfig.money("5000"), LocalDate.of(2026, 9, 1),
                AccountType.BANK_TUITION, "CIRC-003", "Tranche 3");
        assertEquals(CapitationService.Status.OVER, service.status(rec));
        assertEquals(0, service.variance(rec).compareTo(CurrencyConfig.money("-5000")));
    }

    @Test
    @DisplayName("capitation variance statuses cover not received, partial, fully received and over")
    void capitationStatuses() {
        CapitationService service = new CapitationService();
        CapitationRecord rec = service.setExpected(2026, AcademicTerm.TERM_2,
                "CAP-OPERATIONS", "Operations", CurrencyConfig.money("80000"), null);
        assertEquals(CapitationService.Status.NOT_RECEIVED, service.status(rec));
        assertEquals(0, service.variancePercent(rec).compareTo(new BigDecimal("0.00")));
        assertEquals("Not Received", CapitationService.statusLabel(CapitationService.Status.NOT_RECEIVED));

        rec.setReceivedAmount(CurrencyConfig.money("20000"));
        assertEquals(CapitationService.Status.PARTIAL, service.status(rec));
        assertEquals(0, service.variancePercent(rec).compareTo(new BigDecimal("25.00")));

        rec.setReceivedAmount(CurrencyConfig.money("80000"));
        assertEquals(CapitationService.Status.FULLY_RECEIVED, service.status(rec));

        rec.setReceivedAmount(CurrencyConfig.money("90000"));
        assertEquals(CapitationService.Status.OVER, service.status(rec));

        var totals = service.totalsForYear(2026);
        assertEquals(0, totals.expected().compareTo(CurrencyConfig.money("80000")));
        assertEquals(0, totals.received().compareTo(CurrencyConfig.money("90000")));
        assertEquals(0, totals.variance().compareTo(CurrencyConfig.money("-10000")));
    }

    @Test
    @DisplayName("capitation records persist across save/load and are not pruned")
    void capitationPersistence() {
        CapitationService service = new CapitationService();
        CapitationRecord rec = service.setExpected(2026, AcademicTerm.TERM_1,
                "CAP-INFRASTRUCTURE", "Infrastructure", CurrencyConfig.money("300000"), "note");
        service.recordTranche(rec, CurrencyConfig.money("150000"), LocalDate.of(2026, 3, 1),
                AccountType.BANK_INFRASTRUCTURE, "INF-1", "first");

        PersistenceService.getInstance().saveAll();
        CapitationStore.getInstance().clear();
        AccountStore.getInstance().clear();
        PersistenceService.getInstance().loadAll();

        CapitationRecord reloaded = CapitationStore.getInstance().getRecords().stream()
                .filter(r -> r.getVoteheadCode().equals("CAP-INFRASTRUCTURE")).findFirst().orElse(null);
        assertNotNull(reloaded, "Capitation record must survive save/load");
        assertEquals(2026, reloaded.getAcademicYear());
        assertEquals(AcademicTerm.TERM_1, reloaded.getTerm());
        assertEquals(0, reloaded.getExpectedAmount().compareTo(CurrencyConfig.money("300000")));
        assertEquals(0, reloaded.getReceivedAmount().compareTo(CurrencyConfig.money("150000")));
        assertEquals("BANK_INFRASTRUCTURE", reloaded.getBankAccountType());
        assertEquals("INF-1", reloaded.getReference());

        // saveAll with empty capitation store must not wipe records (no pruning of capitation_records)
        CapitationStore.getInstance().clear();
        PersistenceService.getInstance().saveAll();
        CapitationStore.getInstance().clear();
        PersistenceService.getInstance().loadAll();
        assertFalse(CapitationStore.getInstance().getRecords().isEmpty(),
                "Capitation records must never be pruned by an empty store");
    }

    @Test
    @DisplayName("expected amount suggestion multiplies enrolment by rate and rejects bad input")
    void suggestExpected() {
        assertEquals(0, CapitationService.suggestExpected(450, CurrencyConfig.money("1000"))
                .compareTo(CurrencyConfig.money("450000")));
        assertEquals(0, CapitationService.suggestExpected(0, CurrencyConfig.money("1000"))
                .compareTo(CurrencyConfig.zero()));
        assertEquals(0, CapitationService.suggestExpected(10, null).compareTo(CurrencyConfig.zero()));
    }

    @Test
    @DisplayName("capitation posting enforces role guard, positive amount and bank account")
    void capitationValidation() {
        CapitationService service = new CapitationService();
        CapitationRecord rec = service.setExpected(2026, AcademicTerm.TERM_1,
                "CAP-TUITION", "Tuition", CurrencyConfig.money("10000"), null);
        assertThrows(IllegalArgumentException.class, () -> service.recordTranche(rec,
                CurrencyConfig.zero(), LocalDate.of(2026, 1, 1), AccountType.BANK_TUITION, null, null));
        assertThrows(IllegalArgumentException.class, () -> service.recordTranche(rec,
                CurrencyConfig.money("100"), LocalDate.of(2026, 1, 1), AccountType.TUITION_FEES, null, null));
        assertThrows(IllegalArgumentException.class, () -> service.setExpected(2026, AcademicTerm.TERM_1,
                "CAP-TUITION", "Tuition", CurrencyConfig.money("-5"), null));

        try (AuthenticatedTestSession viewer = AuthenticatedTestSession.as("Viewer", UserRole.VIEWER)) {
            assertThrows(SecurityException.class, () -> service.recordTranche(rec,
                    CurrencyConfig.money("100"), LocalDate.of(2026, 1, 1), AccountType.BANK_TUITION, null, null));
        }
    }

    // ---- Part 3: manual account balance adjustment ----

    @Test
    @DisplayName("manual positive adjustment increases account balance, appears in cashbook and keeps ledger balanced")
    void manualAdjustmentIncreasesBalance() {
        SchoolAccountsPositionService positionService = new SchoolAccountsPositionService();
        String ref = positionService.adjustBalance(AccountType.BANK_TUITION, CurrencyConfig.money("120000"),
                LocalDate.of(2026, 1, 15), "Opening balance per bank statement");

        assertNotNull(ref);
        assertTrue(ref.startsWith("ADJ-"));
        assertEquals(0, LedgerStore.getInstance().getAccountBalance(AccountType.BANK_TUITION)
                .compareTo(CurrencyConfig.money("120000")));

        List<SchoolAccountsPositionService.CashbookLine> lines =
                positionService.cashbook(AccountType.BANK_TUITION, null, null);
        assertEquals(1, lines.size());
        assertEquals(ref, lines.get(0).reference());
        assertEquals(0, lines.get(0).runningBalance().compareTo(CurrencyConfig.money("120000")));
        assertTrue(lines.get(0).inflow());

        BigDecimal debits = LedgerStore.getInstance().getLedgerEntries().stream()
                .map(e -> e.getDebit() == null ? BigDecimal.ZERO : e.getDebit())
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal credits = LedgerStore.getInstance().getLedgerEntries().stream()
                .map(e -> e.getCredit() == null ? BigDecimal.ZERO : e.getCredit())
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        assertEquals(0, debits.compareTo(credits), "Trial balance must stay balanced after adjustment");
        assertEquals(0, LedgerStore.getInstance().getAccountBalance(AccountType.OPENING_BALANCE_EQUITY)
                .compareTo(CurrencyConfig.money("120000")));
    }

    @Test
    @DisplayName("negative adjustment reduces the account balance and validation rejects bad input")
    void manualAdjustmentReducesAndValidates() {
        SchoolAccountsPositionService positionService = new SchoolAccountsPositionService();
        positionService.adjustBalance(AccountType.BANK_OPERATIONS, CurrencyConfig.money("50000"),
                LocalDate.of(2026, 1, 10), "Initial funding");
        positionService.adjustBalance(AccountType.BANK_OPERATIONS, CurrencyConfig.money("-8000"),
                LocalDate.of(2026, 2, 10), "Correction");

        assertEquals(0, LedgerStore.getInstance().getAccountBalance(AccountType.BANK_OPERATIONS)
                .compareTo(CurrencyConfig.money("42000")));
        List<SchoolAccountsPositionService.CashbookLine> lines =
                positionService.cashbook(AccountType.BANK_OPERATIONS, null, null);
        assertEquals(2, lines.size());
        assertFalse(lines.get(1).inflow());
        assertEquals(0, lines.get(1).runningBalance().compareTo(CurrencyConfig.money("42000")));

        assertThrows(IllegalArgumentException.class, () -> positionService.adjustBalance(
                AccountType.BANK_OPERATIONS, CurrencyConfig.money("0"), LocalDate.now(), "x"));
        assertThrows(IllegalArgumentException.class, () -> positionService.adjustBalance(
                AccountType.BANK_OPERATIONS, CurrencyConfig.money("100"), LocalDate.now(), "  "));
        assertThrows(IllegalArgumentException.class, () -> positionService.adjustBalance(
                null, CurrencyConfig.money("100"), LocalDate.now(), "x"));
        assertThrows(IllegalArgumentException.class, () -> positionService.setOpeningBalance(
                AccountType.BANK_OPERATIONS, CurrencyConfig.money("-100"), LocalDate.now(), "x"));

        try (AuthenticatedTestSession viewer = AuthenticatedTestSession.as("Viewer", UserRole.VIEWER)) {
            assertThrows(SecurityException.class, () -> positionService.adjustBalance(
                    AccountType.BANK_OPERATIONS, CurrencyConfig.money("100"), LocalDate.now(), "x"));
        }
    }

    @Test
    @DisplayName("opening balance for a new account appears in the account position and cashbook")
    void openingBalanceForNewAccount() {
        SchoolAccountsPositionService positionService = new SchoolAccountsPositionService();
        String ref = positionService.setOpeningBalance(AccountType.BANK_INFRASTRUCTURE,
                CurrencyConfig.money("250000"), LocalDate.of(2026, 1, 5), "Opening balance");
        assertTrue(ref.startsWith("OPEN-"));
        assertEquals(0, LedgerStore.getInstance().getAccountBalance(AccountType.BANK_INFRASTRUCTURE)
                .compareTo(CurrencyConfig.money("250000")));
        var pos = positionService.positions().stream()
                .filter(p -> p.ledgerType() == AccountType.BANK_INFRASTRUCTURE)
                .findFirst().orElseThrow();
        assertEquals(0, pos.balance().compareTo(CurrencyConfig.money("250000")));
        assertEquals(LocalDate.of(2026, 1, 5), pos.lastMovementDate());
    }

    // ---- P1.1 receipts linked to bank account ----

    @Test
    @DisplayName("fee receipt with explicit bank account posts to that account and stores the link")
    void receiptLinkedToSelectedBankAccount() {
        addStructure();
        Student student = addStudent("ADM-BANK1");
        StudentStore.getInstance().getLedger(student.getId()).charge("TUITION", CurrencyConfig.money("3000"));

        ReceiptService service = receiptService();
        ReceiptService.Result result = service.receivePayment(student, CurrencyConfig.money("3000"),
                PaymentMode.BANK_SLIP, "BANK-REF-1", LocalDate.of(2026, 2, 5), null,
                AccountType.BANK_OPERATIONS);
        assertTrue(result.isSuccess(), String.valueOf(result.getErrors()));
        Receipt receipt = result.getReceipt();
        assertEquals("BANK_OPERATIONS", receipt.getBankAccountType());
        assertEquals(0, LedgerStore.getInstance().getAccountBalance(AccountType.BANK_OPERATIONS)
                .compareTo(CurrencyConfig.money("3000")), "Bank Operations must receive the receipt");
        assertEquals(0, LedgerStore.getInstance().getAccountBalance(AccountType.BANK_TUITION)
                .compareTo(CurrencyConfig.zero()), "Bank Tuition must stay untouched");

        SchoolAccountsPositionService positionService = new SchoolAccountsPositionService();
        List<SchoolAccountsPositionService.CashbookLine> cashbook =
                positionService.cashbook(AccountType.BANK_OPERATIONS, null, null);
        assertEquals(1, cashbook.size());
        assertTrue(cashbook.get(0).reference().startsWith("RCPT-"));
        assertTrue(positionService.receiptsForBankAccount(AccountType.BANK_OPERATIONS).stream()
                .anyMatch(r -> r.getId().equals(receipt.getId())));
    }

    @Test
    @DisplayName("default mapping sends M-Pesa receipts to CASH_AT_BANK and bank slips to the fee vote-head bank")
    void receiptDefaultBankMapping() {
        addStructure();
        Student student = addStudent("ADM-BANK2");
        StudentStore.getInstance().getLedger(student.getId()).charge("TUITION", CurrencyConfig.money("6000"));
        ReceiptService service = receiptService();

        ReceiptService.Result mpesa = service.receivePayment(student, CurrencyConfig.money("1000"),
                PaymentMode.MPESA, "MPESA-1", LocalDate.of(2026, 2, 6), null);
        assertTrue(mpesa.isSuccess(), String.valueOf(mpesa.getErrors()));
        assertEquals("CASH_AT_BANK", mpesa.getReceipt().getBankAccountType());
        assertEquals(0, LedgerStore.getInstance().getAccountBalance(AccountType.CASH_AT_BANK)
                .compareTo(CurrencyConfig.money("1000")));

        ReceiptService.Result slip = service.receivePayment(student, CurrencyConfig.money("1000"),
                PaymentMode.BANK_SLIP, "SLIP-1", LocalDate.of(2026, 2, 7), null);
        assertTrue(slip.isSuccess(), String.valueOf(slip.getErrors()));
        assertEquals("BANK_TUITION", slip.getReceipt().getBankAccountType());
        assertEquals(0, LedgerStore.getInstance().getAccountBalance(AccountType.BANK_TUITION)
                .compareTo(CurrencyConfig.money("1000")));
    }

    @Test
    @DisplayName("receipt bank account link persists across save/load")
    void receiptBankAccountPersists() {
        addStructure();
        Student student = addStudent("ADM-BANK3");
        StudentStore.getInstance().getLedger(student.getId()).charge("TUITION", CurrencyConfig.money("3000"));
        ReceiptService.Result result = receiptService().receivePayment(student, CurrencyConfig.money("3000"),
                PaymentMode.BANK_SLIP, "PERSIST-1", LocalDate.of(2026, 2, 5), null,
                AccountType.BANK_BOARDING);
        assertTrue(result.isSuccess(), String.valueOf(result.getErrors()));

        PersistenceService.getInstance().saveAll();
        ReceiptStore.getInstance().clear();
        PersistenceService.getInstance().loadAll();
        Receipt reloaded = ReceiptStore.getInstance().getReceipts().stream()
                .filter(r -> r.getId().equals(result.getReceipt().getId())).findFirst().orElse(null);
        assertNotNull(reloaded);
        assertEquals("BANK_BOARDING", reloaded.getBankAccountType());
    }

    // ---- P1.3 controls ----

    @Test
    @DisplayName("unallocated bank funds flag detects bank inflows without a vote head")
    void unallocatedFundsFlag() {
        SchoolAccountsPositionService positionService = new SchoolAccountsPositionService();
        assertEquals(0, positionService.unallocatedBankFunds().compareTo(CurrencyConfig.zero()));

        LedgerStore ledger = LedgerStore.getInstance();
        com.schaccs.model.finance.LedgerEntry deposit = new com.schaccs.model.finance.LedgerEntry();
        deposit.setDate(LocalDate.of(2026, 2, 1));
        deposit.setAccountType(AccountType.BANK_TUITION);
        deposit.setReference("DEP-UNKNOWN");
        deposit.setDescription("Unidentified bank deposit");
        deposit.setDebit(CurrencyConfig.money("7500"));
        deposit.setCredit(CurrencyConfig.zero());
        ledger.addLedgerEntry(deposit);

        assertEquals(0, positionService.unallocatedBankFunds().compareTo(CurrencyConfig.money("7500")));
    }

    @Test
    @DisplayName("insufficient balance on a school bank account is reported by the shared cash guard")
    void insufficientBalanceGuard() {
        String error = com.schaccs.service.finance.FinancialConstraintService.getInstance()
                .checkNegativeCash(CurrencyConfig.money("500"), AccountType.BANK_OPERATIONS);
        assertNotNull(error);
        assertTrue(error.contains("Insufficient balance"));
        String ok = com.schaccs.service.finance.FinancialConstraintService.getInstance()
                .checkNegativeCash(CurrencyConfig.money("500"), AccountType.BANK_TUITION);
        assertNotNull(ok);
    }
}
