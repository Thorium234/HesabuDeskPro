package com.schaccs.config;

import com.schaccs.enums.UserRole;

/**
 * Application-wide singleton configuration.
 */
public final class AppConfig {

    private static final AppConfig INSTANCE = new AppConfig();

    private final SchoolProfile schoolProfile = new SchoolProfile();
    private String currentUser = "";
    private String currentUserRole = "UNAUTHENTICATED";

    private AppConfig() {
    }

    public static AppConfig getInstance() {
        return INSTANCE;
    }

    public SchoolProfile getSchoolProfile() {
        return schoolProfile;
    }

    public String getCurrentUser() {
        return currentUser;
    }

    public void setCurrentUser(String currentUser) {
        this.currentUser = currentUser;
    }

    public String getCurrentUserRole() {
        return currentUserRole;
    }

    public void setAuthenticatedUser(String displayName, UserRole role) {
        if (displayName == null || displayName.isBlank() || role == null) {
            throw new IllegalArgumentException("An authenticated user name and role are required.");
        }
        currentUser = displayName;
        currentUserRole = role.name();
    }

    public void clearAuthenticatedUser() {
        currentUser = "";
        currentUserRole = "UNAUTHENTICATED";
    }

    public int getAcademicYear() {
        return schoolProfile.getAcademicYear();
    }
}
