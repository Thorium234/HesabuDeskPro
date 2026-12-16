package com.schaccs.service.fee;

import com.schaccs.config.CurrencyConfig;
import com.schaccs.enums.StudentStatus;
import com.schaccs.model.fee.FeeStructure;
import com.schaccs.model.fee.FeeStructureItem;
import com.schaccs.model.receipt.Receipt;
import com.schaccs.model.student.Student;
import com.schaccs.store.FeeStructureStore;
import com.schaccs.store.LedgerStore;
import com.schaccs.store.ReceiptStore;
import com.schaccs.store.StudentStore;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Yearly fee clearance: billed fee structure for the year against the payments
 * that settle it. For a student carrying an imported opening balance, paid is
 * derived as billed minus the outstanding ledger balance (see
 * {@link FeePositionService}); otherwise paid is the total of non-reversed
 * receipts dated inside the year (the original clearance behaviour).
 */
public final class FeeClearanceService {

    private final StudentStore studentStore;
    private final FeeStructureStore feeStore;
    private final ReceiptStore receiptStore;
    private final FeeCalculationService feeCalc;
    private final FeePositionService positionService;

    public FeeClearanceService() {
        this(StudentStore.getInstance(), FeeStructureStore.getInstance(), ReceiptStore.getInstance(),
                new FeeCalculationService(), new FeePositionService());
    }

    public FeeClearanceService(StudentStore studentStore, FeeStructureStore feeStore,
                               ReceiptStore receiptStore, FeeCalculationService feeCalc,
                               FeePositionService positionService) {
        this.studentStore = studentStore;
        this.feeStore = feeStore;
        this.receiptStore = receiptStore;
        this.feeCalc = feeCalc;
        this.positionService = positionService;
    }

    public record Clearance(Student student,
                            int year,
                            BigDecimal billed,
                            BigDecimal paid,
                            BigDecimal balance,
                            boolean cleared,
                            boolean derived,
                            boolean feeExceeded,
                            List<Receipt> receipts,
                            Map<String, BigDecimal[]> billedByVotehead,
                            Map<String, String> voteheadNames) {
        public BigDecimal outstanding() {
            return balance.max(CurrencyConfig.zero());
        }

        public String statusText() {
            return cleared ? "CLEARED" : "NOT CLEARED";
        }
    }

    public Clearance clearanceFor(Student student, int year) {
        FeeStructure structure = feeStore
                .findStructure(year, student.getFormClass(), student.getBoardingStatus())
                .orElse(null);
        BigDecimal annual = feeCalc.discountedAnnualTotal(student, year);

        Map<String, String> names = new LinkedHashMap<>();
        Map<String, BigDecimal[]> billedByVh = new LinkedHashMap<>();
        if (structure != null) {
            for (FeeStructureItem item : structure.getItems()) {
                String code = item.getVoteheadCode() == null ? "" : item.getVoteheadCode();
                String name = item.getVoteheadName() != null && !item.getVoteheadName().isBlank()
                        ? item.getVoteheadName() : code;
                names.putIfAbsent(code, name);
                BigDecimal[] sums = billedByVh.computeIfAbsent(code,
                        k -> new BigDecimal[]{CurrencyConfig.zero(), CurrencyConfig.zero(), CurrencyConfig.zero()});
                sums[0] = sums[0].add(item.getTerm1Amount());
                sums[1] = sums[1].add(item.getTerm2Amount());
                sums[2] = sums[2].add(item.getTerm3Amount());
            }
        }

        List<Receipt> receipts = receiptStore.forStudent(student.getId()).stream()
                .filter(r -> !r.isReversed() && r.getDate() != null && r.getDate().getYear() == year)
                .sorted(Comparator.comparing(Receipt::getDate)
                        .thenComparingLong(Receipt::getReceiptNumber))
                .toList();
        for (Receipt r : receipts) {
            for (var line : r.getLines()) {
                String code = line.getVoteheadCode() == null ? "" : line.getVoteheadCode();
                names.putIfAbsent(code, line.getVoteheadName() != null && !line.getVoteheadName().isBlank()
                        ? line.getVoteheadName() : code);
            }
        }

        if (annual.signum() <= 0) {
            // No fee structure: nothing was billed for the year, so never cleared.
            BigDecimal paid = receipts.stream().map(Receipt::getAmount)
                    .reduce(CurrencyConfig.zero(), BigDecimal::add);
            return new Clearance(student, year, CurrencyConfig.zero(), paid,
                    CurrencyConfig.money(paid.negate()), false, false, false,
                    receipts, billedByVh, names);
        }

        FeePositionService.Position pos = positionService.position(student);
        int studentYear = FeePositionService.academicYearOf(student);
        if (pos.derived() && year == studentYear) {
            BigDecimal balance = pos.balance();
            boolean cleared = balance.signum() <= 0;
            return new Clearance(student, year, annual, pos.paid(), balance, cleared, true,
                    pos.feeExceeded(), receipts, billedByVh, names);
        }

        BigDecimal paid = receipts.stream().map(Receipt::getAmount)
                .reduce(CurrencyConfig.zero(), BigDecimal::add);
        BigDecimal balance = CurrencyConfig.money(annual.subtract(paid));
        boolean cleared = balance.signum() <= 0;
        return new Clearance(student, year, annual, paid, balance, cleared, false, false,
                receipts, billedByVh, names);
    }

    /** Students who have cleared the full yearly fee for {@code year}, optionally filtered. */
    public List<Clearance> clearedStudents(int year, String formClass, String stream) {
        List<Clearance> result = new ArrayList<>();
        for (Student s : studentStore.getStudents()) {
            if (s.getStatus() != StudentStatus.ACTIVE || s.isDeleted()) {
                continue;
            }
            if (!isBlank(formClass) && (s.getFormClass() == null
                    || !s.getFormClass().equalsIgnoreCase(formClass.trim()))) {
                continue;
            }
            if (!isBlank(stream) && (s.getStream() == null
                    || !s.getStream().equalsIgnoreCase(stream.trim()))) {
                continue;
            }
            Clearance c = clearanceFor(s, year);
            if (c.cleared() && c.billed().signum() > 0) {
                result.add(c);
            }
        }
        result.sort(Comparator
                .comparing((Clearance c) -> c.student().getFormClass() == null ? "" : c.student().getFormClass())
                .thenComparing(c -> c.student().getStream() == null ? "" : c.student().getStream())
                .thenComparing(c -> c.student().getName() == null ? "" : c.student().getName()));
        return result;
    }

    public List<Clearance> clearedStudents(int year) {
        return clearedStudents(year, null, null);
    }

    private static boolean isBlank(String s) {
        return s == null || s.isBlank();
    }
}
