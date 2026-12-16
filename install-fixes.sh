#!/usr/bin/env bash
# Installs the HesabuDeskPro fixes, then commits and pushes to origin/main.
# Run from the ROOT of your clone, in Git Bash:
#   cd ~/HesabuDeskPro
#   bash install-fixes.sh
set -euo pipefail

REPO_NAME="HesabuDeskPro"
FILES=(
  "src/main/java/com/schaccs/repository/AppBootstrap.java"
  "src/main/java/com/schaccs/repository/PersistenceService.java"
  "src/main/java/com/schaccs/service/export/PdfExportService.java"
  "src/main/java/com/schaccs/service/finance/FinancialConstraintService.java"
  "src/main/java/com/schaccs/service/finance/FiscalYearService.java"
  "src/main/java/com/schaccs/service/receipt/ReceiptService.java"
  "src/main/java/com/schaccs/service/report/ReportService.java"
  "src/main/java/com/schaccs/service/setup/SystemResetService.java"
  "src/main/java/com/schaccs/ui/dashboard/FeeReminderView.java"
  "src/main/java/com/schaccs/ui/payments/PayView.java"
  "src/main/java/com/schaccs/ui/receipts/ReceiptView.java"
  "src/main/java/com/schaccs/ui/settings/SettingsView.java"
  "src/main/java/com/schaccs/ui/students/StudentView.java"
  "src/main/java/com/schaccs/ui/component/FiscalYearPrompt.java"
  "src/test/java/com/schaccs/service/Fixes2Test.java"
)
HELPERS=("install-fixes.sh" "README-FIXES.txt" "hesabu-fixes-2.zip")

if ! git rev-parse --is-inside-work-tree >/dev/null 2>&1; then
  echo "ERROR: this is not a git repository. cd into the repo root first." >&2
  exit 1
fi
if ! git remote get-url origin 2>/dev/null | grep -q "$REPO_NAME"; then
  echo "ERROR: this repo's origin is not $REPO_NAME:" >&2
  git remote get-url origin >&2 || echo "  (no origin remote)" >&2
  exit 1
fi

BRANCH="$(git rev-parse --abbrev-ref HEAD)"
if [ "$BRANCH" != "main" ]; then
  echo "ERROR: you are on branch '$BRANCH'. Switch to main: git checkout main" >&2
  exit 1
fi

# Refuse if any tracked/untracked change is outside the files this zip installs.
ALLOWED="$(printf '%s\n' "${FILES[@]}" "${HELPERS[@]}")"
DIRTY="$(git status --porcelain | cut -c4- | grep -v -x -F -f <(printf '%s\n' "$ALLOWED") || true)"
if [ -n "$DIRTY" ]; then
  echo "ERROR: you have other uncommitted changes. Commit or stash them first:" >&2
  echo "$DIRTY" >&2
  exit 1
fi

echo "==> 1/3  Installing HesabuDeskPro fixes"
for f in "${FILES[@]}"; do
  [ -f "$f" ] || { echo "ERROR: missing file in the zip: $f" >&2; exit 1; }
  mkdir -p "$(dirname "$f")"
  cp "$f" "$f.tmp" && mv "$f.tmp" "$f"
  echo "     ok  $f"
done

echo "==> 2/3  Committing"
HELPER_DIR="$(mktemp -d)"
for h in "${HELPERS[@]}"; do
  [ -e "$h" ] && mv "$h" "$HELPER_DIR"/ || true
done
git add -A
git commit -q -F - <<'MSG'
fix: repair financial periods, fiscal-year payment flow, fee clearance and reminders

- Financial Periods table: stop pruneDeletedRows from deleting fiscal_years when
  the in-memory store is empty/unloaded, only prune after a real load, seed the
  current year when no open fiscal year covers today, persist open/close
  immediately, and show an explicit "No fiscal years yet" placeholder.
- FiscalYearService.isTransactionAllowed now allows a date in ANY open fiscal
  year (and when no fiscal years exist); open-year dialog suggests the current
  year when uncovered, otherwise the highest year.
- Payment screens (PayView/ReceiptView): actionable "outside the open fiscal
  year (start to end)" message; offer to open the missing year inline (finance
  admin role required, closed years are never reopened) and retry the payment
  with the same inputs.
- Fee Clearance Form PDF per student per year (school header, student details,
  term/votehead billing, payments in year, CLEARED / NOT CLEARED status,
  outstanding balance, receipt references, Bursar/Principal signature lines),
  exposed from the Students toolbar with a year picker and PDF save dialog.
- Fee Reminder: exclude soft-deleted students from defaulters, add an
  All Year / Term 1-3 selector, fix form/stream filtering, surface PDF export
  errors (including runtime failures), handle missing phone numbers and
  append .pdf when omitted.
- Adds Fixes2Test covering fiscal-year persistence/allowed dates/payment retry,
  clearance PDF CLEARED/NOT CLEARED, and reminder defaulter computation.
MSG
echo "     committed $(git rev-parse --short HEAD)"

echo "==> 3/3  Pushing to origin/main"
git push origin main

rm -rf "$HELPER_DIR"
echo
echo "Done. Next steps:"
echo "  1. In the repo root run: mvn -B test"
echo "  2. Start the app and check Settings -> Financial Periods shows the years;"
echo "     Open Fiscal Year works and persists after restart."
echo "  3. Receive a payment dated in a missing year (e.g. 2025): the warning offers"
echo "     'Open FY 2025'; clicking it opens the year and posts the receipt."
echo "  4. Students -> select a student -> Clearance Form -> pick year -> save PDF."
echo "  5. Fee Reminder -> choose period/scope -> Export PDF / Copy SMS Template."
