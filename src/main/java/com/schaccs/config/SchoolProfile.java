package com.schaccs.config;

import com.schaccs.enums.PaymentMode;

import java.math.BigDecimal;
import java.util.Arrays;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.Set;

/**
 * School identity and banking details configured for this installation.
 */
public final class SchoolProfile {

    private String schoolName = "School Finance Management";
    private String location = "";
    private String ministry = "Ministry of Education";
    private String principal = "";
    private String bankName = "";
    private String bankAccount = "";
    private String payBill = "";
    private String payBillAccount = "";
    private String cashPolicy = "";
    private int academicYear = 2026;
    private long nextReceiptNumber = 1001;
    private long nextVoucherNumber = 1001;
    private boolean siblingDiscountEnabled = false;
    private BigDecimal siblingDiscountRate = CurrencyConfig.money("0.10");
    private String logoPath;
    private String stampPath;
    private String signaturePath;
    private boolean pdfStampEnabled = true;
    private final Set<PaymentMode> enabledPaymentModes =
            new LinkedHashSet<>(Arrays.asList(PaymentMode.values()));
    private long nextProcurementRequestNumber = 1001;
    private long nextTenderNumber = 1001;
    private long nextContractNumber = 1001;
    private long nextSupplierNumber = 1001;

    // Footer text printed on receipts. Added to resolve compilation where ReceiptTemplate calls getReceiptFooter().
    private String receiptFooter = "Thank you for your payment.";

    public String getSchoolName() {
        return schoolName;
    }

    public void setSchoolName(String schoolName) {
        this.schoolName = schoolName;
    }

    public String getLocation() {
        return location;
    }

    public void setLocation(String location) {
        this.location = location;
    }

    public String getMinistry() {
        return ministry;
    }

    public void setMinistry(String ministry) {
        this.ministry = ministry;
    }

    public String getPrincipal() {
        return principal;
    }

    public void setPrincipal(String principal) {
        this.principal = principal;
    }

    public String getBankName() {
        return bankName;
    }

    public void setBankName(String bankName) {
        this.bankName = bankName;
    }

    public String getBankAccount() {
        return bankAccount;
    }

    public void setBankAccount(String bankAccount) {
        this.bankAccount = bankAccount;
    }

    public String getPayBill() {
        return payBill;
    }

    public void setPayBill(String payBill) {
        this.payBill = payBill;
    }

    public String getPayBillAccount() {
        return payBillAccount;
    }

    public void setPayBillAccount(String payBillAccount) {
        this.payBillAccount = payBillAccount;
    }

    public String getCashPolicy() {
        return cashPolicy;
    }

    public void setCashPolicy(String cashPolicy) {
        this.cashPolicy = cashPolicy;
    }

    public String getReceiptFooter() {
        return receiptFooter;
    }

    public void setReceiptFooter(String receiptFooter) {
        this.receiptFooter = receiptFooter;
    }

    public int getAcademicYear() {
        return academicYear;
    }

    public void setAcademicYear(int academicYear) {
        this.academicYear = academicYear;
    }

    public long getNextReceiptNumber() {
        return nextReceiptNumber;
    }

    public void setNextReceiptNumber(long nextReceiptNumber) {
        this.nextReceiptNumber = nextReceiptNumber;
    }

    public synchronized long allocateReceiptNumber() {
        return nextReceiptNumber++;
    }

    private long nextCreditNoteNumber = 1;

    public synchronized long allocateCreditNoteNumber() {
        return nextCreditNoteNumber++;
    }

    private long nextWriteOffNumber = 1;

    public synchronized long allocateWriteOffNumber() {
        return nextWriteOffNumber++;
    }

    public long getNextVoucherNumber() {
        return nextVoucherNumber;
    }

    public void setNextVoucherNumber(long nextVoucherNumber) {
        this.nextVoucherNumber = nextVoucherNumber;
    }

    public synchronized long allocateVoucherNumber() {
        return nextVoucherNumber++;
    }

    public boolean isSiblingDiscountEnabled() {
        return siblingDiscountEnabled;
    }

    public void setSiblingDiscountEnabled(boolean siblingDiscountEnabled) {
        this.siblingDiscountEnabled = siblingDiscountEnabled;
    }

    public BigDecimal getSiblingDiscountRate() {
        return siblingDiscountRate;
    }

    public void setSiblingDiscountRate(BigDecimal siblingDiscountRate) {
        this.siblingDiscountRate = CurrencyConfig.money(siblingDiscountRate);
    }

    public String getLogoPath() {
        return logoPath;
    }

    public void setLogoPath(String logoPath) {
        this.logoPath = logoPath;
    }

    public String getStampPath() {
        return stampPath;
    }

    public void setStampPath(String stampPath) {
        this.stampPath = stampPath;
    }

    public String getSignaturePath() {
        return signaturePath;
    }

    public void setSignaturePath(String signaturePath) {
        this.signaturePath = signaturePath;
    }

    public boolean isPdfStampEnabled() {
        return pdfStampEnabled;
    }

    public void setPdfStampEnabled(boolean pdfStampEnabled) {
        this.pdfStampEnabled = pdfStampEnabled;
    }

    public Set<PaymentMode> getEnabledPaymentModes() {
        return enabledPaymentModes;
    }

    public void setEnabledPaymentModes(Collection<PaymentMode> modes) {
        enabledPaymentModes.clear();
        if (modes != null) {
            enabledPaymentModes.addAll(modes);
        }
    }

    public long getNextProcurementRequestNumber() {
        return nextProcurementRequestNumber;
    }

    public void setNextProcurementRequestNumber(long nextProcurementRequestNumber) {
        this.nextProcurementRequestNumber = nextProcurementRequestNumber;
    }

    public synchronized long allocateProcurementRequestNumber() {
        return nextProcurementRequestNumber++;
    }

    public long getNextTenderNumber() {
        return nextTenderNumber;
    }

    public void setNextTenderNumber(long nextTenderNumber) {
        this.nextTenderNumber = nextTenderNumber;
    }

    public synchronized long allocateTenderNumber() {
        return nextTenderNumber++;
    }

    public long getNextContractNumber() {
        return nextContractNumber;
    }

    public void setNextContractNumber(long nextContractNumber) {
        this.nextContractNumber = nextContractNumber;
    }

    public synchronized long allocateContractNumber() {
        return nextContractNumber++;
    }

    /** Restores every school setting to a fresh-install default (used by System Reset). */
    public void resetToDefaults() {
        schoolName = "School Finance Management";
        location = "";
        ministry = "Ministry of Education";
        principal = "";
        bankName = "";
        bankAccount = "";
        payBill = "";
        payBillAccount = "";
        cashPolicy = "";
        academicYear = 2026;
        nextReceiptNumber = 1001;
        nextVoucherNumber = 1001;
        siblingDiscountEnabled = false;
        siblingDiscountRate = CurrencyConfig.money("0.10");
        logoPath = null;
        stampPath = null;
        signaturePath = null;
        pdfStampEnabled = true;
        enabledPaymentModes.clear();
        enabledPaymentModes.addAll(Arrays.asList(PaymentMode.values()));
        nextProcurementRequestNumber = 1001;
        nextTenderNumber = 1001;
        nextContractNumber = 1001;
        nextSupplierNumber = 1001;
        receiptFooter = "Thank you for your payment.";
        nextCreditNoteNumber = 1;
        nextWriteOffNumber = 1;
    }

    public long getNextSupplierNumber() {
        return nextSupplierNumber;
    }

    public void setNextSupplierNumber(long nextSupplierNumber) {
        this.nextSupplierNumber = nextSupplierNumber;
    }

    public synchronized long allocateSupplierNumber() {
        return nextSupplierNumber++;
    }
}
