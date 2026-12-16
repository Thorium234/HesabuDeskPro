package com.schaccs.store;

import com.schaccs.model.finance.CapitationRecord;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;

/**
 * In-memory store of capitation expected/received records. Persisted by
 * PersistenceService; append/upsert only — never pruned against an empty store.
 */
public final class CapitationStore {

    private static final CapitationStore INSTANCE = new CapitationStore();
    private final ObservableList<CapitationRecord> records = FXCollections.observableArrayList();

    private CapitationStore() {}

    public static CapitationStore getInstance() { return INSTANCE; }

    public ObservableList<CapitationRecord> getRecords() { return records; }

    public synchronized void add(CapitationRecord record) {
        records.add(record);
    }

    public synchronized void clear() {
        records.clear();
    }
}
