package com.schaccs.service.finance;

import com.schaccs.repository.Database;
import com.schaccs.repository.PersistenceService;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;

/**
 * Whole-database backup and restore.
 *
 * <p>A backup is produced with {@code VACUUM INTO}, which writes a complete,
 * consistent SQLite file (including everything currently in the WAL). Restore
 * validates the candidate file and removes stale {@code -wal}/{@code -shm}
 * sidecars, because replaying an old WAL over a freshly restored database can
 * corrupt it or resurrect deleted rows.
 */
public final class BackupService {

    private static final byte[] SQLITE_HEADER =
            "SQLite format 3\0".getBytes(StandardCharsets.US_ASCII);

    private static final BackupService INSTANCE = new BackupService();

    public BackupService() {
    }

    public static BackupService getInstance() {
        return INSTANCE;
    }

    /**
     * Manual backup initiated by a signed-in user. Automatic snapshots use
     * {@link #backup(String)} directly because they can run without an
     * interactive session.
     */
    public void backupAuthorized(String filePath) throws SQLException, IOException {
        com.schaccs.util.RoleGuard.requireFinanceAdmin();
        backup(filePath);
    }

    /**
     * Restore is destructive and restricted to administrators. Callers must
     * also obtain an explicit typed confirmation before invoking this method.
     */
    public void restoreAuthorized(String filePath) throws SQLException, IOException {
        com.schaccs.util.RoleGuard.requireAdministrator();
        restore(filePath);
    }

    public synchronized void backup(String filePath) throws SQLException, IOException {
        PersistenceService.getInstance().saveAll();
        Path target = Path.of(filePath);
        if (target.getParent() != null) {
            Files.createDirectories(target.getParent());
        }
        // A failed VACUUM INTO must not silently overwrite a previous good file.
        Files.deleteIfExists(target);
        try (Connection conn = Database.getInstance().getConnection();
             PreparedStatement ps = conn.prepareStatement("VACUUM INTO ?")) {
            ps.setString(1, target.toAbsolutePath().toString());
            ps.execute();
        }
    }

    public synchronized void restore(String filePath) throws SQLException, IOException {
        Path backupPath = Path.of(filePath);
        if (!Files.isRegularFile(backupPath)) {
            throw new IOException("Backup file does not exist: " + backupPath);
        }
        if (Files.size(backupPath) == 0) {
            throw new IOException("Backup file is empty: " + backupPath);
        }
        verifySqliteHeader(backupPath);

        Database database = Database.getInstance();
        Path dbPath = database.getDatabasePath();
        Path staged = dbPath.resolveSibling(dbPath.getFileName() + ".restore-tmp");

        // Prove the candidate is a readable, non-corrupt database before
        // touching the live file.
        Files.copy(backupPath, staged, StandardCopyOption.REPLACE_EXISTING);
        try {
            integrityCheck(staged);
        } catch (SQLException | IOException e) {
            Files.deleteIfExists(staged);
            throw e;
        }

        database.close();
        try {
            removeSidecars(dbPath);
            moveReplacing(staged, dbPath);
            // The restored file must not inherit the old WAL/SHM.
            removeSidecars(dbPath);
        } finally {
            Files.deleteIfExists(staged);
            database.reopenConnection();
        }
        PersistenceService.getInstance().loadAll();
    }

    public Path getDatabasePath() {
        return Database.getInstance().getDatabasePath();
    }

    public long getBackupSize(String filePath) throws IOException {
        return Files.size(Path.of(filePath));
    }

    private static void verifySqliteHeader(Path file) throws IOException {
        byte[] header = new byte[SQLITE_HEADER.length];
        try (InputStream in = Files.newInputStream(file)) {
            int read = in.read(header);
            if (read != SQLITE_HEADER.length) {
                throw new IOException("Backup is too small to be a SQLite database: " + file);
            }
        }
        for (int i = 0; i < SQLITE_HEADER.length; i++) {
            if (header[i] != SQLITE_HEADER[i]) {
                throw new IOException("Backup is not a SQLite database: " + file);
            }
        }
    }

    private static void integrityCheck(Path dbFile) throws SQLException, IOException {
        try (Connection conn = java.sql.DriverManager.getConnection("jdbc:sqlite:" + dbFile);
             Statement st = conn.createStatement();
             ResultSet rs = st.executeQuery("PRAGMA integrity_check")) {
            String result = rs.next() ? rs.getString(1) : "no result";
            if (!"ok".equalsIgnoreCase(result)) {
                throw new SQLException("Backup integrity check failed: " + result);
            }
        } finally {
            removeSidecars(dbFile);
        }
    }

    private static void moveReplacing(Path source, Path target) throws IOException {
        try {
            Files.move(source, target, StandardCopyOption.REPLACE_EXISTING,
                    StandardCopyOption.ATOMIC_MOVE);
        } catch (java.nio.file.AtomicMoveNotSupportedException e) {
            Files.move(source, target, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    private static void removeSidecars(Path dbPath) {
        for (String suffix : new String[]{"-wal", "-shm"}) {
            try {
                Files.deleteIfExists(dbPath.resolveSibling(dbPath.getFileName() + suffix));
            } catch (IOException ignored) {
                // Best effort: if a sidecar cannot be removed the restore will
                // still be followed by an integrity check on next open.
            }
        }
    }
}
