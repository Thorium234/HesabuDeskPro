package com.schaccs.service.fee;

import com.schaccs.config.AppConfig;
import com.schaccs.config.CurrencyConfig;
import com.schaccs.model.finance.FinancialTransaction;
import com.schaccs.model.student.Student;
import com.schaccs.model.student.StudentFeeLedger;
import com.schaccs.store.FeeStructureStore;
import com.schaccs.store.LedgerStore;
import com.schaccs.store.StudentStore;

import java.math.BigDecimal;

/**
 * Derives the amount a student has paid when the ledger holds an imported
 * opening balance rather than a full history of receipts.
 *
 * <p>For a student with an imported balance and a matching fee structure the
 * bursar's arithmetic is:
 * <pre>
 *   billed  = annual fee-structure total (year/form/boarding, sibling discount applied)
 *   balance = outstanding ledger balance (imported balance minus later payments)
 *   paid    = max(0, billed - max(0, balance))
 * </pre>
 * So a 10,000 yearly fee with a 9,000 imported balance reads as billed 10,000,
 * paid 1,000, balance 9,000. If the balance exceeds the billed fee, paid is 0
 * and {@link Position#feeExceeded()} is true (over/arrears).
 *
 * <p>Students without an imported opening balance keep the ledger's own
 * charged/paid figures — a term-billed student is never shown as having paid
 * future terms. When no fee structure matches, the ledger figures are returned
 * unchanged (no invented paid amount). This is a derived display figure only:
 * the ledger, receipts and the opening-balance GL journal are never modified.
 */
public final class FeePositionService {

    private final StudentStore studentStore;
    private final FeeCalculationService feeCalc;
    private final LedgerStore ledgerStore;

    public FeePositionService() {
        this(StudentStore.getInstance(), new FeeCalculationService(), LedgerStore.getInstance());
    }

    public FeePositionService(StudentStore studentStore, FeeCalculationService feeCalc, LedgerStore ledgerStore) {
        this.studentStore = studentStore;
        this.feeCalc = feeCalc;
        this.ledgerStore = ledgerStore;
    }

    public record Position(BigDecimal billed,
                           BigDecimal paid,
                           BigDecimal balance,
                           BigDecimal arrears,
                           BigDecimal annualFee,
                           boolean derived,
                           boolean feeExceeded) {
        /** Cleared when a fee structure exists and the outstanding balance is zero or in credit. */
        public boolean cleared() {
            return annualFee != null && annualFee.signum() > 0 && balance != null && balance.signum() <= 0;
        }
    }

    /** Position for the student's current academic year. */
    public Position position(Student student) {
        if (student == null) {
            return new Position(CurrencyConfig.zero(), CurrencyConfig.zero(), CurrencyConfig.zero(),
                    CurrencyConfig.zero(), CurrencyConfig.zero(), false, false);
        }
        StudentFeeLedger ledger = studentStore.getLedger(student.getId());
        BigDecimal balance = CurrencyConfig.money(ledger.getBalance());
        BigDecimal annual = feeCalc.discountedAnnualTotal(student);
        boolean imported = hasImportedOpeningBalance(student, ledger);
        if (annual.signum() > 0 && imported) {
            BigDecimal owed = balance.max(CurrencyConfig.zero());
            BigDecimal paid = CurrencyConfig.money(annual.subtract(owed).max(CurrencyConfig.zero()));
            boolean exceeded = owed.compareTo(annual) > 0;
            BigDecimal arrears = exceeded ? CurrencyConfig.money(owed.subtract(annual)) : CurrencyConfig.zero();
            return new Position(annual, paid, balance, arrears, annual, true, exceeded);
        }
        return new Position(CurrencyConfig.money(ledger.getTotalCharged()),
                CurrencyConfig.money(ledger.getTotalPaid()), balance,
                CurrencyConfig.money(ledger.getArrears()), annual, false,
                annual.signum() > 0 && balance.max(CurrencyConfig.zero()).compareTo(annual) > 0);
    }

    /**
     * True when the ledger carries an imported/opening balance: either an
     * opening-balance GL transaction was posted for the student (OPEN-...), or
     * the ledger has no posted charges but a non-zero balance (legacy imports
     * landed straight into arrears/advance).
     */
    public boolean hasImportedOpeningBalance(Student student, StudentFeeLedger ledger) {
        if (student == null || ledger == null) {
            return false;
        }
        if (ledger.getTotalCharged().compareTo(CurrencyConfig.zero()) == 0
                && ledger.getArrears().compareTo(CurrencyConfig.zero()) > 0) {
            return true;
        }
        String studentId = student.getId();
        if (studentId == null || ledgerStore == null) {
            return false;
        }
        for (FinancialTransaction tx : ledgerStore.getTransactions()) {
            if (tx == null) {
                continue;
            }
            String ref = tx.getReference();
            if (ref != null && ref.startsWith("OPEN-")
                    && studentId.equals(tx.getStudentId())) {
                return true;
            }
        }
        return false;
    }

    public static int academicYearOf(Student student) {
        return student != null && student.getAcademicYear() != null
                ? student.getAcademicYear()
                : AppConfig.getInstance().getAcademicYear();
    }
}
