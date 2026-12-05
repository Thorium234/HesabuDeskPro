package com.schaccs.service.auth;

import com.schaccs.AuthenticatedTestSession;
import com.schaccs.enums.UserRole;
import com.schaccs.repository.migration.MigrationV33UserAccounts;
import org.junit.jupiter.api.Test;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

class AuthenticationServiceTest {

    @Test
    void createsOnlyTheInitialAdministratorAndAuthenticatesWithItsPassword() throws Exception {
        try (Connection connection = DriverManager.getConnection("jdbc:sqlite::memory:")) {
            new MigrationV33UserAccounts().apply(connection);
            AuthenticationService service = new AuthenticationService(
                    () -> connection,
                    action -> runTransaction(connection, action));

            assertTrue(service.isInitialSetupRequired());
            AuthenticationService.AuthenticatedUser created = service.createInitialAdministrator(
                    "Finance Administrator", "Finance.Admin", "a-strong-password-2026".toCharArray());

            assertEquals("finance.admin", created.username());
            assertEquals(UserRole.ADMIN, created.role());
            assertFalse(service.isInitialSetupRequired());
            assertEquals(created, service.authenticate(
                    "FINANCE.ADMIN", "a-strong-password-2026".toCharArray()).orElseThrow());
            assertTrue(service.authenticate(
                    "finance.admin", "incorrect-password".toCharArray()).isEmpty());
            assertThrows(IllegalStateException.class, () -> service.createInitialAdministrator(
                    "Second Admin", "second.admin", "another-strong-password".toCharArray()));
        }
    }

    @Test
    void rejectsPasswordsBelowTheMinimumLength() throws Exception {
        try (Connection connection = DriverManager.getConnection("jdbc:sqlite::memory:")) {
            new MigrationV33UserAccounts().apply(connection);
            AuthenticationService service = new AuthenticationService(
                    () -> connection,
                    action -> runTransaction(connection, action));

            IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
                    () -> service.createInitialAdministrator(
                            "Administrator", "admin.user", "short-pass".toCharArray()));

            assertTrue(error.getMessage().contains("12 characters"));
            assertTrue(service.isInitialSetupRequired());
        }
    }

    @Test
    void administratorCanCreateOtherRoleAccountsAndNonAdministratorsCannot() throws Exception {
        try (Connection connection = DriverManager.getConnection("jdbc:sqlite::memory:")) {
            new MigrationV33UserAccounts().apply(connection);
            AuthenticationService service = new AuthenticationService(
                    () -> connection,
                    action -> runTransaction(connection, action));
            service.createInitialAdministrator(
                    "Finance Administrator", "admin.user", "a-strong-password-2026".toCharArray());

            char[] rejectedPassword = "another-strong-password".toCharArray();
            try (AuthenticatedTestSession ignored =
                         AuthenticatedTestSession.as("Test Bursar", UserRole.BURSAR)) {
                assertThrows(SecurityException.class, () -> service.createUser(
                        "School Principal", "principal", UserRole.PRINCIPAL, rejectedPassword));
            }
            assertTrue(java.util.Arrays.equals(new char[rejectedPassword.length], rejectedPassword));

            char[] clerkPassword = "a-strong-clerk-password".toCharArray();
            try (AuthenticatedTestSession ignored =
                         AuthenticatedTestSession.as("Finance Administrator", UserRole.ADMIN)) {
                service.createUser("School Clerk", "school.clerk", UserRole.CLERK, clerkPassword);
                assertEquals(2, service.listUsers().size());
            }
            assertTrue(java.util.Arrays.equals(new char[clerkPassword.length], clerkPassword));
            assertEquals(UserRole.CLERK, service.authenticate(
                    "school.clerk", "a-strong-clerk-password".toCharArray()).orElseThrow().role());
        }
    }

    private static void runTransaction(
            Connection connection,
            AuthenticationService.ConnectionAction action) throws SQLException {
        boolean previousAutoCommit = connection.getAutoCommit();
        connection.setAutoCommit(false);
        try {
            action.run(connection);
            connection.commit();
        } catch (SQLException | RuntimeException e) {
            connection.rollback();
            throw e;
        } finally {
            connection.setAutoCommit(previousAutoCommit);
        }
    }
}
