package com.schaccs.ui.sms;

import com.schaccs.service.sms.SmsGatewayClient;
import com.schaccs.service.sms.SmsParser;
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
import javafx.scene.control.Label;
import javafx.scene.control.PasswordField;
import javafx.scene.control.SelectionMode;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.input.Clipboard;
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
        final StringProperty status = new SimpleStringProperty();

        Row(String phone, String message, String status) {
            this.phone = phone;
            this.message = message;
            this.status.set(status);
        }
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

    public SmsView() {
        setSpacing(14);
        setPadding(new Insets(8));

        Label heading = new Label("SMS \u2014 Send Fee Reminders to Parents");
        heading.getStyleClass().add("section-title");
        Label sub = new Label("1) In Fee Reminder click \"Copy SMS Template\".  2) Paste it below and click Load Messages.  "
                + "3) Click Send. Messages go out from the school phone's SIM through the free SMS Gateway app "
                + "(same Wi-Fi, no internet needed).");
        sub.getStyleClass().add("muted");
        sub.setWrapText(true);

        getChildren().addAll(heading, sub, buildSettingsCard(), buildComposeCard());
        loadSettings();
        updateSummary();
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
        VBox.setVgrow(table, Priority.ALWAYS);

        VBox card = new VBox(8, pasteArea, bar, summary, table);
        card.getStyleClass().add("card");
        card.setPadding(new Insets(10));
        VBox.setVgrow(card, Priority.ALWAYS);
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
        table.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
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
        if (sending) {
            return;
        }
        List<Row> toSend = new ArrayList<>();
        for (Row r : targets) {
            String s = r.status.get();
            if (!"Invalid number".equals(s) && (s == null || !s.startsWith("Sent"))) {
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
        sendAllBtn.setDisable(true);
        sendSelectedBtn.setDisable(true);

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
            int[] r = task.getValue();
            AlertUtil.info("SMS finished", r[0] + " queued on the phone, " + r[1] + " failed."
                    + (r[1] > 0 ? "\nFix the problem, then click Send All again: sent rows are skipped." : ""));
        });
        task.setOnFailed(e -> {
            finishSending();
            AlertUtil.error("SMS stopped", String.valueOf(task.getException()));
        });
        Thread t = new Thread(task, "sms-send");
        t.setDaemon(true);
        t.start();
    }

    private void finishSending() {
        sending = false;
        sendAllBtn.setDisable(false);
        sendSelectedBtn.setDisable(false);
        updateSummary();
        table.refresh();
    }

    @Override
    public void refresh() {
        updateSummary();
    }
}
