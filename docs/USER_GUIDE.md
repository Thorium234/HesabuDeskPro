# HesabuDeskPro User Guide

> The offline, browser-based Help Centre in [`web/index.html`](./web/index.html) is the current user manual. It is bundled with the application and opens locally from the sidebar; no GitHub account or network connection is needed to read it.

This guide is for school staff using the installed Windows application. You do not need to know Java or use a command prompt.

## 1. Sign in

On the first launch, the person setting up the computer creates the first Administrator account. Use a unique username and a password of at least 12 characters. On later launches, sign in with that account or an account created by the Administrator.

Never share an Administrator password. Ask the Administrator to create a separate account for each staff member and assign the correct role.

## 2. Find your way around

The left sidebar opens the system areas. The Help and Troubleshooting page is near the bottom, followed by links to the user manual, latest changes, and developer handover guide. The name at the top shows the signed-in user and academic year.

Use the search box and date/year filters before deciding that a list or report is empty. Select Refresh or reopen the page after changing data.

## 3. Common tasks

### Add or import students

1. Open **Students**.
2. Select **Add Student** to enter one student, or **Template** to get the supported import columns.
3. Complete the required details and select **Save Student**.
4. For a CSV/XLSX file, select **Import CSV/XLSX**, review the preview, and confirm the import.
5. If any rows are held back, open **Clean Data**, read the Errors column, correct the highlighted cells, and review the import again.

Use **Import Fees Balance** only for an existing fees-balance workbook. Confirm its academic year and class carefully before applying it.

### Set fees

1. Confirm the academic year in Settings.
2. Open **Fee Structure** and choose the year, class, boarding status, and term.
3. Check each votehead and amount before saving.
4. Confirm the resulting balance in Reports before collecting payments.

If a student has no expected fee structure, check the selected academic year, class, boarding status, and structure first. Do not create a duplicate fee structure to work around an unclear balance.

### Manage school accounts and sources of funds

1. Sign in as a Bursar, Principal, or Administrator.
2. Open **School Accounts** in the sidebar.
3. On **Bank & Income Accounts**, use **Add Account** to create a bank or income account. Choose the account type carefully: tuition, operations, and infrastructure accounts are the ones that receive government capitation.
4. Link each account to its **Source of Funds** where applicable. The standard sources are **Government Capitation**, **Fund Raising**, and **Donors and Grants**.
5. Open the **Sources of Funds** tab to add or rename a source. Use **Activate / Deactivate** instead of deleting a source that has already been used.
6. Confirm the account code, name, type, funding source, and status before saving. Existing accounts can be edited by double-clicking the row.

Do not create a second account with almost the same name to work around a missing source. Correct the account type or funding source instead, and ask the Administrator before deactivating an account that is still receiving money.

### Receive a student payment

1. Open **Pay** or **Receipting** and find the student by name or admission number.
2. Confirm the student's name, class, and outstanding amount with the payer.
3. Enter the amount, payment method, reference, and date shown on the supporting evidence.
4. Review the allocation and save the payment once.
5. Print the receipt or find it later in **Reports > Receipt Reprint**.

If the result is uncertain, do not submit the payment again. Check the receipt list and Audit Log first.

### Record a supplier commitment and payment

1. Open **Suppliers** and confirm the supplier exists.
2. Open **Payment Vouchers** and record the approved commitment, votehead, and amount.
3. Select the commitment when making a payment and enter the actual payment amount and method.
4. Check the paid voucher and accounting report.

Only make a payment against an approved commitment and supporting documentation.

### Create a budget and compare it with actual spend

1. Sign in as a Bursar, Principal, or Administrator.
2. Open **Reports > Budget vs Actual**.
3. Select **New Budget...**, choose the fiscal year, and enter the amount allocated to each votehead.
4. Select **Approve Selected** before using the budget to authorise expenditure.
5. After payment vouchers are posted, reopen the tab to compare allocated, spent, committed, and available amounts.

Do not create a second budget for the same year to work around an exhausted votehead. Ask the Principal or Administrator to approve a revised budget instead.

### Close a financial year

1. Create a backup from **Settings > Backup & Restore**.
2. Confirm all receipts and payment vouchers for the year have been posted, and that no transaction is dated after 31 December.
3. Open **Settings > Financial Periods**, select the open year, and choose **Close Selected Year...**.
4. Enter a reason and confirm. The year-end result is posted to retained earnings and the next year is opened.
5. Check the Trial Balance and Income & Expenditure reports after closing.

A closed year cannot be reopened from the application. Contact the developer before attempting a correction that would require re-opening a closed period.

### Reconcile a bank statement

1. Sign in as a Bursar, Principal, or Administrator and open **Bank Reconciliation** in the sidebar.
2. In the **New Reconciliation** card, choose the bank account, statement date, and statement
   balance (the book balance is filled from the ledger). Select **New Reconciliation**.
3. Select **Import Statement** to load the bank statement (PDF, Excel, or CSV). PDFs with a text
   layer are read automatically; scanned PDFs require Tesseract OCR (see Troubleshooting).
4. Use **Auto-Match** to match statement lines to cashbook items by amount and reference, or
   select an item and a statement row and use **Mark Selected Cleared** to pair them manually.
   Items and statement rows show a status chip: **Matched**, **Pending**, or **Discrepancy**.
5. Use **Match Statement to Students** to raise receipts for direct bank credits, or the
   **Direct Bank Adjustments** card for **Generate Receipt from Statement**, **M-Pesa In-Transit
   Sweep**, and **Post Bank Charges**.
6. When the difference is zero, select **Finalize Reconciliation**. Finalized periods are locked
   and become read-only. Export the reconciliation with **Export CSV** or **Export PDF Statement**.

### Run a report

Open **Reports**, select the report tab, set the date/year and any bank or funding filters, then refresh. Check the displayed period and filters before exporting or printing. The trial balance should balance; if it does not, stop and ask the Administrator to investigate before relying on the statements.

The reports workspace also includes an account-level **General Ledger** with opening and running balances, and a **Registers** tab containing the Journal, Receipt, and Payment Voucher registers for audit review. Export or print the register instead of editing posted records.

### Create a staff account (Administrator)

Open **User Accounts** in the sidebar. Enter the staff member's name and username, choose their job role, and set a temporary password of at least 12 characters. Give the password to that person privately and ask them to keep it safe. Do not create shared accounts.

## 4. Troubleshooting

| What you see | What to check | What to do next |
|---|---|---|
| Sign-in says the username or password is invalid | Check spelling and Caps Lock. Usernames are not case-sensitive; passwords are. | Ask the Administrator to confirm the username. Do not repeatedly guess passwords. |
| The application will not open | Restart the application once. Note any message shown. | Ask the appointed support person for help. Do not delete, rename, or replace the database. |
| A list or report looks empty | Check search text, dates, academic year, class, and filters. | Clear filters and refresh. If still empty, record the page and filters and ask the Administrator. |
| Student import rejects rows | Read the import Errors column. Check required fields, duplicate admission numbers, and date/year formats. | Correct the source file or use Clean Data, then preview and import again. |
| A payment or receipt is missing | Check the selected student and receipt list, then search the Audit Log. | Do not re-enter it until the Administrator confirms whether it was posted. |
| A payment amount or allocation is wrong | Check the saved receipt and its reference. | Do not try to repair it by entering another payment. Ask an authorized finance administrator to follow the approved reversal/correction process. |
| A voucher cannot be paid | Check that the commitment is open, the amount does not exceed its outstanding value, and the budget is available. | Ask the Bursar/Administrator to review the commitment and budget. |
| The update check reports a network/release error | Check internet access and try again later. | Ask the appointed support person if the problem continues. Do not install an executable from an unverified source. |
| The update downloads but the new version does not open | Check whether Windows is waiting for a permission prompt. Look for the installer progress window or a UAC prompt on the taskbar. | Approve the Windows permission prompt. If nothing happens, open the app again and retry; then ask support to check `%USERPROFILE%\.hesabudeskpro\logs\update.log`. Installing a current release manually from the official release page makes later in-app updates restart automatically. |
| The browser manual does not open | Check that a default browser is installed and can open local files. The manual itself works offline. | Copy the address shown in the message into a browser, or use the Help page inside the application. |
| Scanned PDF says Tesseract is not installed | Bank statement PDF is image-only and the optional OCR program is missing. | Install Tesseract once (Windows: `winget install UB-Mannheim.TesseractOCR`), then retry the import. A portable copy can go in `tools\tesseract` or be pointed to with `TESSERACT_CMD`. |

When requesting support, provide the page name, date/time, what you clicked, what you expected, and the exact message. Do not send passwords, bank credentials, student personal information, or database files through public channels.

## 5. Protecting school records

- Close the application normally; do not interrupt it while it is saving or migrating.
- Keep backups in an approved secure location and verify that the backup can be restored. Use **Settings > Backup & Restore** before updates, restores, and year-end close; only an Administrator should restore a database.
- Limit access to the computer and database folder to authorized staff.
- Never share login credentials or install a release from outside the official GitHub Releases page: <https://github.com/Thorium234/HesabuDeskPro/releases>.
- If you suspect incorrect financial data, stop posting new transactions and contact the Administrator/Bursar.

## 6. Getting more help

The application sidebar links to the latest published changes and the official release page. For installation, backup, recovery, and escalation instructions, ask your Administrator to open the Developer Handover guide.
