package com.schaccs.accounting;

import com.schaccs.config.CurrencyConfig;
import com.schaccs.enums.AccountType;
import com.schaccs.enums.TransactionType;
import com.schaccs.model.finance.JournalEntry;
import com.schaccs.model.finance.LedgerEntry;
import com.schaccs.store.LedgerStore;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.LocalDate;
import java.util.HexFormat;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The ledger is tamper evident: every entry is hashed with the previous hash,
 * so editing a stored entry breaks verification.
 */
class LedgerChainVerificationTest {

    private LedgerStore ledgerStore;
    private DoubleEntryEngine engine;

    @BeforeEach
    void setUp() {
        ledgerStore = LedgerStore.getInstance();
        ledgerStore.clear();
        engine = new DoubleEntryEngine(ledgerStore);
    }

    @AfterEach
    void tearDown() {
        ledgerStore.clear();
    }

    private void postTwoJournals() {
        post(AccountType.CASH_AT_BANK, AccountType.TUITION_FEES, "100", LocalDate.of(2026, 1, 1));
        post(AccountType.CASH_AT_BANK, AccountType.TUITION_FEES, "200", LocalDate.of(2026, 1, 2));
    }

    private void post(AccountType debit, AccountType credit, String amount, LocalDate date) {
        JournalEntry journal = new JournalEntry();
        journal.setDate(date);
        journal.setReference("CHAIN-" + amount);
        journal.addLine(debit, null, new BigDecimal(amount), CurrencyConfig.zero(), "debit");
        journal.addLine(credit, null, CurrencyConfig.zero(), new BigDecimal(amount), "credit");
        engine.postJournal(journal, "tester", null, null, null, TransactionType.FEE_RECEIPT);
    }

    @Test
    void freshlyPostedChainVerifies() {
        postTwoJournals();

        LedgerStore.ChainVerification result = ledgerStore.verifyChain();
        assertTrue(result.valid(), result.message());
        assertEquals(4, result.verifiedEntries());
        assertEquals(0, result.unsealedEntries());
    }

    @Test
    void editingAStoredEntryBreaksTheChain() {
        postTwoJournals();

        LedgerEntry entry = ledgerStore.getLedgerEntries().get(1);
        entry.setDebit(CurrencyConfig.money("9999"));

        LedgerStore.ChainVerification result = ledgerStore.verifyChain();
        assertFalse(result.valid(), "Editing a ledger amount must be detected");
        assertTrue(result.message().contains("Hash mismatch"), result.message());
    }

    @Test
    void editingTheLinkToThePreviousEntryIsDetected() {
        postTwoJournals();

        LedgerEntry newest = ledgerStore.getLedgerEntries().get(0);
        newest.setPreviousHash("0".repeat(64));

        LedgerStore.ChainVerification result = ledgerStore.verifyChain();
        assertFalse(result.valid(), "Rewriting the previous-hash link must be detected");
        assertTrue(result.message().contains("Broken link"), result.message());
    }

    @Test
    void legacyUnkeyedSha256EntriesStillVerify() {
        LocalDate date = LocalDate.of(2025, 6, 1);
        LedgerEntry oldest = legacyEntry(date, AccountType.CASH_AT_BANK,
                new BigDecimal("50.00"), CurrencyConfig.zero(), "0".repeat(64));
        LedgerEntry newest = legacyEntry(date, AccountType.TUITION_FEES,
                CurrencyConfig.zero(), new BigDecimal("50.00"), oldest.getHash());

        // addLedgerEntry inserts at the front; add oldest first so the list
        // ends up newest-first exactly like the live store.
        ledgerStore.addLedgerEntry(oldest);
        ledgerStore.addLedgerEntry(newest);

        LedgerStore.ChainVerification result = ledgerStore.verifyChain();
        assertTrue(result.valid(), result.message());
        assertEquals(2, result.verifiedEntries());
    }

    private static LedgerEntry legacyEntry(LocalDate date, AccountType type,
                                           BigDecimal debit, BigDecimal credit,
                                           String previousHash) {
        LedgerEntry entry = LedgerEntry.withId(java.util.UUID.randomUUID().toString());
        entry.setDate(date);
        entry.setAccountType(type);
        entry.setDebit(debit);
        entry.setCredit(credit);
        entry.setPreviousHash(previousHash);
        entry.setReference("LEGACY");
        String payload = DoubleEntryEngine.ledgerHashPayload(previousHash, type, null, "LEGACY",
                debit, credit, date);
        entry.setHash(plainSha256(payload));
        return entry;
    }

    private static String plainSha256(String raw) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(md.digest(raw.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}
