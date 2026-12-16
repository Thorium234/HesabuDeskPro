HesabuDeskPro — Fixes Pack 2 (hesabu-fixes-2.zip)
=================================================

WHAT CHANGED
------------
1. Financial Periods table + fiscal-year persistence
   - Root cause: PersistenceService.pruneDeletedRows deleted every row in
     fiscal_years whenever the in-memory AccountStore had no fiscal years
     (e.g. saveAll() called before loadAll()/after a purge). Migration V11 only
     seeded a fiscal year once, so the table stayed empty forever. Opening a
     year only mutated memory and relied on an audit-log save side effect.
   - pruneDeletedRows now only runs after a real load (or explicit clearAll),
     and fiscal_years are never pruned. loadAll() seeds an open fiscal year for
     the current calendar year when none covers today. SystemReset also
     re-seeds the current year. Opening/closing a fiscal year persists to
     SQLite immediately (including the auto-opened next year).
   - Financial Periods table shows "No fiscal years yet. Click Open Fiscal
     Year... to create one." when empty, reloads on Refresh/refresh().
   - FiscalYearService.isTransactionAllowed(date) now accepts a date inside ANY
     open fiscal year (still true when there are no fiscal years at all).
   - Open Fiscal Year dialog suggests the current year when no open year covers
     today, otherwise the highest year on record.

2. Payment flow — open fiscal year inline from the payment screen
   - ReceiptService error is actionable and includes the open year range:
     "Payment date 2026-12-16 is outside the open fiscal year
     (2026-01-01 to 2026-12-31). Open the year or choose a date inside it."
   - PayView and ReceiptView detect this error and show an "Open FY <year>"
     action (Bursar/Principal/Admin only). If the year simply does not exist,
     it is opened and the payment is retried automatically with the same
     inputs. A year that was year-end closed is never reopened; the dialog
     explains it and asks for a date in an open year.

3. Yearly Fee Clearance Form (PDF) per student
   - New PdfExportService.exportFeeClearancePdf(path, student, year):
     school header/logo, student name/admission/class, year, votehead and
     term billing breakdown, payments received in that year, balance,
     CLEARED / NOT CLEARED status with amount outstanding, date issued,
     receipt/reference list and Bursar / Principal signature lines.
   - Students toolbar: select one student -> "Clearance Form" -> pick year
     (defaults to current academic year) -> save PDF.

4. Fee Reminder end-to-end fixes
   - Defaulters no longer include soft-deleted students.
   - Added Period selector (All Year / Term 1 / Term 2 / Term 3); form/stream
     filters now compare formClass/stream exactly (no more "Form 1" matching
     "Form 10", or suffix stream mismatches).
   - PDF export catches all failures (not only IOException) and surfaces them;
     missing .pdf extension is appended.
   - SMS template writes NO-PHONE for students with no phone (flagged as
     invalid number in SMS tab instead of a blank recipient).

FILES IN THIS ZIP (repo-relative)
---------------------------------
src/main/java/com/schaccs/repository/AppBootstrap.java
src/main/java/com/schaccs/repository/PersistenceService.java
src/main/java/com/schaccs/service/export/PdfExportService.java
src/main/java/com/schaccs/service/finance/FinancialConstraintService.java
src/main/java/com/schaccs/service/finance/FiscalYearService.java
src/main/java/com/schaccs/service/receipt/ReceiptService.java
src/main/java/com/schaccs/service/report/ReportService.java
src/main/java/com/schaccs/service/setup/SystemResetService.java
src/main/java/com/schaccs/ui/dashboard/FeeReminderView.java
src/main/java/com/schaccs/ui/payments/PayView.java
src/main/java/com/schaccs/ui/receipts/ReceiptView.java
src/main/java/com/schaccs/ui/settings/SettingsView.java
src/main/java/com/schaccs/ui/students/StudentView.java
src/main/java/com/schaccs/ui/component/FiscalYearPrompt.java (new)
src/test/java/com/schaccs/service/Fixes2Test.java (new)

HOW TO APPLY (Git Bash)
-----------------------
1. Unzip hesabu-fixes-2.zip into the ROOT of your HesabuDeskPro clone
   (it must be on branch main, clean apart from these files).
2. From the repo root:
       bash install-fixes.sh
   The script verifies the repo/branch, moves itself and this README to a
   temp dir so they are not committed, copies the files in, commits with a
   full summary, pushes to origin main, and deletes the temp dir.

HOW TO VERIFY
-------------
- In the repo root:  mvn -B test
  Expected on this pack: 525 tests, 0 failures, 0 errors (3 pre-existing
  skipped). New tests are in Fixes2Test (fiscal-year persistence, multi-open
  year allowance, payment retry after opening FY, clearance PDF CLEARED /
  NOT CLEARED, reminder defaulters computation).
- In the app:
  * Settings -> Financial Periods shows the fiscal year rows (never an empty
    table); if none existed a current-year row is seeded automatically.
  * Open Fiscal Year... suggests the current year when uncovered; opening and
    closing persists after an app restart.
  * Receive a payment dated 2025 while only FY 2026 is open: the warning shows
    the open range and offers "Open FY 2025"; clicking it opens 2025 and posts
    the receipt in one step. A closed year is refused with an explanation.
  * Students -> select one student -> Clearance Form -> choose year -> save
    PDF; check header, votehead/term table, payments, CLEARED/NOT CLEARED and
    signature lines.
  * Fee Reminder: period + scope filters work, deleted/fully-paid students are
    excluded, Export All Reminders to PDF saves a file, Copy SMS Template
    pastes into SMS tab and parses recipients.

CAVEATS
-------
- If a database has a CLOSED fiscal year for the current calendar year and no
  open year covering today, the app will not silently reopen the closed year;
  open the next year in Settings before posting current-date payments.
- Clearance status compares the fee structure billed for the chosen year with
  receipts dated in that year (reversed receipts excluded); prior-year arrears
  are shown on the student ledger/receipt, not rolled into that year's
  clearance balance.
