package com.schaccs.repository;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Connection lifecycle is shared by background workers (backups, imports) and
 * the JavaFX thread. Opening the lazy connection concurrently must not leak
 * multiple SQLite connections.
 */
class DatabaseConnectionLifecycleTest {

    @AfterEach
    void tearDown() {
        Database.getInstance().close();
    }

    @Test
    void concurrentFirstAccessReturnsOneSharedConnection() throws Exception {
        Database database = Database.getInstance();
        database.close();

        final int workers = 12;
        ExecutorService pool = Executors.newFixedThreadPool(workers);
        CountDownLatch ready = new CountDownLatch(workers);
        CountDownLatch go = new CountDownLatch(1);
        Set<Connection> observed = ConcurrentHashMap.newKeySet();
        AtomicInteger failures = new AtomicInteger();

        try {
            for (int i = 0; i < workers; i++) {
                pool.submit(() -> {
                    ready.countDown();
                    try {
                        go.await(5, TimeUnit.SECONDS);
                        Connection connection = database.getConnection();
                        observed.add(connection);
                        try (Statement st = connection.createStatement();
                             ResultSet rs = st.executeQuery("SELECT 1")) {
                            rs.next();
                        }
                    } catch (Exception e) {
                        failures.incrementAndGet();
                    }
                });
            }
            assertTrue(ready.await(5, TimeUnit.SECONDS));
            go.countDown();
            pool.shutdown();
            assertTrue(pool.awaitTermination(30, TimeUnit.SECONDS));
        } finally {
            pool.shutdownNow();
        }

        assertEquals(0, failures.get(), "Concurrent access must not fail");
        assertEquals(1, observed.size(),
                "All callers must share the single SQLite connection");
    }

    @Test
    void closeThenReopenReturnsUsableConnection() throws Exception {
        Database database = Database.getInstance();
        Connection first = database.getConnection();
        database.close();

        Connection second = database.getConnection();
        assertNotSame(first, second);
        assertFalse(second.isClosed());
        try (Statement st = second.createStatement();
             ResultSet rs = st.executeQuery("PRAGMA integrity_check")) {
            assertTrue(rs.next());
            assertEquals("ok", rs.getString(1));
        }
    }
}
