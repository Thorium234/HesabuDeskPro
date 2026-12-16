package com.schaccs.store;

import com.schaccs.enums.AccountType;
import com.schaccs.enums.NormalBalance;
import com.schaccs.enums.StatementCategory;
import com.schaccs.model.finance.Account;
import com.schaccs.model.finance.FiscalYear;
import com.schaccs.model.finance.Budget;
import com.schaccs.model.finance.BudgetLine;
import com.schaccs.model.finance.AssetCategory;
import com.schaccs.model.finance.Asset;
import com.schaccs.model.finance.DepreciationSchedule;
import com.schaccs.model.finance.FundSource;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;

import java.util.List;
import java.util.Optional;

public final class AccountStore {

    private static final AccountStore INSTANCE = new AccountStore();

    private final ObservableList<Account> accounts = FXCollections.observableArrayList();
    private final ObservableList<FiscalYear> fiscalYears = FXCollections.observableArrayList();
    private final ObservableList<Budget> budgets = FXCollections.observableArrayList();
    private final ObservableList<BudgetLine> budgetLines = FXCollections.observableArrayList();
    private final ObservableList<AssetCategory> assetCategories = FXCollections.observableArrayList();
    private final ObservableList<Asset> assets = FXCollections.observableArrayList();
    private final ObservableList<DepreciationSchedule> depreciationSchedules = FXCollections.observableArrayList();
    private final ObservableList<FundSource> fundSources = FXCollections.observableArrayList();

    private AccountStore() {}

    public static AccountStore getInstance() { return INSTANCE; }

    public ObservableList<Account> getAccounts() { return accounts; }
    public ObservableList<FiscalYear> getFiscalYears() { return fiscalYears; }
    public ObservableList<Budget> getBudgets() { return budgets; }
    public ObservableList<BudgetLine> getBudgetLines() { return budgetLines; }
    public ObservableList<AssetCategory> getAssetCategories() { return assetCategories; }
    public ObservableList<Asset> getAssets() { return assets; }
    public ObservableList<DepreciationSchedule> getDepreciationSchedules() { return depreciationSchedules; }
    public ObservableList<FundSource> getFundSources() { return fundSources; }

    public Optional<FundSource> findFundSourceByCode(String code) {
        return fundSources.stream().filter(fs -> code != null && code.equalsIgnoreCase(fs.getCode())).findFirst();
    }

    public Optional<FundSource> findFundSourceById(String id) {
        return fundSources.stream().filter(fs -> id != null && id.equals(fs.getId())).findFirst();
    }

    public Optional<Account> findAccountByCode(String code) {
        return accounts.stream().filter(a -> code.equals(a.getCode())).findFirst();
    }

    public Optional<FiscalYear> findFiscalYearByYear(int year) {
        return fiscalYears.stream().filter(fy -> fy.getYear() == year).findFirst();
    }

    public Optional<FiscalYear> findOpenFiscalYear() {
        return fiscalYears.stream().filter(FiscalYear::isOpen).findFirst();
    }

    public List<BudgetLine> findBudgetLinesByBudgetId(String budgetId) {
        return budgetLines.stream().filter(bl -> budgetId.equals(bl.getBudgetId())).toList();
    }

    public List<BudgetLine> findBudgetLinesByVoteheadCode(String voteheadCode) {
        return budgetLines.stream().filter(bl -> voteheadCode.equals(bl.getVoteheadCode())).toList();
    }

    public List<DepreciationSchedule> findSchedulesByAssetId(String assetId) {
        return depreciationSchedules.stream().filter(ds -> assetId.equals(ds.getAssetId())).toList();
    }

    public synchronized void seedDefaultAccounts() {
        seedDefaultFundSources();
        if (!accounts.isEmpty()) return;
        for (AccountType type : AccountType.values()) {
            if (findAccountByCode(type.getCode()).isPresent()) {
                continue;
            }
            Account a = new Account();
            a.setCode(type.getCode());
            a.setName(type.getDisplayName());
            a.setAccountType(type);
            a.setNormalBalance(type.getNormalBalance());
            a.setStatementCategory(type.getStatementCategory());
            a.setFundSourceId(defaultFundSourceId(type));
            a.setActive(true);
            accounts.add(a);
        }
    }

    /** Seeds the standard funding sources: capitation, fund raising and donors. */
    public synchronized void seedDefaultFundSources() {
        if (!fundSources.isEmpty()) return;
        fundSources.add(fundSource("CAP", "Government Capitation",
                "Ministry of Education tuition, operations and infrastructure capitation."));
        fundSources.add(fundSource("FUND", "Fund Raising",
                "Harambee, school events and other internal fund-raising activities."));
        fundSources.add(fundSource("DONOR", "Donors and Grants",
                "Development partners, NGOs, alumni and individual donations."));
    }

    /** Deterministic id shared with the V35 migration so seeded sources are stable. */
    public static String defaultFundSourceId(String code) {
        return "FUND-SOURCE-" + code;
    }

    private static FundSource fundSource(String code, String name, String description) {
        FundSource source = FundSource.withId(defaultFundSourceId(code));
        source.setCode(code);
        source.setName(name);
        source.setDescription(description);
        return source;
    }

    private String defaultFundSourceId(AccountType type) {
        String code = switch (type) {
            case BANK_TUITION, BANK_OPERATIONS, BANK_INFRASTRUCTURE,
                 GOVT_CAPITATION_TUITION, GOVT_CAPITATION_OPERATIONS, INFRASTRUCTURE_GRANT,
                 OPERATIONS_EXPENSE, INFRASTRUCTURE_EXPANSION, TEACHING_LEARNING_MATERIALS -> "CAP";
            case FUND_RAISING_INCOME -> "FUND";
            case DONATIONS_INCOME -> "DONOR";
            default -> null;
        };
        return code == null ? null : findFundSourceByCode(code).map(FundSource::getId).orElse(null);
    }

    public synchronized void clear() {
        accounts.clear();
        fundSources.clear();
        fiscalYears.clear();
        budgets.clear();
        budgetLines.clear();
        assetCategories.clear();
        assets.clear();
        depreciationSchedules.clear();
    }
}
