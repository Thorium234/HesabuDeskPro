package com.schaccs.model.finance;

import com.schaccs.config.CurrencyConfig;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Objects;
import java.util.UUID;

/**
 * A single imported row from the bank statement (e.g. National Bank of Kenya
 * .xlsx or .csv export). Represents one bank movement that must be matched
 * against unreconciled cashbook items (deposits in transit / unpresented
 * cheques / direct credits & charges).
 */
public class BankStatementEntry {

    private final String id;
    private LocalDate statementDate;
    private String description;
    private String reference;
    private BigDecimal debit = CurrencyConfig.zero();
    private BigDecimal credit = CurrencyConfig.zero();
    private BigDecimal balance = CurrencyConfig.zero();
    private boolean reconciled;
    private String matchedItemId;
    private String bankAccountType;
    private String admNo;
    private String holderName;
    private String matchingStatus = UNMATCHED;
    private String matchedStudentId;
    private String resolutionNote;
    private boolean archived;
    private boolean receipted;

    public BankStatementEntry() { this.id = UUID.randomUUID().toString(); }

    private BankStatementEntry(String id) { this.id = id != null ? id : UUID.randomUUID().toString(); }

    public static BankStatementEntry withId(String id) { return new BankStatementEntry(id); }

    public static final String UNMATCHED = "UNMATCHED";
    public static final String ALLOCATED = "ALLOCATED";
    public static final String IGNORED = "IGNORED";

    public String getId() { return id; }

    /** Admission number printed on the statement line (tabular statements), may be blank. */
    public String getAdmNo() { return admNo; }
    public void setAdmNo(String admNo) { this.admNo = admNo; }

    /** Student / payer name printed on the statement line. */
    public String getHolderName() { return holderName; }
    public void setHolderName(String holderName) { this.holderName = holderName; }

    /** Allocation workflow status: UNMATCHED, ALLOCATED or IGNORED. */
    public String getMatchingStatus() { return matchingStatus == null || matchingStatus.isBlank() ? UNMATCHED : matchingStatus; }
    public void setMatchingStatus(String matchingStatus) { this.matchingStatus = matchingStatus; }

    public String getMatchedStudentId() { return matchedStudentId; }
    public void setMatchedStudentId(String matchedStudentId) { this.matchedStudentId = matchedStudentId; }

    public String getResolutionNote() { return resolutionNote; }
    public void setResolutionNote(String resolutionNote) { this.resolutionNote = resolutionNote; }

    /** True once the entry has left the active import view (kept in Statement History). */
    public boolean isArchived() { return archived; }
    public void setArchived(boolean archived) { this.archived = archived; }

    /** True once a receipt has been generated for this statement line. */
    public boolean isReceipted() { return receipted; }
    public void setReceipted(boolean receipted) { this.receipted = receipted; }

    public boolean isIgnored() { return IGNORED.equalsIgnoreCase(getMatchingStatus()); }
    public boolean isAllocated() { return ALLOCATED.equalsIgnoreCase(getMatchingStatus()); }
    public LocalDate getStatementDate() { return statementDate; }
    public void setStatementDate(LocalDate statementDate) { this.statementDate = statementDate; }
    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }
    public String getReference() { return reference; }
    public void setReference(String reference) { this.reference = reference; }
    public BigDecimal getDebit() { return debit; }
    public void setDebit(BigDecimal debit) { this.debit = CurrencyConfig.money(debit); }
    public BigDecimal getCredit() { return credit; }
    public void setCredit(BigDecimal credit) { this.credit = CurrencyConfig.money(credit); }
    public BigDecimal getBalance() { return balance; }
    public void setBalance(BigDecimal balance) { this.balance = CurrencyConfig.money(balance); }
    public boolean isReconciled() { return reconciled; }
    public void setReconciled(boolean reconciled) { this.reconciled = reconciled; }
    /** Ledger AccountType name of the school bank account this statement line belongs to. */
    public String getBankAccountType() { return bankAccountType; }
    public void setBankAccountType(String bankAccountType) { this.bankAccountType = bankAccountType; }

    public String getMatchedItemId() { return matchedItemId; }
    public void setMatchedItemId(String matchedItemId) { this.matchedItemId = matchedItemId; }

    public boolean isCredit() { return credit.compareTo(BigDecimal.ZERO) > 0; }
    public boolean isDebit() { return debit.compareTo(BigDecimal.ZERO) > 0; }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof BankStatementEntry that)) return false;
        return Objects.equals(id, that.id);
    }

    @Override
    public int hashCode() {
        return Objects.hash(id);
    }
}
