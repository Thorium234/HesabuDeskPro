package com.schaccs.ui.sms;

import com.schaccs.service.sms.SmsGatewayClient;
import com.schaccs.service.sms.SmsParser;
import com.schaccs.service.sms.SmsReminderService;
import com.schaccs.enums.AcademicTerm;
import com.schaccs.store.SchoolCustomStore;
import com.schaccs.util.CurrencyUtil;
import com.schaccs.ui.layout.MainLayout;
import com.schaccs.util.AlertUtil;
import javafx.application.Platform;
import javafx.beans.property.SimpleStringProperty;
import javafx.beans.property.StringProperty;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.concurrent.Task;
import javafx.geometry.Insets;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.PasswordField;
import javafx.scene.control.SelectionMode;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.input.Clipboard;
import javafx.scene.control.ScrollPane;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;

import java.util.ArrayList;
import java.util.List;

/**
 * SMS tab: paste the template copied from Fee Reminder, review the recipients,
 * and send each message to the parent's number through the Android phone gateway.
 */
public class SmsView extends VBox implements MainLayout.Refreshable {

    public static final class Row {
        final String phone;
        final String message;
        final String adm;
        final String studentName;
        final String classLabel;
        final String balance;
        final StringProperty status = new SimpleStringProperty();

        Row(String phone, String message, String status) {
            this(phone, message, status, "", "", "", "");
        }

        Row(String phone, String message, String status, String adm, String studentName,
            String classLabel, String balance) {
            this.phone = phone;
            this.message = message;
            this.adm = adm;
            this.studentName = studentName;
            this.classLabel = classLabel;
            this.balance = balance;
            this.status.set(status);
        }
    }

    /** Pending selection handed over from Fee Reminder "Send SMS to this group". */
    private static volatile PendingReminder pendingReminder;

    private record PendingReminder(SmsReminderService.Selection selection, String template) {
    }

    public static void setPendingReminder(SmsReminderService.Selection selection, String template) {
        pendingReminder = new PendingReminder(selection, template);
    }

    private final SmsGatewayClient client = SmsGatewayClient.getInstance();

    private final TextField hostField = new TextField();
    private final TextField portField = new TextField();
    private final TextField userField = new TextField();
    private final PasswordField passField = new PasswordField();
    private final Label connectionLabel = new Label();

    private final TextArea pasteArea = new TextArea();
    private final TableView<Row> table = new TableView<>();
    private final ObservableList<Row> rows = FXCollections.observableArrayList();
    private final Label summary = new Label();

    private final Button sendAllBtn = new Button("Send All");
    private final Button sendSelectedBtn = new Button("Send Selected");
    private volatile boolean sending = false;

    // ---- Automated group send (Send Fee Reminders) ----
    private final SmsReminderService reminderService = new SmsReminderService();
    private final ComboBox<String> groupTermBox = new ComboBox<>();
    private final ComboBox<String> groupScopeBox = new ComboBox<>();
    private final ComboBox<String> groupFormBox = new ComboBox<>();
    private final ComboBox<String> groupStreamBox = new ComboBox<>();
    private final TextField groupSearchField = new TextField();
    private final TextArea groupTemplateArea = new TextArea();
    private final TableView<Row> groupTable = new TableView<>();
    private final ObservableList<Row> groupRows = FXCollections.observableArrayList();
    private final Label groupSummary = new Label();
    private final Button loadGroupBtn = new Button("Load Recipients");
    private final Button sendGroupBtn = new Button("Send to All");
    private final Button sendGroupSelectedBtn = new Button("Send Selected");
    private final Button clearGroupBtn = new Button("Clear");

    public SmsView() {
        setSpacing(14);
        setPadding(new Insets(8));

        Label heading = new Label("SMS \u2014 Send Fee Reminders to Parents");
        heading.getStyleClass().add("section-title");
        Label sub = new Label("Use Send Fee Reminders (automatic group SMS) to pick a group and send in one click, "
                + "or paste the template copied from Fee Reminder below and click Load Messages. Messages go out "
                + "from the school phone's SIM through the free SMS Gateway app (same Wi-Fi, no internet needed).");
        sub.getStyleClass().add("muted");
        sub.setWrapText(true);

        VBox content = new VBox(14, heading, sub, buildSettingsCard(), buildGroupCard(), buildComposeCard());
        content.setPadding(new Insets(0, 0, 24, 0));
        content.setFillWidth(true);
        ScrollPane scroll = new ScrollPane(content);
        scroll.setFitToWidth(true);
        scroll.setPannable(true);
        scroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        scroll.setVbarPolicy(ScrollPane.ScrollBarPolicy.AS_NEEDED);
        scroll.getStyleClass().add("content-scroll");
        VBox.setVgrow(scroll, Priority.ALWAYS);
        getChildren().add(scroll);

        loadSettings();
        updateSummary();
        updateGroupSummary();
    }

    private VBox buildSettingsCard() {
        hostField.setPromptText("Phone IP e.g. 192.168.1.50");
        portField.setPromptText("Port");
        portField.setPrefWidth(80);
        userField.setPromptText("Username");
        passField.setPromptText("Password");

        Button saveBtn = new Button("Save");
        saveBtn.getStyleClass().add("secondary-button");
        saveBtn.setOnAction(e -> saveSettings());

        Button testBtn = new Button("Test Connection");
        testBtn.getStyleClass().add("secondary-button");
        testBtn.setOnAction(e -> testConnection(testBtn));

        connectionLabel.getStyleClass().add("muted");
        connectionLabel.setWrapText(true);

        Label title = new Label("Phone Gateway");
        title.getStyleClass().add("section-title");

        FlowPane fields = new FlowPane(10, 10, hostField, portField, userField, passField, saveBtn, testBtn);
        VBox card = new VBox(8, title, fields, connectionLabel);
        card.getStyleClass().add("card");
        card.setPadding(new Insets(10));
        return card;
    }

    private VBox buildGroupCard() {
        Label title = new Label("Send Fee Reminders (Automatic Group SMS)");
        title.getStyleClass().add("section-title");
        Label hint = new Label("Pick a group and period, review the recipients loaded from the same fee-reminder "
                + "defaulters list, then click Send to All — no copy/paste needed. The paste-and-send box below "
                + "still works exactly as before.");
        hint.getStyleClass().add("muted");
        hint.setWrapText(true);

        groupTermBox.getItems().addAll("All Year", "Term 1", "Term 2", "Term 3");
        groupTermBox.setValue("All Year");
        groupScopeBox.getItems().addAll("Entire School", "By Form/Grade", "By Stream", "Individual Student");
        groupScopeBox.setValue("Entire School");
        groupScopeBox.setOnAction(e -> updateGroupFilterVisibility());

        SchoolCustomStore scs = SchoolCustomStore.getInstance();
        groupFormBox.setPromptText("Select Form/Grade");
        if (!scs.getFormClasses().isEmpty()) {
            scs.getFormClasses().forEach(fc -> groupFormBox.getItems().add(fc.getName()));
        } else {
            groupFormBox.getItems().addAll("Form 1", "Form 2", "Form 3", "Form 4", "G10", "G11", "G12", "G13");
        }
        groupStreamBox.setPromptText("Select Stream");
        if (!scs.getStreams().isEmpty()) {
            scs.getStreams().forEach(st -> groupStreamBox.getItems().add(st.getName()));
        } else {
            groupStreamBox.getItems().addAll("A", "W", "E", "S", "N");
        }
        groupFormBox.setPrefWidth(150);
        groupStreamBox.setPrefWidth(120);
        groupSearchField.setPromptText("Search individual by name or adm no...");
        groupSearchField.setPrefWidth(240);
        groupFormBox.setVisible(false);
        groupStreamBox.setVisible(false);
        groupSearchField.setVisible(false);

        groupTemplateArea.setText(SmsReminderService.DEFAULT_TEMPLATE);
        groupTemplateArea.setPrefRowCount(3);
        groupTemplateArea.setWrapText(true);
        Label tplHint = new Label("Template placeholders: {Guardian_Name}, {Total_Due}, {Student_Name}, "
                + "{Adm_No}, {Class}, {Form}, {Stream}, {Arrears}, {Billed_Fee}, {Paid_Amount}, {School_Name}, {Academic_Year}.");
        tplHint.getStyleClass().add("muted");
        tplHint.setWrapText(true);

        loadGroupBtn.getStyleClass().add("primary-button");
        loadGroupBtn.setOnAction(e -> loadGroupRecipients());
        sendGroupBtn.getStyleClass().add("success-button");
        sendGroupBtn.setOnAction(e -> sendGroup(new ArrayList<>(groupRows)));
        sendGroupSelectedBtn.getStyleClass().add("secondary-button");
        sendGroupSelectedBtn.setOnAction(e -> sendGroup(new ArrayList<>(groupTable.getSelectionModel().getSelectedItems())));
        clearGroupBtn.getStyleClass().add("secondary-button");
        clearGroupBtn.setOnAction(e -> {
            if (sending) return;
            groupRows.clear();
            groupSummary.setText("");
            updateGroupSummary();
        });

        FlowPane filters = new FlowPane(10, 10,
                new Label("Period:"), groupTermBox,
                new Label("Group:"), groupScopeBox,
                groupFormBox, groupStreamBox, groupSearchField);
        FlowPane bar = new FlowPane(10, 10, loadGroupBtn, sendGroupBtn, sendGroupSelectedBtn, clearGroupBtn);

        setupGroupTable();
        groupSummary.getStyleClass().add("muted");
        groupSummary.setWrapText(true);

        VBox card = new VBox(8, title, hint, filters, groupTemplateArea, tplHint, bar, groupSummary, groupTable);
        card.getStyleClass().add("card");
        card.setPadding(new Insets(10));
        card.setMinHeight(VBox.USE_PREF_SIZE);
        card.setMaxWidth(Double.MAX_VALUE);
        return card;
    }

    private void updateGroupFilterVisibility() {
        String scope = groupScopeBox.getValue();
        boolean byForm = "By Form/Grade".equals(scope);
        boolean byStream = "By Stream".equals(scope);
        boolean individual = "Individual Student".equals(scope);
        groupFormBox.setVisible(byForm || byStream);
        groupStreamBox.setVisible(byStream);
        groupSearchField.setVisible(individual);
    }

    private void setupGroupTable() {
        groupTable.setItems(groupRows);
        groupTable.getSelectionModel().setSelectionMode(SelectionMode.MULTIPLE);

        TableColumn<Row, String> phone = new TableColumn<>("Phone");
        phone.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().phone));
        phone.setPrefWidth(120);
        TableColumn<Row, String> student = new TableColumn<>("Student");
        student.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().studentName));
        student.setPrefWidth(170);
        TableColumn<Row, String> adm = new TableColumn<>("Adm No");
        adm.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().adm));
        adm.setPrefWidth(80);
        TableColumn<Row, String> cls = new TableColumn<>("Class");
        cls.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().classLabel));
        cls.setPrefWidth(90);
        TableColumn<Row, String> bal = new TableColumn<>("Balance");
        bal.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().balance));
        bal.setPrefWidth(100);
        TableColumn<Row, String> msg = new TableColumn<>("Message");
        msg.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().message));
        msg.setPrefWidth(380);
        TableColumn<Row, String> status = new TableColumn<>("Status");
        status.setCellValueFactory(c -> c.getValue().status);
        status.setPrefWidth(170);

        groupTable.getColumns().addAll(phone, student, adm, cls, bal, msg, status);
        groupTable.setColumnResizePolicy(TableView.UNCONSTRAINED_RESIZE_POLICY);
        groupTable.setMinWidth(0);
        groupTable.setMinHeight(180);
        groupTable.setPrefHeight(260);
        groupTable.setMaxHeight(Double.MAX_VALUE);
        groupTable.setPlaceholder(new Label("No recipients loaded. Choose a group and click Load Recipients."));
    }

    private AcademicTerm selectedGroupTerm() {
        String value = groupTermBox.getValue();
        if (value == null) return null;
        return switch (value) {
            case "Term 1" -> AcademicTerm.TERM_1;
            case "Term 2" -> AcademicTerm.TERM_2;
            case "Term 3" -> AcademicTerm.TERM_3;
            default -> null;
        };
    }

    private SmsReminderService.Selection currentGroupSelection() {
        return SmsReminderService.Selection.of(selectedGroupTerm(), groupScopeBox.getValue(),
                groupFormBox.getValue(), groupStreamBox.getValue(), groupSearchField.getText());
    }

    private void loadGroupRecipients() {
        if (sending) {
            return;
        }
        SmsReminderService.LoadResult result = reminderService.loadRecipients(
                currentGroupSelection(), groupTemplateArea.getText());
        groupRows.clear();
        for (SmsReminderService.Recipient r : result.recipients()) {
            String status = r.validPhone() ? "Ready" : ("NO-PHONE".equals(r.status()) ? "NO-PHONE" : "Invalid number");
            groupRows.add(new Row(r.phone(), r.message(), status, r.admissionNumber(),
                    r.studentName(), r.classLabel(),
                    "KES " + CurrencyUtil.formatPlain(r.balance() == null ? java.math.BigDecimal.ZERO : r.balance())));
        }
        groupSummary.setText(result.total() + " recipient(s): " + result.validPhones() + " with valid phone, "
                + result.invalidPhones() + " missing/invalid phone, total outstanding KES "
                + SmsReminderService.formatOutstanding(result.totalOutstanding()) + ".");
        if (result.recipients().isEmpty()) {
            AlertUtil.warn("No recipients", "No fee defaulters match this group/period selection.");
        }
        updateGroupSummary();
    }

    private void updateGroupSummary() {
        long ready = groupRows.stream().filter(r -> "Ready".equals(r.status.get())).count();
        long sent = groupRows.stream().filter(r -> r.status.get() != null && r.status.get().startsWith("Sent")).count();
        long bad = groupRows.stream().filter(r -> "Invalid number".equals(r.status.get())
                || "NO-PHONE".equals(r.status.get())).count();
        if (!groupRows.isEmpty() && !groupSummary.getText().isBlank()) {
            groupSummary.setText(groupSummary.getText().split(" \\| ")[0] + " | " + ready + " ready, "
                    + sent + " sent, " + bad + " skipped (no/invalid phone).");
        }
    }

    private void sendGroup(List<Row> targets) {
        sendRows(targets, sendGroupBtn, sendGroupSelectedBtn, () -> updateGroupSummary());
    }

    private void sendRows(List<Row> targets, Button allBtn, Button selectedBtn, Runnable onFinish) {
        if (sending) {
            return;
        }
        List<Row> toSend = new ArrayList<>();
        for (Row r : targets) {
            String s = r.status.get();
            if (!"Invalid number".equals(s) && !"NO-PHONE".equals(s)
                    && (s == null || !s.startsWith("Sent"))) {
                toSend.add(r);
            }
        }
        if (toSend.isEmpty()) {
            AlertUtil.warn("Nothing to send", "No unsent messages with valid numbers. Load messages or select rows.");
            return;
        }
        if (!client.isConfigured() && !saveSettings()) {
            return;
        }
        if (!client.isConfigured()) {
            AlertUtil.warn("Gateway not set", "Enter the phone's IP address, then click Save.");
            return;
        }
        if (!AlertUtil.confirm("Send SMS",
                "Send " + toSend.size() + " SMS message(s) from the school phone?")) {
            return;
        }

        sending = true;
        setSendButtonsDisabled(true);
        allBtn.setDisable(true);
        selectedBtn.setDisable(true);

        Task<int[]> task = new Task<>() {
            @Override
            protected int[] call() throws Exception {
                int ok = 0;
                int fail = 0;
                for (Row r : toSend) {
                    Platform.runLater(() -> r.status.set("Sending..."));
                    SmsGatewayClient.Result res = client.send(r.phone, r.message);
                    String label = res.ok() ? "Sent (queued on phone)" : "Failed: " + res.detail();
                    Platform.runLater(() -> r.status.set(label));
                    if (res.ok()) {
                        ok++;
                    } else {
                        fail++;
                    }
                    Thread.sleep(500); // do not flood the phone / carrier
                }
                return new int[]{ok, fail};
            }
        };
        task.setOnSucceeded(e -> {
            finishSending();
            allBtn.setDisable(false);
            selectedBtn.setDisable(false);
            onFinish.run();
            int[] r = task.getValue();
            AlertUtil.info("SMS finished", r[0] + " queued on the phone, " + r[1] + " failed."
                    + (r[1] > 0 ? "\nFix the problem, then click Send again: sent rows are skipped." : ""));
        });
        task.setOnFailed(e -> {
            finishSending();
            allBtn.setDisable(false);
            selectedBtn.setDisable(false);
            onFinish.run();
            AlertUtil.error("SMS stopped", String.valueOf(task.getException()));
        });
        Thread t = new Thread(task, "sms-send");
        t.setDaemon(true);
        t.start();
    }

    private void setSendButtonsDisabled(boolean disabled) {
        sendAllBtn.setDisable(disabled);
        sendSelectedBtn.setDisable(disabled);
        sendGroupBtn.setDisable(disabled);
        sendGroupSelectedBtn.setDisable(disabled);
    }

    private VBox buildComposeCard() {
        pasteArea.setPromptText("Paste the copied SMS template here (To: 07xx... followed by the message)");
        pasteArea.setPrefRowCount(6);
        pasteArea.setWrapText(true);

        Button pasteBtn = new Button("Paste from Clipboard");
        pasteBtn.getStyleClass().add("secondary-button");
        pasteBtn.setOnAction(e -> {
            String s = Clipboard.getSystemClipboard().getString();
            if (s == null || s.isBlank()) {
                AlertUtil.warn("Clipboard empty", "Nothing to paste. Copy the SMS template from Fee Reminder first.");
                return;
            }
            pasteArea.setText(s);
            loadMessages();
        });

        Button loadBtn = new Button("Load Messages");
        loadBtn.getStyleClass().add("primary-button");
        loadBtn.setOnAction(e -> loadMessages());

        sendAllBtn.getStyleClass().add("success-button");
        sendAllBtn.setOnAction(e -> send(new ArrayList<>(rows)));
        sendSelectedBtn.getStyleClass().add("secondary-button");
        sendSelectedBtn.setOnAction(e -> send(new ArrayList<>(table.getSelectionModel().getSelectedItems())));

        Button clearBtn = new Button("Clear");
        clearBtn.getStyleClass().add("secondary-button");
        clearBtn.setOnAction(e -> {
            if (sending) {
                return;
            }
            pasteArea.clear();
            rows.clear();
            updateSummary();
        });

        FlowPane bar = new FlowPane(10, 10, pasteBtn, loadBtn, sendAllBtn, sendSelectedBtn, clearBtn);

        setupTable();
        summary.getStyleClass().add("muted");

        VBox card = new VBox(8, pasteArea, bar, summary, table);
        card.getStyleClass().add("card");
        card.setPadding(new Insets(10));
        card.setMinHeight(VBox.USE_PREF_SIZE);
        card.setMaxWidth(Double.MAX_VALUE);
        return card;
    }

    private void setupTable() {
        table.setItems(rows);
        table.getSelectionModel().setSelectionMode(SelectionMode.MULTIPLE);

        TableColumn<Row, String> phone = new TableColumn<>("Phone");
        phone.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().phone));
        phone.setPrefWidth(140);

        TableColumn<Row, String> msg = new TableColumn<>("Message");
        msg.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().message));
        msg.setPrefWidth(520);

        TableColumn<Row, String> status = new TableColumn<>("Status");
        status.setCellValueFactory(c -> c.getValue().status);
        status.setPrefWidth(190);

        table.getColumns().add(phone);
        table.getColumns().add(msg);
        table.getColumns().add(status);
        table.setColumnResizePolicy(TableView.UNCONSTRAINED_RESIZE_POLICY);
        table.setMinWidth(0);
        table.setMinHeight(160);
        table.setPrefHeight(240);
        table.setMaxHeight(Double.MAX_VALUE);
        table.setPlaceholder(new Label("No messages loaded."));
    }

    // ---- actions -----------------------------------------------------------------

    private void loadSettings() {
        hostField.setText(client.getHost());
        portField.setText(String.valueOf(client.getPort()));
        userField.setText(client.getUsername());
        passField.setText(client.getPassword());
    }

    private boolean saveSettings() {
        int port;
        try {
            port = Integer.parseInt(portField.getText().trim());
            if (port < 1 || port > 65535) {
                throw new NumberFormatException();
            }
        } catch (NumberFormatException e) {
            AlertUtil.warn("Invalid port", "Port must be a number between 1 and 65535 (default 8080).");
            return false;
        }
        client.saveSettings(hostField.getText(), port, userField.getText(), passField.getText());
        connectionLabel.setText("Settings saved.");
        return true;
    }

    private void testConnection(Button btn) {
        if (!saveSettings()) {
            return;
        }
        btn.setDisable(true);
        connectionLabel.setText("Testing...");
        Task<SmsGatewayClient.Result> task = new Task<>() {
            @Override
            protected SmsGatewayClient.Result call() {
                return client.testConnection();
            }
        };
        task.setOnSucceeded(e -> {
            connectionLabel.setText(task.getValue().detail());
            btn.setDisable(false);
        });
        task.setOnFailed(e -> {
            connectionLabel.setText("Test failed.");
            btn.setDisable(false);
        });
        Thread t = new Thread(task, "sms-test");
        t.setDaemon(true);
        t.start();
    }

    private void loadMessages() {
        if (sending) {
            return;
        }
        List<SmsParser.Entry> entries = SmsParser.parse(pasteArea.getText());
        rows.clear();
        for (SmsParser.Entry en : entries) {
            if (en.phone() == null) {
                rows.add(new Row(en.rawPhone(), en.message(), "Invalid number"));
            } else {
                rows.add(new Row(en.phone(), en.message(), "Ready"));
            }
        }
        if (entries.isEmpty()) {
            AlertUtil.warn("Nothing found",
                    "No messages found. Paste the text copied with \"Copy SMS Template\" in Fee Reminder "
                            + "(each message starts with \"To: <phone number>\").");
        }
        updateSummary();
    }

    private void updateSummary() {
        long ready = rows.stream().filter(r -> "Ready".equals(r.status.get())).count();
        long sent = rows.stream().filter(r -> r.status.get() != null && r.status.get().startsWith("Sent")).count();
        long bad = rows.stream().filter(r -> "Invalid number".equals(r.status.get())).count();
        summary.setText(rows.size() + " message(s): " + ready + " ready, " + sent + " sent, " + bad + " invalid number.");
    }

    private void send(List<Row> targets) {
        sendRows(targets, sendAllBtn, sendSelectedBtn, this::updateSummary);
    }

    private void finishSending() {
        sending = false;
        sendAllBtn.setDisable(false);
        sendSelectedBtn.setDisable(false);
        sendGroupBtn.setDisable(false);
        sendGroupSelectedBtn.setDisable(false);
        updateSummary();
        updateGroupSummary();
        table.refresh();
        groupTable.refresh();
    }

    @Override
    public void refresh() {
        updateSummary();
        PendingReminder pending = pendingReminder;
        if (pending != null) {
            pendingReminder = null;
            SmsReminderService.Selection sel = pending.selection();
            if (sel != null) {
                groupTermBox.setValue(sel.term() == null ? "All Year" : switch (sel.term()) {
                    case TERM_1 -> "Term 1";
                    case TERM_2 -> "Term 2";
                    case TERM_3 -> "Term 3";
                });
                groupScopeBox.setValue(sel.scope() == null ? "Entire School" : sel.scope().label());
                if (sel.form() != null) groupFormBox.setValue(sel.form());
                if (sel.stream() != null) groupStreamBox.setValue(sel.stream());
                if (sel.search() != null) groupSearchField.setText(sel.search());
                updateGroupFilterVisibility();
            }
            if (pending.template() != null && !pending.template().isBlank()) {
                groupTemplateArea.setText(pending.template());
            }
            loadGroupRecipients();
        }
    }
}
