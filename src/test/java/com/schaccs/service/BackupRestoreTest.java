package com.schaccs.service;

import com.schaccs.AuthenticatedTestSession;
import com.schaccs.enums.UserRole;
import com.schaccs.model.student.Student;
import com.schaccs.repository.PersistenceService;
import com.schaccs.service.finance.BackupService;
import com.schaccs.store.StudentStore;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BackupRestoreTest {

    private AuthenticatedTestSession session;
    private Path backupFile;

    @BeforeEach
    void setUp() throws Exception {
        PersistenceService.getInstance().clearAll();
        session = AuthenticatedTestSession.as("Test Admin", UserRole.ADMIN);
        backupFile = Files.createTempFile("hesabu-backup-", ".db");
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
    void backupAndRestoreRoundTripsData() throws Exception {
        Student first = new Student();
        first.setAdmissionNumber("BKP-1");
        first.setName("BACKUP STUDENT");
        first.setFormClass("Grade 10");
        first.setBoardingStatus(com.schaccs.enums.BoardingStatus.DAY);
        first.setStatus(com.schaccs.enums.StudentStatus.ACTIVE);
        first.setAcademicYear(2026);
        StudentStore.getInstance().add(first);
        PersistenceService.getInstance().saveAll();

        BackupService.getInstance().backup(backupFile.toString());
        assertTrue(Files.exists(backupFile) && Files.size(backupFile) > 0);

        // Add a second student after the backup
        Student second = new Student();
        second.setAdmissionNumber("BKP-2");
        second.setName("POST-BACKUP STUDENT");
        second.setFormClass("Grade 10");
        second.setBoardingStatus(com.schaccs.enums.BoardingStatus.DAY);
        second.setStatus(com.schaccs.enums.StudentStatus.ACTIVE);
        second.setAcademicYear(2026);
        StudentStore.getInstance().add(second);
        PersistenceService.getInstance().saveAll();
        assertEquals(2, StudentStore.getInstance().getStudents().size());

        // Restore must bring back only the pre-backup state
        BackupService.getInstance().restore(backupFile.toString());
        assertEquals(1, StudentStore.getInstance().getStudents().size(),
                "Restore must remove changes made after the backup");
        assertTrue(StudentStore.getInstance().getStudents().stream()
                .anyMatch(s -> "BKP-1".equals(s.getAdmissionNumber())));
    }
}