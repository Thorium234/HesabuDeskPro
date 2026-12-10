package com.schaccs.util;

import com.schaccs.repository.Database;
import com.schaccs.repository.PersistenceService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The automatic backup must be a complete SQLite database, not a partial
 * spreadsheet export. This test writes a snapshot and opens it independently to
 * prove it is a readable, restorable database.
 */
class DisasterRecoveryEngineTest {

    private Path backupRoot;

    @BeforeEach
    void setUp() throws Exception {
        backupRoot = Path.of("target", "test-backups-" + UUID.randomUUID());
        System.setProperty("schaccs.backup.dir", backupRoot.toAbsolutePath().toString());
        Database.getInstance().getConnection();
    }

    @AfterEach
    void tearDown() throws Exception {
        System.clearProperty("schaccs.backup.dir");
        PersistenceService.getInstance().clearAll();
        Database.getInstance().close();
        if (Files.exists(backupRoot)) {
            try (var paths = Files.walk(backupRoot)) {
                paths.sorted(java.util.Comparator.reverseOrder()).forEach(p -> {
                    try {
                        Files.deleteIfExists(p);
                    } catch (Exception ignored) {
                    }
                });
            }
        }
    }

    @Test
    void backupNowWritesACompleteRestorableSqliteDatabase() throws Exception {
        DisasterRecoveryEngine.getInstance().backupNow();

        Path backup;
        try (var files = Files.walk(backupRoot)) {
            List<Path> found = files.filter(p -> p.getFileName().toString().endsWith(".db"))
                    .toList();
            assertEquals(1, found.size(), "Exactly one database snapshot expected");
            backup = found.get(0);
        }

        assertTrue(Files.size(backup) > 0, "Backup file must not be empty");
        byte[] header = new byte[16];
        try (var in = Files.newInputStream(backup)) {
            assertEquals(16, in.read(header));
        }
        assertEquals("SQLite format 3\0", new String(header, StandardCharsets.US_ASCII));

        try (Connection conn = DriverManager.getConnection("jdbc:sqlite:" + backup.toAbsolutePath());
             Statement st = conn.createStatement();
             ResultSet rs = st.executeQuery("PRAGMA integrity_check")) {
            assertTrue(rs.next());
            assertEquals("ok", rs.getString(1));
        }
        try (Connection conn = DriverManager.getConnection("jdbc:sqlite:" + backup.toAbsolutePath());
             Statement st = conn.createStatement();
             ResultSet rs = st.executeQuery("SELECT COUNT(*) FROM meta")) {
            assertTrue(rs.next());
            assertTrue(rs.getInt(1) > 0, "Backup must contain the full application schema");
        }
    }

    @Test
    void backupKeepsTheNewestSnapshotForTheDay() throws Exception {
        DisasterRecoveryEngine engine = DisasterRecoveryEngine.getInstance();
        engine.backupNow();
        engine.backupNow();

        try (var files = Files.walk(backupRoot)) {
            assertEquals(1,
                    files.filter(p -> p.getFileName().toString().endsWith(".db")).count(),
                    "Repeated backups on the same day replace the stale file");
        }
    }
}
