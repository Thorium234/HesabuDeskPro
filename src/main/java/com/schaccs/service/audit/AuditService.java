package com.schaccs.service.audit;

import com.schaccs.config.AppConfig;
import com.schaccs.model.audit.AuditLog;
import com.schaccs.repository.PersistenceService;
import com.schaccs.store.AuditStore;

import java.time.LocalDateTime;

public class AuditService {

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
        store.add(entry);
        PersistenceService.getInstance().saveAuditOnly();
    }

    public void logFieldChange(String entityType, String entityId, String fieldName,
                               String oldValue, String newValue, String changedBy) {
        AuditLog log = new AuditLog();
        log.setActionType("UPDATE");
        log.setEntityType(entityType);
        log.setEntityId(entityId);
        log.setFieldName(fieldName);
        log.setOldValue(oldValue);
        log.setNewValue(newValue);
        log.setPerformedBy(changedBy);
        log.setTimestamp(LocalDateTime.now());
        store.add(log);
        PersistenceService.getInstance().saveAll();
    }

    public AuditStore getStore() {
        return store;
    }
}
