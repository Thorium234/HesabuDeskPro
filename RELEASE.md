# Release and update process

Releases are published automatically by GitHub Actions after a successful push to `main`. The only supported release page is [https://github.com/Thorium234/HesabuDeskPro/releases](https://github.com/Thorium234/HesabuDeskPro/releases).

The workflow:

1. Tests the Java 25 application.
2. Builds the Windows installer and portable ZIP with a bundled runtime.
3. Creates SHA-256 checksum files.
4. Publishes a stable GitHub Release tagged `v1.3.<workflow-run-number>` with all distribution assets.

Pull requests run validation and build artifacts, but do not publish releases. Check **Actions** and then **Releases** in GitHub before announcing a new version.

The in-app updater reads the latest stable release from the current repository. GitHub serves release assets through a redirect to storage, so the updater follows redirects and then checks that the downloaded installer matches both the release asset size and GitHub's SHA-256 digest.

If a build fails, fix the failing job before treating the version as released. Do not manually attach an unverified installer or disable checksum checks to work around a failed release.

Local test commands:

```powershell
mvn clean test
mvn javafx:run
```

See the [offline developer handover guide](docs/web/index.html#developer-guide) for recovery, CI, and troubleshooting details.
