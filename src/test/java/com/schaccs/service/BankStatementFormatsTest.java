package com.schaccs.service;

import com.schaccs.AuthenticatedTestSession;
import com.schaccs.config.CurrencyConfig;
import com.schaccs.enums.BoardingStatus;
import com.schaccs.enums.StudentStatus;
import com.schaccs.enums.UserRole;
import com.schaccs.model.finance.BankStatementEntry;
import com.schaccs.model.student.Student;
import com.schaccs.repository.PersistenceService;
import com.schaccs.service.finance.BankStatementMatcher;
import com.schaccs.service.finance.BankStatementPdfParser;
import com.schaccs.store.StudentStore;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class BankStatementFormatsTest {

    private AuthenticatedTestSession session;

    @BeforeEach
    void setUp() {
        session = AuthenticatedTestSession.as("Test Bursar", UserRole.BURSAR);
        PersistenceService.getInstance().clearAll();
        StudentStore.getInstance().clear();
    }

    @AfterEach
    void tearDown() {
        PersistenceService.getInstance().clearAll();
        StudentStore.getInstance().clear();
        session.close();
    }

    private Student addStudent(String adm, String name) {
        Student s = new Student();
        s.setAdmissionNumber(adm);
        s.setName(name);
        s.setFormClass("Grade 10");
        s.setStream("A");
        s.setBoardingStatus(BoardingStatus.DAY);
        s.setStatus(StudentStatus.ACTIVE);
        s.setAcademicYear(2026);
        StudentStore.getInstance().add(s);
        return s;
    }

    @Test
    @DisplayName("Format 2: Equity/Co-op style Date | Description | Debit | Credit | Balance")
    void equityStyleSplitColumns() {
        String text = String.join("\n",
                "Equity Bank - Account Statement",
                "Date | Description | Debit | Credit | Balance",
                "16/02/2026 | MPESA FEES ADM NO 4617 GODGIVER WEKESA | | 5,000.00 | 105,000.00",
                "17/02/2026 | BANK CHARGES | 250.00 | | 104,750.00",
                "18/02/2026 | FEES 2026/001 JANE WANJIKU | | 3,000.00 | 107,750.00");
        List<BankStatementEntry> entries = new BankStatementPdfParser().parseText(text);
        assertEquals(3, entries.size());
        BankStatementEntry e1 = entries.get(0);
        assertEquals(LocalDate.of(2026, 2, 16), e1.getStatementDate());
        assertEquals("4617", e1.getAdmNo());
        assertEquals(0, e1.getCredit().compareTo(CurrencyConfig.money("5000")));
        assertEquals(0, e1.getDebit().compareTo(CurrencyConfig.zero()));
        assertEquals(0, e1.getBalance().compareTo(CurrencyConfig.money("105000")));
        assertTrue(e1.getDescription().contains("GODGIVER"));

        BankStatementEntry e2 = entries.get(1);
        assertEquals(0, e2.getDebit().compareTo(CurrencyConfig.money("250")));
        assertEquals(0, e2.getCredit().compareTo(CurrencyConfig.zero()));
        assertEquals(0, e2.getBalance().compareTo(CurrencyConfig.money("104750")));

        BankStatementEntry e3 = entries.get(2);
        assertEquals("2026/001", e3.getAdmNo());
        assertEquals(0, e3.getCredit().compareTo(CurrencyConfig.money("3000")));
    }

    @Test
    @DisplayName("Format 3: single Amount column with CR/DR markers")
    void singleAmountWithCrDr() {
        String text = String.join("\n",
                "Tran Date | Particulars | Amount | Balance",
                "16/02/2026 | Fees 4617 GODGIVER WEKESA | 2,000.00 CR | 127,400.00",
                "17/02/2026 | Ledger fee | 500.00 DR | 126,900.00",
                "18/02/2026 | Fees 4619 CHRISPUS | 1,500.00 | 128,400.00");
        List<BankStatementEntry> entries = new BankStatementPdfParser().parseText(text);
        assertEquals(3, entries.size());
        assertEquals(0, entries.get(0).getCredit().compareTo(CurrencyConfig.money("2000")));
        assertEquals("4617", entries.get(0).getAdmNo());
        assertEquals(0, entries.get(1).getDebit().compareTo(CurrencyConfig.money("500")));
        assertEquals(0, entries.get(1).getCredit().compareTo(CurrencyConfig.zero()));
        assertEquals(0, entries.get(2).getCredit().compareTo(CurrencyConfig.money("1500")));
        assertEquals(0, entries.get(2).getBalance().compareTo(CurrencyConfig.money("128400")));
    }

    @Test
    @DisplayName("Format 4: no-header date-line statement still parses and extracts admission numbers")
    void noHeaderGenericFallback() {
        String text = String.join("\n",
                "16/02/2026 MPESA FEES ADM 4617 GODGIVER WEKESA 2,000.00 127,400.00",
                "17/02/2026 BANK CHARGES LEDGER FEE 500.00 126,900.00");
        List<BankStatementEntry> entries = new BankStatementPdfParser().parseText(text);
        assertEquals(2, entries.size());
        assertEquals("4617", entries.get(0).getAdmNo());
        assertEquals(0, entries.get(0).getCredit().compareTo(CurrencyConfig.money("2000")));
        assertEquals(0, entries.get(1).getDebit().compareTo(CurrencyConfig.money("500")));
        assertEquals(0, entries.get(1).getBalance().compareTo(CurrencyConfig.money("126900")));
    }

    @Test
    @DisplayName("Format 5: row#, time, Reg No, Name, Particulars, Amount, Balance")
    void regNoTableFormat() {
        String text = String.join("\n",
                "Statement of Account",
                "SN Time Reg No Name Particulars Amount Balance",
                "1 16/02/2026 08:36 4617 GODGIVER WEKESA FEES PAYMENT 2,000.00 127,400.00",
                "2 16/02/2026 09:15 4619 CHRISPUS SIFUNA FEES PAYMENT 2,000.00 129,400.00");
        List<BankStatementEntry> entries = new BankStatementPdfParser().parseText(text);
        assertEquals(2, entries.size());
        assertEquals("4617", entries.get(0).getAdmNo());
        assertEquals("GODGIVER WEKESA", entries.get(0).getHolderName());
        assertTrue(entries.get(0).getDescription().contains("FEES PAYMENT"));
        assertEquals(0, entries.get(0).getCredit().compareTo(CurrencyConfig.money("2000")));
        assertEquals(0, entries.get(0).getBalance().compareTo(CurrencyConfig.money("127400")));
    }

    @Test
    @DisplayName("admission numbers extracted from different formats match the registry first")
    void extractedAdmissionMatchesRegistry() {
        addStudent("4617", "GODGIVER WEKESA");
        String text = String.join("\n",
                "Date | Description | Debit | Credit | Balance",
                "16/02/2026 | MPESA FEES ADM NO 4617 GODGIVER WEKESA | | 5,000.00 | 105,000.00",
                "17/02/2026 | MPESA FEES ADM NO 9999 UNKNOWN PERSON | | 5,000.00 | 110,000.00");
        List<BankStatementEntry> entries = new BankStatementPdfParser().parseText(text);
        BankStatementMatcher matcher = new BankStatementMatcher();
        BankStatementMatcher.Match known = matcher.match(entries.get(0));
        assertEquals(BankStatementMatcher.Status.READY, known.status, known.note);
        assertEquals("4617", known.student.getAdmissionNumber());
        BankStatementMatcher.Match unknown = matcher.match(entries.get(1));
        assertEquals(BankStatementMatcher.Status.ADMISSION_NOT_FOUND, unknown.status);
        assertNull(unknown.student);
    }
}
