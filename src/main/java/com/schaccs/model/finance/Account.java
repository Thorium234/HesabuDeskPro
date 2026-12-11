package com.schaccs.model.finance;

import com.schaccs.enums.AccountType;
import com.schaccs.enums.NormalBalance;
import com.schaccs.enums.StatementCategory;

import java.util.UUID;
import java.util.Objects;

public class Account {

    private final String id;
    private String code;
    private String name;
    private String parentId;
    private AccountType accountType;
    private NormalBalance normalBalance;
    private StatementCategory statementCategory;
    private String fundSourceId;
    private boolean active = true;
    private boolean isControlAccount;

    public Account() {
        this.id = UUID.randomUUID().toString();
    }

    private Account(String id) {
        this.id = id != null ? id : UUID.randomUUID().toString();
    }

    public static Account withId(String id) {
        return new Account(id);
    }

    public String getId() { return id; }
    public String getCode() { return code; }
    public void setCode(String code) { this.code = code; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public String getParentId() { return parentId; }
    public void setParentId(String parentId) { this.parentId = parentId; }
    public AccountType getAccountType() { return accountType; }
    public void setAccountType(AccountType accountType) {
        this.accountType = accountType;
        if (accountType != null) {
            this.normalBalance = accountType.getNormalBalance();
            this.statementCategory = accountType.getStatementCategory();
        }
    }
    public NormalBalance getNormalBalance() { return normalBalance; }
    public void setNormalBalance(NormalBalance normalBalance) { this.normalBalance = normalBalance; }
    public StatementCategory getStatementCategory() { return statementCategory; }
    public void setStatementCategory(StatementCategory statementCategory) { this.statementCategory = statementCategory; }
    public String getFundSourceId() { return fundSourceId; }
    public void setFundSourceId(String fundSourceId) { this.fundSourceId = fundSourceId; }
    public boolean isActive() { return active; }
    public void setActive(boolean active) { this.active = active; }
    public boolean isControlAccount() { return isControlAccount; }
    public void setControlAccount(boolean controlAccount) { isControlAccount = controlAccount; }

    @Override
    public String toString() { return code + " - " + name; }
    
    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof Account that)) return false;
        return Objects.equals(id, that.id);
    }

    @Override
    public int hashCode() {
        return Objects.hash(id);
    }
}
