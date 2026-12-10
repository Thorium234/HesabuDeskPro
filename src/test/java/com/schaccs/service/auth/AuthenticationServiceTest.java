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
            new com.schaccs.repository.migration.MigrationV34AccountSecurity().apply(connection);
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
            new com.schaccs.repository.migration.MigrationV34AccountSecurity().apply(connection);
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
            new com.schaccs.repository.migration.MigrationV34AccountSecurity().apply(connection);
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

    @Test
    void locksAccountAfterFiveFailedAttemptsAndUnlocksOnPasswordReset() throws Exception {
        try (Connection connection = DriverManager.getConnection("jdbc:sqlite::memory:")) {
            new MigrationV33UserAccounts().apply(connection);
            new com.schaccs.repository.migration.MigrationV34AccountSecurity().apply(connection);
            AuthenticationService service = new AuthenticationService(
                    () -> connection,
                    action -> runTransaction(connection, action));
            service.createInitialAdministrator(
                    "Finance Administrator", "admin.user", "a-strong-password-2026".toCharArray());

            for (int i = 0; i < AuthenticationService.MAX_FAILED_ATTEMPTS; i++) {
                assertTrue(service.authenticate(
                        "admin.user", "wrong-password".toCharArray()).isEmpty());
            }
            assertTrue(service.authenticate(
                    "admin.user", "a-strong-password-2026".toCharArray()).isEmpty(),
                    "correct password must be rejected while locked");

            try (AuthenticatedTestSession ignored =
                         AuthenticatedTestSession.as("Finance Administrator", UserRole.ADMIN)) {
                service.resetPassword("admin.user", "a-new-strong-password".toCharArray());
            }
            assertEquals(UserRole.ADMIN, service.authenticate(
                    "admin.user", "a-new-strong-password".toCharArray()).orElseThrow().role());
        }
    }

    @Test
    void administratorCanDisableAndDeleteAccountsButNotTheLastAdministrator() throws Exception {
        try (Connection connection = DriverManager.getConnection("jdbc:sqlite::memory:")) {
            new MigrationV33UserAccounts().apply(connection);
            new com.schaccs.repository.migration.MigrationV34AccountSecurity().apply(connection);
            AuthenticationService service = new AuthenticationService(
                    () -> connection,
                    action -> runTransaction(connection, action));
            service.createInitialAdministrator(
                    "Finance Administrator", "admin.user", "a-strong-password-2026".toCharArray());

            try (AuthenticatedTestSession ignored =
                         AuthenticatedTestSession.as("Finance Administrator", UserRole.ADMIN)) {
                service.createUser("School Clerk", "school.clerk", UserRole.CLERK,
                        "a-strong-clerk-password".toCharArray());

                service.setUserDisabled("school.clerk", true);
                assertTrue(service.authenticate(
                        "school.clerk", "a-strong-clerk-password".toCharArray()).isEmpty());
                service.setUserDisabled("school.clerk", false);
                assertTrue(service.authenticate(
                        "school.clerk", "a-strong-clerk-password".toCharArray()).isPresent());

                service.deleteUser("school.clerk");
                assertTrue(service.authenticate(
                        "school.clerk", "a-strong-clerk-password".toCharArray()).isEmpty());

                assertThrows(SecurityException.class,
                        () -> service.setUserDisabled("admin.user", true));
                assertThrows(SecurityException.class,
                        () -> service.deleteUser("admin.user"));
            }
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
