package com.schaccs.util;

import com.schaccs.config.AppConfig;

/**
 * Centralized role-based access control guard. Call the appropriate check
 * method at the entry point of any privileged operation. Throws
 * {@link SecurityException} if the current user's role lacks the required
 * permission.
 *
 * <p>Role hierarchy (most privileged first):
 * <ul>
 *   <li>PRINCIPAL / ADMIN â€” full access to everything</li>
 *   <li>BURSAR â€” finances: receipts, payments, vouchers, bank reconciliation,
 *       fiscal year, budget, payroll accounting</li>
 *   <li>CLERK â€” data entry: students, fee structures, fee allocations,
 *       mid-term enrollments, receipt creation (but NOT payment approvals
 *       or deletions)</li>
 *   <li>VIEWER â€” read-only, no write operations allowed</li>
 * </ul>
 */
public final class RoleGuard {

    private RoleGuard() {}

    private static String currentRole() {
        String role = AppConfig.getInstance().getCurrentUserRole();
        return role != null ? role.trim().toUpperCase(java.util.Locale.ROOT) : "";
    }

    private static void requireAuthenticated(String role) {
        if (role.isBlank() || "UNAUTHENTICATED".equals(role)) {
            throw new SecurityException("Sign in before performing this action.");
        }
    }

    private static boolean isOneOf(String role, String... targets) {
        for (String t : targets) {
            if (role.equals(t)) return true;
        }
        return false;
    }

    /**
     * Throws SecurityException if the role is VIEWER. All write operations
     * should call this first.
     */
    public static void requireNotReadOnly() {
        String role = currentRole();
        requireAuthenticated(role);
        if (isOneOf(role, "VIEWER")) {
            throw new SecurityException("Your role (" + role
                    + ") does not have permission to modify data.");
        }
    }

    /**
     * Requires PRINCIPAL or ADMIN. Use for destructive operations: system
     * purge, user management, fiscal year close, academic year promotion.
     */
    public static void requireFullAccess() {
        String role = currentRole();
        requireAuthenticated(role);
        if (!isOneOf(role, "PRINCIPAL", "ADMIN")) {
            throw new SecurityException("Only a Principal or Administrator can perform this action. Your role: " + role);
        }
    }

    public static boolean isAdmin() {
        String role = currentRole();
        return "ADMIN".equals(role);
    }

    public static void requireAdministrator() {
        String role = currentRole();
        requireAuthenticated(role);
        if (!isOneOf(role, "ADMIN")) {
            throw new SecurityException("Only an Administrator can perform this action. Your role: " + role);
        }
    }

    /**
     * Requires BURSAR, PRINCIPAL, or ADMIN. Use for financial operations:
     * payment voucher approval, bank reconciliation, fiscal year open/close,
     * budget management, payroll posting.
     */
    public static void requireFinanceAdmin() {
        String role = currentRole();
        requireAuthenticated(role);
        if (!isOneOf(role, "BURSAR", "PRINCIPAL", "ADMIN")) {
            throw new SecurityException("A Bursar, Principal, or Administrator role is required for this action. Your role: " + role);
        }
    }

    /**
     * Requires CLERK, BURSAR, PRINCIPAL, or ADMIN. Use for data-entry
     * operations: creating/editing students, fee structures, receipts,
     * mid-term enrollments, supplier records.
     */
    public static void requireDataEntry() {
        String role = currentRole();
        requireAuthenticated(role);
        if (!isOneOf(role, "CLERK", "BURSAR", "PRINCIPAL", "ADMIN")) {
            throw new SecurityException("A Clerk or higher role is required for data entry. Your role: " + role);
        }
    }

    /**
     * Requires CLERK, BURSAR, PRINCIPAL, or ADMIN. Receipt creation (collecting
     * money from students) is a data-entry operation; reversal and reissue
     * stay with finance administrators.
     */
    public static void requireReceiptCreation() {
        requireDataEntry();
    }
}
