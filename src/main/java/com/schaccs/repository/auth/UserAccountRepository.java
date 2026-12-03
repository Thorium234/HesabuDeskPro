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
                SELECT username, display_name, role, created_at
                FROM app_users
                ORDER BY initial_admin DESC, display_name COLLATE NOCASE
                """);
             ResultSet resultSet = statement.executeQuery()) {
            while (resultSet.next()) {
                users.add(new UserSummary(
                        resultSet.getString("username"),
                        resultSet.getString("display_name"),
                        resultSet.getString("role"),
                        resultSet.getString("created_at")));
            }
        }
        return users;
    }

    public Optional<StoredUser> findByUsername(Connection connection, String username) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("""
                SELECT username, display_name, role, password_salt, password_hash, password_iterations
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
                        resultSet.getInt("password_iterations")));
            }
        }
    }

    public record StoredUser(
            String username,
            String displayName,
            String role,
            byte[] salt,
            byte[] passwordHash,
            int passwordIterations) {
    }

    public record UserSummary(String username, String displayName, String role, String createdAt) {
    }
}
