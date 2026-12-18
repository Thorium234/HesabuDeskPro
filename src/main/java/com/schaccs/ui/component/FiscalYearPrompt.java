package com.schaccs.ui.component;

import com.schaccs.model.finance.FiscalYear;
import com.schaccs.service.finance.FiscalYearService;
import com.schaccs.store.AccountStore;
import com.schaccs.util.AlertUtil;
import javafx.scene.control.Alert;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.stage.Window;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

/**
 * Payment-screen helper: when a receipt is rejected because the payment date
 * falls outside the open fiscal year, offer to open that year inline and retry.
 * A year that was already year-end closed is never silently reopened.
 */
public final class FiscalYearPrompt {

    private FiscalYearPrompt() {
    }

    public static boolean isFiscalYearError(List<String> errors) {
        if (errors == null) {
            return false;
        }
        return errors.stream().anyMatch(e -> e != null
                && (e.contains("outside the open fiscal year") || e.contains("fiscal year")));
    }

    /**
     * Shows the prompt for {@code paymentDate}. Returns true only when the year
     * was newly opened and the caller should retry the payment.
     */
    public static boolean offerToOpenYear(Window owner, LocalDate paymentDate, String errorText) {
        LocalDate date = paymentDate != null ? paymentDate : LocalDate.now();
        int year = date.getYear();
        FiscalYearService service = new FiscalYearService();
        Optional<FiscalYear> existing = AccountStore.getInstance().findFiscalYearByYear(year);
        if (existing.isPresent()) {
            FiscalYear fy = existing.get();
            if (fy.isClosed()) {
                AlertUtil.warn("Fiscal year " + year + " is closed",
                        "FY " + year + " has been year-end closed and cannot be reopened.\n"
                                + "Choose a payment date inside an open fiscal year instead.");
            } else {
                AlertUtil.warn("Fiscal year " + year + " is already open",
                        "FY " + year + " is open, but " + date + " is outside its dates ("
                                + fy.getStartDate() + " to " + fy.getEndDate() + ").\n"
                                + "Choose a date inside the open period.");
            }
            return false;
        }
        try {
            com.schaccs.util.RoleGuard.requireFinanceAdmin();
        } catch (SecurityException denied) {
            AlertUtil.warn("Permission denied",
                    "Opening FY " + year + " requires a Bursar, Principal or Administrator role.\n"
                            + denied.getMessage());
            return false;
        }

        Alert alert = new Alert(Alert.AlertType.CONFIRMATION);
        com.schaccs.util.DialogTheme.apply(alert);
        if (owner != null) {
            alert.initOwner(owner);
        }
        alert.setTitle("Open Fiscal Year");
        alert.setHeaderText("Fiscal year " + year + " is not open.");
        alert.setContentText((errorText != null && !errorText.isBlank() ? errorText + "\n\n" : "")
                + "Open FY " + year + " (1 Jan - 31 Dec " + year + ") now and retry this payment?");
        ButtonType openButton = new ButtonType("Open FY " + year, ButtonBar.ButtonData.OK_DONE);
        ButtonType cancelButton = new ButtonType("Cancel", ButtonBar.ButtonData.CANCEL_CLOSE);
        alert.getButtonTypes().setAll(openButton, cancelButton);
        Optional<ButtonType> choice = alert.showAndWait();
        if (choice.isEmpty() || choice.get() != openButton) {
            return false;
        }
        try {
            service.openFiscalYear(year);
            return true;
        } catch (Exception e) {
            AlertUtil.error("Cannot open fiscal year", e.getMessage());
            return false;
        }
    }
}
