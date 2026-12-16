# Build and deploy HesabuDeskPro

The supported desktop target is 64-bit Windows. The GitHub Actions workflow is the recommended release builder because it runs tests, creates the bundled runtime and installer, and publishes versioned release assets.

## Local prerequisites

- JDK 25 LTS with `jlink` and `jpackage`
- Maven 3.9+
- Inno Setup 6
- Windows 10/11 x64
- Tesseract OCR — **optional runtime dependency**, not bundled by the installer. Needed only for
  scanned/image-only bank statement PDFs. Include it in the deployment checklist: install once per
  machine (`winget install UB-Mannheim.TesseractOCR`) or ship a portable copy in
  `tools/tesseract` next to the app. For offline sites, carry the Tesseract installer/portable
  folder with the release media and use the `TESSERACT_CMD` environment variable (or
  `-Dtesseract.cmd=...`) when Tesseract lives in a non-standard path. Ensure `eng.traineddata` is
  present.

Set `JAVA_HOME` to the JDK 25 installation and add `%JAVA_HOME%\bin` to `PATH`.

## Build and validate locally

```powershell
mvn clean test
mvn javafx:run
.\build-installer.bat
```

The script produces a self-contained setup executable and portable ZIP under `target`. Test both on a clean Windows machine without a separately installed JDK before distributing a manually built package.

## Automated publishing

`.github/workflows/installer.yml` runs for pushes and pull requests targeting `main`. It tests the code and creates Windows distribution artifacts. Pull requests do not publish. A successful push to `main` publishes a stable GitHub Release tagged `v1.3.<workflow-run-number>`, containing the installer, portable ZIP, and SHA-256 files.

The app's updater discovers the latest stable release from the GitHub Releases API for [`Thorium234/HesabuDeskPro`](https://github.com/Thorium234/HesabuDeskPro/releases). It follows GitHub's asset redirect to storage, requires the GitHub asset digest, and verifies file size and SHA-256 before the installer can be launched. It then runs the installer silently and closes the app. Inno Setup is configured to restart the new version afterwards as the original user; do not add `skipifsilent` to the `[Run]` section of `installer.iss`, or in-app updates will install without starting the new version.

After pushing, check the repository's **Actions** page for `Run Tests`, `Build Installer`, and `Create Release`. Confirm that all release assets are present before announcing an update.

## Troubleshooting a deployed build

- Startup log: `%USERPROFILE%\.hesabudeskpro\logs\startup.log`.
- Database location: inspect the path logged at startup or shown in Settings; location differs by deployment.
- Missing JavaFX libraries: rebuild from the repository root with Maven and package the generated app image, not the thin JAR alone.
- Update not offered: verify that a newer stable release exists and contains a Windows `.exe` asset with a GitHub SHA-256 digest.
- Update downloads but never starts the new version: check `%USERPROFILE%\.hesabudeskpro\logs\update.log`, confirm Windows permission (UAC) was approved, and confirm the installer was built from an `installer.iss` whose `[Run]` section does **not** contain `skipifsilent`. Older installers install silently without relaunching.
- Before database recovery, stop the app and preserve an unchanged copy of the complete database directory. Do not repair finance records by editing SQLite tables manually.
- Scanned bank statement PDF fails with "Tesseract is not installed": install Tesseract OCR on the workstation (or place it in `tools/tesseract` / set `TESSERACT_CMD`) and retry the import. Text-layer PDFs work without Tesseract.

See the [Developer Handover](docs/web/index.html#developer-guide) for recovery precautions and detailed diagnostic steps.
