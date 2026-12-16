package com.schaccs.service;

import com.schaccs.AuthenticatedTestSession;
import com.schaccs.config.CurrencyConfig;
import com.schaccs.enums.BoardingStatus;
import com.schaccs.enums.StudentStatus;
import com.schaccs.enums.UserRole;
import com.schaccs.model.finance.Account;
import com.schaccs.model.student.Student;
import com.schaccs.model.student.StudentFeeLedger;
import com.schaccs.repository.Database;
import com.schaccs.repository.PersistenceService;
import com.schaccs.service.student.StudentService;
import com.schaccs.store.AccountStore;
import com.schaccs.store.StudentStore;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class StudentEditPersistenceTest {

    private AuthenticatedTestSession session;
    private StudentService studentService;

    @BeforeEach
    void setUp() {
        PersistenceService.getInstance().clearAll();
        session = AuthenticatedTestSession.as("Test Bursar", UserRole.BURSAR);
        studentService = new StudentService();
        AccountStore.getInstance().seedDefaultAccounts();
    }

    @AfterEach
    void tearDown() {
        if (session != null) {
            session.close();
        }
        PersistenceService.getInstance().clearAll();
        Database.getInstance().close();
    }

    @Test
    void changingAdmissionNumberKeepsRecordsAndSurvivesReload() {
        Student student = new Student();
        student.setAdmissionNumber("4617");
        student.setName("GODGIVER WEKESA");
        student.setFormClass("Grade 10");
        student.setStream("A");
        student.setGender("Male");
        student.setBoardingStatus(BoardingStatus.DAY);
        student.setStatus(StudentStatus.ACTIVE);
        student.setAcademicYear(2026);
        assertTrue(studentService.addStudent(student).isEmpty());

        StudentFeeLedger ledger = StudentStore.getInstance().getLedger(student.getId());
        ledger.charge("TUITION", CurrencyConfig.money("5000"));
        ledger.pay("TUITION", CurrencyConfig.money("2000"));
        PersistenceService.getInstance().saveAll();

        Student before = Student.withId(student.getId());
        before.setAdmissionNumber("4617");
        before.setName("GODGIVER WEKESA");
        before.setFormClass("Grade 10");
        before.setStream("A");
        before.setGender("Male");
        before.setBoardingStatus(BoardingStatus.DAY);
        before.setStatus(StudentStatus.ACTIVE);
        before.setAcademicYear(2026);

        student.setAdmissionNumber("2026/4617");
        student.setStream("B");
        List<String> errors = studentService.updateStudent(student, before);
        assertTrue(errors.isEmpty(), "Update must succeed: " + errors);

        Student saved = StudentStore.getInstance().findByAdmissionNumber("2026/4617").orElseThrow();
        assertEquals(student.getId(), saved.getId(), "The student id must not change");
        assertEquals("B", saved.getStream());
        assertEquals(CurrencyConfig.money("3000").compareTo(
                StudentStore.getInstance().getLedger(student.getId()).getBalance()), 0,
                "Financial balance stays attached to the same student");

        PersistenceService.getInstance().loadAll();
        Student reloaded = StudentStore.getInstance().findByAdmissionNumber("2026/4617").orElseThrow();
        assertEquals(student.getId(), reloaded.getId(), "The edited admission number is persisted");
        assertEquals("B", reloaded.getStream());
        assertEquals(CurrencyConfig.money("3000").compareTo(
                StudentStore.getInstance().getLedger(reloaded.getId()).getBalance()), 0);
    }

    @Test
    void saveReconcilesAccountsThatShareACodeWithDifferentIds() {
        AccountStore.getInstance().clear();
        Account first = new Account();
        first.setCode("CASH");
        first.setName("Cash at Bank");
        AccountStore.getInstance().getAccounts().add(first);
        PersistenceService.getInstance().saveAll();

        // Simulate an older database seeded again with fresh account ids:
        // the in-memory account keeps the same code but has a different id.
        AccountStore.getInstance().clear();
        AccountStore.getInstance().seedDefaultAccounts();
        Account replacement = AccountStore.getInstance().findAccountByCode("CASH").orElseThrow();
        assertNotEquals(first.getId(), replacement.getId());

        Account duplicate = new Account();
        duplicate.setCode("CASH");
        duplicate.setName("Duplicate Cash");
        AccountStore.getInstance().getAccounts().add(duplicate);

        Student student = new Student();
        student.setAdmissionNumber("9001");
        student.setName("PERSISTENCE CHECK");
        student.setFormClass("Grade 10");
        student.setBoardingStatus(BoardingStatus.DAY);
        student.setStatus(StudentStatus.ACTIVE);
        student.setAcademicYear(2026);
        StudentStore.getInstance().add(student);

        assertDoesNotThrow(() -> PersistenceService.getInstance().saveAll(),
                "Saving must not fail on a duplicate account code");
    }
}
