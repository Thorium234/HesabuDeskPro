package com.schaccs.util;

import com.schaccs.service.finance.BackupService;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Automatic disaster-recovery snapshots.
 *
 * <p>Each snapshot is a complete SQLite database produced by {@code VACUUM
 * INTO}. Earlier releases wrote a handful of Excel sheets that silently
 * omitted most tables and swallowed failures; such a file could not actually
 * restore the application. A real database snapshot captures every table,
 * index and trigger in one consistent, restorable file.
 *
 * <p>Snapshots are kept once per day for {@link #RETENTION_DAYS} days. A backup
 * is also taken hourly, after a batch of posted receipts, and at shutdown.
 */
public final class DisasterRecoveryEngine {

    private static final Logger LOG = Logger.getLogger(DisasterRecoveryEngine.class.getName());
    private static final DateTimeFormatter DIR_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd");
    private static final int RECEIPT_TRIGGER = 20;
    private static final int RETENTION_DAYS = 30;

    private static final DisasterRecoveryEngine INSTANCE = new DisasterRecoveryEngine();

    private final ScheduledExecutorService scheduler = Executors.newSingleThreadScheduledExecutor();
    private int receiptCountSinceLastBackup = 0;
    private volatile boolean started = false;
    private volatile boolean hookInstalled = false;

    private DisasterRecoveryEngine() {
    }

    public static DisasterRecoveryEngine getInstance() {
        return INSTANCE;
    }

    public synchronized void start() {
        if (started) {
            return;
        }
        started = true;
        if (!hookInstalled) {
            Runtime.getRuntime().addShutdownHook(new Thread(this::onAppShutdown,
                    "hesabudeskpro-backup-shutdown"));
            hookInstalled = true;
        }
        scheduler.scheduleAtFixedRate(this::backupNow, 1, 1, TimeUnit.HOURS);
        LOG.info("Automatic database backups enabled (hourly, retention "
                + RETENTION_DAYS + " days)");
    }

    public synchronized void onReceiptPosted() {
        if (!started) {
            return;
        }
        receiptCountSinceLastBackup++;
        if (receiptCountSinceLastBackup >= RECEIPT_TRIGGER) {
            receiptCountSinceLastBackup = 0;
            backupNow();
        }
    }

    /**
     * Writes today's database snapshot. Never throws: a scheduler or shutdown
     * hook must not fail because the disk is full or the file is momentarily
     * locked. Failures are logged so they are visible in the application log.
     */
    public synchronized void backupNow() {
        try {
            Path backupDir = getBackupDir();
            Files.createDirectories(backupDir);
            Path file = backupDir.resolve("schaccs-backup-" + LocalDate.now() + ".db");
            BackupService.getInstance().backup(file.toString());
            enforceRetention(backupDir);
            LOG.fine("Database backup written to " + file);
        } catch (Exception e) {
            LOG.log(Level.WARNING, "Automatic database backup failed", e);
        }
    }

    public void onAppShutdown() {
        synchronized (this) {
            if (!started) {
                return;
            }
            started = false;
        }
        backupNow();
        scheduler.shutdown();
    }

    private Path getBackupDir() {
        String configured = System.getProperty("schaccs.backup.dir");
        String base = System.getProperty("user.home") + java.io.File.separator + "Documents"
                + java.io.File.separator + "HesabuDeskPro_Backups";
        Path root = configured != null && !configured.isBlank()
                ? Path.of(configured).toAbsolutePath().normalize()
                : Path.of(base);
        return root.resolve(LocalDate.now().format(DIR_FMT));
    }

    private void enforceRetention(Path backupDir) {
        try {
            Path parent = backupDir.getParent();
            if (parent == null || !Files.exists(parent)) {
                return;
            }
            LocalDate cutoff = LocalDate.now().minusDays(RETENTION_DAYS);
            try (var dirs = Files.list(parent)) {
                dirs.filter(Files::isDirectory)
                        .filter(d -> d.getFileName().toString().matches("\\d{4}-\\d{2}-\\d{2}"))
                        .filter(d -> {
                            try {
                                return LocalDate.parse(d.getFileName().toString(), DIR_FMT)
                                        .isBefore(cutoff);
                            } catch (Exception e) {
                                return false;
                            }
                        })
                        .forEach(d -> {
                            try (var files = Files.list(d)) {
                                files.forEach(f -> {
                                    try {
                                        Files.deleteIfExists(f);
                                    } catch (Exception ignored) {
                                    }
                                });
                                Files.deleteIfExists(d);
                            } catch (Exception ignored) {
                            }
                        });
            }
        } catch (Exception e) {
            LOG.log(Level.FINE, "Could not enforce backup retention", e);
        }
    }
}
