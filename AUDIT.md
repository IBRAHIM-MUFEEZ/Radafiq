# Radafiq application audit

**11 December 2026** · Android app, web app, and the shared Firebase project

The audit started from the current working tree. Product checks used disposable emulator accounts and records. The deployed Firestore rules were retrieved through the authenticated Firebase management API for comparison.

## Android

- **Data privacy.** Limited the statement FileProvider to the PDF cache directory, removed transaction names and IDs from deletion logs, and removed the unused Firebase Analytics SDK. Android cloud backup and device transfer exclude app preferences and databases. Android 13 and later use a blank app preview in Recents. Public lock-screen reminders show generic text.
- **Account changes and backups.** File export, file import, and automatic Drive backup check the Firebase identity before transferring or applying data. Automatic Drive authorization uses the signed-in account's email. Account due amounts must be finite and non-negative.
- **Theme and UI.** Customer payment and history dialogs, the transaction amount editor, and its keypad use the app's theme colors. The Settings profile card, Home balance card, and Customers add button use white with black text in light mode and black with white text in dark mode. The appearance switch reports the selected theme to accessibility services.

## Web

- **Session isolation.** Switching accounts removes old listeners and clears the previous profile, ledger, and history. Late reads, backup downloads, passcode work, and passkey prompts are scoped to the session that started them. App-lock verification completes before protected routes open. Loading failures offer retry and sign-out.
- **Backups.** Imports validate file size, format, version, record IDs, and history before making ledger writes. Restore merges matching records and rolls back completed batches if a later batch fails. Rollback avoids overwriting records that changed concurrently. Imports ask for confirmation before replacing matching ledger values. Backups preserve settlement and transfer history with the Android timestamp format.
- **Ledger integrity.** A partial payment and its history entry commit together. Concurrent payments cannot overpay the same transaction. Settling twice creates one history entry and reverting a settlement keeps the earlier event. Customer deletion keeps records owned by a different customer with the same name, preserves ambiguous legacy records, and removes the selected customer's associated savings and history.
- **Theme and build.** Theme changes set the browser color scheme, preserve the user's choice, and expose the active option to assistive technology. Keyboard users get visible focus on action buttons and links. The shared Firebase initialization module uses environment configuration and no longer requests unused Drive access at sign-in. Removed unused animation files that prevented a clean production build. Updated Firebase, React Router, and the dependency lockfile.

## Firebase and Hosting

- The deployed default Firestore rules matched the checked-in owner-only rules. Local emulator tests verified that the authenticated owner can read and write ledger data and nested history. Signed-out and different-account clients were denied, and attempts to write outside the per-user tree were denied.
- The root Firebase configuration points to the canonical rules and enables loopback Auth and Firestore emulators. Cloud verification was read-only. Production deployment is pending.

## Verification and release boundaries

| Check | Result |
| --- | --- |
| Android debug and test APKs | Built |
| Android unit and instrumentation suites | 4 unit tests and 7 instrumentation tests passed |
| Web production build | Passed |
| Web automated suite with both emulators | 14 tests passed |
| Web browser smoke check | Passed account switching, light/dark theme persistence, and mobile/desktop layout checks |
| npm advisory scan | No known vulnerabilities reported for the current lockfile |

To rerun the Firebase tests, start the emulators from the repository root with `firebase emulators:start --only auth,firestore --project demo-radafiq`. Then run `$env:VITE_RADAFIQ_TEST_EMULATORS='1'; npm test` from `web-app`.

Live Google OAuth, real Drive backup and restore, Google Cloud IAM and App Check configuration, Android release signing, and device-specific rendering remain unverified. The web build still reports large Firebase and 3D JavaScript chunks. The shared debug APK is for testing. Intentional JSON and PDF exports contain ledger information and should be shared only with their intended recipients.
