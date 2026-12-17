package com.schaccs.service.student;

import com.schaccs.config.CurrencyConfig;
import com.schaccs.enums.StudentStatus;
import com.schaccs.model.student.Student;
import com.schaccs.model.student.DeletedStudent;
import com.schaccs.model.student.StudentFeeLedger;
import com.schaccs.config.AppConfig;
import com.schaccs.repository.PersistenceService;
import com.schaccs.service.audit.AuditService;
import com.schaccs.store.ReceiptStore;
import com.schaccs.store.RecycleBinStore;
import com.schaccs.store.StudentStore;
import com.schaccs.util.RoleGuard;
import com.schaccs.validation.StudentValidator;
import javafx.collections.ObservableList;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

public class StudentService {

    private final StudentStore store;
    private final StudentValidator validator;
    private final AuditService auditService = new AuditService();

    public StudentService() {
        this(StudentStore.getInstance(), new StudentValidator());
    }

    public StudentService(StudentStore store, StudentValidator validator) {
        this.store = store;
        this.validator = validator;
    }

    public ObservableList<Student> getAll() {
        return store.getStudents();
    }

    public ObservableList<Student> search(String query) {
        return store.search(query);
    }

    public Optional<Student> findByAdmission(String admissionNumber) {
        return store.findByAdmissionNumber(admissionNumber);
    }

    public List<String> addStudent(Student student) {
        RoleGuard.requireDataEntry();
        List<String> errors = validator.validate(student, true);
        if (errors.isEmpty()) {
            try {
                store.add(student);
                auditService.log("CREATE", "Student", student.getAdmissionNumber(),
                        "Created student " + student.getName() + " (" + student.getFormClass() + ", " + student.getBoardingStatus() + ")");
                PersistenceService.getInstance().saveAll();
            } catch (IllegalArgumentException e) {
                errors.add(e.getMessage());
            }
        }
        return errors;
    }

    public List<String> updateStudent(Student student) {
        return updateStudent(student, null);
    }

    /**
     * Update a student. When the pre-edit snapshot is given, every changed field
     * (including a changed admission number) is written to the audit trail with
     * its previous and new value. All records stay attached by student id.
     */
    public List<String> updateStudent(Student student, Student before) {
        RoleGuard.requireDataEntry();
        List<String> errors = validateUpdate(student);
        if (errors.isEmpty()) {
            if (before != null && before.getAdmissionNumber() != null
                    && !before.getAdmissionNumber().equalsIgnoreCase(student.getAdmissionNumber())) {
                ReceiptStore.getInstance().getReceipts().stream()
                        .filter(r -> student.getId().equals(r.getStudentId()))
                        .forEach(r -> r.setAdmissionNumber(student.getAdmissionNumber()));
            }
            String actor = AppConfig.getInstance().getCurrentUser();
            if (before == null) {
                auditService.log("UPDATE", "Student", student.getAdmissionNumber(),
                        "Updated student record for " + student.getName() + " ("
                                + student.getFormClass() + ", " + student.getBoardingStatus() + ")");
            } else {
                auditFieldChange("Student", student.getId(), "Admission number",
                        before.getAdmissionNumber(), student.getAdmissionNumber(), actor);
                auditFieldChange("Student", student.getId(), "Name",
                        before.getName(), student.getName(), actor);
                auditFieldChange("Student", student.getId(), "Class",
                        before.getFormClass(), student.getFormClass(), actor);
                auditFieldChange("Student", student.getId(), "Stream",
                        before.getStream(), student.getStream(), actor);
                auditFieldChange("Student", student.getId(), "Gender",
                        before.getGender(), student.getGender(), actor);
                auditFieldChange("Student", student.getId(), "Boarding status",
                        before.getBoardingStatus() == null ? null : before.getBoardingStatus().name(),
                        student.getBoardingStatus() == null ? null : student.getBoardingStatus().name(), actor);
                auditFieldChange("Student", student.getId(), "Status",
                        before.getStatus() == null ? null : before.getStatus().name(),
                        student.getStatus() == null ? null : student.getStatus().name(), actor);
                auditFieldChange("Student", student.getId(), "Phone",
                        before.getPhone(), student.getPhone(), actor);
                auditFieldChange("Student", student.getId(), "Parent / Guardian",
                        before.getParentName(), student.getParentName(), actor);
                auditFieldChange("Student", student.getId(), "Academic year",
                        String.valueOf(before.getAcademicYear()), String.valueOf(student.getAcademicYear()), actor);
                auditFieldChange("Student", student.getId(), "Enrollment date",
                        before.getEnrollmentDate(), student.getEnrollmentDate(), actor);
            }
            PersistenceService.getInstance().saveAll();
        }
        return errors;
    }

    /** Check an edit before it is applied or saved; returns the validation errors. */
    public List<String> validateUpdate(Student student) {
        List<String> errors = validator.validate(student, false);
        if (errors.isEmpty()) {
            store.findByAdmissionNumber(student.getAdmissionNumber()).ifPresent(other -> {
                if (!other.getId().equals(student.getId())) {
                    errors.add("Admission number already used by another student: " + student.getAdmissionNumber());
                }
            });
        }
        return errors;
    }

    private String describeStudentUpdate(Student after, Student before) {
        String base = "Updated student record for " + after.getName() + " ("
                + after.getFormClass() + ", " + after.getBoardingStatus() + ")";
        if (before == null) {
            return base;
        }
        List<String> changes = new ArrayList<>();
        addChange(changes, "Admission number", before.getAdmissionNumber(), after.getAdmissionNumber());
        addChange(changes, "Name", before.getName(), after.getName());
        addChange(changes, "Class", before.getFormClass(), after.getFormClass());
        addChange(changes, "Stream", before.getStream(), after.getStream());
        addChange(changes, "Gender", before.getGender(), after.getGender());
        addChange(changes, "Boarding status", before.getBoardingStatus(), after.getBoardingStatus());
        addChange(changes, "Status", before.getStatus(), after.getStatus());
        addChange(changes, "Phone", before.getPhone(), after.getPhone());
        addChange(changes, "Parent / Guardian", before.getParentName(), after.getParentName());
        addChange(changes, "Academic year", before.getAcademicYear(), after.getAcademicYear());
        addChange(changes, "Enrollment date", before.getEnrollmentDate(), after.getEnrollmentDate());
        if (changes.isEmpty()) {
            return base + ". No field values changed.";
        }
        return base + ". Changed: " + String.join("; ", changes);
    }

    private void addChange(List<String> changes, String field, Object oldValue, Object newValue) {
        if (!java.util.Objects.equals(oldValue, newValue)) {
            changes.add(field + " '" + oldValue + "' -> '" + newValue + "'");
        }
    }

    private void auditFieldChange(String entityType, String entityId, String fieldName,
                                 Object oldValue, Object newValue, String changedBy) {
        if (!Objects.equals(oldValue, newValue)) {
            auditService.logFieldChange(entityType, entityId, fieldName,
                    oldValue == null ? null : String.valueOf(oldValue),
                    newValue == null ? null : String.valueOf(newValue),
                    changedBy);
        }
    }

    public void markInactive(Student student) {
        student.setStatus(StudentStatus.INACTIVE);
        PersistenceService.getInstance().saveAll();
    }

    /**
     * Soft-delete students: mark them as deleted with a reason, snapshot into the
     * recycle bin for audit traceability, and keep all financial records intact.
     * Students with outstanding balances cannot be deleted.
     */
    public List<String> deleteToRecycleBin(List<Student> students, String reason) {
        RoleGuard.requireFullAccess();
        List<String> errors = new ArrayList<>();
        for (Student s : students) {
            if (hasOutstandingBalance(s)) {
                errors.add(s.getAdmissionNumber() + ": Cannot delete \u2014 outstanding balance exists. "
                        + "Clear all fees before removing this student.");
                continue;
            }
            s.markDeleted(reason);
            RecycleBinStore.getInstance().add(DeletedStudent.from(s));
            auditService.log("DELETE", "Student", s.getAdmissionNumber(),
                    "Moved student " + s.getName() + " to Recycle Bin" + (reason != null ? ": " + reason : ""));
        }
        PersistenceService.getInstance().saveAll();
        return errors;
    }

    /** Backward-compatible overload without explicit reason. */
    public void deleteToRecycleBin(List<Student> students) {
        deleteToRecycleBin(students, null);
    }

    /**
     * Restore soft-deleted students back into the active registry.
     * Clears deletion flags on the existing student records and removes
     * the recycle bin snapshots.
     */
    public List<String> restore(List<DeletedStudent> deleted) {
        List<String> errors = new ArrayList<>();
        for (DeletedStudent d : deleted) {
            Optional<Student> existing = store.findById(d.getId());
            if (existing.isEmpty()) {
                // Fallback: re-add from snapshot (handles edge case where student was purged from store)
                try {
                    Student restored = d.toStudent();
                    restored.clearDeleted();
                    store.add(restored);
                    RecycleBinStore.getInstance().remove(d);
                } catch (IllegalArgumentException e) {
                    errors.add(d.getAdmissionNumber() + ": " + e.getMessage());
                }
            } else {
                // Normal path: clear deleted flags on the existing student
                Student s = existing.get();
                s.clearDeleted();
                RecycleBinStore.getInstance().remove(d);
            }
        }
        PersistenceService.getInstance().saveAll();
        return errors;
    }

    /** Permanently remove deleted-student snapshots from the recycle bin. */
    public void purge(List<DeletedStudent> deleted) {
        for (DeletedStudent d : deleted) {
            RecycleBinStore.getInstance().remove(d);
        }
        PersistenceService.getInstance().saveAll();
    }

    public long activeCount() {
        return store.getStudents().stream()
                .filter(s -> s.getStatus() == StudentStatus.ACTIVE && !s.isDeleted())
                .count();
    }

    /**
     * Students whose lifecycle status indicates graduation or completion.
     */
    public List<Student> alumni() {
        return store.getStudents().stream()
                .filter(s -> !s.isDeleted()
                        && (s.getStatus() == StudentStatus.COMPLETED
                            || s.getStatus() == StudentStatus.GRADUATED))
                .toList();
    }

    /**
     * Students marked as soft-deleted (visible only in recycle bin views).
     */
    public List<Student> deletedStudents() {
        return store.getStudents().stream()
                .filter(Student::isDeleted)
                .toList();
    }

    /**
     * Check if a student has any outstanding financial balance that would prevent
     * deletion. A student with non-zero ledger balance, arrears, or advance cannot
     * be soft-deleted.
     */
    private boolean hasOutstandingBalance(Student student) {
        StudentFeeLedger ledger = store.getLedger(student.getId());
        return ledger.getBalance().compareTo(CurrencyConfig.zero()) != 0
                || ledger.getArrears().compareTo(CurrencyConfig.zero()) > 0
                || ledger.getAdvance().compareTo(CurrencyConfig.zero()) > 0;
    }
}
