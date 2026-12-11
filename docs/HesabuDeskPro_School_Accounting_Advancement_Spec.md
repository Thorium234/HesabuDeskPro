# HesabuDeskPro: School Accounting Advancement Specification

**Purpose:** Advance HesabuDeskPro toward a complete, reliable, auditable school accounting and financial management system by improving existing capabilities and implementing genuinely missing ones.

**Repository:** https://github.com/Thorium234/HesabuDeskPro  
**Audience:** Coding agents, developers, reviewers, QA, and product owners  
**Priority:** School accounting, financial controls, operational accuracy, and auditability

---

## 1. Non-Negotiable Implementation Approach

This specification is an advancement plan, not permission to rewrite the application.

### 1.1 Inspect before changing

For every feature described below, the coding agent MUST:

1. Inspect the existing source code, database schema and migrations, routes/API, UI pages, services, permissions, tests, and documentation.
2. Identify whether the feature is:
   - `IMPLEMENTED_AND_WORKING`
   - `IMPLEMENTED_BUT_INCOMPLETE`
   - `IMPLEMENTED_BUT_BROKEN`
   - `PARTIALLY_IMPLEMENTED`
   - `NOT_IMPLEMENTED`
   - `NOT_VERIFIED`
3. Verify the feature through code inspection and, where possible, tests or a working end-to-end flow. A menu item, UI screen, model, or documentation entry alone does not prove a feature works.
4. For an existing feature, document its current behavior, weaknesses, dependencies, and regression risks.
5. Improve the existing implementation in place when appropriate. Reuse current models, services, routes, components, and accounting conventions.
6. Implement a new feature only when the capability is genuinely missing, or when the existing implementation cannot reasonably be extended.
7. Add or update tests before considering the feature complete.
8. Update documentation to match the actual shipped behavior.

### 1.2 Protect existing application behavior

- Do NOT replace the application architecture, framework, database, or established design patterns without a documented technical necessity and explicit approval.
- Do NOT rewrite working modules merely to make the code look cleaner.
- Do NOT rename or remove existing routes, database tables, fields, permissions, or user workflows without assessing compatibility and providing a migration plan.
- Do NOT introduce duplicate models, duplicate accounting services, parallel ledgers, or competing implementations of the same feature.
- Do NOT change existing accounting logic until its current behavior and intended accounting treatment have been confirmed.
- Do NOT perform broad refactors unrelated to the feature being improved.
- Preserve existing school data. Migrations must be safe, reversible where feasible, and tested against representative data.
- Maintain backward compatibility unless a breaking change is necessary and approved.
- If requirements or accounting treatment are ambiguous, stop and report the question. Do not guess.

### 1.3 Evidence-driven implementation

Every feature change must include a concise record:

| Field | Required evidence |
|---|---|
| Feature | Exact capability being assessed |
| Existing state | Status from the list above |
| Evidence | Relevant files, classes, endpoints, screens, tests |
| Defect/gap | Specific observed limitation |
| Proposed change | Minimal advancement |
| Data impact | Tables, fields, migration, backfill, or none |
| Security impact | Permissions and audit requirements |
| Tests | Existing and new tests |
| Result | Verified behavior and remaining limitations |

Do not mark a feature `IMPLEMENTED_AND_WORKING` unless there is evidence.

---

## 2. Product Objective and Scope

HesabuDeskPro should serve the financial operations of a Kenyan school. It should not become a generic business ERP at the expense of school-specific accounting.

The system should reliably manage:

- Student fee billing, collections, balances, and fee statements.
- Voteheads and school fee allocation.
- Cash, bank, cheque, and supported mobile-money receipts.
- Expenditure, suppliers, payment vouchers, and approvals.
- General ledger and double-entry accounting.
- Cashbook and bank reconciliation.
- Budgets, votehead controls, and budget-versus-actual reporting.
- Employee records, payroll, payslips, and statutory deductions where in scope.
- Financial statements and audit-ready reports.
- Role-based access, financial period controls, audit history, backup, and recovery.

School-specific functionality is a differentiator. General accounting functionality must integrate with the school workflow rather than displace it.

---

## 3. School Fees and Receivables

### 3.1 Student billing and fee structures

**Inspect and confirm existing functionality before implementation.**

Expected capabilities:

- Student registry linked to the appropriate school, class/form, stream, and academic year/term.
- Configurable fee structures by class/form, student category, term, boarding/day status, or other existing school-defined criteria.
- Fee items/voteheads with clear descriptions and amounts.
- Student-specific adjustments, scholarships, bursaries, waivers, and approved discounts.
- Effective dates and versioning for fee structures where necessary.
- Accurate generation of student fee charges.
- Prevention of duplicate billing for the same student, term, and charge.
- Clear visibility of billed amount, amount paid, credit/waiver, and outstanding balance.

**Controls:**

- Fee structure changes must not silently rewrite posted student charges or historical statements.
- Adjustments to billed fees must be authorized, traceable, and reflected in accounting.
- Do not hardcode school terms, classes, fee categories, or rates where the system already supports configuration.

### 3.2 Receipting and payment allocation

Expected capabilities:

- Issue receipts for student payments using the existing receipt workflow.
- Allocate a payment to the correct student and applicable charge/votehead according to established policy.
- Support partial payments and overpayments where permitted.
- Support payment methods already present, such as cash, bank, cheque, and M-Pesa.
- Capture payment reference, receipt number, date, payer details where applicable, and receiving account.
- Prevent duplicate receipt/payment references where required.
- Provide receipt reprinting without creating a second financial transaction.
- Provide student statements and receipt history.
- Support controlled correction, cancellation, or reversal of receipts.
- Preserve receipt numbering and historical records.

**Accounting behavior:** Every posted receipt must create or trigger the correct balanced accounting entry. Confirm the existing chart of accounts and posting rules before altering them.

### 3.3 Fee balances and arrears

Expected capabilities:

- Accurate student balances from posted transactions.
- Class, stream, term, and whole-school fee arrears reports.
- Fee aging buckets configurable or based on an agreed policy.
- Student account statements showing charges, receipts, adjustments, and balance.
- Defaulter lists with filters and export/print support.
- Reconciliation between student sub-ledger totals and the relevant general ledger control account.

Do not calculate balances using a disconnected or duplicated logic path if a reliable ledger-based source already exists.

---

## 4. Expenditure, Suppliers, and Payment Vouchers

### 4.1 Supplier/vendor register

Assess whether a supplier register exists and is usable. If missing, add it using the project's established patterns.

Expected information may include:

- Supplier name and unique identifier.
- Contact information and address.
- Tax/PIN information if required by the school.
- Default payment details only where securely and legitimately needed.
- Active/inactive status.
- Supplier transaction history and outstanding balance.

Avoid storing unnecessary personal or sensitive information.

### 4.2 Expenditure recording

Expected capabilities:

- Record school expenses against an appropriate expense account and votehead/budget category.
- Capture supplier/payee, description, date, amount, payment method, reference, supporting documents, and responsible user.
- Support cash, bank, cheque, and applicable payment methods.
- Support expenses paid immediately and supplier bills payable later, if accounts payable is in scope.
- Prevent duplicate postings.
- Provide expense search, filters, summaries, and reports.

### 4.3 Payment vouchers

If vouchers exist, verify the complete workflow and improve gaps. If absent, implement them.

Expected workflow:

1. Draft voucher.
2. Select supplier/payee and expense account/votehead.
3. Enter amount, description, payment method, and supporting evidence.
4. Submit for approval.
5. Approver reviews and approves or rejects with reason.
6. Authorized user records payment.
7. System posts the accounting transaction.
8. Voucher becomes viewable, printable, and auditable.

Requirements:

- Voucher numbers must be unique and traceable.
- Approval and payment permissions must be enforced server-side.
- A user must not approve their own voucher when segregation-of-duties policy prohibits it.
- Editing after approval/payment must be restricted.
- Paid or posted vouchers must not be deleted. Corrections require controlled reversal/adjustment.
- Store status history, approver, timestamps, and rejection reason.
- Attachments must be protected by access controls.

---

## 5. General Ledger and Double-Entry Accounting

**This is a foundational priority. Confirm the existing accounting engine before making changes.**

### 5.1 Chart of accounts

Expected capabilities:

- Configurable chart of accounts appropriate for a school.
- Account code, account name, account type, parent account where applicable, and active status.
- Account types including assets, liabilities, equity/fund balances, income/revenue, and expenses.
- Appropriate control accounts for student receivables, cash, bank, suppliers/payables, payroll liabilities, and other existing sub-ledgers.
- Prevent deletion of accounts with posted transactions.
- Controlled account activation, deactivation, and mapping.

Do not impose an arbitrary chart of accounts over existing schools' data. Provide a migration/mapping approach if changes are necessary.

### 5.2 Journal entries and posting

Expected capabilities:

- Every posted journal entry has debits equal to credits.
- Journal entries include date, reference, narration, source/module, creator, and posting status.
- Support system-generated postings from receipts, expenditure, vouchers, payroll, and other financial modules.
- Manual journals, if supported, require permissions and appropriate review.
- Draft entries can be edited; posted entries cannot be silently modified.
- Corrections use reversal and replacement or another controlled accounting adjustment.
- Enforce transaction integrity so a partial posting cannot leave the ledger inconsistent.
- Prevent duplicate posting when a user retries or a process runs twice.
- Use database transactions and appropriate idempotency controls.

### 5.3 General ledger

Expected capabilities:

- Account ledger with opening balance, transactions, debit, credit, and running balance.
- Filter by account, date range, school, financial period, source, and reference where applicable.
- Drill down from a ledger row to its source transaction.
- Export and print.
- Reconcile sub-ledger totals to general ledger control accounts.

---

## 6. Cashbook and Bank Reconciliation

### 6.1 Cashbook

Assess existing cashbook implementation first.

Expected capabilities:

- Separate cash and bank accounts.
- Receipt and payment entries linked to source transactions.
- Opening balance and closing balance for a selected period.
- Daily, monthly, termly, and financial-year views.
- Cashbook report with transaction reference and running balance.
- Distinguish book balance from bank statement balance.
- Prevent unsupported edits to reconciled transactions.

### 6.2 Bank statement import and reconciliation

If bank reconciliation is planned or partially implemented, complete and validate it. Do not create a second reconciliation system.

Expected capabilities:

- Import bank statements from supported formats such as CSV/XLSX.
- Validate file structure and provide clear import errors.
- Match statement transactions against ledger/cashbook entries using date, amount, reference, and other available fields.
- Allow authorized manual matching and unmatching.
- Identify unmatched bank and book transactions.
- Support documented treatment of bank charges, direct credits, deposits in transit, and outstanding payments.
- Show book balance, statement balance, reconciled items, and difference.
- Reconciliation must not be marked complete while the unexplained difference is non-zero, unless an explicitly authorized and documented policy permits it.
- Preserve reconciliation history and statement source.
- Lock completed reconciliations and periods from unauthorized changes.
- Permit controlled reopening with reason and audit record.

M-Pesa settlement should be reconciled to the appropriate clearing/bank accounts where supported. Do not assume a mobile-money receipt is automatically equal to a bank deposit.

---

## 7. Financial Statements and Reports

First verify whether each report exists and whether its figures are sourced correctly. A report UI that returns inaccurate totals is not implemented successfully.

### 7.1 Core financial reports

Priority reports:

- Trial Balance.
- General Ledger.
- Balance Sheet / Statement of Financial Position.
- Income and Expenditure / Profit and Loss Statement, using school-appropriate terminology.
- Cash Flow Statement.
- Cashbook.
- Bank Reconciliation Statement.
- Receivables / Student Fee Aging.
- Payables / Supplier Aging if accounts payable is implemented.
- Votehead Income and Expenditure.
- Budget versus Actual.
- Payroll Summary and Payroll Liability Summary.
- Financial Period Comparison.
- Journal Register.
- Receipt Register.
- Payment Voucher Register.

### 7.2 Report quality requirements

- Reports must use posted, authorized transactions.
- Reports must respect selected school, financial period, term, date range, and permissions.
- Report totals must reconcile to ledger balances.
- Clearly label report date, period, filters, currency, and generated timestamp.
- Provide print-friendly and export options where already supported or appropriate.
- Avoid hardcoded totals or report-specific duplicate calculations.
- Provide drill-down to underlying transactions when access is allowed.
- Test reports against known accounting fixtures and expected totals.

---

## 8. Budgeting and Votehead Controls

School budgeting is a high-value school-specific feature.

Expected capabilities:

- Create budgets by financial year and applicable term.
- Budget by account, votehead, department, or other existing school structure.
- Approval and controlled revision of budgets.
- Budget versus actual report.
- Remaining budget calculation.
- Expenditure commitment tracking for approved but unpaid vouchers, if workflow supports it.
- Warning when a proposed expenditure exceeds budget.
- Optional hard stop for overspending, configurable by authorized management.
- Track who created, revised, and approved each budget.
- Preserve prior approved budget versions.

Budget checks must be consistent across voucher, expenditure, and reporting workflows. Do not build isolated budget calculations in each screen.

---

## 9. Payroll and Employee Financial Management

Payroll is sensitive and must be assessed by testing actual calculations and posting flows, not by reading a payroll requirements document.

### 9.1 Employee records and payroll linkage

Expected capabilities:

- Employee register.
- Employment status and payroll eligibility.
- Salary/wage components.
- Recurring allowances and deductions.
- Payroll frequency and effective dates.
- Employee linked to the payroll record and relevant accounting mappings.
- Secure access to employee and payroll data.

### 9.2 Payroll processing

Expected capabilities:

- Payroll period creation.
- Draft payroll calculation.
- Gross pay calculation.
- Configured deductions and employer contributions.
- Net pay calculation.
- Approval before posting/payment.
- Payslip generation per employee.
- Payroll register and summary.
- Payroll posting to the general ledger.
- Payroll liability accounts for deductions awaiting remittance.
- Payment status and reference tracking.
- Payroll reversal/correction workflow.

### 9.3 Kenyan statutory deductions

Confirm the actual rules, rates, thresholds, reliefs, effective dates, and calculation order against authoritative current sources before implementing or updating calculations. Do not hardcode values without effective-date configuration and tests.

The system may need to handle applicable items such as PAYE, NSSF, SHIF, Housing Levy, and other school-configured deductions. Exact applicability and treatment must be confirmed.

Requirements:

- Configurable effective-dated rules.
- Payroll test cases for boundary values and representative salaries.
- Explainable calculation breakdown on payslips and payroll reports.
- Separate employee deductions and employer contributions.
- Statutory remittance reports where within scope.
- Restrict payroll access to authorized roles.
- Never expose payroll details to users who lack permission.

---

## 10. Audit Trail and Financial Controls

Audit trail is mandatory for financial systems.

### 10.1 Capture meaningful events

Audit records should capture at least:

- User ID and user role.
- Timestamp, stored consistently.
- Action type.
- Module/entity.
- Entity ID and human-readable reference.
- Old value and new value for relevant changes.
- Amount and currency when relevant.
- School/tenant context.
- Source transaction/reference.
- Reason/comment when required.
- Outcome: success/failure where appropriate.

Examples:

- “Bursar changed student X's fee charge from KES 200 to KES 300.”
- “User A created payment voucher PV-001 for KES 15,000.”
- “Principal B approved voucher PV-001.”
- “User C reversed receipt RC-012 and provided reason.”
- “Administrator reopened the bank reconciliation for period Y.”

### 10.2 Audit integrity

- Audit records must not be editable or deletable through ordinary application roles.
- Log financial CRUD actions, approvals, postings, reversals, permission changes, configuration changes, and sensitive system actions.
- Avoid logging passwords, secrets, tokens, or unnecessary sensitive data.
- Audit logging must not fail silently for critical financial operations.
- Audit event creation should be transactionally consistent with the relevant financial change where technically feasible.
- Provide searchable audit log with filters, detail view, and export restricted by permission.

---

## 11. Roles, Permissions, and Segregation of Duties

Inspect existing RBAC and extend it; do not replace it wholesale.

Potential school roles include system administrator, school administrator, principal/head, bursar/accounts staff, payroll officer, auditor, and read-only management. Use existing role names where already established.

Requirements:

- Permissions at action level: view, create, edit, approve, post, reverse, reconcile, export, configure, and reset.
- Enforce permissions on the server/API, not only by hiding UI controls.
- Restrict each user to authorized school context.
- Separate transaction creation, approval, and payment where policy requires.
- Restrict payroll and employee details.
- Restrict audit logs and financial exports.
- System-wide purge/reset must be reserved for system administrators only.
- School users must not be able to reset or purge system-wide data.
- Permission changes must be audited.
- Test access denial as well as access success.

---

## 12. Financial Periods and Year/Term Closing

Expected capabilities:

- Financial year and accounting period configuration.
- School term alignment where relevant.
- Period close checklist.
- Closing balance validation.
- Prevent posting into closed periods except via authorized reopening.
- Record who closed or reopened a period, when, and why.
- Preserve prior-year records and comparative reporting.
- Ensure year-end closing does not destroy transaction history.
- Define how opening balances are carried forward and validate them.

Do not implement a year-end close until the current accounting model and intended school accounting policy are confirmed.

---

## 13. Data Integrity, Backup, and Recovery

### 13.1 Data integrity

- Use database constraints for unique references and essential relationships.
- Use atomic transactions for multi-step financial postings.
- Prevent orphaned ledger entries and inconsistent sub-ledger links.
- Validate monetary precision and currency representation consistently.
- Avoid floating-point arithmetic for financial calculations where decimal/fixed precision is appropriate.
- Define idempotency behavior for retries and duplicate requests.
- Provide clear validation errors.

### 13.2 Backup and restore

Assess current backup and reset functionality.

Expected capabilities:

- Automated backup scheduling if the deployment model supports it.
- Manual backup by authorized role.
- Backup integrity verification.
- Documented restore procedure.
- Restore authorization and confirmation.
- Recovery tests in a safe environment.
- Audit records for backup/restore and destructive actions.
- Clear separation between backup, restore, and purge/reset operations.

Do not implement destructive reset actions as ordinary settings controls. Do not run purge/reset against production data during development or tests.

---

## 14. School-Focused Integrations and Enhancements

Implement only where supported by the current architecture and school requirements.

Potential capabilities:

- M-Pesa receipt and settlement reconciliation.
- Bank statement imports.
- Receipt and voucher PDF/print formats.
- Student fee statements for parent communication.
- CSV/XLSX exports for authorized financial reports.
- Notifications for fee arrears, voucher approvals, and budget warnings.
- Document attachments for vouchers and supplier bills.
- Controlled import of opening balances or existing school records, with validation and reconciliation.

Do not add integrations, notification channels, or external services without a clear use case, security review, and configuration path.

---

## 15. User Interface and Workflow Quality

Improve the existing interface instead of redesigning the entire application.

- Preserve existing navigation and familiar workflows unless they are demonstrably confusing or broken.
- Make financial actions explicit: draft, submit, approve, post, pay, reconcile, reverse.
- Clearly distinguish unposted drafts from posted financial records.
- Display statuses and validation errors accurately.
- Provide confirmation for irreversible or high-impact actions.
- Show transaction references and audit history where relevant.
- Use consistent search, filters, pagination, print, and export patterns.
- Ensure screens are responsive for desktop and mobile use.
- Do not display controls that are not wired to functioning backend operations.
- Do not claim success until the server confirms the operation.

---

## 16. Testing and Acceptance Criteria

A feature is not complete merely because the page renders.

### 16.1 Required testing

For each feature changed:

- Unit tests for calculations and business rules.
- Integration tests for database and accounting postings.
- API tests for validation, authorization, and error handling.
- UI/workflow tests for critical user journeys where test infrastructure exists.
- Regression tests for existing behavior.
- Migration tests with representative existing data.
- Financial reconciliation tests.

### 16.2 Accounting acceptance criteria

At minimum, demonstrate:

1. A student charge creates the correct receivable and income/fund accounting treatment according to the configured policy.
2. A student payment creates the correct cash/bank/mobile-money and receivable postings.
3. A recorded expense creates balanced postings to the correct accounts.
4. A voucher approval and payment flow cannot bypass permissions.
5. Each posted journal balances: total debit equals total credit.
6. Trial Balance totals agree and balance.
7. Student receivables sub-ledger agrees with the relevant General Ledger control account.
8. Supplier payable sub-ledger agrees with the relevant General Ledger control account, if implemented.
9. Bank reconciliation reports the correct difference and cannot falsely claim completion.
10. Reversal/correction retains the original transaction and audit history.
11. Closed periods prevent unauthorized posting.
12. Users cannot access another school’s records without authorization.
13. Audit records capture exact financial changes and actor identity.
14. Payroll net pay and accounting postings match independently verified test cases.

Use deterministic fixtures and explicit expected values. Do not use vague assertions such as “report loads successfully.”

---

## 17. Prioritization

### P0: Accounting correctness and control

- Verify and harden existing fee receipting and allocation.
- General Ledger and double-entry correctness.
- Expenditure recording and payment vouchers.
- Cashbook.
- Bank reconciliation.
- Trial Balance and core financial statements.
- Audit trail.
- Server-side RBAC and school isolation.
- Financial period controls.
- Verify payroll calculations and payroll postings if payroll is already present.

### P1: School financial management

- Budgeting and budget-versus-actual.
- Supplier register and accounts payable.
- Votehead expenditure controls.
- Payroll completion and statutory reports.
- Financial year/term closing.
- Bank/M-Pesa settlement workflows.
- Improved financial report drill-down and exports.

### P2: Advanced capabilities

- Fixed asset register and depreciation.
- Inventory and stores, if school demand validates it.
- Purchase orders and goods received workflow.
- Workflow automation and notifications.
- Forecasting and advanced analytics.
- Additional integrations.

Priorities may change after the audit identifies existing capabilities and blockers. Do not implement a P1/P2 feature while a critical P0 accounting defect remains unresolved.

---

## 18. Required Deliverables from the Coding Agent

Before implementation:

1. A source-code-backed feature audit using the status categories defined in Section 1.
2. A list of verified existing features that must be preserved.
3. A list of defects/incomplete features with file references and evidence.
4. A list of genuinely missing features.
5. A proposed phased plan with dependencies and migration risks.
6. Any unresolved accounting policy questions.

During implementation:

1. Minimal, focused changes.
2. Tests for changed behavior.
3. Safe migrations and data preservation.
4. Permission and audit coverage.
5. Updated documentation.

After implementation:

1. Feature status matrix updated with evidence.
2. Tests executed and results reported.
3. Accounting reconciliation/acceptance results.
4. Known limitations.
5. Migration and deployment instructions.
6. Explicit confirmation that unrelated existing workflows were not intentionally changed.

---

## 19. Strict Coding Agent Instruction

> Treat this document as a feature advancement specification, not authorization for a wholesale rewrite.
>
> First inspect the repository and verify whether each requested feature already exists and works. If it exists, improve it only where evidence shows a defect, missing capability, poor usability, weak controls, or insufficient tests. If it does not exist, implement it using the existing architecture and conventions.
>
> Preserve working features, existing data, routes, models, and user workflows. Do not duplicate functionality, invent accounting policies, or alter financial posting behavior without understanding and documenting the current implementation. Any ambiguous or high-risk accounting decision must be raised for confirmation before code changes.
>
> Focus on school accounting needs: fee receivables, voteheads, receipts, expenditures, vouchers, general ledger, cashbook, bank reconciliation, budgets, financial statements, payroll, audit trails, security, and school-specific reports.
>
> Work in small, reviewable phases. Add regression tests and prove accounting correctness. Never report a feature as complete based only on a UI screen, model, route, or documentation. Provide code evidence and test results for every completion claim.

---

## 20. Implementation Status Appendix (December 2026)

This appendix records the source-code audit performed against this specification. Full test suite: **472 tests, 0 failures, 0 errors, 3 skipped**.

### 20.1 Implemented and verified in this pass

| Capability | Status | Evidence |
|---|---|---|
| Account-level General Ledger with opening balance and running balance | `IMPLEMENTED_AND_WORKING` | `ReportService.generalLedger`, `generalLedgerOpeningBalance`; `ReportsView` General Ledger tab; `ReportServiceTest.generalLedgerShowsOpeningAndRunningBalance` |
| Journal register grouped by reference and date with balance flag | `IMPLEMENTED_AND_WORKING` | `ReportService.journalRegister`; Registers tab; `ReportServiceTest.journalRegisterGroupsByReference` |
| Receipt and payment voucher registers for a date range | `IMPLEMENTED_AND_WORKING` | `ReportService.receiptRegister`, `voucherRegister`; Registers tab; `ReportServiceTest.registersFilterByDateRange` |
| Budget creation, approval, and Budget vs Actual reporting | `IMPLEMENTED_AND_WORKING` | `BudgetService.createBudget`, `approveBudget`, `getVarianceReport`; `ReportsView` Budget vs Actual tab; `BudgetServiceTest` (14 tests) |
| Budget checks scoped to the open fiscal year | `IMPLEMENTED_AND_WORKING` | `BudgetService.linesForCurrentYear`, `preferredLine`; `BudgetServiceTest.budgetIsScopedToOpenFiscalYear` |
| Budget and voucher-approval RBAC | `IMPLEMENTED_AND_WORKING` | `RoleGuard.requireFinanceAdmin()` in `BudgetService` mutators and `PaymentVoucherService.approveVoucher`; `BudgetServiceTest.budgetChangesRequireFinanceRole`; `VoucherCoreTest.approveVoucherRequiresFinanceRole` |
| Fiscal year open/close UI with reason and audit record | `IMPLEMENTED_AND_WORKING` | `FiscalYearService.openFiscalYear`, `closeFiscalYear(fy, reason)`, `AuditService`; `SettingsView` Financial Periods card; `FiscalYearServiceTest` |
| Manual whole-database backup and guarded restore UI | `IMPLEMENTED_AND_WORKING` | `BackupService.backupAuthorized`, `restoreAuthorized`; `SettingsView` Backup & Restore card; `DisasterRecoveryEngineTest` |
| School accounts management with government-capitation, operations, and infrastructure bank accounts | `IMPLEMENTED_AND_WORKING` | `SchoolAccountService`, `SchoolAccountsView`; `AccountType.BANK_OPERATIONS`, `GOVT_CAPITATION_OPERATIONS`, `OPERATIONS_EXPENSE`; sidebar **School Accounts** |
| Sources of funds register (capitation, fund raising, donors) linked to accounts | `IMPLEMENTED_AND_WORKING` | `FundSource`, `AccountStore.getFundSources`, `accounts.fund_source_id`; `SchoolAccountsView` **Sources of Funds** tab; `SchoolAccountServiceTest` |
| Schema V35 upgrade for accounts, funding sources, and explicit account types | `IMPLEMENTED_AND_WORKING` | `MigrationV35SchoolAccountsAndFundSources`; `MigrationUpgradeTest` verifies V35 columns, table, seeded sources, and idempotent re-run |
| Course code removed from the student registry form | `IMPLEMENTED_AND_WORKING` | `StudentView` no longer renders `courseCodeField`; legacy `course_code` column retained for upgrade compatibility |

### 20.2 Implemented but still incomplete

| Capability | Gap | Evidence |
|---|---|---|
| Voucher approval workflow | Payment posts the voucher directly; the separate `approveVoucher` path is now permission-guarded but is not part of the main pay action. Segregation of duties for payment still depends on the commitment being approved before payment. | `PaymentVoucherService.payVoucher`, `approveVoucher`; `VoucherView` pay bar |
| Trial Balance | Aggregates by `AccountType`, not by a user-maintained chart-of-accounts row. `Account` and `AccountStore` exist but the ledger still posts to enum accounts. | `ReportService.trialBalance`, `LedgerStore` |
| Budget actuals | `spentAmount` is incremented only when a payment voucher is posted. Direct manual journal expenditure and payroll costs are not reflected in budget actuals. | `BudgetService.recordSpend`; `PaymentVoucherService.payVoucher` |
| Ageing | Student ageing uses admission/academic year as the baseline rather than dated charge lines. | `ReportService.ageing` |
| Payroll statutory rules | Effective-dated configuration exists; statutory rates must still be reviewed against current Kenyan rules before each payroll cycle. | `PayrollCalculationEngine`, `StatutoryConfigStore` |

### 20.3 Not implemented / remaining gaps

| Capability | Status | Notes |
|---|---|---|
| Supplier/payables ageing report | `NOT_IMPLEMENTED` | Supplier register and open commitments exist; no aged payables report. |
| Purchase orders and goods-received workflow | `NOT_IMPLEMENTED` | LPOs and invoices exist, but no GRN or three-way match. |
| Period reopen with controlled reversal | `NOT_IMPLEMENTED` | Closing is one-way from the UI; reopening requires developer intervention. |
| Bank/M-Pesa settlement reconciliation | `PARTIALLY_IMPLEMENTED` | Bank statement import/matching exists; explicit M-Pesa float-to-bank settlement matching is not separated. |
| Drill-down from a ledger row to its source document | `PARTIALLY_IMPLEMENTED` | Ledger rows keep references; the UI does not yet open the source receipt/voucher from the row. |
| Inventory and stores | `NOT_IMPLEMENTED` | Out of current school-accounting scope. |
| Financial period comparison report | `NOT_IMPLEMENTED` | Year-scoped trial balance exists; no side-by-side period comparison report. |
| Supplier payable sub-ledger to GL control reconciliation | `PARTIALLY_IMPLEMENTED` | Voucher postings hit expense and bank accounts; there is no dedicated payables control account reconciliation report. |

### 20.4 Accounting policy questions requiring confirmation

1. Should payment vouchers require a separate approval step before the ledger is posted, or is the approved commitment the authorising control?
2. Which votehead/expense mapping should payroll and manual journals use for budget actuals?
3. Should closed fiscal years be reopenable by an Administrator with an audited reversing entry, or remain permanently locked?
4. Which supplier payable control account should be used for a payables sub-ledger reconciliation?
