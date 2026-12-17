package com.schaccs.service.finance;

import com.schaccs.config.AppConfig;
import com.schaccs.config.CurrencyConfig;
import com.schaccs.model.finance.Budget;
import com.schaccs.model.finance.BudgetLine;
import com.schaccs.model.finance.FiscalYear;
import com.schaccs.service.audit.AuditService;
import com.schaccs.store.AccountStore;
import com.schaccs.util.RoleGuard;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

public class BudgetService {

    private final AccountStore accountStore;
    private final AuditService auditService = new AuditService();

    public BudgetService() {
        this(AccountStore.getInstance());
    }

    public BudgetService(AccountStore accountStore) {
        this.accountStore = accountStore;
    }

    public Budget createBudget(String name, String fiscalYearId, List<BudgetLine> lines) {
        RoleGuard.requireFinanceAdmin();
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("Budget name is required.");
        }
        if (lines == null) {
            lines = List.of();
        }
        for (BudgetLine line : lines) {
            if (line.getAllocatedAmount().compareTo(CurrencyConfig.zero()) < 0) {
                throw new IllegalArgumentException("Budget allocations cannot be negative.");
            }
        }
        Budget budget = new Budget();
        budget.setName(name.trim());
        budget.setFiscalYearId(fiscalYearId);
        accountStore.getBudgets().add(budget);
        for (BudgetLine line : lines) {
            line.setBudgetId(budget.getId());
            accountStore.getBudgetLines().add(line);
        }
        auditService.log("BUDGET_CREATED", "Budget", budget.getId(),
                "{\"name\":\"" + escape(budget.getName()) + "\",\"fiscalYearId\":\""
                        + escape(String.valueOf(fiscalYearId)) + "\",\"lines\":" + lines.size() + "}");
        return budget;
    }

    public void approveBudget(Budget budget) {
        RoleGuard.requireFinanceAdmin();
        if (budget == null) {
            throw new IllegalArgumentException("Select a budget to approve.");
        }
        if (budget.isApproved()) {
            throw new IllegalStateException("Budget " + budget.getName() + " is already approved.");
        }
        budget.setApproved(true);
        budget.setApprovedAt(LocalDateTime.now());
        budget.setApprovedBy(AppConfig.getInstance().getCurrentUser());
        auditService.log("BUDGET_APPROVED", "Budget", budget.getId(),
                "{\"name\":\"" + escape(budget.getName()) + "\"}");
    }

    public boolean checkBudget(String voteheadCode, BigDecimal amount) {
        List<BudgetLine> lines = linesForCurrentYear(voteheadCode);
        if (lines.isEmpty()) return true;
        BigDecimal totalAvailable = CurrencyConfig.zero();
        for (BudgetLine line : lines) {
            totalAvailable = totalAvailable.add(line.getAvailableAmount());
        }
        return totalAvailable.compareTo(amount) >= 0;
    }

    public void recordSpend(String voteheadCode, BigDecimal amount) {
        RoleGuard.requireFinanceAdmin();
        BudgetLine line = preferredLine(voteheadCode);
        if (line != null) {
            line.setSpentAmount(line.getSpentAmount().add(amount));
        }
    }

    public void reverseSpend(String voteheadCode, BigDecimal amount) {
        RoleGuard.requireFinanceAdmin();
        BudgetLine line = preferredLine(voteheadCode);
        if (line != null) {
            BigDecimal current = line.getSpentAmount();
            BigDecimal next = current.subtract(amount);
            if (next.compareTo(BigDecimal.ZERO) < 0) {
                next = CurrencyConfig.zero();
            }
            line.setSpentAmount(next);
        }
    }

    public void recordCommitment(String voteheadCode, BigDecimal amount) {
        RoleGuard.requireFinanceAdmin();
        BudgetLine line = preferredLine(voteheadCode);
        if (line != null) {
            line.setCommittedAmount(line.getCommittedAmount().add(amount));
        }
    }

    public List<BudgetVarianceRow> getVarianceReport(String budgetId) {
        List<BudgetVarianceRow> rows = new ArrayList<>();
        for (BudgetLine line : accountStore.findBudgetLinesByBudgetId(budgetId)) {
            rows.add(new BudgetVarianceRow(
                    line.getVoteheadCode(),
                    line.getAllocatedAmount(),
                    line.getSpentAmount(),
                    line.getCommittedAmount(),
                    line.getAvailableAmount(),
                    line.getUtilizationPercent()
            ));
        }
        return rows;
    }

    /** Budgets belonging to the open fiscal year, or all budgets when none is open. */
    public List<Budget> budgetsForCurrentFiscalYear() {
        return accountStore.findOpenFiscalYear()
                .map(fy -> accountStore.getBudgets().stream()
                        .filter(b -> fy.getId().equals(b.getFiscalYearId())
                                || String.valueOf(fy.getYear()).equals(b.getFiscalYearId()))
                        .collect(Collectors.toList()))
                .orElseGet(() -> new ArrayList<>(accountStore.getBudgets()));
    }

    public double getOverallUtilization(String fiscalYearId) {
        BigDecimal totalAllocated = CurrencyConfig.zero();
        BigDecimal totalUsed = CurrencyConfig.zero();
        for (Budget budget : accountStore.getBudgets()) {
            if (!fiscalYearId.equals(budget.getFiscalYearId())) continue;
            for (BudgetLine line : accountStore.findBudgetLinesByBudgetId(budget.getId())) {
                totalAllocated = totalAllocated.add(line.getAllocatedAmount());
                totalUsed = totalUsed.add(line.getSpentAmount()).add(line.getCommittedAmount());
            }
        }
        if (totalAllocated.compareTo(BigDecimal.ZERO) <= 0) return 0.0;
        return totalUsed.multiply(BigDecimal.valueOf(100))
                .divide(totalAllocated, 2, java.math.RoundingMode.HALF_UP)
                .doubleValue();
    }

    /**
     * Restricts budget checks and spend recording to the open fiscal year so an
     * old year's exhausted allocation cannot block the current year. Legacy
     * budgets without a matching fiscal-year identifier remain usable.
     */
    private List<BudgetLine> linesForCurrentYear(String voteheadCode) {
        List<BudgetLine> all = accountStore.findBudgetLinesByVoteheadCode(voteheadCode);
        FiscalYear open = accountStore.findOpenFiscalYear().orElse(null);
        if (open == null) {
            return all;
        }
        Set<String> budgetIds = accountStore.getBudgets().stream()
                .filter(b -> open.getId().equals(b.getFiscalYearId())
                        || String.valueOf(open.getYear()).equals(b.getFiscalYearId()))
                .map(Budget::getId)
                .collect(Collectors.toSet());
        List<BudgetLine> scoped = all.stream()
                .filter(line -> budgetIds.contains(line.getBudgetId()))
                .collect(Collectors.toList());
        return scoped.isEmpty() ? all : scoped;
    }

    private BudgetLine preferredLine(String voteheadCode) {
        List<BudgetLine> lines = linesForCurrentYear(voteheadCode);
        if (lines.isEmpty()) return null;
        Set<String> approvedBudgetIds = accountStore.getBudgets().stream()
                .filter(Budget::isApproved)
                .map(Budget::getId)
                .collect(Collectors.toSet());
        return lines.stream()
                .filter(line -> approvedBudgetIds.contains(line.getBudgetId()))
                .findFirst()
                .orElse(lines.get(0));
    }

    private static String escape(String value) {
        return value == null ? "" : value.replace("\\", "\\\\").replace("\"", "'");
    }

    public static class BudgetVarianceRow {
        private final String voteheadCode;
        private final BigDecimal allocated;
        private final BigDecimal spent;
        private final BigDecimal committed;
        private final BigDecimal available;
        private final double utilizationPercent;

        public BudgetVarianceRow(String voteheadCode, BigDecimal allocated, BigDecimal spent,
                                 BigDecimal committed, BigDecimal available, double utilizationPercent) {
            this.voteheadCode = voteheadCode;
            this.allocated = CurrencyConfig.money(allocated);
            this.spent = CurrencyConfig.money(spent);
            this.committed = CurrencyConfig.money(committed);
            this.available = CurrencyConfig.money(available);
            this.utilizationPercent = utilizationPercent;
        }

        public String getVoteheadCode() { return voteheadCode; }
        public BigDecimal getAllocated() { return allocated; }
        public BigDecimal getSpent() { return spent; }
        public BigDecimal getCommitted() { return committed; }
        public BigDecimal getAvailable() { return available; }
        public double getUtilizationPercent() { return utilizationPercent; }
    }
}
