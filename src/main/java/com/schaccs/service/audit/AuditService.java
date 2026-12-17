package com.schaccs.service.audit;

import com.schaccs.config.AppConfig;
import com.schaccs.model.audit.AuditLog;
import com.schaccs.repository.PersistenceService;
import com.schaccs.store.AuditStore;

import java.net.InetAddress;
import java.time.LocalDateTime;

public class AuditService {

    private static final String COMPUTER_NAME = resolveComputerName();

    private static String resolveComputerName() {
        String name = System.getenv("COMPUTERNAME");
        if (name == null || name.isBlank()) {
            name = System.getenv("HOSTNAME");
        }
        if (name == null || name.isBlank()) {
            try {
                name = InetAddress.getLocalHost().getHostName();
            } catch (Exception ignored) {
                name = "unknown";
            }
        }
        return name == null || name.isBlank() ? "unknown" : name.trim();
    }

    private final AuditStore store;

    public AuditService() {
        this(AuditStore.getInstance());
    }

    public AuditService(AuditStore store) {
        this.store = store;
    }

    public void log(String actionType, String entityType, String entityId, String detailsJson) {
        log(actionType, entityType, entityId, detailsJson, null);
    }

    /**
     * Records an audit entry attributed to an explicit actor. Used for
     * authentication events, where the session may not be established yet (or
     * has already been cleared on logout).
     */
    public void log(String actionType, String entityType, String entityId,
                    String detailsJson, String performedBy) {
        AuditLog entry = new AuditLog();
        entry.setTimestamp(LocalDateTime.now());
        entry.setActionType(actionType);
        entry.setEntityType(entityType);
        entry.setEntityId(entityId);
        entry.setDetailsJson(detailsJson);
        entry.setPerformedBy(performedBy != null && !performedBy.isBlank()
                ? performedBy
                : AppConfig.getInstance().getCurrentUser());
        entry.setComputerName(COMPUTER_NAME);
        store.add(entry);
        PersistenceService.getInstance().saveAll();
    }

    /**
     * Records a sign-in/out event without rewriting the rest of the data.
     * These events can fire before the in-memory stores have been loaded, so a
     * full save would be unsafe.
     */
    public void logSecurityEvent(String actionType, String username, String detailsJson) {
        AuditLog entry = new AuditLog();
        entry.setTimestamp(LocalDateTime.now());
        entry.setActionType(actionType);
        entry.setEntityType("USER");
        entry.setEntityId(username);
        entry.setDetailsJson(detailsJson);
        entry.setPerformedBy(username != null ? username : "");
        entry.setComputerName(COMPUTER_NAME);
        store.add(entry);
        PersistenceService.getInstance().saveAuditOnly();
    }

    public void logFieldChange(String entityType, String entityId, String fieldName,
                               String oldValue, String newValue, String changedBy) {
        if (java.util.Objects.equals(oldValue, newValue)) {
            return; // skip no-op audit rows
        }
        AuditLog log = new AuditLog();
        log.setActionType("UPDATE");
        log.setEntityType(entityType);
        log.setEntityId(entityId);
        log.setFieldName(fieldName);
        log.setOldValue(oldValue);
        log.setNewValue(newValue);
        log.setPerformedBy(changedBy);
        log.setComputerName(COMPUTER_NAME);
        log.setTimestamp(LocalDateTime.now());
        store.add(log);
        PersistenceService.getInstance().saveAll();
    }

    /**
     * Centralised before/after audit for an entity update: each entry in
     * {@code fieldChanges} maps a field name to a two-element array of
     * [oldValue, newValue]. No-op fields are skipped.
     */
    public void logEntityUpdate(String entityType, String entityId,
                                java.util.Map<String, String[]> fieldChanges,
                                String changedBy) {
        if (fieldChanges == null) return;
        for (var entry : fieldChanges.entrySet()) {
            String[] values = entry.getValue();
            String oldVal = (values != null && values.length > 0) ? values[0] : null;
            String newVal = (values != null && values.length > 1) ? values[1] : null;
            logFieldChange(entityType, entityId, entry.getKey(), oldVal, newVal, changedBy);
        }
    }

    public AuditStore getStore() {
        return store;
    }
}
