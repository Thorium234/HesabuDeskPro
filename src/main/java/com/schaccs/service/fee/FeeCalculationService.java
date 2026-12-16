package com.schaccs.service.fee;

import com.schaccs.accounting.AccountingEngine;
import com.schaccs.config.AppConfig;
import com.schaccs.config.CurrencyConfig;
import com.schaccs.config.SchoolProfile;
import com.schaccs.enums.AcademicTerm;
import com.schaccs.enums.BoardingStatus;
import com.schaccs.enums.AccountType;
import com.schaccs.model.fee.FeeStructure;
import com.schaccs.model.fee.FeeStructureItem;
import com.schaccs.model.finance.Votehead;
import com.schaccs.model.student.Student;
import com.schaccs.model.student.StudentFeeLedger;
import com.schaccs.store.FeeStructureStore;
import com.schaccs.store.StudentStore;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

public class FeeCalculationService {

    private final FeeStructureStore feeStore;
    private final StudentStore studentStore;
    private final AccountingEngine accountingEngine;

    public FeeCalculationService() {
        this(FeeStructureStore.getInstance(), StudentStore.getInstance(), new AccountingEngine());
    }

    public FeeCalculationService(FeeStructureStore feeStore, StudentStore studentStore) {
        this(feeStore, studentStore, new AccountingEngine());
    }

    public FeeCalculationService(FeeStructureStore feeStore, StudentStore studentStore,
                                  AccountingEngine accountingEngine) {
        this.feeStore = feeStore;
        this.studentStore = studentStore;
        this.accountingEngine = accountingEngine;
    }

    public Optional<FeeStructure> structureFor(Student student) {
        int year = student.getAcademicYear() != null
                ? student.getAcademicYear()
                : AppConfig.getInstance().getAcademicYear();
        return feeStore.findStructure(year, student.getFormClass(), student.getBoardingStatus());
    }

    /**
     * Apply annual fee structure charges to the student ledger (all terms).
     * Idempotent: does nothing if the ledger already has charges (e.g. on re-edit),
     * to avoid double-charging the same voteheads.
     * Applies a sibling discount when enabled and this student is not the first
     * child sharing the same parent/guardian name.
     * Posts GL billing entries (Debit AR, Credit Income) for each votehead charged.
     */
    public void chargeAnnualFees(Student student) {
        if (!isBillable(student)) {
            return;
        }
        StudentFeeLedger ledger = studentStore.getLedger(student.getId());
        if (!ledger.getChargedByVotehead().isEmpty()) {
            return;
        }
        structureFor(student).ifPresent(structure -> {
            BigDecimal factor = siblingDiscountFactor(student);
            String ref = "BILL-" + student.getAdmissionNumber() + "-ANNUAL";
            LocalDate today = LocalDate.now();
            for (FeeStructureItem item : structure.getItems()) {
                BigDecimal amount = CurrencyConfig.money(item.annualTotal().multiply(factor));
                ledger.charge(item.getVoteheadCode(), amount);
                postBillingEntry(ref, student, item.getVoteheadCode(), item.getVoteheadName(),
                        amount, today);
            }
        });
    }

    /** Returns the multiplier applied to fees (1.0 normally, <1.0 for discounted siblings). */
    private BigDecimal siblingDiscountFactor(Student student) {
        SchoolProfile profile = AppConfig.getInstance().getSchoolProfile();
        String parentName = student.getParentName();
        if (!profile.isSiblingDiscountEnabled() || parentName == null
                || parentName.trim().isEmpty()) {
            return CurrencyConfig.money("1.00");
        }
        String key = parentName.trim().toLowerCase();
        boolean isFirstSibling = studentStore.getStudents().stream()
                .filter(s -> s.getParentName() != null && key.equals(s.getParentName().trim().toLowerCase()))
                .findFirst()
                .map(first -> first.getId().equals(student.getId()))
                .orElse(true);
        if (isFirstSibling) {
            return CurrencyConfig.money("1.00");
        }
        BigDecimal rate = profile.getSiblingDiscountRate().max(CurrencyConfig.zero()).min(CurrencyConfig.money("0.50"));
        return CurrencyConfig.money(BigDecimal.ONE.subtract(rate));
    }

    public void chargeTermFees(Student student, AcademicTerm term) {
        chargeTermFees(student, term, LocalDate.now());
    }

    /**
     * Charges a term's fees dated on {@code chargeDate}. Used by the fee-balance
     * importer so a charge for an imported year is dated inside that year's term
     * rather than on today's date.
     */
    public void chargeTermFees(Student student, AcademicTerm term, LocalDate chargeDate) {
        if (!isBillable(student)) {
            return;
        }
        StudentFeeLedger ledger = studentStore.getLedger(student.getId());
        if (term == ledger.getCurrentTerm() && !ledger.getChargedByVotehead().isEmpty()) {
            return;
        }
        LocalDate date = chargeDate != null ? chargeDate : LocalDate.now();
        structureFor(student).ifPresent(structure -> {
            BigDecimal factor = siblingDiscountFactor(student);
            String ref = "BILL-" + student.getAdmissionNumber() + "-" + term;
            for (FeeStructureItem item : structure.itemsForTerm(term)) {
                BigDecimal amount = CurrencyConfig.money(item.amountForTerm(term).multiply(factor));
                ledger.charge(item.getVoteheadCode(), amount);
                postBillingEntry(ref, student, item.getVoteheadCode(), item.getVoteheadName(),
                        amount, date);
            }
            ledger.setCurrentTerm(term);
        });
    }

    /**
     * Standard term/annual charges are only generated for students still on
     * course. A student whose expected completion date passed (COMPLETED or
     * GRADUATED) is frozen â€” no new fee generation, the account simply settles.
     */
    private boolean isBillable(Student student) {
        return student != null
                && student.getStatus() != com.schaccs.enums.StudentStatus.COMPLETED
                && student.getStatus() != com.schaccs.enums.StudentStatus.GRADUATED;
    }

    /**
     * Per-votehead amounts billed for a single term under a given boarding status
     * (sibling discount already applied). Used to compute the fee impact of a
     * Day â†” Boarding transition so only the billed term is adjusted.
     */
    public Map<String, BigDecimal> termAmountsFor(Student student, BoardingStatus status, AcademicTerm term) {
        Map<String, BigDecimal> amounts = new LinkedHashMap<>();
        int year = student.getAcademicYear() != null
                ? student.getAcademicYear()
                : AppConfig.getInstance().getAcademicYear();
        feeStore.findStructure(year, student.getFormClass(), status).ifPresent(structure -> {
            BigDecimal factor = siblingDiscountFactor(student);
            for (FeeStructureItem item : structure.itemsForTerm(term)) {
                amounts.merge(item.getVoteheadCode(),
                        CurrencyConfig.money(item.amountForTerm(term).multiply(factor)), BigDecimal::add);
            }
        });
        return amounts;
    }

    /**
     * Discounted total billed for a single term under this student's fee
     * structure (sibling discount applied), or zero when there is none.
     */
    public BigDecimal discountedTermTotal(Student student, AcademicTerm term) {
        return structureFor(student)
                .map(s -> CurrencyConfig.money(
                        s.totalForTerm(term).multiply(siblingDiscountFactor(student))))
                .orElse(CurrencyConfig.zero());
    }

    /**
     * Full-year fee-structure total for this student (sibling discount applied),
     * or zero when no structure matches the student's year/form/boarding status.
     */
    public BigDecimal discountedAnnualTotal(Student student) {
        return structureFor(student)
                .map(s -> CurrencyConfig.money(s.grandTotal().multiply(siblingDiscountFactor(student))))
                .orElse(CurrencyConfig.zero());
    }

    /** Full-year fee-structure total for an explicit academic year (sibling discount applied). */
    public BigDecimal discountedAnnualTotal(Student student, int year) {
        return feeStore.findStructure(year, student.getFormClass(), student.getBoardingStatus())
                .map(s -> CurrencyConfig.money(s.grandTotal().multiply(siblingDiscountFactor(student))))
                .orElse(CurrencyConfig.zero());
    }

    public BigDecimal expectedAnnualFee(BoardingStatus status) {        return feeStore.findStructure(AppConfig.getInstance().getAcademicYear(), status)
                .map(FeeStructure::grandTotal)
                .orElse(CurrencyConfig.zero());
    }

    public BigDecimal expectedTermFee(BoardingStatus status, AcademicTerm term) {
        return feeStore.findStructure(AppConfig.getInstance().getAcademicYear(), status)
                .map(s -> s.totalForTerm(term))
                .orElse(CurrencyConfig.zero());
    }

    public List<FeeStructure> allStructures() {
        return feeStore.getStructures();
    }

    /**
     * Posts a single GL billing entry: Debit AR, Credit Income.
     */
    private void postBillingEntry(String ref, Student student, String voteheadCode,
                                   String voteheadName, BigDecimal amount, LocalDate date) {
        AccountType incomeAccount = feeStore.findVoteheadByCode(voteheadCode)
                .map(Votehead::getAccountType)
                .orElse(AccountType.SCHOOL_FUND);
        accountingEngine.postFeeBillingLine(
                ref,
                "Fee billing â€” " + voteheadName + " (" + student.getAdmissionNumber() + ")",
                incomeAccount,
                voteheadCode,
                amount,
                student.getId(),
                date
        );
    }
}
