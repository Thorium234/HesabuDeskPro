package com.schaccs.service;

import com.schaccs.AuthenticatedTestSession;
import com.schaccs.config.AppConfig;
import com.schaccs.config.CurrencyConfig;
import com.schaccs.enums.AccountType;
import com.schaccs.enums.AcademicTerm;
import com.schaccs.enums.BoardingStatus;
import com.schaccs.enums.StudentStatus;
import com.schaccs.enums.UserRole;
import com.schaccs.model.student.Student;
import com.schaccs.repository.PersistenceService;
import com.schaccs.service.report.ReportService;
import com.schaccs.service.sms.SmsReminderService;
import com.schaccs.service.sms.SmsReminderService.Scope;
import com.schaccs.service.sms.SmsReminderService.Selection;
import com.schaccs.store.StudentStore;
import com.schaccs.util.MailMergeEngine;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class SmsReminderServiceTest {

    private AuthenticatedTestSession session;

    @BeforeEach
    void setUp() {
        session = AuthenticatedTestSession.as("Test Admin", UserRole.ADMIN);
        PersistenceService.getInstance().clearAll();
        StudentStore.getInstance().clear();
        AppConfig.getInstance().getSchoolProfile().setAcademicYear(2026);
    }

    @AfterEach
    void tearDown() {
        PersistenceService.getInstance().clearAll();
        StudentStore.getInstance().clear();
        session.close();
    }

    private Student addStudent(String adm, String name, String form, String stream, String phone, String balance) {
        Student s = new Student();
        s.setAdmissionNumber(adm);
        s.setName(name);
        s.setFormClass(form);
        s.setStream(stream);
        s.setBoardingStatus(BoardingStatus.DAY);
        s.setStatus(StudentStatus.ACTIVE);
        s.setAcademicYear(2026);
        s.setPhone(phone);
        s.setParentName("Parent " + name);
        StudentStore.getInstance().add(s);
        StudentStore.getInstance().getLedger(s.getId()).setArrears(CurrencyConfig.money(balance));
        return s;
    }

    @Test
    @DisplayName("whole school returns every active defaulter with balance > 0")
    void wholeSchoolReturnsAllDefaulters() {
        addStudent("A1", "Alice One", "Form 1", "A", "0711000001", "5000");
        addStudent("A2", "Brian Two", "Form 2", "W", "0711000002", "7000");
        addStudent("A3", "Cathy Zero", "Form 2", "W", "0711000003", "0");

        SmsReminderService service = new SmsReminderService();
        var result = service.loadRecipients(Selection.of(null, "Entire School", null, null, null),
                SmsReminderService.DEFAULT_TEMPLATE);
        assertEquals(2, result.total());
        assertEquals(2, result.validPhones());
        assertEquals(0, result.invalidPhones());
        assertEquals(0, result.totalOutstanding().compareTo(CurrencyConfig.money("12000")));
        assertTrue(result.recipients().stream().anyMatch(r -> "A1".equals(r.admissionNumber())));
        assertTrue(result.recipients().stream().anyMatch(r -> "A2".equals(r.admissionNumber())));
        assertFalse(result.recipients().stream().anyMatch(r -> "A3".equals(r.admissionNumber())));
    }

    @Test
    @DisplayName("by form and by stream filter exactly like Fee Reminder")
    void formAndStreamFiltering() {
        addStudent("A1", "Alice One", "Form 1", "A", "0711000001", "5000");
        addStudent("A2", "Brian Two", "Form 2", "W", "0711000002", "7000");
        addStudent("A3", "Cathy Three", "Form 2", "A", "0711000003", "3000");

        SmsReminderService service = new SmsReminderService();
        var byForm = service.loadRecipients(Selection.of(null, "By Form/Grade", "Form 2", null, null),
                SmsReminderService.DEFAULT_TEMPLATE);
        assertEquals(2, byForm.total());
        assertTrue(byForm.recipients().stream().allMatch(r -> "Form 2".equals(r.classLabel()) || r.classLabel().contains("Form 2")));

        var byStream = service.loadRecipients(Selection.of(null, "By Stream", "Form 2", "W", null),
                SmsReminderService.DEFAULT_TEMPLATE);
        assertEquals(1, byStream.total());
        assertEquals("A2", byStream.recipients().get(0).admissionNumber());

        var individual = service.loadRecipients(Selection.of(null, "Individual Student", null, null, "alice"),
                SmsReminderService.DEFAULT_TEMPLATE);
        assertEquals(1, individual.total());
        assertEquals("A1", individual.recipients().get(0).admissionNumber());
    }

    @Test
    @DisplayName("message merge matches the Fee Reminder Copy SMS Template output exactly")
    void messageMatchesExistingTemplate() {
        Student s = addStudent("A1", "Alice One", "Form 1", "A", "0711000001", "5000");
        var balance = new ReportService().defaulters(null).stream()
                .filter(b -> "A1".equals(b.getAdmissionNumber())).findFirst().orElseThrow();
        var fields = MailMergeEngine.resolveFields(balance);
        String expected = MailMergeEngine.merge(SmsReminderService.DEFAULT_TEMPLATE, fields);
        assertTrue(expected.startsWith("Dear Parent Alice One, this is a reminder that KSh "));
        assertTrue(expected.contains("Alice One (A1 - Form 1 A)"));
        assertTrue(expected.contains("5,000.00"), expected);

        var result = new SmsReminderService().loadRecipients(
                Selection.of(null, "Entire School", null, null, null), SmsReminderService.DEFAULT_TEMPLATE);
        assertEquals(1, result.total());
        assertEquals(expected, result.recipients().get(0).message());
        assertEquals("+254711000001", result.recipients().get(0).phone());
    }

    @Test
    @DisplayName("blank and invalid phones are listed but marked invalid and not sendable")
    void invalidAndBlankPhonesMarked() {
        addStudent("A1", "Alice One", "Form 1", "A", "0711000001", "5000");
        addStudent("A2", "Brian Two", "Form 1", "A", "", "4000");
        addStudent("A3", "Cathy Three", "Form 1", "A", "12345", "3000");

        var result = new SmsReminderService().loadRecipients(
                Selection.of(null, "Entire School", null, null, null), SmsReminderService.DEFAULT_TEMPLATE);
        assertEquals(3, result.total());
        assertEquals(1, result.validPhones());
        assertEquals(2, result.invalidPhones());
        var blank = result.recipients().stream().filter(r -> "A2".equals(r.admissionNumber())).findFirst().orElseThrow();
        assertEquals("NO-PHONE", blank.status());
        assertFalse(blank.validPhone());
        assertFalse(blank.sendable());
        var invalid = result.recipients().stream().filter(r -> "A3".equals(r.admissionNumber())).findFirst().orElseThrow();
        assertEquals("Invalid number", invalid.status());
        assertFalse(invalid.sendable());
        var ok = result.recipients().stream().filter(r -> "A1".equals(r.admissionNumber())).findFirst().orElseThrow();
        assertTrue(ok.sendable());
        assertEquals("+254711000001", ok.phone());
    }

    @Test
    @DisplayName("term selection is passed to the defaulter query and custom template placeholders merge")
    void termAndCustomTemplate() {
        Student s = addStudent("A1", "Alice One", "Form 1", "A", "0711000001", "5000");
        var fees = com.schaccs.store.FeeStructureStore.getInstance();
        if (fees.findVoteheadByCode("TUITION").isEmpty()) {
            fees.addVotehead(new com.schaccs.model.finance.Votehead("TUITION", "Tuition", AccountType.TUITION_FEES, 1));
        }
        var fs = fees.findStructure(2026, BoardingStatus.DAY).orElse(null);
        if (fs == null) {
            fs = new com.schaccs.model.fee.FeeStructure(2026, "ALL", BoardingStatus.DAY, "Day 2026");
            fees.addStructure(fs);
        }
        fs.addItem(new com.schaccs.model.fee.FeeStructureItem("TUITION", "Tuition", BoardingStatus.DAY,
                CurrencyConfig.money("3000"), CurrencyConfig.money("3000"), CurrencyConfig.money("4000")));
        StudentStore.getInstance().getLedger(s.getId()).setArrears(CurrencyConfig.zero());
        var result = new SmsReminderService().loadRecipients(
                Selection.of(AcademicTerm.TERM_1, "Entire School", null, null, null),
                "Hi {Guardian_Name}, {Student_Name} ({Adm_No}) owes {Total_Due} for {Current_Term}.");
        assertEquals(1, result.total());
        assertTrue(result.recipients().get(0).message().contains("Alice One (A1) owes"));
        assertTrue(result.recipients().get(0).message().contains("Term 1"));
        com.schaccs.store.FeeStructureStore.getInstance().clear();
    }
}
