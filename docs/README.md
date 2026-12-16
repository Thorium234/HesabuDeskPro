# HesabuDeskPro Documentation Index

This index keeps the manual, support, release, and design documents in one place. Start with the document that matches your role.

## 1. Start here

| Document | Audience | Purpose |
|---|---|---|
| [README](../README.md) | Everyone | Project overview, requirements, run commands, and module map. |
| [User Guide](USER_GUIDE.md) | School staff | Printable guide to daily tasks, school accounts, backups, and troubleshooting. |
| [Offline Help Centre](web/index.html) | School staff and support | Bundled manual that opens from the application sidebar and works offline. |

## 2. Installation, release, and support

| Document | Audience | Purpose |
|---|---|---|
| [Installation](../INSTALLATION.md) | School staff | Install the Windows build and sign in for the first time. |
| [Deployment](../DEPLOYMENT.md) | Maintainer | Build and package the Windows installer and portable distribution. |
| [Release process](../RELEASE.md) | Maintainer | CI release flow, versioning, and update assets. |
| [Portable build guide](../PORTABLE.md) | Maintainer | Produce the portable ZIP and setup wizard artifacts. |
| [Developer Handover](DEVELOPER_HANDOVER.md) | Maintainer and support | Architecture, schema migrations, backup, recovery, and first-line diagnostics. |

The only supported release source is <https://github.com/Thorium234/HesabuDeskPro/releases>. Do not publish or install builds from any other location.

## 3. Accounting and product specifications

| Document | Audience | Purpose |
|---|---|---|
| [School Accounting Advancement Specification](HesabuDeskPro_School_Accounting_Advancement_Spec.md) | Developer and reviewers | Requirements, acceptance criteria, and the implementation-status appendix. |
| [Feature implementation guide](design/v2-developer-guide.md) | Developer | Architectural rules for incremental feature work. |
| [Payroll specification](design/payroll-use-cases.md) | Developer and payroll reviewer | Kenyan statutory payroll rules and module requirements. |
| [Use cases and edge cases](design/operational-use-cases.md) | Product and QA | Real-world bursar, parent, audit, and reconciliation scenarios. |
| [Cashbook and reconciliation design](design/v2-cashbook-reconciliation.md) | Developer | Cashbook and bank-reconciliation design notes. |
| [Fee lifecycle design](design/fee-lifecycle-design.md) | Developer | Calendar-driven fee logic, imports, and course-completion notes. |
| [Code review](../HesabuDeskPro-CodeReview.md) | Maintainer | Historical static review of the V1.3 codebase. |

## 4. Current schema and feature notes

- Runtime prerequisites: the Windows installer bundles the JVM (end users need no Java; the portable ZIP includes the runtime). Developers need JDK 25 (Temurin recommended) and Maven 3.9+; Inno Setup 6 is needed for installer builds. Tesseract OCR is an optional external dependency, needed only for scanned/image-only bank statement PDFs; install it with `winget install UB-Mannheim.TesseractOCR` (Windows), `apt install tesseract-ocr` (Linux) or `brew install tesseract` (macOS), or place a portable copy in `tools/tesseract` / set `TESSERACT_CMD`. The offline web manual (`docs/web/index.html`) documents the same prerequisites in section 2.1.1, a Bank Reconciliation chapter (7.1/7.1.1) and OCR troubleshooting. See [README](../README.md), [Installation](../INSTALLATION.md) and the [User Guide](USER_GUIDE.md).

- The latest schema migration is **V35** (`MigrationV35SchoolAccountsAndFundSources`). It adds the `fund_sources` register, `accounts.fund_source_id`, and `accounts.account_type`, and seeds Government Capitation, Fund Raising, and Donors and Grants.
- School accounts are managed from the **School Accounts** sidebar item. The screen has two tabs: **Bank & Income Accounts** and **Sources of Funds**.
- The student registry form no longer shows a course-code field. The legacy `course_code` database column is retained only so older databases upgrade without data loss.
- Schema changes must always ship as a versioned migration plus an upgrade test. Front-end-only changes are not an acceptable substitute.

## 5. Keeping documentation current

When a feature changes, update the user-facing task in [USER_GUIDE.md](USER_GUIDE.md) and [web/index.html](web/index.html), then update the technical notes in [DEVELOPER_HANDOVER.md](DEVELOPER_HANDOVER.md) and the status appendix in the [advancement specification](HesabuDeskPro_School_Accounting_Advancement_Spec.md). Add new documents to this index.
