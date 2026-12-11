package com.schaccs.util;

import com.schaccs.AuthenticatedTestSession;
import com.schaccs.config.AppConfig;
import com.schaccs.enums.UserRole;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;

class RoleGuardAuthenticationTest {

    @Test
    void unauthenticatedSessionCannotPerformGuardedOperations() {
        AppConfig config = AppConfig.getInstance();
        try (AuthenticatedTestSession ignored = AuthenticatedTestSession.capture()) {
            config.clearAuthenticatedUser();
            assertThrows(SecurityException.class, RoleGuard::requireNotReadOnly);
            assertThrows(SecurityException.class, RoleGuard::requireFullAccess);
            assertThrows(SecurityException.class, RoleGuard::requireFinanceAdmin);
            assertThrows(SecurityException.class, RoleGuard::requireDataEntry);
        }
    }

    @Test
    void clerkMayCreateReceiptsButViewerMayNot() {
        AppConfig config = AppConfig.getInstance();
        try (AuthenticatedTestSession clerk = AuthenticatedTestSession.as("Clerk", UserRole.CLERK)) {
            assertDoesNotThrow(RoleGuard::requireReceiptCreation);
            assertThrows(SecurityException.class, RoleGuard::requireFinanceAdmin);
        }
        try (AuthenticatedTestSession viewer = AuthenticatedTestSession.as("Viewer", UserRole.VIEWER)) {
            assertThrows(SecurityException.class, RoleGuard::requireReceiptCreation);
        }
    }
}
