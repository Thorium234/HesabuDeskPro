package com.schaccs.ui.help;

import com.schaccs.ui.layout.BrowserLink;
import javafx.geometry.Insets;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.layout.VBox;

public final class HelpView extends VBox {

    public HelpView() {
        setSpacing(14);
        setPadding(new Insets(4));

        Label title = new Label("Help and Troubleshooting");
        title.getStyleClass().add("section-title");
        Label intro = new Label(
                "Use these quick steps for common school office tasks. For detailed instructions and recovery guidance, open the full user manual.");
        intro.getStyleClass().add("muted");
        intro.setWrapText(true);

        VBox firstSteps = section("Getting started", """
                1. Sign in with the account created by your administrator.
                2. Use the sidebar to open the area you need.
                3. Use the Help and Troubleshooting buttons at the bottom of the sidebar whenever you need guidance.
                """);
        VBox students = section("Students and fees", """
                Add a student from Students > Add Student, or use Import CSV/XLSX with the provided template.
                Review any rejected rows in Clean Data before importing again.
                Set up the academic year and fee structure before recording payments.
                """);
        VBox payments = section("Recording and checking payments", """
                Find the student in Pay or Receipting, confirm the student and amount, then save the payment.
                Print or reprint receipts from Receipting or Reports. Review posted transactions in Reports and Audit Log.
                Record supplier commitments and payments in Payment Vouchers.
                """);
        VBox accounts = section("Accounts and access", """
                Only an Administrator can open User Accounts and create staff sign-ins.
                Assign the person's actual role (Bursar, Clerk, Principal, or Viewer) and give them their password privately.
                Do not share administrator credentials.
                """);

        Label troubleshootingTitle = new Label("If something goes wrong");
        troubleshootingTitle.getStyleClass().add("section-title");
        VBox troubleshooting = section("Quick checks", """
                Sign-in fails: check the username and password with the administrator. Usernames are not case-sensitive; passwords are.
                A list or report is empty: check the selected dates, academic year, search text, and filters, then refresh the page.
                An import is rejected: open Clean Data, read the Errors column, correct the highlighted cells, and import again.
                A receipt or payment appears wrong: stop and do not enter it a second time. Check the original transaction and Audit Log, then ask the administrator for help.
                The app will not open: restart it once. If it still fails, record the exact message and contact the appointed support person; do not delete the database.
                """);

        Button manual = new Button("Open full user manual in browser");
        manual.getStyleClass().add("primary-button");
        manual.setOnAction(event -> BrowserLink.open(BrowserLink.USER_MANUAL));
        Button releases = new Button("View latest changes and downloads");
        releases.getStyleClass().add("secondary-button");
        releases.setOnAction(event -> BrowserLink.open(BrowserLink.RELEASES));

        getChildren().addAll(title, intro, firstSteps, students, payments, accounts,
                troubleshootingTitle, troubleshooting, manual, releases);
    }

    private VBox section(String title, String text) {
        Label heading = new Label(title);
        heading.getStyleClass().add("help-section-title");
        Label content = new Label(text);
        content.getStyleClass().add("muted");
        content.setWrapText(true);
        VBox card = new VBox(8, heading, content);
        card.getStyleClass().add("card");
        return card;
    }
}
