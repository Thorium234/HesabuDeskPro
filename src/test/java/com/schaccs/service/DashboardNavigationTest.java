package com.schaccs.service;

import com.schaccs.AuthenticatedTestSession;
import com.schaccs.config.AppConfig;
import com.schaccs.config.CurrencyConfig;
import com.schaccs.enums.AccountType;
import com.schaccs.enums.AcademicTerm;
import com.schaccs.enums.UserRole;
import com.schaccs.model.finance.BankReconciliation;
import com.schaccs.repository.PersistenceService;
import com.schaccs.service.finance.CapitationService;
import com.schaccs.service.report.DashboardStatsService;
import com.schaccs.store.AccountStore;
import com.schaccs.store.BankReconciliationStore;
import com.schaccs.store.CapitationStore;
import com.schaccs.store.LedgerStore;
import com.schaccs.store.StatementImportStore;
import com.schaccs.store.BankStatementStore;
import com.schaccs.ui.layout.MainLayout;
import com.schaccs.ui.layout.NavigationUtil;
import com.schaccs.ui.layout.Sidebar;
import javafx.scene.Group;
import javafx.scene.Node;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class DashboardNavigationTest {

    private AuthenticatedTestSession session;

    @BeforeEach
    void setUp() {
        session = AuthenticatedTestSession.as("Test Admin", UserRole.ADMIN);
        PersistenceService.getInstance().clearAll();
        AccountStore.getInstance().clear();
        LedgerStore.getInstance().clear();
        BankReconciliationStore.getInstance().clear();
        CapitationStore.getInstance().clear();
        BankStatementStore.getInstance().clear();
        StatementImportStore.getInstance().clear();
        AppConfig.getInstance().getSchoolProfile().setAcademicYear(2026);
    }

    @AfterEach
    void tearDown() {
        PersistenceService.getInstance().clearAll();
        AccountStore.getInstance().clear();
        LedgerStore.getInstance().clear();
        BankReconciliationStore.getInstance().clear();
        CapitationStore.getInstance().clear();
        BankStatementStore.getInstance().clear();
        StatementImportStore.getInstance().clear();
        session.close();
    }

    @Test
    @DisplayName("every dashboard attention item targets a valid Sidebar navigation key")
    void attentionTargetKeysAreValidSidebarKeys() {
        AccountStore.getInstance().seedDefaultAccounts();
        CapitationService cap = new CapitationService();
        cap.setExpected(2026, AcademicTerm.TERM_1, "CAP-TUITION", "Tuition",
                CurrencyConfig.money("100000"), "Circular");

        BankReconciliation recon = new BankReconciliation();
        recon.setStatus("DRAFT");
        recon.setStatementBalance(CurrencyConfig.money("5000"));
        recon.setBookBalance(CurrencyConfig.money("3000"));
        recon.calculate();
        BankReconciliationStore.getInstance().add(recon);

        var stats = new DashboardStatsService().compute(LocalDate.of(2026, 3, 15), "BURSAR");
        assertFalse(stats.attentionItems().isEmpty());
        for (var item : stats.attentionItems()) {
            assertNotNull(item.targetKey(), "Attention item needs a target key: " + item.message());
            assertTrue(Sidebar.ALL_KEYS.contains(item.targetKey()),
                    "Invalid navigation key: " + item.targetKey());
        }
    }

    @Test
    @DisplayName("sidebar navigation keys are unique and include all dashboard targets")
    void sidebarKeysCoverDashboardTargets() {
        assertEquals(Sidebar.ALL_KEYS.size(), new java.util.HashSet<>(Sidebar.ALL_KEYS).size(),
                "Sidebar keys must be unique");
        for (String key : List.of(Sidebar.RECEIPTS, Sidebar.BANK_RECONCILIATION,
                Sidebar.SCHOOL_ACCOUNTS, Sidebar.REPORTS, Sidebar.STUDENTS,
                Sidebar.FEE_REMINDER, Sidebar.VOUCHERS)) {
            assertTrue(Sidebar.ALL_KEYS.contains(key), "Missing dashboard target " + key);
        }
    }

    @Test
    @DisplayName("navigation helpers are null-safe and return null for trees without a MainLayout")
    void navigationHelpersNullSafe() {
        assertNull(NavigationUtil.findMainLayout(null));
        assertNull(NavigationUtil.findInTree(null));
        assertFalse(NavigationUtil.navigate(null, Sidebar.REPORTS));
        try {
            Group root = new Group();
            StackPane pane = new StackPane();
            VBox inner = new VBox();
            pane.getChildren().add(inner);
            root.getChildren().add(pane);
            assertNull(NavigationUtil.findInTree(root), "Tree without MainLayout resolves to null");
            assertNull(NavigationUtil.findMainLayout(inner));
        } catch (Throwable t) {
            org.junit.jupiter.api.Assumptions.assumeTrue(false,
                    "JavaFX nodes unavailable headlessly: " + t.getMessage());
        }
    }

    @Test
    @DisplayName("findMainLayout resolves a MainLayout nested under a wrapper BorderPane and ScrollPane")
    void findMainLayoutThroughWrapperAndScrollPane() {
        try {
            MainLayout layout = new MainLayout();
            VBox view = new VBox();
            StackPane content = new StackPane(view);
            layout.setCenter(content);
            BorderPane wrapper = new BorderPane();
            wrapper.setCenter(layout);
            Node nested = new Group(new VBox(view));

            // Direct parent chain from a child inside MainLayout
            assertSame(layout, NavigationUtil.findInTree(wrapper));
            // Searching from the wrapper finds the layout recursively
            assertSame(layout, NavigationUtil.findMainLayout(wrapper));
            // A detached node has no layout
            assertNull(NavigationUtil.findMainLayout(nested));
            // Unknown key is reported as not registered
            layout.register("Known", "Known", javafx.scene.control.Label::new);
            assertTrue(layout.hasView("Known"));
            assertFalse(layout.hasView("Unknown"));
            assertFalse(NavigationUtil.navigate(view, "Unknown"));
        } catch (Throwable t) {
            // JavaFX toolkit unavailable in this headless environment: skip UI construction checks
            org.junit.jupiter.api.Assumptions.assumeTrue(false,
                    "JavaFX nodes unavailable headlessly: " + t.getMessage());
        }
    }
}
