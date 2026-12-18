package com.schaccs.ui.statistics;

import com.schaccs.config.AppConfig;
import com.schaccs.service.Services;
import com.schaccs.service.report.DashboardStatsService;
import com.schaccs.service.report.ReportService;
import com.schaccs.store.ReceiptStore;
import com.schaccs.store.StudentStore;
import com.schaccs.ui.layout.MainLayout;
import com.schaccs.ui.layout.Sidebar;
import com.schaccs.util.CurrencyUtil;
import com.schaccs.util.DateUtil;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.chart.BarChart;
import javafx.scene.chart.CategoryAxis;
import javafx.scene.chart.LineChart;
import javafx.scene.chart.NumberAxis;
import javafx.scene.chart.PieChart;
import javafx.scene.chart.XYChart;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

public class StatisticsView extends VBox implements MainLayout.Refreshable {

    private final ReportService reportService = Services.getInstance().report();
    private final DashboardStatsService statsService = new DashboardStatsService();

    public StatisticsView() {
        setSpacing(16);
        setPadding(new Insets(4));

        Label heading = new Label("School Statistics");
        heading.getStyleClass().add("section-title");
        Label subtitle = new Label("Full statistical analysis of the school: debt, collections, parent commitment, and trends.");
        subtitle.getStyleClass().add("muted");

        VBox headerCard = new VBox(4, heading, subtitle);
        headerCard.getStyleClass().add("card");

        // KPI row
        FlowPane kpiPane = new FlowPane(12, 12);

        // Debt summary
        Label debtLabel = new Label("Total School Debt (Outstanding)");
        debtLabel.getStyleClass().add("kpi-label");
        Label debtValue = new Label("KES 0");
        debtValue.getStyleClass().add("kpi-value");
        debtValue.setStyle("-fx-text-fill: #DC2626;");
        VBox debtCard = new VBox(4, debtLabel, debtValue);
        debtCard.getStyleClass().add("kpi-card");

        Label studentsLabel = new Label("Active Students");
        studentsLabel.getStyleClass().add("kpi-label");
        Label studentsValue = new Label("0");
        studentsValue.getStyleClass().add("kpi-value");
        VBox studentsCard = new VBox(4, studentsLabel, studentsValue);
        studentsCard.getStyleClass().add("kpi-card");

        Label billedLabel = new Label("Fees Billed (Year)");
        billedLabel.getStyleClass().add("kpi-label");
        Label billedValue = new Label("KES 0");
        billedValue.getStyleClass().add("kpi-value");
        VBox billedCard = new VBox(4, billedLabel, billedValue);
        billedCard.getStyleClass().add("kpi-card");

        Label collectedLabel = new Label("Fees Collected");
        collectedLabel.getStyleClass().add("kpi-label");
        Label collectedValue = new Label("KES 0");
        collectedValue.getStyleClass().add("kpi-value");
        collectedValue.setStyle("-fx-text-fill: #16A34A;");
        VBox collectedCard = new VBox(4, collectedLabel, collectedValue);
        collectedCard.getStyleClass().add("kpi-card");

        Label rateLabel = new Label("Collection Rate");
        rateLabel.getStyleClass().add("kpi-label");
        Label rateValue = new Label("0.0%");
        rateValue.getStyleClass().add("kpi-value");
        VBox rateCard = new VBox(4, rateLabel, rateValue);
        rateCard.getStyleClass().add("kpi-card");

        Label defaultersLabel = new Label("Defaulters");
        defaultersLabel.getStyleClass().add("kpi-label");
        Label defaultersValue = new Label("0");
        defaultersValue.getStyleClass().add("kpi-value");
        defaultersValue.setStyle("-fx-text-fill: #DC2626;");
        VBox defaultersCard = new VBox(4, defaultersLabel, defaultersValue);
        defaultersCard.getStyleClass().add("kpi-card");

        kpiPane.getChildren().addAll(debtCard, studentsCard, billedCard, collectedCard, rateCard, defaultersCard);

        // Collection trend line chart
        LineChart<String, Number> trendChart = createLineChart("Collection Trend (Last 30 Days)", "Amount (KSh)");
        XYChart.Series<String, Number> trendSeries = new XYChart.Series<>();
        trendChart.getData().add(trendSeries);

        // Payment mode pie chart
        PieChart paymentModeChart = new PieChart();
        paymentModeChart.setTitle("Payment Mode Breakdown (This Month)");

        // Most committed parents bar chart
        BarChart<String, Number> parentChart = createBarChart("Most Committed Parents (by Payment)", "Amount (KSh)");
        XYChart.Series<String, Number> parentSeries = new XYChart.Series<>();
        parentChart.getData().add(parentSeries);

        VBox chartsBox = new VBox(16,
            wrapCard("Collection Trend", trendChart),
            wrapCard("Payment Mode Breakdown", paymentModeChart),
            wrapCard("Most Committed Parents", parentChart)
        );

        ScrollPane scroll = new ScrollPane(new VBox(16, headerCard, kpiPane, chartsBox));
        scroll.setFitToWidth(true);
        scroll.setPannable(true);
        scroll.getStyleClass().add("content-scroll");
        VBox.setVgrow(scroll, Priority.ALWAYS);

        getChildren().add(scroll);

        // Store references for refresh
        this.debtValue = debtValue;
        this.studentsValue = studentsValue;
        this.billedValue = billedValue;
        this.collectedValue = collectedValue;
        this.rateValue = rateValue;
        this.defaultersValue = defaultersValue;
        this.trendSeries = trendSeries;
        this.paymentModeChart = paymentModeChart;
        this.parentSeries = parentSeries;

        refresh();
    }

    private final Label debtValue;
    private final Label studentsValue;
    private final Label billedValue;
    private final Label collectedValue;
    private final Label rateValue;
    private final Label defaultersValue;
    private final XYChart.Series<String, Number> trendSeries;
    private final PieChart paymentModeChart;
    private final XYChart.Series<String, Number> parentSeries;

    private LineChart<String, Number> createLineChart(String title, String yAxisLabel) {
        CategoryAxis xAxis = new CategoryAxis();
        NumberAxis yAxis = new NumberAxis();
        yAxis.setLabel(yAxisLabel);
        LineChart<String, Number> chart = new LineChart<>(xAxis, yAxis);
        chart.setTitle(title);
        chart.setAnimated(false);
        chart.setLegendVisible(false);
        chart.setCreateSymbols(true);
        chart.setPrefHeight(280);
        chart.setMaxWidth(Double.MAX_VALUE);
        return chart;
    }

    private BarChart<String, Number> createBarChart(String title, String yAxisLabel) {
        CategoryAxis xAxis = new CategoryAxis();
        NumberAxis yAxis = new NumberAxis();
        yAxis.setLabel(yAxisLabel);
        BarChart<String, Number> chart = new BarChart<>(xAxis, yAxis);
        chart.setTitle(title);
        chart.setAnimated(false);
        chart.setLegendVisible(false);
        chart.setPrefHeight(300);
        chart.setMaxWidth(Double.MAX_VALUE);
        return chart;
    }

    private VBox wrapCard(String title, javafx.scene.Node content) {
        Label t = new Label(title);
        t.getStyleClass().add("card-title");
        VBox box = new VBox(8, t, content);
        box.getStyleClass().add("card");
        box.setPadding(new Insets(12));
        return box;
    }

    @Override
    public void refresh() {
        DashboardStatsService.DashboardStats stats = statsService.compute(LocalDate.now());
        debtValue.setText("KES " + CurrencyUtil.formatPlain(stats.outstandingBalance()));
        studentsValue.setText(String.valueOf(stats.activeStudents()));
        billedValue.setText("KES " + CurrencyUtil.formatPlain(stats.feesBilled()));
        collectedValue.setText("KES " + CurrencyUtil.formatPlain(stats.feesCollected()));
        rateValue.setText(stats.collectionRatePercent().stripTrailingZeros().toPlainString() + "%");
        defaultersValue.setText(String.valueOf(stats.defaultersCount()));

        // Trend chart
        trendSeries.getData().clear();
        var trend = reportService.dailyCollectionTrend(30);
        for (var entry : trend) {
            trendSeries.getData().add(new XYChart.Data<>(
                    entry.getKey().format(java.time.format.DateTimeFormatter.ofPattern("dd/MM")),
                    entry.getValue()));
        }

        // Payment mode pie
        paymentModeChart.getData().clear();
        java.util.Map<com.schaccs.enums.PaymentMode, BigDecimal> modeTotals = new java.util.HashMap<>();
        for (com.schaccs.model.receipt.Receipt r : ReceiptStore.getInstance().getReceipts()) {
            if (r.getDate() == null) continue;
            if (!java.time.YearMonth.from(r.getDate()).equals(java.time.YearMonth.now())) continue;
            if (r.isReversed()) continue;
            modeTotals.merge(r.getPaymentMode(), r.getAmount(), BigDecimal::add);
        }
        for (Map.Entry<com.schaccs.enums.PaymentMode, BigDecimal> e : modeTotals.entrySet()) {
            paymentModeChart.getData().add(new PieChart.Data(
                    e.getKey().getDisplayName(), e.getValue().doubleValue()));
        }

        // Most committed parents bar chart
        parentSeries.getData().clear();
        // Aggregate receipts by parent name
        java.util.Map<String, BigDecimal> parentTotals = new java.util.TreeMap<>();
        for (com.schaccs.model.receipt.Receipt r : ReceiptStore.getInstance().getReceipts()) {
            if (r.isReversed()) continue;
            String parent = r.getStudentName();
            if (parent == null || parent.isBlank()) parent = "Unknown";
            parentTotals.merge(parent, r.getAmount(), BigDecimal::add);
        }
        // Top 10 by amount
        parentTotals.entrySet().stream()
            .sorted((a, b) -> b.getValue().compareTo(a.getValue()))
            .limit(10)
            .forEach(e -> parentSeries.getData().add(new XYChart.Data<>(e.getKey(), e.getValue())));
    }
}
