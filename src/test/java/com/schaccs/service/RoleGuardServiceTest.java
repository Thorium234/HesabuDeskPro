package com.schaccs.service;

import com.schaccs.AuthenticatedTestSession;
import com.schaccs.accounting.AccountingEngine;
import com.schaccs.enums.AccountType;
import com.schaccs.enums.UserRole;
import com.schaccs.model.procurement.Supplier;
import com.schaccs.repository.PersistenceService;
import com.schaccs.service.finance.BankReconciliationService;
import com.schaccs.service.importer.StudentImportService;
import com.schaccs.service.payroll.PayrollService;
import com.schaccs.service.procurement.SupplierService;
import com.schaccs.service.voucher.PaymentVoucherService;
import com.schaccs.store.VoucherStore;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Negative access-control tests for the financial write paths that used to
 * rely on the UI alone.
 */
class RoleGuardServiceTest {

    @BeforeEach
    void setUp() {
        PersistenceService.getInstance().clearAll();
    }

    @AfterEach
    void tearDown() {
        PersistenceService.getInstance().clearAll();
    }

    @Test
    void viewerCannotPerformFinancialWrites() {
        try (AuthenticatedTestSession ignored =
                     AuthenticatedTestSession.as("Viewer", UserRole.VIEWER)) {
            assertThrows(SecurityException.class,
                    () -> new PayrollService().generatePayroll(1, 2026));
            assertThrows(SecurityException.class,
                    () -> new PaymentVoucherService(VoucherStore.getInstance(),
                            new AccountingEngine()).createCommitment(
                            null, null, BigDecimal.ONE, "", "", LocalDate.now()));
            assertThrows(SecurityException.class,
                    () -> new BankReconciliationService().postBankCharges(
                            AccountType.BANK_TUITION, LocalDate.now(), "R", "Charges",
                            BigDecimal.ONE));
            assertThrows(SecurityException.class,
                    () -> new SupplierService().addSupplier(new Supplier()));
            assertThrows(SecurityException.class,
                    () -> new StudentImportService().importRows(List.of()));
        }
    }

    @Test
    void clerkCannotApprovePayrollOrBlacklistSuppliers() {
        try (AuthenticatedTestSession ignored =
                     AuthenticatedTestSession.as("Clerk", UserRole.CLERK)) {
            assertThrows(SecurityException.class,
                    () -> new PayrollService().approvePayroll("missing-run"));
            assertThrows(SecurityException.class,
                    () -> new SupplierService().blacklistSupplier(new Supplier(), "reason"));
        }
    }
}
