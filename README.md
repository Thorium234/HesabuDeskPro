# HesabuDeskPro - Financial Management System

Accounting-first finance and school administration for secondary schools. Features include student registry, fee structures, receipting, double-entry postings, school accounts and funding sources, reports, vouchers, audit history, and authenticated staff accounts.

## Requirements

### Prerequisites

| Component | Needed by | Notes |
|-----------|-----------|-------|
| **JDK 25** (Temurin recommended) | Developers and source builds | The Windows installer bundles its own Java runtime, so end users do **not** install Java. |
| **Maven 3.9+** | Developers and source builds | Resolves JavaFX 21 and all other dependencies. |
| **Tesseract OCR** (optional) | Scanned/image-only bank statement PDFs | External binary, **not bundled**. Only needed when importing a bank statement PDF that has no text layer. |

Windows is the supported release target: the signed installer and portable ZIP are built for
Windows only. Maven profiles select the correct JavaFX classifier automatically, so
`mvn clean test` and `mvn javafx:run` also work on Linux and macOS for development.

### Optional: Tesseract OCR for scanned bank statements

Bank statement PDFs with a text layer are read directly with PDFBox. Scanned (image-only) PDFs
are rendered and passed to the external Tesseract OCR program, which must be installed once:

- **Windows:** `winget install UB-Mannheim.TesseractOCR` (or download the installer from the
  UB Mannheim Tesseract project). Ensure the English language data `eng.traineddata` is installed.
- **Linux:** `sudo apt install tesseract-ocr`
- **macOS:** `brew install tesseract`

How the app locates Tesseract (first match wins):

1. `TESSERACT_CMD` environment variable pointing to the executable.
2. `tesseract.cmd` Java system property (`-Dtesseract.cmd=...`).
3. A portable `tools/tesseract` folder next to the project/app (`tools/tesseract/tesseract.exe`).
4. Default Windows install folders (`C:\Program Files\Tesseract-OCR`, `C:\Program Files (x86)\Tesseract-OCR`).
5. `tesseract` on the system `PATH`.

If Tesseract is missing the import fails with an actionable message; install it once and retry
the import, or download the text version of the statement from the bank.

## Run from source

```bash
mvn clean test
mvn javafx:run
```

## First launch and sign-in

On the first launch, create the required administrator account with a username and a password of at least 12 characters. Later launches require that account's credentials before the application opens. After signing in, the administrator can open **User Accounts** in the sidebar to create accounts and assign roles such as Bursar, Clerk, Principal, or Viewer. Passwords are stored as salted PBKDF2 hashes; there is no default password.

## Student import

You can bulk import students from the **Students** module using either:

- `.csv`
- `.xlsx`

Recommended columns:

```text
Admission Number, Full Name, Gender, Form Class, Stream, Boarding Status,
Parent Name, Guardian Key, Phone, UPI, Academic Year, Year Of Admission, Student Status
```

Column names are matched flexibly, so common variants like `Adm No`, `Name`, `Class`, and `Boarding` also work.

You can also download a ready-made import template from the **Students** module.

## Exporting

The app can export students and report outputs to:

- `.csv`
- `.xlsx`

Supported export points include student registry, fee balances, defaulters, daily collection, votehead summary, ageing, trial balance, statements, and receipts.

## Documentation

- [Documentation index](docs/README.md)
- [Offline user guide and troubleshooting](docs/web/index.html#user-guide)
- [Offline developer handover, build, release, and recovery](docs/web/index.html#developer-guide)
- [Installation](INSTALLATION.md)
- [Deployment and packaging](DEPLOYMENT.md)
- [Latest releases and change notes](https://github.com/Thorium234/HesabuDeskPro/releases)

## Main areas

| Module | Description |
|--------|-------------|
| **Students** | Registry, imports, clean-data review, transitions, and balances |
| **Fees and receipting** | Fee structures, payment capture, allocation, and receipt reprints |
| **School accounts** | Bank and income accounts receiving government capitation, plus sources of funds (capitation, fund raising, donors) |
| **Finance** | Payment vouchers, commitments, budgeting, reconciliation, and payroll |
| **Reports and audit** | Cashbook, trial balance, financial statements, exports, and audit history |
| **Administration** | User accounts, school settings, updates, and recovery settings |

Financial statements and fee structures depend on the school's configured data. Confirm the selected academic year, report period, and filters before using an exported report. The README intentionally does not publish school bank account details or student data.
