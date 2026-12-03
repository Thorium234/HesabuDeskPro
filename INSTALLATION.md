# HesabuDeskPro v1.0.1

**Vendor:** Thor Technologies

---

## For End Users: Installing HesabuDeskPro

### System Requirements

- Windows 10 or later (64-bit)
- 1 GB free disk space
- 4 GB RAM

### How to Install

1. Get the file `HesabuDeskPro-Setup-1.0.1.exe` from the developer.
2. **Double-click** it to launch the installer.
3. Read the License Agreement and check **"I accept"**, then click **Install**.
4. Choose where to install (or leave the default).
5. Wait for the progress bar to finish.
6. Click **Finish** â€” HesabuDeskPro is ready.

That's it. No Java, no other dependencies needed.

On the first launch, create the required administrator account. The application requires this account before opening and asks you to sign in on later launches.

### How to Launch

- **Desktop shortcut:** Double-click the **HesabuDeskPro** icon.
- **Start Menu:** Find **HesabuDeskPro** under **Thor Technologies**.

### How to Uninstall

Open **Settings > Apps > Installed apps**, search for **HesabuDeskPro**, click **Uninstall**.

---

## For Developers: How to Build the Installer

You only need to run **one script**. It produces a single `.exe` file you can share.

### Prerequisites

| Tool | Where to get it |
|------|----------------|
| **JDK 25 LTS+** | https://adoptium.net â€” install and set `JAVA_HOME` |
| **Maven 3.9+** | https://maven.apache.org/download.cgi â€” add `bin/` to PATH |
| **Inno Setup 6** | `winget install JRSoftware.InnoSetup` â€” or https://jrsoftware.org/isdl.php |

Verify they are installed:

```
java -version
mvn -version
"C:\Program Files (x86)\Inno Setup 6\ISCC.exe" /?
```

### Build the installer

From the project root folder, run:

```
build-installer.bat
```

The script runs **8 stages**:

1. **Verify** environment (JDK, Maven, Inno Setup)
2. **Test** â€” full unit test suite
3. **Package** â€” compile and produce `hesabudeskpro-1.0.13.jar` with dependencies
4. **jlink** â€” create a custom JVM runtime (fixes "Failed to launch JVM")
5. **Assemble input** â€” JARs + extracted JavaFX native DLLs
6. **App image** â€” `jpackage --type app-image` produces the self-contained `HesabuDeskPro\` folder
7. **Setup wizard** â€” Inno Setup wraps the app image into `HesabuDeskPro_Setup_v1.0.13.exe`
   (classic wizard: EULA â†’ folder picker â†’ progress â†’ Completed Setup screen with a
   checked **Launch HesabuDeskPro** box)
8. **Checksums** â€” SHA-256 of EXE and portable ZIP

### Output

| File | Path | Purpose |
|------|------|---------|
| `HesabuDeskPro_Setup_v1.0.13.exe` | `target\installer-output\` | **Shareable native installer** |
| `HesabuDeskPro-Portable-1.0.13.zip` | `target\dist\` | Portable package (no install) |

Silent deployment: `HesabuDeskPro_Setup_v1.0.13.exe /VERYSILENT /NORESTART`

### What the installer includes

- Desktop shortcut named **HesabuDeskPro**
- Start Menu entry under **Thor Technologies**
- Appears in **Installed Apps** as **HesabuDeskPro** with the app icon
- Custom **splash screen** on launch
- Desktop and taskbar **icon**
- Full **uninstall** support via Add/Remove Programs
- Bundled Java runtime â€” no separate Java install needed

---

**Thor Technologies**
