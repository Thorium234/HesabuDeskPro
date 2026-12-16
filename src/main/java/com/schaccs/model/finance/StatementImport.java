package com.schaccs.model.finance;

import com.schaccs.config.CurrencyConfig;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.UUID;

/**
 * Record of an imported bank statement file (SHA-256 fingerprint) so the same
 * file can never be imported twice.
 */
public class StatementImport {

    private final String id;
    private String fileHash;
    private String fileName;
    private String bankAccountType;
    private LocalDateTime importedAt = LocalDateTime.now();
    private String importedBy;
    private int lineCount;
    private BigDecimal totalCredit = CurrencyConfig.zero();
    private BigDecimal totalDebit = CurrencyConfig.zero();

    public StatementImport() {
        this.id = UUID.randomUUID().toString();
    }

    private StatementImport(String id) {
        this.id = id != null ? id : UUID.randomUUID().toString();
    }

    public static StatementImport withId(String id) {
        return new StatementImport(id);
    }

    public String getId() { return id; }
    public String getFileHash() { return fileHash; }
    public void setFileHash(String fileHash) { this.fileHash = fileHash; }
    public String getFileName() { return fileName; }
    public void setFileName(String fileName) { this.fileName = fileName; }
    public String getBankAccountType() { return bankAccountType; }
    public void setBankAccountType(String bankAccountType) { this.bankAccountType = bankAccountType; }
    public LocalDateTime getImportedAt() { return importedAt; }
    public void setImportedAt(LocalDateTime importedAt) { this.importedAt = importedAt; }
    public String getImportedBy() { return importedBy; }
    public void setImportedBy(String importedBy) { this.importedBy = importedBy; }
    public int getLineCount() { return lineCount; }
    public void setLineCount(int lineCount) { this.lineCount = lineCount; }
    public BigDecimal getTotalCredit() { return totalCredit; }
    public void setTotalCredit(BigDecimal totalCredit) { this.totalCredit = CurrencyConfig.money(totalCredit); }
    public BigDecimal getTotalDebit() { return totalDebit; }
    public void setTotalDebit(BigDecimal totalDebit) { this.totalDebit = CurrencyConfig.money(totalDebit); }
}
