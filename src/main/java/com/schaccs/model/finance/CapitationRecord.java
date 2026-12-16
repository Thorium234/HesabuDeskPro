package com.schaccs.model.finance;

import com.schaccs.config.CurrencyConfig;
import com.schaccs.enums.AcademicTerm;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Objects;
import java.util.UUID;

/**
 * Government capitation expected vs received for one academic year, term and
 * vote head (Tuition, Operations, Infrastructure, ...).
 */
public class CapitationRecord {

    private final String id;
    private int academicYear;
    private AcademicTerm term;
    private String voteheadCode;
    private String voteheadName;
    private BigDecimal expectedAmount = CurrencyConfig.zero();
    private BigDecimal receivedAmount = CurrencyConfig.zero();
    private LocalDate dateReceived;
    private String bankAccountType;
    private String reference;
    private String notes;

    public CapitationRecord() {
        this.id = UUID.randomUUID().toString();
    }

    private CapitationRecord(String id) {
        this.id = id != null ? id : UUID.randomUUID().toString();
    }

    public static CapitationRecord withId(String id) {
        return new CapitationRecord(id);
    }

    public String getId() { return id; }

    public int getAcademicYear() { return academicYear; }
    public void setAcademicYear(int academicYear) { this.academicYear = academicYear; }

    public AcademicTerm getTerm() { return term; }
    public void setTerm(AcademicTerm term) { this.term = term; }

    public String getVoteheadCode() { return voteheadCode; }
    public void setVoteheadCode(String voteheadCode) { this.voteheadCode = voteheadCode; }

    public String getVoteheadName() { return voteheadName; }
    public void setVoteheadName(String voteheadName) { this.voteheadName = voteheadName; }

    public BigDecimal getExpectedAmount() { return expectedAmount; }
    public void setExpectedAmount(BigDecimal expectedAmount) {
        this.expectedAmount = CurrencyConfig.money(expectedAmount);
    }

    public BigDecimal getReceivedAmount() { return receivedAmount; }
    public void setReceivedAmount(BigDecimal receivedAmount) {
        this.receivedAmount = CurrencyConfig.money(receivedAmount);
    }

    public LocalDate getDateReceived() { return dateReceived; }
    public void setDateReceived(LocalDate dateReceived) { this.dateReceived = dateReceived; }

    public String getBankAccountType() { return bankAccountType; }
    public void setBankAccountType(String bankAccountType) { this.bankAccountType = bankAccountType; }

    public String getReference() { return reference; }
    public void setReference(String reference) { this.reference = reference; }

    public String getNotes() { return notes; }
    public void setNotes(String notes) { this.notes = notes; }

    /** Expected minus received (negative means over-received). */
    public BigDecimal getVariance() {
        return CurrencyConfig.money(expectedAmount.subtract(receivedAmount));
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof CapitationRecord that)) return false;
        return Objects.equals(id, that.id);
    }

    @Override
    public int hashCode() {
        return Objects.hash(id);
    }
}
