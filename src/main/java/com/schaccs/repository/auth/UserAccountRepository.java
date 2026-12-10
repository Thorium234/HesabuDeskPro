package com.schaccs.repository.auth;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

public final class UserAccountRepository {

    public boolean hasAccounts(Connection connection) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT 1 FROM app_users LIMIT 1");
             ResultSet resultSet = statement.executeQuery()) {
            return resultSet.next();
        }
    }

    public boolean createInitialAdministrator(
            Connection connection,
            String username,
            String displayName,
            byte[] salt,
            byte[] passwordHash,
            int passwordIterations) throws SQLException {
        if (hasAccounts(connection)) {
            return false;
        }
        try (PreparedStatement statement = connection.prepareStatement("""
                INSERT INTO app_users (
                    username, display_name, role, password_salt, password_hash,
                    password_iterations, initial_admin
                ) VALUES (?, ?, 'ADMIN', ?, ?, ?, 1)
                """)) {
            statement.setString(1, username);
            statement.setString(2, displayName);
            statement.setBytes(3, salt);
            statement.setBytes(4, passwordHash);
            statement.setInt(5, passwordIterations);
            statement.executeUpdate();
            return true;
        }
    }

    public void createUser(
            Connection connection,
            String username,
            String displayName,
            String role,
            byte[] salt,
            byte[] passwordHash,
            int passwordIterations) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("""
                INSERT INTO app_users (
                    username, display_name, role, password_salt, password_hash,
                    password_iterations, initial_admin
                ) VALUES (?, ?, ?, ?, ?, ?, 0)
                """)) {
            statement.setString(1, username);
            statement.setString(2, displayName);
            statement.setString(3, role);
            statement.setBytes(4, salt);
            statement.setBytes(5, passwordHash);
            statement.setInt(6, passwordIterations);
            statement.executeUpdate();
        }
    }

    public List<UserSummary> findAll(Connection connection) throws SQLException {
        List<UserSummary> users = new ArrayList<>();
        try (PreparedStatement statement = connection.prepareStatement("""
                SELECT username, display_name, role, created_at, disabled, locked_until
                FROM app_users
                ORDER BY initial_admin DESC, display_name COLLATE NOCASE
                """);
             ResultSet resultSet = statement.executeQuery()) {
            while (resultSet.next()) {
                users.add(new UserSummary(
                        resultSet.getString("username"),
                        resultSet.getString("display_name"),
                        resultSet.getString("role"),
                        resultSet.getString("created_at"),
                        resultSet.getInt("disabled") != 0,
                        resultSet.getString("locked_until")));
            }
        }
        return users;
    }

    public Optional<StoredUser> findByUsername(Connection connection, String username) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("""
                SELECT username, display_name, role, password_salt, password_hash,
                       password_iterations, disabled, failed_attempts, locked_until
                FROM app_users
                WHERE username = ?
                """)) {
            statement.setString(1, username);
            try (ResultSet resultSet = statement.executeQuery()) {
                if (!resultSet.next()) {
                    return Optional.empty();
                }
                return Optional.of(new StoredUser(
                        resultSet.getString("username"),
                        resultSet.getString("display_name"),
                        resultSet.getString("role"),
                        resultSet.getBytes("password_salt"),
                        resultSet.getBytes("password_hash"),
                        resultSet.getInt("password_iterations"),
                        resultSet.getInt("disabled") != 0,
                        resultSet.getInt("failed_attempts"),
                        resultSet.getString("locked_until")));
            }
        }
    }

    /** Clears the lockout counter after a successful sign-in. */
    public void recordLoginSuccess(Connection connection, String username) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "UPDATE app_users SET failed_attempts = 0, locked_until = NULL WHERE username = ?")) {
            statement.setString(1, username);
            statement.executeUpdate();
        }
    }

    /**
     * Increments the failed-attempt counter and, once the threshold is
     * reached, sets {@code locked_until} to the supplied ISO timestamp.
     */
    public void recordFailedAttempt(Connection connection, String username,
                                    int maxAttempts, String lockedUntil) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("""
                UPDATE app_users
                SET failed_attempts = failed_attempts + 1,
                    locked_until = CASE
                        WHEN failed_attempts + 1 >= ? THEN ?
                        ELSE locked_until
                    END
                WHERE username = ?
                """)) {
            statement.setInt(1, maxAttempts);
            statement.setString(2, lockedUntil);
            statement.setString(3, username);
            statement.executeUpdate();
        }
    }

    public boolean setDisabled(Connection connection, String username, boolean disabled)
            throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "UPDATE app_users SET disabled = ?, locked_until = NULL, failed_attempts = 0 WHERE username = ?")) {
            statement.setInt(1, disabled ? 1 : 0);
            statement.setString(2, username);
            return statement.executeUpdate() > 0;
        }
    }

    public boolean deleteUser(Connection connection, String username) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "DELETE FROM app_users WHERE username = ?")) {
            statement.setString(1, username);
            return statement.executeUpdate() > 0;
        }
    }

    public boolean updatePassword(Connection connection, String username,
                                  byte[] salt, byte[] passwordHash, int iterations)
            throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("""
                UPDATE app_users
                SET password_salt = ?, password_hash = ?, password_iterations = ?,
                    failed_attempts = 0, locked_until = NULL
                WHERE username = ?
                """)) {
            statement.setBytes(1, salt);
            statement.setBytes(2, passwordHash);
            statement.setInt(3, iterations);
            statement.setString(4, username);
            return statement.executeUpdate() > 0;
        }
    }

    public int countActiveAdministrators(Connection connection) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT COUNT(*) FROM app_users WHERE role = 'ADMIN' AND disabled = 0");
             ResultSet rs = statement.executeQuery()) {
            return rs.next() ? rs.getInt(1) : 0;
        }
    }

    public record StoredUser(
            String username,
            String displayName,
            String role,
            byte[] salt,
            byte[] passwordHash,
            int passwordIterations,
            boolean disabled,
            int failedAttempts,
            String lockedUntil) {
    }

    public record UserSummary(
            String username,
            String displayName,
            String role,
            String createdAt,
            boolean disabled,
            String lockedUntil) {
    }
}
