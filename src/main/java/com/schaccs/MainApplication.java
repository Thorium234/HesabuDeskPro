package com.schaccs;

import com.schaccs.config.AppConfig;
import com.schaccs.config.ThemeManager;
import com.schaccs.repository.AppBootstrap;
import com.schaccs.repository.Database;
import com.schaccs.repository.PersistenceService;
import com.schaccs.service.auth.AuthenticationService;
import com.schaccs.service.auth.AuthenticationService.AuthenticatedUser;
import com.schaccs.update.UpdateScheduler;
import com.schaccs.update.UpdateService;
import com.schaccs.util.AlertUtil;
import com.schaccs.ui.auth.AuthenticationView;
import com.schaccs.ui.dashboard.DashboardView;
import com.schaccs.ui.dashboard.FeeReminderView;
import com.schaccs.ui.clearance.ClearanceFormView;
import com.schaccs.ui.accounts.SchoolAccountsView;
import com.schaccs.ui.calendar.CalendarView;
import com.schaccs.ui.fees.FeeStructureView;
import com.schaccs.ui.layout.MainLayout;
import com.schaccs.ui.layout.Sidebar;
import com.schaccs.ui.layout.TitleBar;
import com.schaccs.ui.payments.PayView;
import com.schaccs.ui.audit.AuditLogView;
import com.schaccs.ui.banking.BankReconciliationView;
import com.schaccs.ui.receipts.ReceiptView;
import com.schaccs.ui.reports.ReportsView;
import com.schaccs.ui.statistics.StatisticsView;
import com.schaccs.ui.school.SchoolCustomView;
import com.schaccs.ui.assets.FixedAssetView;
import com.schaccs.ui.settings.SettingsView;
import com.schaccs.ui.sync.SyncStatusView;
import com.schaccs.ui.students.StudentView;
import com.schaccs.ui.students.StudentTransitionView;
import com.schaccs.ui.recyclebin.RecycleBinView;
import com.schaccs.ui.sms.SmsView;
import com.schaccs.ui.enrollments.MidTermEnrollmentView;
import com.schaccs.ui.vouchers.VoucherView;
import com.schaccs.ui.users.UserManagementView;
import com.schaccs.ui.help.HelpView;
import com.schaccs.ui.payroll.EmployeeView;
import com.schaccs.ui.payroll.PayrollView;
import com.schaccs.ui.procurement.SupplierView;
import com.schaccs.ui.procurement.ProcurementRequestView;
import com.schaccs.ui.procurement.TenderView;
import com.schaccs.ui.procurement.ContractView;
import javafx.animation.PauseTransition;
import javafx.application.Application;
import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.control.Alert;
import javafx.scene.control.ButtonType;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.layout.StackPane;
import javafx.stage.Stage;
import javafx.stage.StageStyle;
import javafx.util.Duration;

import java.io.InputStream;
import java.sql.SQLException;
import java.util.Objects;
import java.util.Properties;
import java.util.logging.Logger;

public class MainApplication extends Application {

    private static final Logger LOG = Logger.getLogger(MainApplication.class.getName());
    /** Minutes of inactivity before the session is locked. */
    private static final int SESSION_TIMEOUT_MINUTES = 30;
    private UpdateScheduler updateScheduler;
    private Stage primaryStage;
    private PauseTransition sessionTimeout;

    @Override
    public void start(Stage stage) {
        primaryStage = stage;
        Stage splashStage = new Stage();
        splashStage.initStyle(StageStyle.UNDECORATED);
        splashStage.getIcons().add(new Image(Objects.requireNonNull(
                getClass().getResourceAsStream("/icon.png"))));
        Image splashImage = new Image(Objects.requireNonNull(
                getClass().getResourceAsStream("/splashScreen.png")));
        ImageView splashView = new ImageView(splashImage);
        splashView.setFitWidth(600);
        splashView.setPreserveRatio(true);
        StackPane splashRoot = new StackPane(splashView);
        splashRoot.setStyle("-fx-background-color: #0D1B2A;");
        Scene splashScene = new Scene(splashRoot, 600, 327);
        splashStage.setScene(splashScene);
        splashStage.centerOnScreen();
        splashStage.show();

        try {
            Database.getInstance().getConnection();
        } catch (SQLException e) {
            splashStage.close();
            showStartupError(e);
            return;
        }

        PauseTransition delay = new PauseTransition(Duration.seconds(1.5));
        delay.setOnFinished(e -> {
            splashStage.close();
            stage.initStyle(StageStyle.UNDECORATED);
            stage.getIcons().add(new Image(Objects.requireNonNull(
                    getClass().getResourceAsStream("/icon.png"))));
            stage.setOnCloseRequest(ev -> AppBootstrap.shutdown());
            showAuthentication(stage);
        });
        delay.play();
    }

    private void showAuthentication(Stage stage) {
        try {
            AuthenticationService authenticationService = new AuthenticationService();
            boolean setupRequired = authenticationService.isInitialSetupRequired();
            TitleBar titleBar = new TitleBar(stage);
            AuthenticationView view = new AuthenticationView(
                    authenticationService, setupRequired, user -> onAuthenticated(user));
            javafx.scene.layout.BorderPane root = new javafx.scene.layout.BorderPane();
            root.setTop(titleBar);
            root.setCenter(view);

            Scene scene = createScene(root, 560, setupRequired ? 620 : 480);
            titleBar.attachResizeListeners(scene);
            stage.setTitle("HesabuDeskPro - " + (setupRequired ? "Account Setup" : "Sign In"));
            stage.setMinWidth(480);
            stage.setMinHeight(setupRequired ? 580 : 440);
            stage.setScene(scene);
            stage.show();
            stage.centerOnScreen();
        } catch (SQLException e) {
            showStartupError(e);
        }
    }

    private void onAuthenticated(AuthenticatedUser user) {
        try {
            AppConfig.getInstance().setAuthenticatedUser(user.displayName(), user.role());
            AppBootstrap.initialize();
            new com.schaccs.service.audit.AuditService().logSecurityEvent(
                    "LOGIN", user.username(), "role=" + user.role());

            UpdateService updateService = new UpdateService(loadVersion());
            updateScheduler = new UpdateScheduler(updateService);
            updateScheduler.start();
            showMainApplication(updateService);
        } catch (RuntimeException e) {
            AppConfig.getInstance().clearAuthenticatedUser();
            AppBootstrap.shutdown();
            showStartupError(e);
        }
    }

    private void showMainApplication(UpdateService updateService) {
        TitleBar titleBar = new TitleBar(primaryStage);
        MainLayout layout = new MainLayout();
        layout.register(Sidebar.DASHBOARD, Sidebar.DASHBOARD, DashboardView::new);
        layout.register(Sidebar.STUDENTS, Sidebar.STUDENTS, StudentView::new);
        layout.register(Sidebar.RECYCLE_BIN, Sidebar.RECYCLE_BIN, RecycleBinView::new);
        layout.register(Sidebar.MID_TERM_ENROLLMENTS, Sidebar.MID_TERM_ENROLLMENTS, MidTermEnrollmentView::new);
        layout.register(Sidebar.TRANSITIONS, Sidebar.TRANSITIONS, StudentTransitionView::new);
        layout.register(Sidebar.CALENDAR, Sidebar.CALENDAR, CalendarView::new);
        layout.register(Sidebar.FEES, Sidebar.FEES, FeeStructureView::new);
        layout.register(Sidebar.PAY, Sidebar.PAY, () -> new PayView(layout));
        layout.register(Sidebar.RECEIPTS, Sidebar.RECEIPTS, ReceiptView::new);
        layout.register(Sidebar.VOUCHERS, Sidebar.VOUCHERS, VoucherView::new);
        layout.register(Sidebar.USERS, Sidebar.USERS, UserManagementView::new);
        layout.register(Sidebar.REPORTS, Sidebar.REPORTS, ReportsView::new);
        layout.register(Sidebar.STATISTICS, Sidebar.STATISTICS, StatisticsView::new);
        layout.register(Sidebar.FEE_REMINDER, Sidebar.FEE_REMINDER, FeeReminderView::new);
        layout.register(Sidebar.CLEARANCE_FORM, Sidebar.CLEARANCE_FORM, ClearanceFormView::new);
        layout.register(Sidebar.SMS, Sidebar.SMS, SmsView::new);
        layout.register(Sidebar.AUDIT_LOG, Sidebar.AUDIT_LOG, AuditLogView::new);
        layout.register(Sidebar.SCHOOL_ACCOUNTS, Sidebar.SCHOOL_ACCOUNTS, SchoolAccountsView::new);
        layout.register(Sidebar.BANK_RECONCILIATION, Sidebar.BANK_RECONCILIATION, BankReconciliationView::new);
        layout.register(Sidebar.SYNC, Sidebar.SYNC, SyncStatusView::new);
        layout.register(Sidebar.FIXED_ASSETS, Sidebar.FIXED_ASSETS, FixedAssetView::new);
        layout.register(Sidebar.EMPLOYEES, Sidebar.EMPLOYEES, EmployeeView::new);
        layout.register(Sidebar.PAYROLL, Sidebar.PAYROLL, PayrollView::new);
        layout.register(Sidebar.SCHOOL_CUSTOM, Sidebar.SCHOOL_CUSTOM, SchoolCustomView::new);
        layout.register(Sidebar.PROCUREMENT, Sidebar.PROCUREMENT, ProcurementRequestView::new);
        layout.register(Sidebar.TENDERS, Sidebar.TENDERS, TenderView::new);
        layout.register(Sidebar.SUPPLIERS, Sidebar.SUPPLIERS, SupplierView::new);
        layout.register(Sidebar.CONTRACTS, Sidebar.CONTRACTS, ContractView::new);
        layout.register(Sidebar.SETTINGS, Sidebar.SETTINGS, () -> new SettingsView(updateService));
        layout.register(Sidebar.HELP, Sidebar.HELP, HelpView::new);
        boolean isAdminUser = "ADMIN".equalsIgnoreCase(AppConfig.getInstance().getCurrentUserRole());
        layout.getSidebar().setNavigationVisible(Sidebar.USERS, isAdminUser);
        layout.getSidebar().setNavigationVisible(Sidebar.AUDIT_LOG, isAdminUser);
        layout.setOnLogout(this::logout);
        layout.show(Sidebar.DASHBOARD);
        layout.setTop(null);

        javafx.scene.layout.BorderPane root = new javafx.scene.layout.BorderPane();
        root.setTop(titleBar);
        root.setCenter(layout);
        javafx.scene.layout.BorderPane.setAlignment(titleBar, javafx.geometry.Pos.CENTER_RIGHT);

        Scene scene = createScene(root, 1280, 800);
        titleBar.attachResizeListeners(scene);
        primaryStage.setTitle("HesabuDeskpro - " + AppConfig.getInstance().getSchoolProfile().getSchoolName());
        primaryStage.setMinWidth(800);
        primaryStage.setMinHeight(520);
        primaryStage.setWidth(1280);
        primaryStage.setHeight(800);
        primaryStage.setScene(scene);
        primaryStage.show();
        // Start the workspace in the middle of the screen rather than at the
        // operating system's default (often top-left or cascaded) position.
        primaryStage.centerOnScreen();
        installSessionTimeout(scene);
    }

    /**
     * Locks the session after {@link #SESSION_TIMEOUT_MINUTES} of no input. Any
     * mouse or keyboard activity restarts the timer.
     */
    private void installSessionTimeout(Scene scene) {
        stopSessionTimeout();
        sessionTimeout = new PauseTransition(Duration.minutes(SESSION_TIMEOUT_MINUTES));
        sessionTimeout.setOnFinished(event -> logout(true));
        scene.addEventFilter(javafx.scene.input.MouseEvent.ANY, event -> resetSessionTimeout());
        scene.addEventFilter(javafx.scene.input.KeyEvent.ANY, event -> resetSessionTimeout());
        sessionTimeout.playFromStart();
    }

    private void resetSessionTimeout() {
        if (sessionTimeout != null) {
            sessionTimeout.playFromStart();
        }
    }

    private void stopSessionTimeout() {
        if (sessionTimeout != null) {
            sessionTimeout.stop();
            sessionTimeout = null;
        }
    }

    /**
     * Signs the current user out and returns to the sign-in screen. Data is saved first,
     * background update checks are stopped, and the in-memory session is cleared. The
     * database connection and application data stay loaded so the next sign-in is instant.
     */
    private void logout() {
        logout(false);
    }

    private void logout(boolean sessionExpired) {
        if (!sessionExpired && !AlertUtil.confirm("Log Out",
                "Are you sure you want to log out of HesabuDeskPro?")) {
            return;
        }
        stopSessionTimeout();
        try {
            String username = AppConfig.getInstance().getCurrentUser();
            new com.schaccs.service.audit.AuditService().logSecurityEvent(
                    sessionExpired ? "SESSION_EXPIRED" : "LOGOUT", username, null);
        } catch (RuntimeException e) {
            LOG.warning("Could not record sign-out: " + e.getMessage());
        }
        try {
            PersistenceService.getInstance().saveAll();
        } catch (Exception e) {
            LOG.warning("Could not save application data during logout: " + e.getMessage());
        }
        if (updateScheduler != null) {
            updateScheduler.stop();
            updateScheduler = null;
        }
        AppConfig.getInstance().clearAuthenticatedUser();

        showAuthentication(primaryStage);
        primaryStage.setWidth(560);
        primaryStage.setHeight(480);
        primaryStage.centerOnScreen();
        if (sessionExpired) {
            AlertUtil.warn("Session expired",
                    "You were signed out after " + SESSION_TIMEOUT_MINUTES
                            + " minutes of inactivity. Sign in again to continue.");
        }
    }

    private Scene createScene(javafx.scene.Parent root, double width, double height) {
        Scene scene = new Scene(root, width, height);
        scene.getStylesheets().add(
                Objects.requireNonNull(getClass().getResource("/styles/app.css")).toExternalForm());
        scene.getStylesheets().add(
                Objects.requireNonNull(getClass().getResource("/styles/app-dark.css")).toExternalForm());
        ThemeManager.getInstance().applyTheme(scene);
        return scene;
    }

    private void showStartupError(Exception error) {
        LOG.log(java.util.logging.Level.SEVERE, "Application startup failed.", error);
        Alert alert = new Alert(Alert.AlertType.ERROR,
                "HesabuDeskPro could not initialize. Check the application logs and try again.",
                ButtonType.OK);
        com.schaccs.util.DialogTheme.apply(alert);
        alert.setHeaderText("Startup failed");
        alert.showAndWait();
        Platform.exit();
    }

    @Override
    public void stop() {
        if (updateScheduler != null) updateScheduler.stop();
        AppBootstrap.shutdown();
    }

    private static String loadVersion() {
        try (InputStream in = MainApplication.class.getResourceAsStream("/version.properties")) {
            if (in == null) return "0.0.0";
            Properties props = new Properties();
            props.load(in);
            return props.getProperty("app.version", "0.0.0");
        } catch (Exception e) {
            LOG.warning("Failed to load version.properties: " + e.getMessage());
            return "0.0.0";
        }
    }

}
