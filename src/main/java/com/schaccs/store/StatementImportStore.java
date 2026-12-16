package com.schaccs.store;

import com.schaccs.model.finance.StatementImport;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;

import java.util.Optional;

/**
 * In-memory store of imported statement file records (SHA-256 fingerprints).
 * Persisted by PersistenceService; append-only — never pruned.
 */
public final class StatementImportStore {

    private static final StatementImportStore INSTANCE = new StatementImportStore();
    private final ObservableList<StatementImport> imports = FXCollections.observableArrayList();

    private StatementImportStore() {}

    public static StatementImportStore getInstance() { return INSTANCE; }
    public ObservableList<StatementImport> getImports() { return imports; }

    public synchronized void add(StatementImport record) {
        imports.add(record);
    }

    public synchronized Optional<StatementImport> findByHash(String fileHash) {
        if (fileHash == null || fileHash.isBlank()) {
            return Optional.empty();
        }
        return imports.stream()
                .filter(r -> fileHash.equalsIgnoreCase(r.getFileHash()))
                .findFirst();
    }

    public synchronized void clear() {
        imports.clear();
    }
}
