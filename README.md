# HesabuDeskPro - Financial Management System

Accounting-first finance and school administration for secondary schools. Features include student registry, fee structures, receipting, double-entry postings, school accounts and funding sources, reports, vouchers, audit history, and authenticated staff accounts.

## Requirements

- JDK 25+
- Maven 3.9+
- JavaFX (resolved via Maven)

Windows is the supported release target: the signed installer and portable ZIP are built for
Windows only. Maven profiles select the correct JavaFX classifier automatically, so
`mvn clean test` and `mvn javafx:run` also work on Linux and macOS for development.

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
