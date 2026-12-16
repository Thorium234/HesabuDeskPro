package com.schaccs.ui.dashboard;

import com.schaccs.config.ThemeConfig;
import com.schaccs.config.ThemeManager;
import com.schaccs.enums.PaymentMode;
import com.schaccs.model.receipt.Receipt;
import com.schaccs.service.Services;
import com.schaccs.service.report.DashboardStatsService;
import com.schaccs.service.report.ReportService;
import com.schaccs.store.AccountStore;
import com.schaccs.store.ReceiptStore;
import com.schaccs.ui.component.Chip;
import com.schaccs.ui.component.DashboardCard;
import com.schaccs.ui.layout.MainLayout;
import com.schaccs.ui.layout.Sidebar;
import com.schaccs.util.CurrencyUtil;
import com.schaccs.util.DateUtil;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.chart.CategoryAxis;
import javafx.scene.chart.LineChart;
import javafx.scene.chart.NumberAxis;
import javafx.scene.chart.PieChart;
import javafx.scene.chart.XYChart;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressBar;
import javafx.scene.control.ScrollPane;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import org.kordamp.ikonli.fontawesome5.FontAwesomeSolid;
import org.kordamp.ikonli.javafx.FontIcon;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class DashboardView extends VBox implements MainLayout.Refreshable {

    private final ReportService reportService = Services.getInstance().report();
    private final DashboardStatsService statsService = new DashboardStatsService();

    private final DashboardCard studentsCard;
    private final DashboardCard collectionCard;
    private final DashboardCard todayCard;
    private final DashboardCard outstandingCard;
    private final DashboardCard schoolFundCard;
    private final DashboardCard billedCard;
    private final DashboardCard rateCard;
    private final DashboardCard defaultersCard;
    private final LineChart<String, Number> trendChart = createTrendChart();
    private final Label trendTitle = new Label("Daily Collection (Last 30 Days)");
    private final Label integrityBanner = new Label();
    private final PieChart paymentModeChart = new PieChart();
    private final ProgressBar budgetProgressBar = new ProgressBar(0);
    private final Label budgetPctLabel = new Label("0.0%");
    private final VBox attentionBox = new VBox(6);
    private final VBox attentionCard = new VBox(8);
    private final FlowPane cashPositionCards = new FlowPane(12, 12);
    private final VBox cashPositionCard = new VBox(8);
    private final Label capitationTitle = new Label("Capitation Status");
    private final Label capitationExpected = new Label("KES 0");
    private final Label capitationReceived = new Label("KES 0");
    private final Label capitationVariance = new Label("KES 0");
    private final Label capitationLastDate = new Label("—");
    private final Label capitationStatusChip = new Label();
    private final VBox capitationCard = new VBox(8);

    private int trendDays = 30;

    public DashboardView() {
        setSpacing(16);
        setPadding(new Insets(4));

        Label heading = new Label("Overview Dashboard");
        heading.getStyleClass().add("section-title");

        Button themeToggle = new Button();
        themeToggle.getStyleClass().add("theme-toggle");
        themeToggle.setFocusTraversable(false);
        updateThemeIcon(themeToggle);
        themeToggle.setOnAction(e -> {
            ThemeManager.getInstance().toggleTheme(getScene());
            updateThemeIcon(themeToggle);
        });

        Region headingSpacer = new Region();
        HBox.setHgrow(headingSpacer, Priority.ALWAYS);
        HBox headerRow = new HBox(8, heading, headingSpacer, themeToggle);
        headerRow.setAlignment(Pos.CENTER_LEFT);

        HBox quickActions = buildQuickActions();

        studentsCard = new DashboardCard("Active Students", "0", ThemeConfig.PRIMARY);
        billedCard = new DashboardCard("Fees Billed (Year)", "KES 0", ThemeConfig.PRIMARY);
        collectionCard = new DashboardCard("Fees Collected", "KES 0", ThemeConfig.SUCCESS);
        outstandingCard = new DashboardCard("Outstanding Balance", "KES 0", ThemeConfig.DANGER);
        rateCard = new DashboardCard("Collection Rate", "0.0%", ThemeConfig.ACCENT);
        todayCard = new DashboardCard("Today's Receipts", "KES 0", ThemeConfig.ACCENT);
        defaultersCard = new DashboardCard("Defaulters", "0", ThemeConfig.DANGER);
        schoolFundCard = new DashboardCard("Total Cash & Bank", "KES 0", ThemeConfig.PRIMARY_DARK);

        configureNavigation();

        FlowPane cards = new FlowPane(12, 12);
        cards.getChildren().addAll(studentsCard, billedCard, collectionCard, outstandingCard,
                rateCard, todayCard, defaultersCard, schoolFundCard);

        integrityBanner.setVisible(false);
        integrityBanner.setManaged(false);

        // ---- Needs attention strip ----
        Label attentionTitle = new Label("Needs Attention");
        attentionTitle.getStyleClass().add("card-title");
        attentionCard.getStyleClass().add("card");
        attentionCard.setPadding(new Insets(12));
        attentionCard.getChildren().addAll(attentionTitle, attentionBox);
        attentionCard.setVisible(false);
        attentionCard.setManaged(false);

        // ---- Cash position by account ----
        Label cashTitle = new Label("Cash Position by School Account");
        cashTitle.getStyleClass().add("card-title");
        Button openAccounts = new Button("Open School Accounts");
        openAccounts.getStyleClass().add("secondary-button");
        openAccounts.setOnAction(e -> navigateTo(Sidebar.SCHOOL_ACCOUNTS));
        Region cashSpacer = new Region();
        HBox.setHgrow(cashSpacer, Priority.ALWAYS);
        HBox cashHeader = new HBox(8, cashTitle, cashSpacer, openAccounts);
        cashHeader.setAlignment(Pos.CENTER_LEFT);
        cashPositionCard.getStyleClass().add("card");
        cashPositionCard.setPadding(new Insets(12));
        cashPositionCard.getChildren().addAll(cashHeader, cashPositionCards);

        // ---- Capitation snapshot ----
        capitationTitle.getStyleClass().add("card-title");
        capitationStatusChip.getStyleClass().addAll("chip", "chip-neutral");
        Region capSpacer = new Region();
        HBox.setHgrow(capSpacer, Priority.ALWAYS);
        HBox capHeader = new HBox(8, capitationTitle, capSpacer, capitationStatusChip);
        capHeader.setAlignment(Pos.CENTER_LEFT);
        GridRows capRows = new GridRows();
        capRows.add("Expected", capitationExpected);
        capRows.add("Received", capitationReceived);
        capRows.add("Shortfall / (Surplus)", capitationVariance);
        capRows.add("Last receipt", capitationLastDate);
        capitationCard.getStyleClass().add("card");
        capitationCard.setPadding(new Insets(12));
        capitationCard.getChildren().addAll(capHeader, capRows.node);
        capitationCard.setMinWidth(300);
        capitationCard.setPrefWidth(340);

        HBox moneyRow = new HBox(16, cashPositionCard, capitationCard);
        HBox.setHgrow(cashPositionCard, Priority.ALWAYS);
        cashPositionCard.setMaxWidth(Double.MAX_VALUE);

        // ---- Charts ----
        trendChart.setPrefHeight(240);
        trendChart.setMaxWidth(Double.MAX_VALUE);
        trendTitle.getStyleClass().add("card-title");
        Button d7 = trendButton("7D", 7);
        Button d30 = trendButton("30D", 30);
        Button d90 = trendButton("90D", 90);
        HBox trendToggle = new HBox(4, d7, d30, d90);
        Region trendSpacer = new Region();
        HBox.setHgrow(trendSpacer, Priority.ALWAYS);
        HBox trendHeader = new HBox(8, trendTitle, trendSpacer, trendToggle);
        trendHeader.setAlignment(Pos.CENTER_LEFT);
        VBox chartBox = new VBox(8, trendHeader, trendChart);
        chartBox.getStyleClass().add("card");
        chartBox.setPadding(new Insets(12));

        paymentModeChart.setTitle("Payment Mode (This Month)");
        paymentModeChart.setAnimated(false);
        paymentModeChart.setLabelsVisible(true);
        paymentModeChart.setPrefHeight(180);
        Label pieTitle = new Label("Payment Mode Breakdown");
        pieTitle.getStyleClass().add("card-title");
        VBox pieBox = new VBox(4, pieTitle, paymentModeChart);
        pieBox.getStyleClass().add("card");
        pieBox.setPadding(new Insets(12));
        pieBox.setPrefWidth(400);

        budgetProgressBar.setPrefWidth(Double.MAX_VALUE);
        budgetProgressBar.setPrefHeight(22);
        Label budgetTitle = new Label("Funds Utilization");
        budgetTitle.getStyleClass().add("card-title");
        VBox budgetBox = new VBox(8, budgetTitle, budgetProgressBar, budgetPctLabel);
        budgetBox.getStyleClass().add("card");
        budgetBox.setPadding(new Insets(12));
        budgetBox.setPrefWidth(300);

        FlowPane chartsGaugeBox = new FlowPane(16, 16);
        chartsGaugeBox.getChildren().addAll(pieBox, budgetBox);

        VBox allContent = new VBox(16, headerRow, quickActions, integrityBanner, attentionCard,
                cards, moneyRow, chartBox, chartsGaugeBox);
        allContent.setPadding(new Insets(4));

        ScrollPane mainScroll = new ScrollPane(allContent);
        mainScroll.setFitToWidth(true);
        mainScroll.setFitToHeight(true);
        mainScroll.setPannable(true);
        mainScroll.getStyleClass().add("content-scroll");
        VBox.setVgrow(mainScroll, Priority.ALWAYS);

        getChildren().add(mainScroll);
        refresh();
    }

    private Button trendButton(String text, int days) {
        Button b = new Button(text);
        b.getStyleClass().add("secondary-button");
        b.setOnAction(e -> {
            trendDays = days;
            trendTitle.setText("Daily Collection (Last " + days + " Days)");
            refreshTrendChart();
        });
        return b;
    }

    private HBox buildQuickActions() {
        Button newReceipt = new Button("New Receipt");
        newReceipt.getStyleClass().add("primary-button");
        newReceipt.setOnAction(e -> navigateTo(Sidebar.RECEIPTS));
        Button newRecon = new Button("New Reconciliation");
        newRecon.getStyleClass().add("secondary-button");
        newRecon.setOnAction(e -> navigateTo(Sidebar.BANK_RECONCILIATION));
        Button recordCapitation = new Button("Record Capitation");
        recordCapitation.getStyleClass().add("secondary-button");
        recordCapitation.setOnAction(e -> navigateTo(Sidebar.SCHOOL_ACCOUNTS));
        Button feeBalances = new Button("Open Fee Balances");
        feeBalances.getStyleClass().add("secondary-button");
        feeBalances.setOnAction(e -> navigateTo(Sidebar.REPORTS));
        HBox box = new HBox(8, new Label("Quick actions:"), newReceipt, newRecon, recordCapitation, feeBalances);
        box.setAlignment(Pos.CENTER_LEFT);
        box.getStyleClass().add("toolbar");
        return box;
    }

    private LineChart<String, Number> createTrendChart() {
        CategoryAxis xAxis = new CategoryAxis();
        NumberAxis yAxis = new NumberAxis();
        yAxis.setLabel("Amount (KSh)");
        LineChart<String, Number> chart = new LineChart<>(xAxis, yAxis);
        chart.setAnimated(false);
        chart.setLegendVisible(false);
        chart.setCreateSymbols(true);
        return chart;
    }

    private void refreshTrendChart() {
        XYChart.Series<String, Number> series = new XYChart.Series<>();
        var trend = reportService.dailyCollectionTrend(trendDays);
        for (var entry : trend) {
            series.getData().add(new XYChart.Data<>(
                    entry.getKey().format(java.time.format.DateTimeFormatter.ofPattern("dd/MM")),
                    entry.getValue()));
        }
        trendChart.getData().clear();
        trendChart.getData().add(series);
    }

    private void refreshPieChart() {
        List<Receipt> receipts = ReceiptStore.getInstance().getReceipts();
        YearMonth currentMonth = YearMonth.now();
        Map<PaymentMode, BigDecimal> modeTotals = new HashMap<>();
        for (Receipt r : receipts) {
            if (r.getDate() == null) continue;
            if (!YearMonth.from(r.getDate()).equals(currentMonth)) continue;
            if (r.isReversed()) continue;
            modeTotals.merge(r.getPaymentMode(), r.getAmount(), BigDecimal::add);
        }
        paymentModeChart.getData().clear();
        for (Map.Entry<PaymentMode, BigDecimal> e : modeTotals.entrySet()) {
            paymentModeChart.getData().add(new PieChart.Data(
                    e.getKey().getDisplayName(),
                    e.getValue().doubleValue()
            ));
        }
    }

    private void refreshBudgetGauge() {
        AccountStore.getInstance().findOpenFiscalYear().ifPresent(fy -> {
            double pct = Services.getInstance().budget().getOverallUtilization(fy.getId());
            budgetProgressBar.setProgress(pct / 100.0);
            budgetPctLabel.setText(String.format("%.1f%% utilized", pct));
        });
    }

    private void configureNavigation() {
        studentsCard.setOnNavigate(() -> navigateTo(Sidebar.STUDENTS));
        billedCard.setOnNavigate(() -> navigateTo(Sidebar.REPORTS));
        collectionCard.setOnNavigate(() -> navigateTo(Sidebar.REPORTS));
        todayCard.setOnNavigate(() -> navigateTo(Sidebar.RECEIPTS));
        outstandingCard.setOnNavigate(() -> navigateTo(Sidebar.FEE_REMINDER));
        rateCard.setOnNavigate(() -> navigateTo(Sidebar.REPORTS));
        defaultersCard.setOnNavigate(() -> navigateTo(Sidebar.FEE_REMINDER));
        schoolFundCard.setOnNavigate(() -> navigateTo(Sidebar.SCHOOL_ACCOUNTS));
    }

    private void navigateTo(String key) {
        // The scene root is a wrapper BorderPane (title bar + MainLayout), and
        // the dashboard may be nested in a responsive ScrollPane, so resolve
        // the MainLayout through the parent chain / scene tree.
        com.schaccs.ui.layout.NavigationUtil.navigate(this, key);
    }

    private void refreshAttention(DashboardStatsService.DashboardStats stats) {
        attentionBox.getChildren().clear();
        List<DashboardStatsService.AttentionItem> items = stats.attentionItems();
        if (items == null || items.isEmpty()) {
            attentionCard.setVisible(false);
            attentionCard.setManaged(false);
            return;
        }
        attentionCard.setVisible(true);
        attentionCard.setManaged(true);
        for (var item : items) {
            Button row = new Button(item.message());
            row.setMaxWidth(Double.MAX_VALUE);
            row.setAlignment(Pos.CENTER_LEFT);
            row.getStyleClass().add("secondary-button");
            row.setOnAction(e -> navigateTo(item.targetKey()));
            row.setTooltip(new javafx.scene.control.Tooltip(item.detail()));
            attentionBox.getChildren().add(row);
        }
    }

    private void refreshCashPosition(DashboardStatsService.DashboardStats stats) {
        cashPositionCards.getChildren().clear();
        var rows = stats.cashPosition();
        if (rows == null || rows.isEmpty()) {
            Label empty = new Label("No school bank accounts configured yet.");
            empty.getStyleClass().add("muted");
            cashPositionCards.getChildren().add(empty);
            return;
        }
        for (var row : rows) {
            VBox card = new VBox(4);
            card.getStyleClass().add("kpi-card");
            card.setPrefWidth(200);
            card.setMinWidth(180);
            card.setStyle("-fx-cursor: hand;");
            Label name = new Label(row.accountName());
            name.getStyleClass().add("kpi-label");
            Label balance = new Label("KES " + CurrencyUtil.formatPlain(row.balance()));
            balance.getStyleClass().add("kpi-value");
            if (row.balance().signum() < 0) {
                balance.setStyle("-fx-text-fill: #DC2626;");
            }
            Label detail = new Label((row.fundSourceName() == null || row.fundSourceName().isBlank()
                    ? "No fund source" : row.fundSourceName())
                    + " \u00B7 last " + (row.lastMovementDate() == null ? "—" : DateUtil.format(row.lastMovementDate())));
            detail.getStyleClass().add("muted");
            detail.setStyle("-fx-font-size: 11px;");
            card.getChildren().addAll(name, balance, detail);
            card.setOnMouseClicked(e -> navigateTo(Sidebar.SCHOOL_ACCOUNTS));
            cashPositionCards.getChildren().add(card);
        }
    }

    private void refreshCapitation(DashboardStatsService.DashboardStats stats) {
        var cap = stats.capitation();
        capitationTitle.setText("Capitation Status — " + cap.termLabel() + " " + cap.academicYear());
        capitationExpected.setText("KES " + CurrencyUtil.formatPlain(cap.expected()));
        capitationReceived.setText("KES " + CurrencyUtil.formatPlain(cap.received()));
        capitationVariance.setText("KES " + CurrencyUtil.formatPlain(cap.variance()));
        capitationLastDate.setText(cap.lastReceiptDate() == null ? "No receipts yet" : DateUtil.format(cap.lastReceiptDate()));
        capitationStatusChip.getStyleClass().removeAll("chip-success", "chip-warning", "chip-danger", "chip-info", "chip-neutral");
        if (cap.recordCount() == 0) {
            capitationStatusChip.setText("No records");
            capitationStatusChip.getStyleClass().add("chip-neutral");
        } else if (cap.variance().signum() > 0) {
            capitationStatusChip.setText("Shortfall");
            capitationStatusChip.getStyleClass().add("chip-warning");
        } else if (cap.variance().signum() < 0) {
            capitationStatusChip.setText("Surplus");
            capitationStatusChip.getStyleClass().add("chip-info");
        } else {
            capitationStatusChip.setText("Fully Received");
            capitationStatusChip.getStyleClass().add("chip-success");
        }
    }

    private void updateThemeIcon(Button toggle) {
        boolean dark = ThemeManager.getInstance().isDark();
        toggle.setGraphic(new FontIcon(dark ? FontAwesomeSolid.SUN : FontAwesomeSolid.MOON));
        toggle.setTooltip(new javafx.scene.control.Tooltip(dark ? "Switch to Light Mode" : "Switch to Dark Mode"));
    }

    @Override
    public void refresh() {
        DashboardStatsService.DashboardStats stats = statsService.compute(LocalDate.now());
        studentsCard.setValue(String.valueOf(stats.activeStudents()));
        studentsCard.setHint("Click to open Students");
        billedCard.setValue("KES " + CurrencyUtil.formatPlain(stats.feesBilled()));
        billedCard.setHint("Fees billed for " + stats.academicYear());
        collectionCard.setValue("KES " + CurrencyUtil.formatPlain(stats.feesCollected()));
        collectionCard.setHint(stats.collectionRatePercent().stripTrailingZeros().toPlainString() + "% of billed collected");
        outstandingCard.setValue("KES " + CurrencyUtil.formatPlain(stats.outstandingBalance()));
        outstandingCard.setHint(stats.defaultersCount() + " student(s) with an outstanding balance");
        rateCard.setValue(stats.collectionRatePercent().stripTrailingZeros().toPlainString() + "%");
        rateCard.setHint("Collected / billed for " + stats.academicYear());
        todayCard.setValue("KES " + CurrencyUtil.formatPlain(stats.todayReceiptsAmount()));
        todayCard.setHint(stats.todayReceiptsCount() + " receipt(s) today \u00B7 "
                + stats.recentReceiptsCount() + " in the last 30 days");
        defaultersCard.setValue(String.valueOf(stats.defaultersCount()));
        defaultersCard.setHint("Click to open Fee Reminder");
        schoolFundCard.setValue("KES " + CurrencyUtil.formatPlain(stats.cashAndBank()));
        schoolFundCard.setHint("Click to open School Accounts");

        if (reportService.isLedgerBalanced()) {
            integrityBanner.setText("");
            integrityBanner.getStyleClass().removeAll("policy-banner", "danger-banner");
            integrityBanner.setVisible(false);
            integrityBanner.setManaged(false);
        } else {
            integrityBanner.setText("\u26A0 Ledger is out of balance \u2014 debits do not equal credits. "
                    + "Run the Trial Balance report and review recent postings.");
            integrityBanner.getStyleClass().setAll("policy-banner", "danger-banner");
            integrityBanner.setVisible(true);
            integrityBanner.setManaged(true);
        }

        refreshAttention(stats);
        refreshCashPosition(stats);
        refreshCapitation(stats);
        refreshTrendChart();
        refreshPieChart();
        refreshBudgetGauge();
    }

    /** Small two-column label/value grid helper for the capitation card. */
    private static final class GridRows {
        private final VBox node = new VBox(4);

        void add(String label, Label value) {
            Label l = new Label(label);
            l.getStyleClass().add("pay-label");
            l.setMinWidth(150);
            value.getStyleClass().add("pay-value");
            HBox row = new HBox(8, l, value);
            row.setAlignment(Pos.CENTER_LEFT);
            node.getChildren().add(row);
        }
    }
}
