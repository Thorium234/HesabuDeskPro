package com.schaccs.service.finance;

import com.schaccs.AuthenticatedTestSession;
import com.schaccs.enums.AccountType;
import com.schaccs.enums.UserRole;
import com.schaccs.model.finance.Account;
import com.schaccs.model.finance.FundSource;
import com.schaccs.store.AccountStore;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class SchoolAccountServiceTest {

    private final AccountStore store = AccountStore.getInstance();
    private final SchoolAccountService service = new SchoolAccountService(store);
    private final List<Account> createdAccounts = new ArrayList<>();
    private final List<FundSource> createdSources = new ArrayList<>();

    @AfterEach
    void cleanUp() {
        createdAccounts.forEach(a -> store.getAccounts().remove(a));
        createdSources.forEach(s -> store.getFundSources().remove(s));
    }

    @Test
    void seedsStandardFundingSources() {
        store.seedDefaultFundSources();
        assertTrue(store.findFundSourceByCode("CAP").isPresent(), "Capitation source must exist");
        assertTrue(store.findFundSourceByCode("FUND").isPresent(), "Fund raising source must exist");
        assertTrue(store.findFundSourceByCode("DONOR").isPresent(), "Donor source must exist");
    }

    @Test
    void createsAndUpdatesSourcesOfFunds() {
        try (AuthenticatedTestSession ignored = AuthenticatedTestSession.as("Test Bursar", UserRole.BURSAR)) {
            String code = uniqueCode("TEST-CAP");
            FundSource source = service.createFundSource(code, "Test Capitation", "Capitation test source");
            createdSources.add(source);

            assertEquals(code, source.getCode());
            assertEquals("Test Capitation", service.fundSourceLabel(source.getId()));
            assertThrows(IllegalArgumentException.class,
                    () -> service.createFundSource(code, "Duplicate", null));

            service.updateFundSource(source, code, "Renamed Source", "Updated", false);
            assertEquals("Renamed Source", source.getName());
            assertFalse(source.isActive());
        }
    }

    @Test
    void createsAndUpdatesSchoolAccounts() {
        try (AuthenticatedTestSession ignored = AuthenticatedTestSession.as("Test Bursar", UserRole.BURSAR)) {
            FundSource source = service.createFundSource(uniqueCode("TEST-FUND"), "Test Fund Raising", null);
            createdSources.add(source);

            String accountCode = uniqueCode("T1000");
            Account account = service.createAccount(accountCode, "Test Tuition Bank",
                    AccountType.BANK_TUITION, source.getId(), false);
            createdAccounts.add(account);

            assertEquals(AccountType.BANK_TUITION, account.getAccountType());
            assertEquals(source.getId(), account.getFundSourceId());
            assertEquals("Test Fund Raising", service.fundSourceLabel(account.getFundSourceId()));
            assertTrue(account.isActive());

            assertThrows(IllegalArgumentException.class,
                    () -> service.createAccount(accountCode, "Duplicate", AccountType.BANK_TUITION, null, false));
            assertThrows(IllegalArgumentException.class,
                    () -> service.createAccount(uniqueCode("T1001"), "Missing source", AccountType.BANK_TUITION,
                            "does-not-exist", false));

            service.updateAccount(account, accountCode, "Renamed Bank", AccountType.BANK_OPERATIONS,
                    null, true, true);
            assertEquals("Renamed Bank", account.getName());
            assertEquals(AccountType.BANK_OPERATIONS, account.getAccountType());
            assertNull(account.getFundSourceId());
            assertTrue(account.isControlAccount());

            service.setAccountActive(account, false);
            assertFalse(account.isActive());
        }
    }

    @Test
    void requiresFinanceRoleForChanges() {
        try (AuthenticatedTestSession ignored = AuthenticatedTestSession.as("Test Viewer", UserRole.VIEWER)) {
            assertThrows(SecurityException.class,
                    () -> service.createFundSource(uniqueCode("DENIED"), "Denied", null));
        }
    }

    private static String uniqueCode(String prefix) {
        return prefix + "-" + java.util.UUID.randomUUID().toString().substring(0, 8);
    }
}
