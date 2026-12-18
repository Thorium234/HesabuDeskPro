package com.schaccs.service;

import com.schaccs.AuthenticatedTestSession;
import com.schaccs.enums.BoardingStatus;
import com.schaccs.enums.StudentStatus;
import com.schaccs.enums.UserRole;
import com.schaccs.model.student.Student;
import com.schaccs.repository.PersistenceService;
import com.schaccs.service.finance.BackupService;
import com.schaccs.service.finance.PostRestoreVerificationService;
import com.schaccs.service.finance.PostRestoreVerificationService.VerificationReport;
import com.schaccs.store.StudentStore;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PostRestoreVerificationTest {

    private AuthenticatedTestSession session;
    private Path backupFile;

    @BeforeEach
    void setUp() throws Exception {
        PersistenceService.getInstance().clearAll();
        session = AuthenticatedTestSession.as("Test Admin", UserRole.ADMIN);
        backupFile = Files.createTempFile("hesabu-verify-", ".db");
        Files.deleteIfExists(backupFile);
    }

    @AfterEach
    void tearDown() throws Exception {
        if (session != null) {
            session.close();
        }
        PersistenceService.getInstance().clearAll();
        if (backupFile != null) {
            Files.deleteIfExists(backupFile);
        }
    }

    @Test
    void restorePassesAllVerificationChecks() throws Exception {
        Student student = new Student();
        student.setAdmissionNumber("VER-1");
        student.setName("VERIFY STUDENT");
        student.setFormClass("Grade 9");
        student.setBoardingStatus(BoardingStatus.DAY);
        student.setStatus(StudentStatus.ACTIVE);
        student.setAcademicYear(2026);
        StudentStore.getInstance().add(student);
        PersistenceService.getInstance().saveAll();

        BackupService.getInstance().backup(backupFile.toString());
        BackupService.getInstance().restore(backupFile.toString());

        VerificationReport report = new PostRestoreVerificationService().verify();

        assertTrue(report.allPassed(), "Every post-restore check should pass: " + report.summary());
        assertEquals(5, report.checks().size());
        assertEquals(5, report.passedCount());
        assertEquals(0, report.failedCount());
        assertTrue(report.checks().stream().anyMatch(c -> c.name().equals("Database schema")));
        assertTrue(report.checks().stream().anyMatch(c -> c.name().equals("Database integrity")));
        assertTrue(report.checks().stream().anyMatch(c -> c.name().equals("Ledger hash chain")));
        assertTrue(report.checks().stream().anyMatch(c -> c.name().equals("Trial balance")));
        assertTrue(report.checks().stream().anyMatch(c -> c.name().equals("Data loaded")));
    }
}
