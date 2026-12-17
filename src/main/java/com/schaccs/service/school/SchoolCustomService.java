package com.schaccs.service.school;

import com.schaccs.model.school.SchoolFormClass;
import com.schaccs.model.school.SchoolStream;
import com.schaccs.repository.PersistenceService;
import com.schaccs.store.SchoolCustomStore;
import javafx.collections.ObservableList;

import java.util.ArrayList;
import java.util.List;

public class SchoolCustomService {

    private final SchoolCustomStore store;

    public SchoolCustomService() {
        this(SchoolCustomStore.getInstance());
    }

    public SchoolCustomService(SchoolCustomStore store) {
        this.store = store;
    }

    public ObservableList<SchoolFormClass> getFormClasses() {
        return store.getFormClasses();
    }

    public ObservableList<SchoolStream> getStreams() {
        return store.getStreams();
    }

    public List<String> addFormClass(String name) {
        com.schaccs.util.RoleGuard.requireDataEntry();
        List<String> errors = new ArrayList<>();
        if (name == null || name.trim().isEmpty()) {
            errors.add("Form class name is required.");
            return errors;
        }
        if (store.formClassNameExists(name.trim())) {
            errors.add("Form class \"" + name.trim() + "\" already exists.");
            return errors;
        }
        store.addFormClass(new SchoolFormClass(name.trim()));
        PersistenceService.getInstance().saveAll();
        return errors;
    }

    public List<String> updateFormClass(SchoolFormClass fc, String newName) {
        com.schaccs.util.RoleGuard.requireDataEntry();
        List<String> errors = new ArrayList<>();
        if (newName == null || newName.trim().isEmpty()) {
            errors.add("Form class name is required.");
            return errors;
        }
        String trimmed = newName.trim();
        if (!fc.getName().equalsIgnoreCase(trimmed) && store.formClassNameExists(trimmed)) {
            errors.add("Form class \"" + trimmed + "\" already exists.");
            return errors;
        }
        fc.setName(trimmed);
        PersistenceService.getInstance().saveAll();
        return errors;
    }

    public void removeFormClass(SchoolFormClass fc) {
        com.schaccs.util.RoleGuard.requireDataEntry();
        store.removeFormClass(fc);
        PersistenceService.getInstance().saveAll();
    }

    /**
     * Returns the form class with this name, creating it when it does not
     * exist yet. Never fails on duplicates — used by flows that reference a
     * class by label (e.g. student import) and want the registry to stay in
     * step with whatever was imported.
     */
    public SchoolFormClass ensureFormClass(String name) {
        if (name == null || name.trim().isEmpty()) {
            return null;
        }
        String trimmed = name.trim();
        for (SchoolFormClass fc : store.getFormClasses()) {
            if (fc.getName().equalsIgnoreCase(trimmed)) {
                return fc;
            }
        }
        SchoolFormClass created = new SchoolFormClass(trimmed);
        store.addFormClass(created);
        PersistenceService.getInstance().saveAll();
        return created;
    }

    public List<String> addStream(String name) {
        com.schaccs.util.RoleGuard.requireDataEntry();
        List<String> errors = new ArrayList<>();
        if (name == null || name.trim().isEmpty()) {
            errors.add("Stream name is required.");
            return errors;
        }
        if (store.streamNameExists(name.trim())) {
            errors.add("Stream \"" + name.trim() + "\" already exists.");
            return errors;
        }
        store.addStream(new SchoolStream(name.trim()));
        PersistenceService.getInstance().saveAll();
        return errors;
    }

    public List<String> updateStream(SchoolStream stream, String newName) {
        com.schaccs.util.RoleGuard.requireDataEntry();
        List<String> errors = new ArrayList<>();
        if (newName == null || newName.trim().isEmpty()) {
            errors.add("Stream name is required.");
            return errors;
        }
        String trimmed = newName.trim();
        if (!stream.getName().equalsIgnoreCase(trimmed) && store.streamNameExists(trimmed)) {
            errors.add("Stream \"" + trimmed + "\" already exists.");
            return errors;
        }
        stream.setName(trimmed);
        PersistenceService.getInstance().saveAll();
        return errors;
    }

    public void removeStream(SchoolStream stream) {
        com.schaccs.util.RoleGuard.requireDataEntry();
        store.removeStream(stream);
        PersistenceService.getInstance().saveAll();
    }

    /**
     * Returns the stream with this name, creating it when missing. See
     * {@link #ensureFormClass(String)} for the rationale.
     */
    public SchoolStream ensureStream(String name) {
        if (name == null || name.trim().isEmpty()) {
            return null;
        }
        String trimmed = name.trim();
        for (SchoolStream s : store.getStreams()) {
            if (s.getName().equalsIgnoreCase(trimmed)) {
                return s;
            }
        }
        SchoolStream created = new SchoolStream(trimmed);
        store.addStream(created);
        PersistenceService.getInstance().saveAll();
        return created;
    }
}
