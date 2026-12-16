# Install HesabuDeskPro

## For school staff

Download the latest Windows installer from the official [HesabuDeskPro Releases page](https://github.com/Thorium234/HesabuDeskPro/releases). Use the file named `HesabuDeskPro_Setup_v...exe`; do not download an installer from an email attachment or an unofficial site.

1. Double-click the installer and follow the on-screen prompts.
2. Launch HesabuDeskPro from the desktop shortcut or Start menu.
3. On the first launch, create the initial Administrator account. Use a unique username and a password of at least 12 characters.
4. The Administrator creates a separate account for each staff member in **User Accounts** and assigns their role.
5. On later launches, sign in with your own account.

The installer includes the Java runtime (JVM). End users do not need to install Java or use a command prompt.

### Optional: OCR for scanned bank statements

Importing a bank statement PDF with a text layer works out of the box. A **scanned (image-only)**
PDF needs the free Tesseract OCR program, which is not bundled with the installer. Install it
once on the computer that imports statements:

```powershell
winget install UB-Mannheim.TesseractOCR
```

Alternatively, download the UB Mannheim Tesseract installer (make sure English language data,
`eng.traineddata`, is included) or copy a portable Tesseract folder to `tools\tesseract` next to
the application folder (`tools\tesseract\tesseract.exe`). To point at a custom location, set the
`TESSERACT_CMD` environment variable to the full path of `tesseract.exe`. After installing,
retry the bank statement import.

The app's built-in updater checks the latest stable release on GitHub. Downloaded installers are checked against the release's SHA-256 digest before installation. If an update check cannot reach GitHub, continue using the current app and try again later.

For step-by-step help and common fixes, open the [offline user guide](docs/web/index.html#user-guide). For installation issues requiring technical support, use the [developer handover guide](docs/web/index.html#developer-guide).

## For developers

See the [Developer Handover](docs/web/index.html#developer-guide) for JDK/Maven setup, build and test commands, CI/release behavior, backups, and diagnostics.

For a local Windows package build, install JDK 25 LTS, Maven 3.9+, and Inno Setup 6, set `JAVA_HOME`, then run:

```powershell
.\build-installer.bat
```

CI is the publishing source of truth: a successful push to `main` creates a versioned release with the installer, portable ZIP, and checksum files.
