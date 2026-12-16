# HesabuDeskPro — Code Review

**Repository:** https://github.com/Thorium234/HesabuDeskPro.git
**Review commit:** `455ea5a` (main, "Add ledger and register reports, budget management, and period controls")
**Review date:** 2026-12-11
**Reviewer scope:** static review of source, build files, tests, CI, and documentation. The code was **not compiled or executed** — this VM has JDK 11 and no Maven, while the project targets JDK 25. Findings below are evidence-based from reading the code; runtime behavior (especially the updater and remote sync) should be verified on Windows/JDK 25.

---

## 1. Executive summary

HesabuDeskPro is a JavaFX desktop accounting system for secondary schools (students, fee billing, receipting, double-entry ledger, vouchers, bank reconciliation, payroll, procurement, reports, backups). The codebase shows genuine finance-grade care where it matters most: PBKDF2 password storage, balanced double-entry posting, keyed hash chains on the ledger, BigDecimal money handling, transactional receipt posting, integrity-checked restores, and a broad test suite (466 tests).

That said, there are **two functional defects worth fixing before the next release**, plus a set of architecture and hygiene issues that will hurt maintainability as the codebase grows:

1. **High — the built-in updater cannot complete a real download.** The app requires a SHA-256 digest on the GitHub release asset object, but the CI workflow publishes checksums as separate `checksums.txt` / `.sha256` assets; GitHub never exposes a `digest` field on an asset. Every real update download is therefore rejected ("This release does not provide a valid SHA-256 digest"). Existing tests supply the digest manually and mask this gap.
2. **Medium-High — role-based access control is enforced in only a handful of services.** Payroll post/approve/reverse, voucher create/update/cancel/delete, procurement, bank reconciliation posting, and bulk imports carry no `RoleGuard` check, and the UI does not disable those actions by role. A `VIEWER` or `CLERK` account can reach privileged financial writes.
3. **Medium architecture risk — a 3,355-line snapshot persistence layer plus 18.3k lines of programmatic UI god-views**, with a single shared JDBC connection touched from the FX thread, backup scheduler, and sync engine.
4. **Hygiene — roughly half the tracked files (356 paths matching `backup-`, dominated by the `.patch-backup-*` and `.logout-backup-*` duplicate source trees) are committed backup artifacts**; no LICENSE; loose design docs and patch scripts at the repo root; plaintext SMS gateway password; unencrypted database/backups at rest.

**Overall:** a capable, security-conscious MVP with solid accounting primitives and good tests, held back by an integration break in the updater, uneven authorization, and a snapshot-persistence architecture that needs refactoring before the data volume grows.

---

## 2. Snapshot

| Metric | Value |
|---|---|
| Main source files (`src/main/java`) | 286 Java files, **53,408 LOC** |
| Test files (`src/test/java`) | 65 files, **12,269 LOC**, **466 `@Test` methods** |
| Test / main LOC ratio | ~23% |
| UI layer (`ui/**`) | 50 files, **18,305 LOC** (~34% of main code) |
| Largest files | `repository/PersistenceService.java` (3,355 LOC, 174 SQL statements); `ui/reports/ReportsView.java` (1,946 LOC); `ui/settings/SettingsView.java` (1,105); `ui/vouchers/VoucherView.java` (1,079); `ui/students/StudentView.java` (989) |
| Persistence | SQLite via `sqlite-jdbc` 3.49.1.0 (local); optional Postgres/MySQL/MariaDB via HikariCP for remote sync |
| Build | Maven, `maven.compiler.release=25`; JavaFX 21.0.6; jlink + jpackage; Inno Setup wizard; GitHub Actions on `windows-latest`, JDK 25 Temurin |
| Tests runner | JUnit 5 (surefire 3.5.2); tests redirected to `target/test-data` via `schaccs.data.dir` so they cannot touch the live DB |
| Packaging outputs | `HesabuDeskPro_Setup_v*.exe` (Inno), portable ZIP, `checksums.txt`, `*.sha256` |

### Layer map (as built)

```
ui/** (JavaFX, programmatic, no FXML)
  └─ calls ─▶ service/** (stateless wrappers, Services locator)
                 ├─ accounting/** (DoubleEntryEngine, ReceiptAllocationEngine)
                 ├─ store/** (singleton in-memory ObservableList models)
                 └─ repository/PersistenceService (snapshot upsert + prune)
                        └─ repository/Database (singleton SQLite connection, migrations V1–V35)
repository/auth, repository/migration, config/db (DatasourceManager → remote DB)
update/** (GitHub API, download/verify, scheduler, installer launch)
util/** (crypto, backups, disaster recovery, printers, SMS client)
```

---

## 3. Security review

### 3.1 What is done well

- **Password storage** (`service/auth/PasswordHasher.java`, `AuthenticationService.java`)
  - PBKDF2WithHmacSHA256, **600,000 iterations**, 16-byte random salt per user; iterations stored per record and bounded on verification (100k–2M).
  - Constant-time comparison via `MessageDigest.isEqual`; dummy-hash work performed for unknown usernames to reduce username enumeration timing signals.
  - Password `char[]` arrays zeroed after use; salt/hash byte arrays cleared in `finally` blocks.
  - Policy: ≥12 chars, ≤1024; username pattern validated; account locks after 5 failures for 15 minutes; last-active-administrator cannot be disabled/deleted.
- **Authorization skeleton** (`util/RoleGuard.java`) with documented hierarchy ADMIN/PRINCIPAL → BURSAR → CLERK → VIEWER; applied in `AuthenticationService`, `ReceiptService`, `PaymentVoucherService`, `StudentService`, `BudgetService`, `FiscalYearService`, `BackupService`, `SystemResetService`.
- **Tamper evidence** (`util/IntegrityKey.java`, `accounting/DoubleEntryEngine.java`): receipt hashes and ledger hash chain use keyed HMAC-SHA256 (`v3:`) when a key exists; bootstrap verifies the chain (`AppBootstrap.initialize()` → `LedgerStore.verifyChain()`).
- **Encryption of stored remote DB credentials** (`util/CredentialCrypto.java`): AES-GCM (12-byte random IV, 128-bit tag); key from `SCHACCS_MASTER_KEY` env/property, else random `credential.key` restricted to `rw-------` on POSIX; decrypt failures do not fail open silently.
- **Updater hardening intent** (`update/DownloadManager.java`): TLS only, redirects followed but HTTPS→HTTP downgrade refused, asset size checked, download rejected unless a valid 64-hex SHA-256 is supplied, bad temp files deleted on failure.
- **Session controls**: 30-minute inactivity auto-lock (`MainApplication.installSessionTimeout`); audit events on LOGIN / LOGOUT / SESSION_EXPIRED.
- **SQL injection**: dynamic SQL is confined to internal table/column names in migrations and the sync whitelist; user values are bound through `PreparedStatement` parameters. No string-concatenated user input found in queries.

### 3.2 Security findings

| ID | Severity | Area | Issue |
|----|----------|------|-------|
| S1 | **High** | Updater | Real release assets carry no `digest`, so `DownloadManager` rejects every download (see F1). The checksum *control* is correct in design but disconnected from the CI pipeline that feeds it. |
| S2 | **Medium-High** | RBAC | Guards missing on payroll (`PayrollService.generatePayroll/approvePayroll/postPayroll/reversePayroll`), voucher create/update/cancel/delete (`PaymentVoucherService` lines 58–507), procurement services (`SupplierService`, `ProcurementService`, `TenderService`, `ContractService`), bank reconciliation (`BankReconciliationService.createReconciliation/addItem/finalizeReconciliation/postBankCharges`), and imports (`StudentImportService`). UI buttons are not role-disabled either (only `Sidebar`, `SettingsView`, `ProcurementRequestView`, `UserManagementView` reference roles). |
| S3 | **Medium** | Data at rest | The SQLite database and all `VACUUM INTO` backups are plaintext; anyone with file access reads financial records and password hashes. `credential.key` and `integrity.key` sit next to the DB; POSIX `rw-------` is applied, but Windows relies on inherited ACLs and backups under `Documents\HesabuDeskPro_Backups` have no explicit ACL hardening. |
| S4 | **Medium** | Crypto | `CredentialCrypto.KEY_SALT = "Schaccs!DB2024#Secret"` (line 47) is a hardcoded static salt/pepper baked into the JAR; anyone with the JAR can compute key derivation inputs for a configured master passphrase. The random local-key fallback mitigates this, but the static salt should be removed or documented as a non-secret diversity salt. |
| S5 | **Medium** | Tamper evidence | `IntegrityKey.sign()` silently falls back to unkeyed `v2:` SHA-256 when no key resolves; new records then have no tamper protection, and legacy `v2:` records fail verification whenever the key later appears. `AppBootstrap` only logs the failed chain check; the UI never warns the operator that sealing is disabled. |
| S6 | **Medium** | SMS client | `SmsGatewayClient.saveSettings` stores the gateway username/password in plaintext `java.util.prefs` (Windows Registry / macOS plist) and sends HTTP Basic auth over unencrypted LAN HTTP (line 140). Compare with remote-DB credentials, which are AES-GCM encrypted. |
| S7 | **Low** | Password policy | Length-only policy (≥12); no breached-password check, no forced rotation, and no self-service "change my password" — only an admin reset (`AuthenticationService.resetPassword`, `UserManagementView.resetPasswordButton`). |
| S8 | **Low** | Updater crypto | `DownloadManager.verifyChecksum` uses `equalsIgnoreCase` on hex digests rather than constant-time comparison; there is no Authenticode/PGP signature check on the installer (checksum only). `InstallerLauncher` starts the EXE `/SILENT` with no elevation manifest check of its own. |
| S9 | **Low** | Exports | `ReportService` and export actions carry no `RoleGuard`; a VIEWER can currently export student/fee/PII data to CSV/XLSX/PDF from the UI. |
| S10 | **Low** | RoleGuard semantics | `requireReceiptCreation()` delegates to `requireFinanceAdmin()`, while the class javadoc states CLERK may create receipts; the role matrix should be reconciled in code and docs. |

---

## 4. Functional and data-integrity review

### 4.1 Accounting core (strong)

- `accounting/DoubleEntryEngine.postJournal` rejects unbalanced journals before posting; fee billing (Dr AR / Cr Income) and fee receipts (Dr Bank restricted account / Cr AR) are modeled separately; restricted bank accounts (`BANK_TUITION`, `BANK_BOARDING`, `BANK_INFRASTRUCTURE`) are resolved from income/expense account groups.
- Ledger hash chain: each entry binds `previousHash | account | votehead | reference | debit | credit | date`; `isLedgerEntryHashValid` accepts `v3:` keyed, `v2:` legacy, and plain SHA-256 formats.
- `accounting/ReceiptAllocationEngine` applies advance → arrears → equal current-term distribution → overflow advance, with cent-level remainder distribution and a bounded iteration guard.
- Money flows through `BigDecimal`; `CurrencyConfig` enforces scale 2 and `HALF_UP`; `money(double)` uses `BigDecimal.valueOf` (avoids `new BigDecimal(double)` representation error). `AssetCategory.salvageValuePercent` and tender score percentages are the only `double`/`float` uses, confined to non-monetary ratios and PDF layout.
- Payroll (`service/payroll/PayrollCalculationEngine`) derives PAYE graduated bands, SHIF, AHL, and tiered NSSF from a persisted `StatutoryConfig`; defaults are Kenya Finance Act rates; rates can change without code. `PayrollAccountingIntegration` posts salary/PAYE/NSSF/SHIF entries with a reversal path.

### 4.2 Persistence and backups (mixed)

- `repository/Database.java`: WAL mode, `foreign_keys=ON`, `busy_timeout=5000`, `synchronous=NORMAL`, busy-retry wrapper (5 attempts with backoff), `inTransaction` commit/rollback with auto-commit restoration, `wal_checkpoint(TRUNCATE)` before file copies, migration history table with per-version checksum recording, data-directory resolution with explicit override (`schaccs.data.dir` / `SCHACCS_DATA_DIR`) that guarantees tests never touch production data.
- `service/finance/BackupService.java`: backups via `VACUUM INTO`; restores validate the SQLite header, run `PRAGMA integrity_check` on a staged copy, delete stale `-wal`/`-shm` sidecars, and use atomic move; role guards (`requireFinanceAdmin` backup, `requireAdministrator` restore).
- `util/DisasterRecoveryEngine.java`: hourly snapshots, backup after every 20 posted receipts, shutdown hook, 30-day retention, failures logged rather than thrown from a scheduler thread.

### 4.3 Data-integrity and concurrency concerns

| ID | Severity | Issue |
|----|----------|-------|
| F1 | **High** | **Updater digest pipeline broken** — `update/GitHubApiClient.java:76` reads `"digest"` from each GitHub release asset object; that field does not exist in the GitHub REST API. `update/DownloadManager.java:82–87` rejects any asset whose digest is not 64 hex chars, so the flow always fails on real releases. CI (`.github/workflows/installer.yml:232–253, 320–326`) publishes `checksums.txt` and per-file `.sha256` assets that the app never downloads. `DownloadManagerTest` passes a digest directly and a local redirect server, so the regression suite stays green. **Fix:** parse the `checksums.txt` asset (filename → hash) and look up the selected EXE's hash before download; add a test that feeds a realistic GitHub JSON response with a separate checksum asset. |
| F2 | **Medium** | `repository/PersistenceService.java` (3,355 LOC) is a snapshot façade: `saveAll()` upserts every table and then `pruneDeletedRows` deletes rows absent from the in-memory stores; `saveReceiptsOnly` exists precisely because a full snapshot during payment entry could roll back conflicting data. Full rewrites scale poorly as student/receipt counts grow, and every logout/shutdown/hourly backup triggers a full pass. |
| F3 | **Medium** | One shared `Connection` in `Database.java` is used from the FX application thread, the disaster-recovery scheduler thread (`DisasterRecoveryEngine`), and the sync engine. JDBC connections are not thread-safe; the code relies on `synchronized` service methods and SQLite busy retry. `HikariCP` is already a dependency for the remote DB but the local SQLite path does not use it. |
| F4 | **Medium** | `config/db/DatasourceManager.getActiveConnection()` (line 74) is dead code — callers use `getRemoteConnection()`; the silent fallback-to-local flag (`fallbackToLocal`) could split writes between local and remote stores. The remote schema-sync (`SyncEngine`) maps fixed tables/columns and should be treated as experimental until conflict handling and failure semantics are documented. |
| F5 | **Low** | Migrations record a checksum but never validate it on startup; modifying an already-applied migration's SQL goes undetected. There are no rollback/downgrade migrations, and version numbers V21 and V29 are unused (cosmetic). |
| F6 | **Low** | `util/CurrencyConfig` hardcodes `CURRENCY_CODE = "KES"` and `en-KE` locale; multi-currency deployment requires code changes even though school settings exist. |
| F7 | **Low** | No structured logging to file: no `java.util.logging.FileHandler` is configured, yet `DEPLOYMENT.md` points users to `%USERPROFILE%\.hesabudeskpro\logs\startup.log`; messages currently go to console only. |

---

## 5. Build, CI, and packaging review

**Strengths**

- CI (`.github/workflows/installer.yml`) models the intended pipeline: test → jlink runtime → jpackage app-image → portable ZIP → Inno EXE → GitHub Release with checksum files; PR builds build but do not publish.
- Test isolation via surefire system property `schaccs.data.dir` (pom.xml lines 164–175) directly addresses the dangerous possibility of `clearAll()` erasing a live database during tests.
- Resources filtering injects `${project.version}` into `version.properties` consumed by the updater.
- Release docs (`RELEASE.md`) explicitly forbid publishing unverified installers or disabling checksum checks.

**Findings**

| ID | Severity | Issue |
|----|----------|-------|
| B1 | **Medium** | `pom.xml:19` hardcodes `<javafx.platform>win</javafx.platform>`; JavaFX artifacts are classifier-specific, so `mvn javafx:run` / `mvn package` on Linux or macOS fails unless the file is edited, and there is no cross-platform profile. `DEPLOYMENT.md` states Windows-only support (consistent), but `README.md` never states the platform constraint. |
| B2 | **Medium** | Packaging ships Postgres, MySQL, and MariaDB JDBC drivers at runtime even for SQLite-only schools; combined with the custom jlink module list (pom.xml lines 272–292) that must be hand-kept in sync with `build-installer.bat`, image size and drift risk grow. No dependency-analysis or dependency-lock plugin exists. |
| B3 | **Low** | No static-analysis or style enforcement (no SpotBugs/Checkstyle/PMD), no `maven-enforcer` for JDK version, and no license report. `slf4j-jdk14:1.7.36` (line 109) pairs with `log4j-to-slf4j:2.24.3` (line 116) without an explicit managed `slf4j-api` version. |
| B4 | **Low** | `installer.iss` (Inno) and the pom jpackage MSI profile coexist; CI actually builds the Inno EXE from the jpackage image. Two packaging paths should be documented as primary vs. legacy to avoid divergent behavior. |
3. Remove the committed backup trees from the index, extend `.gitignore`, and add a LICENSE file. *(M4)*
4. Verify the updater on a clean Windows VM against an actual published release; record the manual run in `RELEASE.md`.

**P1 — architecture and data protection (one or two iterations)**

5. Refactor `PersistenceService` into per-module repositories with use-case-scoped transactions; benchmark receipt/student counts at 5k / 50k rows. *(F2, M1, M3)*
6. Introduce a proper data-source/connection strategy (one connection per transaction/thread or HikariCP for SQLite as well); document threading rules for scheduler and sync threads. *(F3)*
7. Data protection: optional database/backup encryption at rest or at minimum documented file-permissions guidance; remove the static PBKDF2 salt in `CredentialCrypto`; encrypt the SMS gateway password like DB credentials; surface a UI warning when integrity sealing is unavailable. *(S3, S4, S5, S6)*
8. Add file logging (`FileHandler` under the documented data directory) and correct `DEPLOYMENT.md`. *(F7)*

**P2 — sustainability and quality**

9. Decompose the largest UI views into presenter classes; deduplicate resources; document the single packaging path. *(M2, B4, B5)*
10. Add enforcer (JDK 25), dependency analysis, and SpotBugs/Checkstyle; align SLF4J/log4j versions; evaluate a JSON library. *(B2, B3, M6)*
11. Migration governance: checksum validation on startup, documented upgrade path, and a rollback note; cross-platform Maven profiles for `mvn javafx:run`. *(F5, B1)*
12. Self-service password change with forced-rotation policy; constant-time digest comparison; optional installer signature verification. *(S7, S8)*

---

## 8. Appendix — key evidence files

- Auth: `src/main/java/com/schaccs/service/auth/AuthenticationService.java`, `service/auth/PasswordHasher.java`, `util/RoleGuard.java`
- Crypto: `util/CredentialCrypto.java`, `util/IntegrityKey.java`
- Accounting: `accounting/DoubleEntryEngine.java`, `accounting/ReceiptAllocationEngine.java`
- Persistence: `repository/Database.java`, `repository/PersistenceService.java`
- Updater: `update/GitHubApiClient.java`, `update/DownloadManager.java`, `update/UpdateService.java`, `update/UpdateDialog.java`, `.github/workflows/installer.yml`
- Payroll: `service/payroll/PayrollCalculationEngine.java`, `service/payroll/PayrollService.java`, `model/payroll/StatutoryConfig.java`
- Backups: `service/finance/BackupService.java`, `util/DisasterRecoveryEngine.java`
- Build: `pom.xml`, `build-installer.bat`, `installer.iss`
- Hygiene: `.patch-backup-20261209-201708/`, `.logout-backup-20261208-173327/`, root `feeflow`, `newdev.md`, `payroll.md`, `usecase.md`, `v2.md`

**Not covered by this review:** runtime/UI behavior on Windows; transitive dependency CVE scan; the offline HTML manual under `docs/web/`; installer.iss/PowerShell script line-by-line review; remote Postgres/MySQL sync correctness against live servers.

1. Repair the updater checksum flow: download and parse `checksums.txt` (or embed digests in the release body), match the selected installer, and verify; add a realistic manifest test. *(F1, S1)*
2. Close RBAC gaps: add `RoleGuard.requireFinanceAdmin()` to payroll post/approve/reverse and bank posting; `requireDataEntry()` to imports and procurement data entry; guard voucher create/update/delete; disable corresponding buttons by role; add negative tests per role. *(S2, S8 exports S9)*



I'll do a thorough review of the repository. Let me set up a task list and start digging through the code.

Review complete — full report delivered as `HesabuDeskPro-CodeReview.md` (the repo itself is cloned at `HesabuDeskPro/` in this project folder). Here's the digest.

**Verdict:** a genuinely solid school-accounting MVP with strong financial primitives and 466 tests, but one broken real-world feature, uneven access control, and some maintainability debt.

**Top findings**

1. **High — updater can't actually download updates.** `GitHubApiClient` expects a `digest` field on each GitHub release asset, but GitHub doesn't provide one; CI only publishes separate `checksums.txt`/`.sha256` files. `DownloadManager` therefore rejects every real download as missing a valid SHA-256. Tests pass because they supply the digest manually.
2. **Medium-High — role checks are sparse.** Payroll post/approve/reverse, voucher create/edit/cancel/delete, procurement, bank reconciliation posting, and bulk imports have no `RoleGuard`; UI buttons aren't role-disabled either. Only auth, receipts, vouchers (pay/approve), students, budgets, fiscal year, and backups are guarded.
3. **Medium — architecture:** `PersistenceService` is a 3,355-line snapshot god-class (full upsert + prune on save); 18.3k lines of programmatic UI in god-views (`ReportsView` 1,946 LOC); one shared JDBC connection used from FX, backup, and sync threads.
4. **Medium — data protection:** plaintext SQLite DB and backups; hardcoded PBKDF2 salt in `CredentialCrypto`; SMS gateway password stored in plaintext OS preferences over unencrypted HTTP; silent fallback to unkeyed ledger/receipt hashes.
5. **Hygiene:** ~356 tracked paths are committed backup trees (48% of the repo), no LICENSE, loose root design docs/scripts, no file logging despite docs claiming `startup.log`, Windows-only default build classifier.

**What's strong:** PBKDF2 (600k iterations, per-user salt, constant-time compare, lockout); balanced double-entry posting with HMAC ledger hash chain; BigDecimal money handling; integrity-checked restores and auto-snapshots; transactional receipt saves; tests isolated from the live DB; checksum-gated updater design (just disconnected from CI); audit events and session auto-lock.

**Recommended next move (P0):** fix the updater checksum pipeline, add the missing role guards with negative tests, and remove the committed backup dirs from git — details and a P0/P1/P2 plan are in the report. Note I could not compile it here (this VM has JDK 11; the build requires JDK 25 + Maven), so build/runtime claims should be verified on the CI Windows runner.

---

## 9. Status update � fixes applied after the review

The findings below were re-checked against the codebase on 2026-12-11. The current suite runs
**484 tests with 0 failures, 0 errors, and 3 skipped**.

### Resolved

| ID | Resolution |
|----|------------|
| F1 / S1 | `GitHubApiClient.fetchLatestRelease()` now downloads the `checksums.txt` asset and maps its hashes onto the matching release assets before `DownloadManager` verifies them. Existing valid asset digests still win; a missing manifest leaves the release unchanged. Realistic manifest tests were added to `GitHubApiClientTest`. |
| S2 | `RoleGuard` checks added to payroll writes, voucher/LPO/invoice/imprest writes, supplier/procurement/tender/contract writes, bank-reconciliation writes, and bulk imports. `RoleGuardServiceTest` and `RoleGuardAuthenticationTest` cover VIEWER/CLERK denial paths. |
| S5 | `StatusBar` now shows a visible warning when ledger sealing is unavailable, and `AppBootstrap` logs the condition at startup. |
| S4 | The static `CredentialCrypto` salt is documented as a non-secret key-diversity salt; stored credential format is unchanged for backward compatibility. |
| S6 | The SMS gateway password is AES-GCM encrypted via `CredentialCrypto` before being written to OS preferences. Legacy plaintext preferences still load, and `SmsGatewayClientTest` covers both paths. |
| S8 | `DownloadManager.verifyChecksum` normalises the `sha256:` prefix and compares lowercase hashes with `MessageDigest.isEqual` (constant time). |
| S10 | `RoleGuard.requireReceiptCreation()` now delegates to `requireDataEntry()`, so CLERK can create receipts while reversal/reissue remain finance-admin operations. |
| F4 | `DatasourceManager.getActiveConnection()` is deprecated for removal and documented as a compatibility shim; callers pick local or remote explicitly. |
| F7 | `Launcher` already redirects stdout/stderr to `%USERPROFILE%\.hesabudeskpro\logs\startup.log`, so the documented startup log exists without a JUL `FileHandler`. |
| B1 | Linux and macOS JavaFX profiles were added to `pom.xml`, and `README.md` now states that Windows is the only packaged release target. |
| Hygiene | The tracked `.logout-backup-*` tree was removed, `.gitignore` covers backup trees and patch leftovers, and the loose root design documents moved to `docs/design/` with an updated documentation index. |

### Deferred (accepted for a later iteration)

| ID | Reason |
|----|--------|
| F2 / F3 | Refactoring `PersistenceService` and the shared JDBC connection is an architecture change with migration and concurrency risk; it needs its own design and benchmark cycle. |
| S3 | Database/backup encryption at rest needs key-management design and an operator migration story. |
| S7 | Self-service password change and rotation policy are product decisions. |
| S9 | Export actions still lack role guards; exports are treated as read operations for now and should be revisited with an export-audit policy. |
| F5 / F6 | Migration checksum validation and multi-currency support remain open. |
| B2 / B3 / B4 | Dependency trimming, static analysis, and packaging-path documentation remain open. |
| LICENSE | Adding a license requires the repository owner to choose one; MIT was suggested but not applied unilaterally. |
