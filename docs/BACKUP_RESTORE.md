# Backup and Restore

## Overview

HesabuDeskPro stores all data in a single SQLite database file. Backups are
created with SQLite's `VACUUM INTO`, which writes a complete, consistent
snapshot including any data still in the write-ahead log (WAL). Restore
validates the candidate file and replaces the live database.

The implementation lives in `com.schaccs.service.finance.BackupService`.

## Backup

1. Sign in as a user with the **Finance Admin** role (or higher).
2. Call `BackupService.getInstance().backup(filePath)` (or
   `backupAuthorized(filePath)` from the UI). The method:
   - saves all pending changes first;
   - deletes any previous file at the target path (so a failed backup cannot
     silently overwrite a good one);
   - runs `VACUUM INTO ?` to write the snapshot.
3. Store the resulting `.db` file in a restricted, versioned location.
   Record the app version and the migration version from the logs.

## Restore

Restore is destructive and restricted to the **Administrator** role. Always
test on a copy first.

1. Close HesabuDeskPro on every session that uses the database.
2. Keep an untouched copy of the current database directory.
3. Call `BackupService.getInstance().restore(filePath)` (or
   `restoreAuthorized(filePath)`). The method:
   - checks the file exists, is non-empty, and has the SQLite header;
   - copies it to a staging file and runs `PRAGMA integrity_check`;
   - closes the live database;
   - removes stale `-wal`/`-shm` sidecars;
   - atomically replaces the live database file;
   - removes sidecars again (so an old WAL cannot be replayed);
   - reopens the connection and reloads all data.
4. Verify the restored data (student balances, bank balances, receipts).
5. Reopen the application normally.

## Safety rules

- Never delete the database to fix a startup issue.
- Never edit financial tables directly in SQLite.
- Test recovery using a copy, never the only live database.
- Preserve logs and a database backup before any diagnosis.

## Automated test

`src/test/java/com/schaccs/service/BackupRestoreTest.java` performs a
backup, adds data after the backup, restores, and confirms the post-backup
data is gone while the pre-backup data remains.