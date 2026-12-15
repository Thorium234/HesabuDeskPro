package com.schaccs.repository.migration;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;

/**
 * Ensures the chart of accounts contains the Opening Balance Equity account
 * used when imported student fee balances are brought into the ledger.
 */
public final class MigrationV37OpeningBalanceAccount implements SchemaMigration {

    @Override
    public int version() {
        return 37;
    }

    @Override
    public String description() {
        return "Seed Opening Balance Equity account for imported fee balances";
    }

    @Override
    public void apply(Connection connection) throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement("""
                INSERT OR IGNORE INTO accounts
                    (id, code, name, parent_id, normal_balance, statement_category, active,
                     is_control_account, fund_source_id, account_type)
                VALUES (?,?,?,NULL,?,?,1,0,NULL,?)""")) {
            ps.setString(1, java.util.UUID.randomUUID().toString());
            ps.setString(2, "OBE");
            ps.setString(3, "Opening Balance Equity");
            ps.setString(4, "CREDIT");
            ps.setString(5, "BALANCE_SHEET");
            ps.setString(6, "OPENING_BALANCE_EQUITY");
            ps.executeUpdate();
        }
    }
}
