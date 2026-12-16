# Release and update process

Releases are published automatically by GitHub Actions after a successful push to `main`. The only supported release page is [https://github.com/Thorium234/HesabuDeskPro/releases](https://github.com/Thorium234/HesabuDeskPro/releases).

The workflow:

1. Tests the Java 25 application.
2. Builds the Windows installer and portable ZIP with a bundled runtime.
3. Creates SHA-256 checksum files.
4. Publishes a stable GitHub Release tagged `v1.3.<workflow-run-number>` with all distribution assets.

Pull requests run validation and build artifacts, but do not publish releases. Check **Actions** and then **Releases** in GitHub before announcing a new version.

The in-app updater reads the latest stable release from the current repository. GitHub does not attach SHA-256 digests to release assets, so the updater downloads the release's `checksums.txt` manifest and matches each installer against its published hash. GitHub serves release assets through a redirect to storage, so the updater follows redirects and then checks that the downloaded installer matches both the release asset size and its SHA-256 checksum. A release without a readable `checksums.txt` manifest is rejected rather than downloaded unverified.

The updater then starts the installer silently and closes the app. The installer is responsible for restarting the new version: `installer.iss` runs `{app}\HesabuDeskPro.exe` at the end, including during silent installs, as the original user. Do not add `skipifsilent` to that `[Run]` entry. If the installer cannot start, the app stays open and reports the error instead of exiting. Installer output is logged to `%USERPROFILE%\.hesabudeskpro\logs\update.log`.

A release built before this restart fix can download and install without relaunching. Users on such a build should install one current release manually from the official release page; later in-app updates restart automatically.

If a build fails, fix the failing job before treating the version as released. Do not manually attach an unverified installer or disable checksum checks to work around a failed release.

Local test commands:

```powershell
mvn clean test
mvn javafx:run
```

See the [offline developer handover guide](docs/web/index.html#developer-guide) for recovery, CI, and troubleshooting details.
