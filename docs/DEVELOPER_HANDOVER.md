# HesabuDeskPro Developer Handover

> See the [documentation index](README.md) for the full set of user, support, release, and design documents.

> The offline, browser-based Help Centre in [`web/index.html`](./web/index.html) is the current handover guide. Its Developer Handover section is bundled with the application and opens locally from the sidebar.

This document is for the person responsible for maintaining and supporting the application. The installed system is a Java desktop application; normal school staff do not need a JDK, Maven, or source-code access.

## System overview

- **Application:** Java 25 LTS, JavaFX 21, Maven.
- **Database:** local SQLite database. Schema updates are versioned Java migrations.
- **Entry points:** `com.schaccs.MainApp` is a plain Java launcher for IDE/debugger classpath runs. `com.schaccs.Launcher` configures startup logging and starts JavaFX. The Maven JavaFX plugin and packaged Windows application use the configured launcher.
- **Main source:** `src/main/java/com/schaccs`.
- **Automated tests:** `src/test/java`.
- **CI:** `.github/workflows/installer.yml` tests and packages Windows distributions on pushes to `main` and pull requests.
- **Release/update source:** [`Thorium234/HesabuDeskPro` GitHub Releases](https://github.com/Thorium234/HesabuDeskPro/releases). No other repository or download page is supported.

The repository root is the single project source tree.

## Build and run from source

Install JDK 25 (including `jpackage`) and Maven 3.9 or later. On Windows, ensure `JAVA_HOME` points to the JDK and its `bin` directory is on `PATH`.

From the repository root:

```powershell
java -version
mvn -version
mvn clean test
mvn javafx:run
```

In VS Code, open the repository root containing `pom.xml`, allow the Java extension to import Maven dependencies, then run `com.schaccs.MainApp`. If JavaFX runtime components appear missing, check that the correct root is open, Maven import finished, and the Java extension launch configuration includes Maven dependencies. Do not launch the JavaFX `Application` subclass directly with a bare `java` command.

To package without running tests:

```powershell
mvn package -DskipTests
```

To build the Windows setup wizard and portable package, use the repository's workflow or follow `DEPLOYMENT.md`. Packaging requires Windows, JDK `jlink`/`jpackage`, and Inno Setup 6.

## CI and release process

Every push to `main` runs tests and builds Windows installer/portable artifacts. After a successful build, CI creates a stable GitHub Release tagged `v1.3.<run-number>` and uploads the installer, portable ZIP, and checksum files. Pull requests run tests and build artifacts but do not publish a release.

The updater reads the latest stable release from:

```text
https://api.github.com/repos/Thorium234/HesabuDeskPro/releases/latest
```

Newly uploaded GitHub assets must expose a SHA-256 digest. The updater verifies both the expected asset size and digest before presenting the installer for launch. If a release has no installer or digest, update installation should fail closed.

Check **Actions** in GitHub after a push. Confirm the `Run Tests`, `Build Installer`, and `Create Release` jobs succeeded and that the release contains the `.exe`, portable `.zip`, and checksums. If a rerun tries to publish a tag that already exists, create a new workflow run from a new commit or deliberately revise the versioning scheme; do not overwrite a release that users may already have downloaded.

## Data, backup, and recovery

The database directory is selected by `Database.resolveDataDirectory()` and logged at startup (on Windows it is under the user's roaming application data for HesabuDeskPro). Verify the actual path on the target machine before backing up.

Before any recovery or migration work:

1. Close HesabuDeskPro on all sessions using that database.
2. Copy the complete database directory to a restricted backup location.
3. Preserve the original copy unchanged.
4. Record the app version and migration version from the logs/settings.
5. Test recovery using a copy, never the only live database.

Do not delete the database to fix a startup issue. Do not edit financial tables directly in SQLite. Use the supported application workflow or a reviewed migration.

## First-line diagnostics

### Application does not start

1. Record the exact dialog or console error.
2. Check the user's application startup log under `~/.hesabudeskpro/logs/startup.log` (Windows expands `~` to the user profile directory).
3. Confirm the installed distribution is complete and has not been quarantined by endpoint security.
4. Confirm the database path exists and is writable.
5. Reproduce from source using JDK 25, `mvn clean test`, and `mvn javafx:run`.
6. Preserve logs and a database backup before investigating further.

### "JavaFX runtime components are missing"

- Open the repository root with `pom.xml`, not the nested duplicate folder or a single source file.
- Wait for Java extensions to finish Maven dependency import.
- Launch `com.schaccs.MainApp`, which delegates to the JavaFX application class, or use `mvn javafx:run`.
- Do not use a raw `java com.schaccs.MainApplication` classpath that omits JavaFX runtime dependencies.

### Tests fail or CI is red

- Read the first failing test and its exception in the Maven output or `target/surefire-reports`.
- Re-run only the failing test while diagnosing, then run `mvn clean test` before merging.
- Do not weaken role checks or financial assertions just to make a test pass.
- Check the GitHub Actions job log for the exact failed workflow step.

### Update check/download fails

- Confirm the repository has a published, non-draft, non-prerelease latest release.
- Confirm release assets include the Windows `.exe` and GitHub reports a SHA-256 digest.
- Confirm the computer can reach `api.github.com`, `github.com`, and GitHub's release asset storage host.
- Check the release tag version is greater than the installed app version.
- GitHub redirects release downloads with HTTP 302. The updater follows redirects with Java's modern `HttpClient` and `Redirect.NORMAL`, then verifies size and SHA-256. Do not add an `Authorization` header to the asset request; it is not needed and can break storage-signed redirects.
- Do not bypass checksum verification or ask users to run an unverified installer.

### Update downloads/installs but the new version does not start

- Check `%USERPROFILE%\.hesabudeskpro\logs\update.log` for the installer command and any setup output.
- Confirm the Windows permission (UAC) prompt was approved. A declined prompt aborts a silent install.
- Confirm `installer.iss` has no `skipifsilent` flag in `[Run]`. The updater runs the installer with `/SILENT`, so that flag would install the files but skip relaunching the app. The `[Run]` entry also uses `runasoriginaluser` so the restarted app is not elevated.
- `InstallerLauncher` keeps the current window open for three seconds to catch an immediate installer failure; otherwise it closes the app and the installer restarts the new version. `UpdatePackagingTest` guards this packaging contract.
- A release built before the restart fix will install silently without relaunching. Install one current release manually, then retry in-app updates.

### Sign-in/account problems

- Authentication records are local to the app database and use salted PBKDF2 hashes.
- The first account is the initial Administrator; subsequent accounts are managed through the app's User Accounts screen.
- Do not reset accounts by inserting plaintext passwords or bypassing `RoleGuard`.
- Preserve a backup before diagnosing account database corruption.

## Architecture map

- `MainApp` / `MainApplication`: Java launcher and JavaFX startup/authentication gate.
- `service/auth` and `repository/auth`: password hashing, authentication, and local accounts.
- `repository/migration`: versioned schema migrations. Add new schema changes as a migration and cover upgrade paths with tests.
- `service/` and `accounting/`: business operations and double-entry behavior.
- `repository/` and `store/`: SQLite persistence and in-memory observable stores.
- `ui/`: JavaFX screens, including Help, school accounts, student registry, reports, audit, and vouchers.
- `update/`: GitHub Release discovery, checksum-verified installer download, and launch.

### School accounts and sources of funds (schema V35)

Migration `MigrationV35SchoolAccountsAndFundSources` adds the funding-source register and links it to the chart of accounts:

- New `fund_sources` table: `id`, `code`, `name`, `description`, `active`.
- New `accounts.fund_source_id` column linking each account to a funding source.
- New `accounts.account_type` column storing the explicit `AccountType`, so renamed accounts keep their accounting classification.
- Default sources seeded with stable ids: `CAP` (Government Capitation), `FUND` (Fund Raising), and `DONOR` (Donors and Grants).
- Missing standard `AccountType` rows are inserted for older databases, including `BANK_OPERATIONS`, `GOVT_CAPITATION_OPERATIONS`, `FUND_RAISING_INCOME`, `DONATIONS_INCOME`, and `OPERATIONS_EXPENSE`.

Persistence loads and saves `fund_sources` before `accounts` so the foreign link is available. The UI is `ui/accounts/SchoolAccountsView`, backed by `service/finance/SchoolAccountService`; it is registered as **School Accounts** in the sidebar. All account and funding-source mutations require the Bursar, Principal, or Administrator role.

The student registry form no longer exposes a course-code field. The legacy `course_code` column is retained so existing databases upgrade without data loss; new student records simply leave it blank.

## Safe maintenance checklist

- Work only in the repository root.
- Keep customer data, database files, secrets, and real credentials out of Git.
- Add or update focused tests for behavior changes.
- Run `mvn clean test` and review `git diff --check`.
- For releases, confirm the `main` push workflow and published GitHub Release assets.
- Back up production data before installing a new build.
