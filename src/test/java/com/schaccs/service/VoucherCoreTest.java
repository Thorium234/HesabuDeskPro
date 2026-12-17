package com.schaccs.service;

import com.schaccs.AuthenticatedTestSession;
import com.schaccs.accounting.AccountingEngine;
import com.schaccs.accounting.DoubleEntryEngine;
import com.schaccs.config.CurrencyConfig;
import com.schaccs.enums.UserRole;
import com.schaccs.enums.AccountType;
import com.schaccs.enums.VoucherStatus;
import com.schaccs.model.finance.Votehead;
import com.schaccs.model.voucher.Creditor;
import com.schaccs.model.voucher.Imprest;
import com.schaccs.model.voucher.Invoice;
import com.schaccs.model.voucher.Lpo;
import com.schaccs.model.voucher.PaymentVoucher;
import com.schaccs.model.finance.JournalEntry;
import com.schaccs.enums.TransactionType;
import com.schaccs.store.LedgerStore;
import com.schaccs.model.finance.FinancialTransaction;
import com.schaccs.service.voucher.PaymentVoucherService;
import com.schaccs.store.FeeStructureStore;
import com.schaccs.store.VoucherStore;
import com.schaccs.repository.PersistenceService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class VoucherCoreTest {

    private AuthenticatedTestSession session;

    @BeforeEach
    void setUp() {
        session = AuthenticatedTestSession.as("Test Bursar", UserRole.BURSAR);
        PersistenceService.getInstance().clearAll();
        FeeStructureStore.getInstance().addVotehead(new Votehead("BOARD", "Boarding", AccountType.SCHOOL_FUND, 1));
    }

    @AfterEach
    void tearDown() {
        if (session != null) { session.close(); }
        PersistenceService.getInstance().clearAll();
    }

    @Test
    @DisplayName("voucher status guards block invalid edits")
    void voucherStatusGuardsBlockInvalidEdits() {
        Votehead votehead = FeeStructureStore.getInstance().getVoteheads().getFirst();
        Creditor creditor = new Creditor("Guard Supplier", "0700000000");
        VoucherStore.getInstance().addCreditor(creditor);
        PaymentVoucherService service = new PaymentVoucherService(VoucherStore.getInstance(), new AccountingEngine());

        Lpo lpo = new Lpo();
        lpo.setCreditorId(creditor.getId());
        lpo.setCreditorName(creditor.getName());
        lpo.setVoteheadCode(votehead.getCode());
        lpo.setVoteheadName(votehead.getName());
        lpo.setStatus(Lpo.INVOICED);
        VoucherStore.getInstance().addLpo(lpo);
        assertTrue(service.updateLpo(lpo, creditor, votehead, CurrencyConfig.money("1000"), "LPO-1", "desc", LocalDate.now()).contains("Invoiced LPOs cannot be edited."));
        assertTrue(service.cancelLpo(lpo).contains("Invoiced LPOs cannot be cancelled."));
        assertTrue(service.deleteLpo(lpo).contains("Invoiced LPOs cannot be deleted."));

        Invoice invoice = new Invoice();
        invoice.setCreditorId(creditor.getId());
        invoice.setCreditorName(creditor.getName());
        invoice.setVoteheadCode(votehead.getCode());
        invoice.setVoteheadName(votehead.getName());
        invoice.setStatus(Invoice.PAID);
        VoucherStore.getInstance().addInvoice(invoice);
        assertTrue(service.updateInvoice(invoice, creditor, votehead, CurrencyConfig.money("1200"), "INV-1", "desc", LocalDate.now(), null).contains("Paid invoices cannot be edited."));
        assertTrue(service.cancelInvoice(invoice).contains("Paid invoices cannot be cancelled."));
        assertTrue(service.deleteInvoice(invoice).contains("Paid invoices cannot be deleted."));

        Imprest imprest = new Imprest();
        imprest.setStaffName("Officer");
        imprest.setVoteheadCode(votehead.getCode());
        imprest.setVoteheadName(votehead.getName());
        imprest.setStatus(Imprest.SURRENDERED);
        VoucherStore.getInstance().addImprest(imprest);
        assertTrue(service.updateImprest(imprest, "Officer", votehead, CurrencyConfig.money("800"), "Trip", LocalDate.now()).contains("Surrendered imprests cannot be edited."));
        assertTrue(service.surrenderImprest(imprest, CurrencyConfig.money("800"), LocalDate.now()).contains("Imprest is already surrendered."));
        assertTrue(service.deleteImprest(imprest).contains("Surrendered imprests cannot be deleted."));
    }

    @Test
    @DisplayName("reversing a paid voucher posts a contra journal with a distinct id")
    void reversingPaidVoucherPostsContraJournal() {
        Votehead votehead = FeeStructureStore.getInstance().getVoteheads().getFirst();
        PaymentVoucher voucher = new PaymentVoucher();
        voucher.setVoucherNumber(42);
        voucher.setAmount(CurrencyConfig.money("500"));
        voucher.setAccountType(votehead.getAccountType());
        voucher.setVoteheadCode(votehead.getCode());
        voucher.setVoteheadName(votehead.getName());
        voucher.setCreditorName("Test Creditor");
        voucher.setStatus(VoucherStatus.PAID);
        voucher.setDate(LocalDate.now());
        VoucherStore.getInstance().addVoucher(voucher);

        PaymentVoucherService service =
                new PaymentVoucherService(VoucherStore.getInstance(), new AccountingEngine());

        List<String> errors = service.reverseVoucher(voucher, "test reversal");
        assertTrue(errors.isEmpty(), "Reversal must succeed: " + errors);
        assertEquals(VoucherStatus.REVERSED, voucher.getStatus());

        // A second reversal attempt must fail
        List<String> second = service.reverseVoucher(voucher, "again");
        assertTrue(!second.isEmpty(), "Reversing twice must fail");

        // Contra journal posted under a distinct voucher id
        String reversalId = "REV-" + voucher.getId();
        boolean found = LedgerStore.getInstance().getTransactions().stream()
                .anyMatch(t -> reversalId.equals(t.getVoucherId()));
        assertTrue(found, "A ledger transaction must be posted under the reversal voucher id");

        // The bank leg must use the same bank account as the original payment
        AccountType expectedBank = DoubleEntryEngine.resolveBankForExpense(votehead.getAccountType());
        boolean bankLeg = LedgerStore.getInstance().getTransactions().stream()
                .anyMatch(t -> reversalId.equals(t.getVoucherId())
                        && expectedBank.equals(t.getAccountType())
                        && t.getDebit().compareTo(CurrencyConfig.money("500")) == 0);
        assertTrue(bankLeg, "Reversal must debit the same bank account as the original payment");
    }

    @Test
    @DisplayName("unbalanced journal is rejected")
    void unbalancedJournalIsRejected() {
        AccountingEngine engine = new AccountingEngine();
        JournalEntry journal = new JournalEntry();
        journal.addLine(AccountType.SCHOOL_FUND, "VH", CurrencyConfig.money("100"), CurrencyConfig.zero(), "debit");
        journal.addLine(AccountType.CASH_AT_BANK, "VH", CurrencyConfig.zero(), CurrencyConfig.money("50"), "credit");
        assertThrows(IllegalStateException.class,
                () -> engine.postTransaction(journal, TransactionType.JOURNAL, null, null, null));
    }

    @Test
    @DisplayName("voucher approval requires a finance role and records the approver")
    void approveVoucherRequiresFinanceRole() {
        PaymentVoucher voucher = new PaymentVoucher();
        voucher.setVoucherNumber(9);
        voucher.setAmount(CurrencyConfig.money("500"));
        voucher.setPreparedBy("Preparer");
        VoucherStore.getInstance().addVoucher(voucher);
        PaymentVoucherService service =
                new PaymentVoucherService(VoucherStore.getInstance(), new AccountingEngine());

        try (AuthenticatedTestSession clerk = AuthenticatedTestSession.as("Clerk", UserRole.CLERK)) {
            assertThrows(SecurityException.class, () -> service.approveVoucher(voucher));
        }

        try (AuthenticatedTestSession bursar = AuthenticatedTestSession.as("Bursar", UserRole.BURSAR)) {
            service.approveVoucher(voucher);
            assertEquals("Bursar", voucher.getApprovedBy());
            assertEquals(VoucherStatus.APPROVED, voucher.getStatus());
            assertThrows(IllegalStateException.class, () -> service.approveVoucher(voucher));
        }
    }
}
