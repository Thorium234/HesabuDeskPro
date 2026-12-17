package com.schaccs.service.finance;

import com.schaccs.enums.AccountType;
import com.schaccs.model.finance.Account;
import com.schaccs.model.finance.FundSource;
import com.schaccs.config.AppConfig;
import com.schaccs.repository.PersistenceService;
import com.schaccs.service.audit.AuditService;
import com.schaccs.store.AccountStore;
import com.schaccs.util.RoleGuard;

import java.util.List;
import java.util.Objects;

/**
 * Manages the school's chart of accounts and funding sources.
 *
 * <p>School accounts include the dedicated bank accounts that receive
 * government capitation (tuition, operations and infrastructure) and the
 * income accounts used to classify each funding stream. Every account can be
 * linked to a source of funds such as capitation, fund raising or donors.
 */
public class SchoolAccountService {

    private final AccountStore store;
    private final AuditService auditService = new AuditService();

    public SchoolAccountService() {
        this(AccountStore.getInstance());
    }

    public SchoolAccountService(AccountStore store) {
        this.store = store;
    }

    public List<FundSource> getFundSources() {
        return store.getFundSources();
    }

    public FundSource createFundSource(String code, String name, String description) {
        RoleGuard.requireFinanceAdmin();
        String cleanCode = requireText(code, "Source code");
        String cleanName = requireText(name, "Source name");
        if (findFundSourceByCode(cleanCode) != null) {
            throw new IllegalArgumentException("A source of funds with code \"" + cleanCode + "\" already exists.");
        }
        FundSource source = new FundSource();
        source.setCode(cleanCode);
        source.setName(cleanName);
        source.setDescription(trimToNull(description));
        store.getFundSources().add(source);
        auditService.log("FUND_SOURCE_CREATED", "FundSource", source.getId(),
                "{\"code\":\"" + escape(source.getCode()) + "\",\"name\":\"" + escape(source.getName()) + "\"}");
        return source;
    }

    public void updateFundSource(FundSource source, String code, String name, String description,
                                 boolean active) {
        RoleGuard.requireFinanceAdmin();
        if (source == null) {
            throw new IllegalArgumentException("Select a source of funds to edit.");
        }
        String cleanCode = requireText(code, "Source code");
        String cleanName = requireText(name, "Source name");
        FundSource existing = findFundSourceByCode(cleanCode);
        if (existing != null && !existing.getId().equals(source.getId())) {
            throw new IllegalArgumentException("A source of funds with code \"" + cleanCode + "\" already exists.");
        }
        String actor = AppConfig.getInstance().getCurrentUser();
        String oldCode = source.getCode();
        String oldName = source.getName();
        String oldDescription = source.getDescription();
        boolean oldActive = source.isActive();
        source.setCode(cleanCode);
        source.setName(cleanName);
        source.setDescription(trimToNull(description));
        source.setActive(active);
        auditFieldChange("FundSource", source.getId(), "code", oldCode, cleanCode, actor);
        auditFieldChange("FundSource", source.getId(), "name", oldName, cleanName, actor);
        auditFieldChange("FundSource", source.getId(), "description", oldDescription, trimToNull(description), actor);
        auditFieldChange("FundSource", source.getId(), "active", String.valueOf(oldActive), String.valueOf(active), actor);
        auditService.log("FUND_SOURCE_UPDATED", "FundSource", source.getId(),
                "{\"code\":\"" + escape(source.getCode()) + "\",\"active\":" + active + "}");
    }

    public Account createAccount(String code, String name, AccountType accountType,
                                 String fundSourceId, boolean controlAccount) {
        RoleGuard.requireFinanceAdmin();
        String cleanCode = requireText(code, "Account code");
        String cleanName = requireText(name, "Account name");
        if (accountType == null) {
            throw new IllegalArgumentException("Select an account type.");
        }
        if (findAccountByCode(cleanCode) != null) {
            throw new IllegalArgumentException("An account with code \"" + cleanCode + "\" already exists.");
        }
        validateFundSource(fundSourceId);
        Account account = new Account();
        account.setCode(cleanCode);
        account.setName(cleanName);
        account.setAccountType(accountType);
        account.setFundSourceId(fundSourceId);
        account.setControlAccount(controlAccount);
        account.setActive(true);
        store.getAccounts().add(account);
        auditService.log("SCHOOL_ACCOUNT_CREATED", "Account", account.getId(),
                "{\"code\":\"" + escape(account.getCode()) + "\",\"name\":\"" + escape(account.getName())
                        + "\",\"type\":\"" + accountType.name() + "\"}");
        return account;
    }

    public void updateAccount(Account account, String code, String name, AccountType accountType,
                              String fundSourceId, boolean active, boolean controlAccount) {
        RoleGuard.requireFinanceAdmin();
        if (account == null) {
            throw new IllegalArgumentException("Select an account to edit.");
        }
        String cleanCode = requireText(code, "Account code");
        String cleanName = requireText(name, "Account name");
        if (accountType == null) {
            throw new IllegalArgumentException("Select an account type.");
        }
        Account existing = findAccountByCode(cleanCode);
        if (existing != null && !existing.getId().equals(account.getId())) {
            throw new IllegalArgumentException("An account with code \"" + cleanCode + "\" already exists.");
        }
        validateFundSource(fundSourceId);
        String actor = AppConfig.getInstance().getCurrentUser();
        String oldCode = account.getCode();
        String oldName = account.getName();
        AccountType oldType = account.getAccountType();
        String oldFundSourceId = account.getFundSourceId();
        boolean oldActive = account.isActive();
        boolean oldControl = account.isControlAccount();
        account.setCode(cleanCode);
        account.setName(cleanName);
        account.setAccountType(accountType);
        account.setFundSourceId(fundSourceId);
        account.setActive(active);
        account.setControlAccount(controlAccount);
        auditFieldChange("Account", account.getId(), "code", oldCode, cleanCode, actor);
        auditFieldChange("Account", account.getId(), "name", oldName, cleanName, actor);
        auditFieldChange("Account", account.getId(), "accountType", oldType == null ? null : oldType.name(), accountType.name(), actor);
        auditFieldChange("Account", account.getId(), "fundSourceId", oldFundSourceId, fundSourceId, actor);
        auditFieldChange("Account", account.getId(), "active", String.valueOf(oldActive), String.valueOf(active), actor);
        auditFieldChange("Account", account.getId(), "controlAccount", String.valueOf(oldControl), String.valueOf(controlAccount), actor);
        auditService.log("SCHOOL_ACCOUNT_UPDATED", "Account", account.getId(),
                "{\"code\":\"" + escape(account.getCode()) + "\",\"active\":" + active
                        + ",\"type\":\"" + accountType.name() + "\"}");
    }

    public void setAccountActive(Account account, boolean active) {
        RoleGuard.requireFinanceAdmin();
        if (account == null) {
            throw new IllegalArgumentException("Select an account to update.");
        }
        account.setActive(active);
        auditService.log(active ? "SCHOOL_ACCOUNT_ACTIVATED" : "SCHOOL_ACCOUNT_DEACTIVATED",
                "Account", account.getId(), "{\"code\":\"" + escape(account.getCode()) + "\"}");
    }

    public void setFundSourceActive(FundSource source, boolean active) {
        RoleGuard.requireFinanceAdmin();
        if (source == null) {
            throw new IllegalArgumentException("Select a source of funds to update.");
        }
        source.setActive(active);
        auditService.log(active ? "FUND_SOURCE_ACTIVATED" : "FUND_SOURCE_DEACTIVATED",
                "FundSource", source.getId(), "{\"code\":\"" + escape(source.getCode()) + "\"}");
    }

    /** Human-readable label for an account's funding source, or an empty string. */
    public String fundSourceLabel(String fundSourceId) {
        return store.findFundSourceById(fundSourceId)
                .map(FundSource::getName)
                .orElse("");
    }

    /** Persists any in-place edits made through the UI. */
    public void save() {
        PersistenceService.getInstance().saveAll();
    }

    private void auditFieldChange(String entityType, String entityId, String fieldName,
                                 Object oldValue, Object newValue, String changedBy) {
        if (!Objects.equals(oldValue, newValue)) {
            auditService.logFieldChange(entityType, entityId, fieldName,
                    oldValue == null ? null : String.valueOf(oldValue),
                    newValue == null ? null : String.valueOf(newValue),
                    changedBy);
        }
    }

    private FundSource findFundSourceByCode(String code) {
        return store.findFundSourceByCode(code).orElse(null);
    }

    private Account findAccountByCode(String code) {
        return store.getAccounts().stream()
                .filter(a -> a.getCode() != null && a.getCode().equalsIgnoreCase(code))
                .findFirst().orElse(null);
    }

    private void validateFundSource(String fundSourceId) {
        if (fundSourceId != null && !fundSourceId.isBlank()
                && store.findFundSourceById(fundSourceId).isEmpty()) {
            throw new IllegalArgumentException("The selected source of funds no longer exists.");
        }
    }

    private static String requireText(String value, String label) {
        if (value == null || value.trim().isEmpty()) {
            throw new IllegalArgumentException(label + " is required.");
        }
        return value.trim();
    }

    private static String trimToNull(String value) {
        if (value == null || value.trim().isEmpty()) {
            return null;
        }
        return value.trim();
    }

    private static String escape(String value) {
        return value == null ? "" : value.replace("\\", "\\\\").replace("\"", "'");
    }
}
