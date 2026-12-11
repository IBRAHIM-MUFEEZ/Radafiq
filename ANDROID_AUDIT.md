# Radafiq Android audit

December 5, 2026

## Scope

The audit traced Android screens from first launch, Google sign-in, profile setup, and app lock through Home, Accounts, Customers, transactions, payments, EMI, savings, and Settings. It included Firestore reads and writes, backup files and Drive authorization, PDF export, due reminders, and Android packaging. The separate web app shares the Firestore schema.

## Typography and branding

Home, profile setup, unlock, and the Settings fallback use the original Radafiq shield asset. Compose typography now uses the device's default sans-serif family across headings, fields, dialogs, and navigation. Samsung Sans is distributed for Galaxy devices. Exact Samsung Sans rendering needs a Galaxy device with the font selected or a font asset licensed for distribution in the APK. [Compose font reference](https://developer.android.com/reference/kotlin/androidx/compose/ui/text/font/FontFamily) · [Samsung Sans on Galaxy Store](https://galaxystore.samsung.com/detail/com.monotype.android.font.samsungsans?langCd=en)

## Findings and fixes

| Priority | Area | Finding and fix |
| --- | --- | --- |
| High | Sign-in and Drive | Signing in could apply an older Drive backup over the active ledger. Drive restore now runs only from its confirmed Settings action. First-time Google sign-in can show accounts that have yet to authorize Radafiq. The profile form uses Firebase identity for sign-in status and displays save failures. [MainActivity](app/src/main/java/com/radafiq/MainActivity.kt) |
| High | Customer deletion | A name-based cascade could delete another customer's transactions. Explicit IDs determine ownership. Legacy rows with a shared name are retained as unassigned. Related savings and transaction history are removed with the verified owner's records. [FirebaseRepository](app/src/main/java/com/radafiq/data/repository/FirebaseRepository.kt) |
| High | Payments | Account-wide payments wrote settlements one at a time, and a failure could leave the account partly updated. Payment allocation and payment history now commit in one Firestore transaction, with a balance recheck and visible error handling. [FirebaseRepository](app/src/main/java/com/radafiq/data/repository/FirebaseRepository.kt) |
| High | Backup restore | Restore could disable the lock, discard visible snapshot updates, report success before the profile write, and leave new records behind after a failed large import. Device security stays device-local, Firestore snapshots keep updating the UI, and profile and ledger writes share the restore operation. Large imports roll back earlier chunks and report incomplete recovery if another client changed the same records. [FirebaseRepository](app/src/main/java/com/radafiq/data/repository/FirebaseRepository.kt) |
| Medium | Backup integrity | Malformed files were accepted and could change local settings. File and Drive reads now enforce the size limit during download. The importer validates the backup format and IDs, and exports preserve payment history, transfer history, savings account assignments, and partial-payment dates. Cloud and file exports require a fresh server read before writing the backup. [BackupJsonSerializer](app/src/main/java/com/radafiq/data/backup/BackupJsonSerializer.kt) |
| Medium | Transactions | A split with an amount but no destination could save only the valid shares. Split validation now requires valid destinations for funded rows. Split deletion includes settled and filtered-out shares. The calculator preserves a plain decimal after pressing equals and rejects repeated plus signs. [CustomersScreen](app/src/main/java/com/radafiq/ui/CustomersScreen.kt) |
| Medium | EMI | Partial repayments were missing from schedule totals. The schedule uses remaining amounts, refreshes the date from the device clock, shows consistent installment numbers, and scrolls at narrow widths or large text sizes. Split conversion preserves the due date and principal and checks for existing payments. Grouped settlement and due-date changes use a single commit. [DashboardScreen](app/src/main/java/com/radafiq/ui/DashboardScreen.kt) |
| Medium | Savings and payment breakdown | Unassigned savings could be withdrawn against the first catalog bank. Withdrawals now debit the selected balance or the unassigned balance. Paid Breakdown uses dated payment history, shows an unknown date for older entries without one, and avoids counting partial payments twice. [SavingsScreen](app/src/main/java/com/radafiq/ui/SavingsScreen.kt) · [CustomersScreen](app/src/main/java/com/radafiq/ui/CustomersScreen.kt) |
| Medium | Reminders | Older jobs could reveal account information after sign-out or display a negative day count. Scheduled reminders now have an owner, recheck the live account before posting, and run from five days before the due date through the due date. [DueReminderWorker](app/src/main/java/com/radafiq/reminders/DueReminderWorker.kt) |
| Low | Navigation and export | Fully paid accounts remain accessible, account detail waits for its data, and a stale Home filter falls back to All Accounts. PDF filenames support names containing slashes or other filesystem punctuation, and the PDF output stream closes after export. [AccountsScreen](app/src/main/java/com/radafiq/ui/AccountsScreen.kt) · [StatementGenerator](app/src/main/java/com/radafiq/data/backup/StatementGenerator.kt) |

## Verification

### Build and unit tests

The debug app and Android test APKs assembled. Android lint completed with 0 errors and 100 warnings. All four JVM tests passed, including regression checks for repeated plus signs, calculator decimal round-tripping, and the reminder date window. [Lint report](app/build/reports/lint-results-debug.html)

### Android emulator

On a Pixel 5 API 31 emulator, the debug APK opened the signed-out profile setup, displayed the original shield, and returned to onboarding after canceling the Google sign-in confirmation.

### Firestore and backup

All six Android instrumentation tests passed. They checked package identity, backup validation, timestamp and savings-account round-tripping, same-name customer deletion and history cleanup, atomic payment allocation, and recovery from a failed 401-record restore. Firestore tests ran against a local demo instance and used disposable records.

Account payments that would affect more than 200 transactions ask for a smaller payment so every change and its history can commit together.

## Live checks

Google account selection, Drive consent and live Drive transfers, a physical fingerprint sensor, Samsung Sans on a Galaxy device, and scheduled notification delivery need live device verification.
