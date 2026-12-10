package com.schaccs.repository;

import org.junit.jupiter.api.Test;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Guards the production database against the test suite. Many tests call
 * {@code PersistenceService.clearAll()}, which deletes every row; if the
 * resolved database were the real user database that would erase live school
 * data. Surefire pins {@code schaccs.data.dir} to {@code target/test-data}.
 *
 * <p>If you run tests from an IDE, add
 * {@code -Dschaccs.data.dir=<project>/target/test-data} to the run
 * configuration.
 */
class TestDatabaseIsolationTest {

    @Test
    void databaseFileLivesUnderConfiguredTestDirectory() {
        String configured = System.getProperty("schaccs.data.dir");
        assertNotNull(configured,
                "Tests must run with -Dschaccs.data.dir set. Surefire does this; "
                        + "configure it manually when running from an IDE.");

        Path expectedDir = Path.of(configured).toAbsolutePath().normalize();
        Path actual = Database.getInstance().getDatabasePath().toAbsolutePath().normalize();

        assertEquals(expectedDir.resolve("schaccs.db"), actual,
                "Tests must never open the real user database");
        assertTrue(actual.startsWith(expectedDir),
                "Resolved test database must stay inside " + expectedDir);
    }
}
