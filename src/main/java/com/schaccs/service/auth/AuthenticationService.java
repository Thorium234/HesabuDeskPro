package com.schaccs.service.auth;

import com.schaccs.enums.UserRole;
import com.schaccs.repository.Database;
import com.schaccs.repository.auth.UserAccountRepository;
import com.schaccs.repository.auth.UserAccountRepository.UserSummary;
import com.schaccs.util.RoleGuard;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Pattern;

public final class AuthenticationService {

    public static final int MIN_PASSWORD_LENGTH = 12;

    private static final int PASSWORD_ITERATIONS = 600_000;
    private static final int MAX_PASSWORD_LENGTH = 1024;
    private static final Pattern USERNAME_PATTERN =
            Pattern.compile("[A-Za-z0-9][A-Za-z0-9._@+-]{2,99}");
    private static final byte[] DUMMY_SALT = {
            0x31, 0x19, 0x72, 0x2a, 0x55, 0x04, 0x68, 0x7f,
            0x23, 0x61, 0x48, 0x6d, 0x0b, 0x7a, 0x3c, 0x52
    };
    private static final byte[] DUMMY_HASH = new byte[32];

    private final UserAccountRepository userAccounts;
    private final ConnectionProvider connectionProvider;
    private final TransactionRunner transactionRunner;
    private final PasswordHasher passwordHasher = new PasswordHasher();

    public AuthenticationService() {
        Database database = Database.getInstance();
        userAccounts = new UserAccountRepository();
        connectionProvider = database::getConnection;
        transactionRunner = action -> database.inTransaction(connection -> {
            action.run(connection);
            return null;
        });
    }

    AuthenticationService(ConnectionProvider connectionProvider, TransactionRunner transactionRunner) {
        this.userAccounts = new UserAccountRepository();
        this.connectionProvider = connectionProvider;
        this.transactionRunner = transactionRunner;
    }

    public boolean isInitialSetupRequired() throws SQLException {
        return !userAccounts.hasAccounts(connectionProvider.get());
    }

    public AuthenticatedUser createInitialAdministrator(
            String displayName,
            String username,
            char[] password) throws SQLException {
        if (password == null) {
            throw new IllegalArgumentException("Enter a password.");
        }
        try {
            String normalizedName = validateDisplayName(displayName);
            String normalizedUsername = validateUsername(username);
            validatePassword(password);
            if (!isInitialSetupRequired()) {
                throw new IllegalStateException(
                        "An administrator account has already been created. Close and reopen the app to sign in.");
            }

            byte[] salt = passwordHasher.newSalt();
            byte[] passwordHash = passwordHasher.hash(password, salt, PASSWORD_ITERATIONS);
            try {
                boolean[] created = {false};
                transactionRunner.run(connection -> created[0] = userAccounts.createInitialAdministrator(
                        connection, normalizedUsername, normalizedName,
                        salt, passwordHash, PASSWORD_ITERATIONS));
                if (!created[0]) {
                    throw new IllegalStateException(
                            "An administrator account has already been created. Close and reopen the app to sign in.");
                }
            } finally {
                Arrays.fill(salt, (byte) 0);
                Arrays.fill(passwordHash, (byte) 0);
            }
            return new AuthenticatedUser(normalizedUsername, normalizedName, UserRole.ADMIN);
        } finally {
            Arrays.fill(password, '\0');
        }
    }

    public void createUser(String displayName, String username, UserRole role, char[] password)
            throws SQLException {
        try {
            RoleGuard.requireAdministrator();
            if (password == null) {
                throw new IllegalArgumentException("Enter a password.");
            }
            String normalizedName = validateDisplayName(displayName);
            String normalizedUsername = validateUsername(username);
            if (role == null) {
                throw new IllegalArgumentException("Select an account role.");
            }
            validatePassword(password);
            if (userAccounts.findByUsername(connectionProvider.get(), normalizedUsername).isPresent()) {
                throw new IllegalArgumentException("That username is already in use.");
            }

            byte[] salt = passwordHasher.newSalt();
            byte[] passwordHash = passwordHasher.hash(password, salt, PASSWORD_ITERATIONS);
            try {
                transactionRunner.run(connection -> userAccounts.createUser(
                        connection, normalizedUsername, normalizedName, role.name(),
                        salt, passwordHash, PASSWORD_ITERATIONS));
            } finally {
                Arrays.fill(salt, (byte) 0);
                Arrays.fill(passwordHash, (byte) 0);
            }
        } finally {
            if (password != null) {
                Arrays.fill(password, '\0');
            }
        }
    }

    public List<UserSummary> listUsers() throws SQLException {
        RoleGuard.requireAdministrator();
        return userAccounts.findAll(connectionProvider.get());
    }

    public Optional<AuthenticatedUser> authenticate(String username, char[] password) throws SQLException {
        char[] suppliedPassword = password == null ? new char[0] : password;
        try {
            if (suppliedPassword.length > MAX_PASSWORD_LENGTH) {
                return Optional.empty();
            }
            String normalizedUsername = normalizeUsername(username);
            if (normalizedUsername == null) {
                consumePassword(suppliedPassword);
                return Optional.empty();
            }

            Optional<UserAccountRepository.StoredUser> stored =
                    userAccounts.findByUsername(connectionProvider.get(), normalizedUsername);
            if (stored.isEmpty()) {
                consumePassword(suppliedPassword);
                return Optional.empty();
            }

            UserAccountRepository.StoredUser account = stored.get();
            try {
                if (account.salt().length != 16 || account.passwordHash().length != 32
                        || account.passwordIterations() < 100_000
                        || account.passwordIterations() > 2_000_000) {
                    return Optional.empty();
                }
                if (!passwordHasher.matches(suppliedPassword, account.salt(),
                        account.passwordHash(), account.passwordIterations())) {
                    return Optional.empty();
                }
                return Optional.of(new AuthenticatedUser(
                        account.username(), account.displayName(), UserRole.valueOf(account.role())));
            } finally {
                Arrays.fill(account.salt(), (byte) 0);
                Arrays.fill(account.passwordHash(), (byte) 0);
            }
        } finally {
            Arrays.fill(suppliedPassword, '\0');
        }
    }

    private void consumePassword(char[] password) {
        byte[] candidate = passwordHasher.hash(password, DUMMY_SALT, PASSWORD_ITERATIONS);
        Arrays.fill(candidate, (byte) 0);
    }

    private static String validateDisplayName(String displayName) {
        String normalized = displayName == null ? "" : displayName.trim();
        if (normalized.isEmpty() || normalized.length() > 100
                || normalized.chars().anyMatch(Character::isISOControl)) {
            throw new IllegalArgumentException("Enter a name of up to 100 characters.");
        }
        return normalized;
    }

    private static String validateUsername(String username) {
        String normalized = normalizeUsername(username);
        if (normalized == null) {
            throw new IllegalArgumentException(
                    "Username must be 3-100 characters and use letters, numbers, '.', '_', '-', '+', or '@'.");
        }
        return normalized;
    }

    private static String normalizeUsername(String username) {
        if (username == null) {
            return null;
        }
        String normalized = username.trim().toLowerCase(Locale.ROOT);
        return USERNAME_PATTERN.matcher(normalized).matches() ? normalized : null;
    }

    private static void validatePassword(char[] password) {
        if (password.length < MIN_PASSWORD_LENGTH || password.length > MAX_PASSWORD_LENGTH) {
            throw new IllegalArgumentException(
                    "Password must be at least 12 characters and no more than 1024 characters.");
        }
    }

    public record AuthenticatedUser(String username, String displayName, UserRole role) {
    }

    @FunctionalInterface
    interface ConnectionProvider {
        Connection get() throws SQLException;
    }

    @FunctionalInterface
    interface TransactionRunner {
        void run(ConnectionAction action) throws SQLException;
    }

    @FunctionalInterface
    interface ConnectionAction {
        void run(Connection connection) throws SQLException;
    }
}
