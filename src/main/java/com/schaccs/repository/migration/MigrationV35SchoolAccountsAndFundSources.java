package com.schaccs.repository.migration;

import com.schaccs.enums.AccountType;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;

/**
 * School account management and funding sources.
 *
 * <p>Adds a manageable source-of-funds register (government capitation, fund
 * raising and donors), links chart-of-accounts rows to a funding source, and
 * stores the account type explicitly so renamed accounts keep their accounting
 * classification. New standard account types introduced after V11 are inserted
 * for existing databases as well.
 */
public final class MigrationV35SchoolAccountsAndFundSources implements SchemaMigration {

    private static final String CAPITATION_CODE = "CAP";
    private static final String FUND_RAISING_CODE = "FUND";
    private static final String DONOR_CODE = "DONOR";

    @Override
    public int version() {
        return 35;
    }

    @Override
    public String description() {
        return "School accounts and funding sources (capitation, fund raising, donors)";
    }

    @Override
    public void apply(Connection connection) throws SQLException {
        try (Statement st = connection.createStatement()) {
            st.executeUpdate("""
                    CREATE TABLE IF NOT EXISTS fund_sources (
                        id TEXT PRIMARY KEY,
                        code TEXT UNIQUE NOT NULL,
                        name TEXT NOT NULL,
                        description TEXT,
                        active INTEGER NOT NULL DEFAULT 1
                    )""");
        }

        seedFundSource(connection, CAPITATION_CODE, "Government Capitation",
                "Ministry of Education tuition, operations and infrastructure capitation.");
        seedFundSource(connection, FUND_RAISING_CODE, "Fund Raising",
                "Harambee, school events and other internal fund-raising activities.");
        seedFundSource(connection, DONOR_CODE, "Donors and Grants",
                "Development partners, NGOs, alumni and individual donations.");

        List<String> columns = existingColumns(connection, "accounts");
        try (Statement st = connection.createStatement()) {
            if (!columns.contains("fund_source_id")) {
                st.execute("ALTER TABLE accounts ADD COLUMN fund_source_id TEXT");
            }
            if (!columns.contains("account_type")) {
                st.execute("ALTER TABLE accounts ADD COLUMN account_type TEXT");
            }
        }

        String capitationId = fundSourceId(connection, CAPITATION_CODE);
        String fundRaisingId = fundSourceId(connection, FUND_RAISING_CODE);
        String donorId = fundSourceId(connection, DONOR_CODE);

        for (AccountType type : AccountType.values()) {
            insertMissingAccount(connection, type, fundSourceIdFor(type, capitationId, fundRaisingId, donorId));
            try (PreparedStatement ps = connection.prepareStatement(
                    "UPDATE accounts SET account_type = ? WHERE code = ? AND (account_type IS NULL OR account_type = '')")) {
                ps.setString(1, type.name());
                ps.setString(2, type.getCode());
                ps.executeUpdate();
            }
            String sourceId = fundSourceIdFor(type, capitationId, fundRaisingId, donorId);
            if (sourceId != null) {
                try (PreparedStatement ps = connection.prepareStatement(
                        "UPDATE accounts SET fund_source_id = ? WHERE code = ? "
                                + "AND (fund_source_id IS NULL OR fund_source_id = '')")) {
                    ps.setString(1, sourceId);
                    ps.setString(2, type.getCode());
                    ps.executeUpdate();
                }
            }
        }
    }

    private void seedFundSource(Connection connection, String code, String name, String description)
            throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement(
                "INSERT OR IGNORE INTO fund_sources (id, code, name, description, active) VALUES (?,?,?,?,1)")) {
            ps.setString(1, com.schaccs.store.AccountStore.defaultFundSourceId(code));
            ps.setString(2, code);
            ps.setString(3, name);
            ps.setString(4, description);
            ps.executeUpdate();
        }
    }

    private void insertMissingAccount(Connection connection, AccountType type, String fundSourceId)
            throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement("""
                INSERT OR IGNORE INTO accounts
                    (id, code, name, parent_id, normal_balance, statement_category, active,
                     is_control_account, fund_source_id, account_type)
                VALUES (?,?,?,NULL,?,?,1,0,?,?)""")) {
            ps.setString(1, java.util.UUID.randomUUID().toString());
            ps.setString(2, type.getCode());
            ps.setString(3, type.getDisplayName());
            ps.setString(4, type.getNormalBalance().name());
            ps.setString(5, type.getStatementCategory().name());
            ps.setString(6, fundSourceId);
            ps.setString(7, type.name());
            ps.executeUpdate();
        }
    }

    private String fundSourceIdFor(AccountType type, String capitationId,
                                   String fundRaisingId, String donorId) {
        return switch (type) {
            case BANK_TUITION, BANK_OPERATIONS, BANK_INFRASTRUCTURE,
                 GOVT_CAPITATION_TUITION, GOVT_CAPITATION_OPERATIONS, INFRASTRUCTURE_GRANT,
                 OPERATIONS_EXPENSE, INFRASTRUCTURE_EXPANSION, TEACHING_LEARNING_MATERIALS ->
                    capitationId;
            case FUND_RAISING_INCOME -> fundRaisingId;
            case DONATIONS_INCOME -> donorId;
            default -> null;
        };
    }

    private String fundSourceId(Connection connection, String code) throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT id FROM fund_sources WHERE code = ?")) {
            ps.setString(1, code);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getString("id") : null;
            }
        }
    }

    private List<String> existingColumns(Connection connection, String table) throws SQLException {
        List<String> columns = new ArrayList<>();
        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery("PRAGMA table_info(" + table + ")")) {
            while (rs.next()) {
                columns.add(rs.getString("name"));
            }
        }
        return columns;
    }
}
