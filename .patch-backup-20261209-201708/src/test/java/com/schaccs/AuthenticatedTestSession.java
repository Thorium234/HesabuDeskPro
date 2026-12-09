package com.schaccs;

import com.schaccs.config.AppConfig;
import com.schaccs.enums.UserRole;

public final class AuthenticatedTestSession implements AutoCloseable {

    private final AppConfig config = AppConfig.getInstance();
    private final String previousUser = config.getCurrentUser();
    private final String previousRole = config.getCurrentUserRole();

    private AuthenticatedTestSession() {
    }

    public static AuthenticatedTestSession capture() {
        return new AuthenticatedTestSession();
    }

    public static AuthenticatedTestSession as(String displayName, UserRole role) {
        AuthenticatedTestSession session = capture();
        session.config.setAuthenticatedUser(displayName, role);
        return session;
    }

    @Override
    public void close() {
        try {
            config.setAuthenticatedUser(previousUser, UserRole.valueOf(previousRole));
        } catch (IllegalArgumentException | NullPointerException e) {
            config.clearAuthenticatedUser();
        }
    }
}
