package com.schaccs.ui.dashboard;

import com.schaccs.config.ThemeConfig;
import com.schaccs.config.ThemeManager;
import com.schaccs.enums.AccountType;
import com.schaccs.enums.PaymentMode;
import com.schaccs.model.receipt.Receipt;
import com.schaccs.model.student.StudentBalance;
import com.schaccs.service.Services;
import com.schaccs.service.finance.AccountingService;
import com.schaccs.service.report.DashboardStatsService;
import com.schaccs.service.report.ReportService;
import com.schaccs.service.student.StudentService;
import com.schaccs.store.AccountStore;
import com.schaccs.store.ReceiptStore;
import com.schaccs.ui.component.DashboardCard;
import com.schaccs.ui.layout.MainLayout;
import com.schaccs.ui.layout.Sidebar;
import com.schaccs.util.CurrencyUtil;
import com.schaccs.util.DateUtil;
import javafx.beans.property.SimpleStringProperty;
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
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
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
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class DashboardView extends VBox implements MainLayout.Refreshable {

    private static final int RECENT_RECEIPT_LIMIT = 10;
    private static final int TOP_DEFAULTER_LIMIT = 10;

    private final ReportService reportService = Services.getInstance().report();
    private final StudentService studentService = Services.getInstance().student();
    private final AccountingService accountingService = Services.getInstance().accounting();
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
    private final TableView<Receipt> recentReceipts = new TableView<>();
    private final TableView<StudentBalance> topDefaulters = new TableView<>();
    private final Label recentSummary = new Label();
    private final Label defaulterSummary = new Label();
    private final Label integrityBanner = new Label();
    private final PieChart paymentModeChart = new PieChart();
    private final ProgressBar budgetProgressBar = new ProgressBar(0);
    private final Label budgetPctLabel = new Label("0.0%");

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

        trendChart.setPrefHeight(240);
        trendChart.setMaxWidth(800);
        VBox chartBox = new VBox(4, new Label("Daily Collection (Last 30 Days)"), trendChart);
        chartBox.getStyleClass().add("card");
        chartBox.setPadding(new Insets(12));

        paymentModeChart.setTitle("Payment Mode (This Month)");
        paymentModeChart.setAnimated(false);
        paymentModeChart.setLabelsVisible(true);
        paymentModeChart.setPrefHeight(180);

        VBox pieBox = new VBox(4, new Label("Payment Mode Breakdown"), paymentModeChart);
        pieBox.getStyleClass().add("card");
        pieBox.setPadding(new Insets(12));
        pieBox.setPrefWidth(400);

        budgetProgressBar.setPrefWidth(Double.MAX_VALUE);
        budgetProgressBar.setPrefHeight(22);

        Label budgetTitle = new Label("Funds Utilization");
        budgetTitle.getStyleClass().add("section-title");

        VBox budgetBox = new VBox(8, budgetTitle, budgetProgressBar, budgetPctLabel);
        budgetBox.getStyleClass().add("card");
        budgetBox.setPadding(new Insets(12));
        budgetBox.setPrefWidth(300);

        FlowPane chartsGaugeBox = new FlowPane(16, 16);
        chartsGaugeBox.getChildren().addAll(pieBox, budgetBox);

        recentSummary.getStyleClass().add("muted");
        recentSummary.setWrapText(true);
        defaulterSummary.getStyleClass().add("muted");
        defaulterSummary.setWrapText(true);

        integrityBanner.setVisible(false);
        integrityBanner.setManaged(false);

        Label recentTitle = new Label("Recent Receipts");
        recentTitle.getStyleClass().add("section-title");
        setupRecentReceipts();

        Label defTitle = new Label("Top Defaulters");
        defTitle.getStyleClass().add("section-title");
        setupDefaulters();

        VBox recentBox = new VBox(4, recentTitle, recentSummary, recentReceipts);
        recentBox.getStyleClass().add("card");
        recentBox.setPadding(new Insets(12));
        VBox.setVgrow(recentReceipts, Priority.ALWAYS);

        VBox defBox = new VBox(4, defTitle, defaulterSummary, topDefaulters);
        defBox.getStyleClass().add("card");
        defBox.setPadding(new Insets(12));
        VBox.setVgrow(topDefaulters, Priority.ALWAYS);

        FlowPane tables = new FlowPane(16, 16);
        tables.getChildren().addAll(recentBox, defBox);
        recentBox.setMinWidth(0);
        recentBox.setMaxWidth(Double.MAX_VALUE);
        defBox.setMinWidth(0);
        defBox.setMaxWidth(Double.MAX_VALUE);
        tables.widthProperty().addListener((observable, oldWidth, newWidth) -> {
            double availableWidth = newWidth.doubleValue();
            if (availableWidth <= 0) {
                return;
            }
            double cardWidth = availableWidth < 760
                    ? availableWidth
                    : (availableWidth - tables.getHgap()) / 2;
            recentBox.setPrefWidth(cardWidth);
            defBox.setPrefWidth(cardWidth);
        });

        VBox.setVgrow(tables, Priority.ALWAYS);
        ScrollPane tableScroll = new ScrollPane(tables);
        tableScroll.setFitToWidth(true);
        tableScroll.setFitToHeight(true);
        tableScroll.setPannable(true);
        tableScroll.getStyleClass().add("inline-scroll-pane");
        VBox.setVgrow(tableScroll, Priority.ALWAYS);

        VBox allContent = new VBox(16, headerRow, integrityBanner, cards, chartBox, chartsGaugeBox,
                tableScroll);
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
        var trend = reportService.dailyCollectionTrend(30);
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
        studentsCard.setHint("Click to open Students");
        studentsCard.setOnNavigate(() -> navigateTo(Sidebar.STUDENTS));
        billedCard.setHint("Click to open Reports");
        billedCard.setOnNavigate(() -> navigateTo(Sidebar.REPORTS));
        collectionCard.setHint("Click to open Reports");
        collectionCard.setOnNavigate(() -> navigateTo(Sidebar.REPORTS));
        todayCard.setHint("Click to open Receipting");
        todayCard.setOnNavigate(() -> navigateTo(Sidebar.RECEIPTS));
        outstandingCard.setHint("Click to open Reports");
        outstandingCard.setOnNavigate(() -> navigateTo(Sidebar.REPORTS));
        rateCard.setHint("Collected / billed for the current academic year");
        rateCard.setOnNavigate(() -> navigateTo(Sidebar.REPORTS));
        defaultersCard.setHint("Click to open Fee Reminder");
        defaultersCard.setOnNavigate(() -> navigateTo(Sidebar.FEE_REMINDER));
        schoolFundCard.setHint("Click to open Payment Vouchers");
        schoolFundCard.setOnNavigate(() -> navigateTo(Sidebar.VOUCHERS));

        recentReceipts.setOnMouseClicked(event -> {
            if (event.getClickCount() == 2 && recentReceipts.getSelectionModel().getSelectedItem() != null) {
                navigateTo(Sidebar.RECEIPTS);
            }
        });
        topDefaulters.setOnMouseClicked(event -> {
            if (event.getClickCount() == 2 && topDefaulters.getSelectionModel().getSelectedItem() != null) {
                navigateTo(Sidebar.STUDENTS);
            }
        });
    }

    private void navigateTo(String key) {
        if (getScene() == null || getScene().getRoot() == null) {
            return;
        }
        if (getScene().getRoot() instanceof MainLayout layout) {
            layout.show(key);
        }
    }

    private void setupRecentReceipts() {
        TableColumn<Receipt, String> num = new TableColumn<>("Receipt #");
        num.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().getReceiptNumberDisplay()));

        TableColumn<Receipt, String> student = new TableColumn<>("Student");
        student.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().getStudentName()));

        TableColumn<Receipt, String> mode = new TableColumn<>("Mode");
        mode.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().getPaymentMode() == null
                ? "" : c.getValue().getPaymentMode().getDisplayName()));

        TableColumn<Receipt, String> amount = new TableColumn<>("Amount");
        amount.setCellValueFactory(c -> new SimpleStringProperty(CurrencyUtil.format(c.getValue().getAmount())));

        TableColumn<Receipt, String> date = new TableColumn<>("Date");
        date.setCellValueFactory(c -> new SimpleStringProperty(DateUtil.format(c.getValue().getDate())));

        @SuppressWarnings("unchecked")
        TableColumn<Receipt, String>[] columns = new TableColumn[]{num, student, mode, amount, date};
        recentReceipts.getColumns().addAll(columns);
        recentReceipts.setPrefHeight(260);
        recentReceipts.setMaxWidth(Double.MAX_VALUE);
        recentReceipts.setPlaceholder(new Label("No receipts recorded yet"));
        recentReceipts.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
    }

    private void setupDefaulters() {
        TableColumn<StudentBalance, String> rank = new TableColumn<>("#");
        rank.setSortable(false);
        rank.setPrefWidth(40);
        rank.setMaxWidth(52);
        rank.setCellFactory(column -> new TableCell<>() {
            @Override
            protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                setText(empty || getIndex() < 0 ? null : String.valueOf(getIndex() + 1));
            }
        });

        TableColumn<StudentBalance, String> adm = new TableColumn<>("Adm No");
        adm.setCellValueFactory(c -> c.getValue().admissionNumberProperty());

        TableColumn<StudentBalance, String> name = new TableColumn<>("Student");
        name.setCellValueFactory(c -> c.getValue().studentNameProperty());

        TableColumn<StudentBalance, String> cls = new TableColumn<>("Class");
        cls.setCellValueFactory(c -> c.getValue().classLabelProperty());

        TableColumn<StudentBalance, String> bal = new TableColumn<>("Balance");
        bal.setCellValueFactory(c -> new SimpleStringProperty(CurrencyUtil.format(c.getValue().getBalance())));

        @SuppressWarnings("unchecked")
        TableColumn<StudentBalance, String>[] columns = new TableColumn[]{rank, adm, name, cls, bal};
        topDefaulters.getColumns().addAll(columns);
        topDefaulters.setPrefHeight(260);
        topDefaulters.setMaxWidth(Double.MAX_VALUE);
        topDefaulters.setPlaceholder(new Label("No outstanding balances"));
        topDefaulters.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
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
        billedCard.setValue("KES " + CurrencyUtil.formatPlain(stats.feesBilled()));
        collectionCard.setValue("KES " + CurrencyUtil.formatPlain(stats.feesCollected()));
        outstandingCard.setValue("KES " + CurrencyUtil.formatPlain(stats.outstandingBalance()));
        rateCard.setValue(stats.collectionRatePercent().stripTrailingZeros().toPlainString() + "%");
        todayCard.setValue("KES " + CurrencyUtil.formatPlain(stats.todayReceiptsAmount()));
        todayCard.setHint(stats.todayReceiptsCount() + " receipt(s) today · "
                + stats.recentReceiptsCount() + " in the last 30 days");
        defaultersCard.setValue(String.valueOf(stats.defaultersCount()));
        schoolFundCard.setValue("KES " + CurrencyUtil.formatPlain(stats.cashAndBank()));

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

        refreshRecentReceipts();
        refreshTopDefaulters();
        refreshTrendChart();
        refreshPieChart();
        refreshBudgetGauge();
    }

    private void refreshRecentReceipts() {
        List<Receipt> latest = ReceiptStore.getInstance().getReceipts().stream()
                .filter(r -> !r.isReversed())
                .sorted(Comparator
                        .comparing(Receipt::getDate, Comparator.nullsLast(Comparator.reverseOrder()))
                        .thenComparing(Receipt::getReceiptNumber, Comparator.reverseOrder()))
                .limit(RECENT_RECEIPT_LIMIT)
                .toList();
        recentReceipts.getItems().setAll(latest);

        List<Receipt> today = ReceiptStore.getInstance().forDate(LocalDate.now()).stream()
                .filter(r -> !r.isReversed())
                .toList();
        BigDecimal todayTotal = today.stream()
                .map(Receipt::getAmount)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        recentSummary.setText(latest.size() + " most recent receipt(s) \u00B7 Today: "
                + CurrencyUtil.format(todayTotal) + " from " + today.size() + " receipt(s)");
    }

    private void refreshTopDefaulters() {
        List<StudentBalance> allDefaulters = reportService.defaulters(null);
        BigDecimal outstanding = allDefaulters.stream()
                .map(StudentBalance::getBalance)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        List<StudentBalance> top = allDefaulters.stream()
                .sorted(Comparator.comparing(StudentBalance::getBalance).reversed())
                .limit(TOP_DEFAULTER_LIMIT)
                .toList();
        topDefaulters.getItems().setAll(top);
        defaulterSummary.setText("Top " + top.size() + " of " + allDefaulters.size()
                + " defaulters \u00B7 " + CurrencyUtil.format(outstanding) + " outstanding");
    }
}
