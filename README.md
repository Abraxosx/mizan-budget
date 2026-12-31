# Mizan

An offline-first personal budgeting app for Android 8 and newer. Free, with no ads or limits, and an account only if you want one. It answers one question first: **how much can I safely spend today?**

## Finding your way

Four tabs around the +, of which each can be any page or tool; Home, Entries, Insights and Tools to begin with. Tools opens every feature and searches the settings too. Home is calm by default; 36 widgets can be added, moved, shrunk, folded away or removed under Edit Home. How the layout was decided is in [UX_AUDIT.md](UX_AUDIT.md), and what went wrong on the way in [ITERATION_LOG.md](ITERATION_LOG.md).

## What it does

- **Ledger:** accounts in any currency, transfers, splits, shared bills, pending entries, receipts, tags, trash, audit log and an integrity check.
- **Categories:** 30 ready ones with over 200 subcategories, such as fuel, leasing, parking and insurance under Car. Pick what fits, rename it, or add your own.
- **Safe to spend** starts from the money that is really in the accounts, less what is due before the next salary, and says how much that is a day until then.
- **Limits:** as an amount or as a percentage of the income, periods that follow your payday, rollover, sinking funds, goals, debts and money lent with partial payments (snowball and avalanche), bills, and comparisons with 50/30/20, zero-based and pay-yourself-first.
- **Shopping lists:** for the bazaar or the supermarket, with prices checked against the money that is left, and one tap to turn them into an expense.
- **Buckets:** divide money across categories and subcategories. Every expense shows which bucket it comes out of, and a short one can be covered from another.
- **Investments:** coins, gold (gram or mithqal, by karat), silver and shares with free live prices, homes and cars, gains and average price, a log of purchases and sales, price alerts, and read-only links to ten kinds of wallets and three exchanges.
- **Reports:** any span from this month to all time or your own dates: month by month with the change, categories, subcategories with their shares, and the exact entries behind every figure, with search, sorting and export.
- **My outings:** a restaurant bill from a photo with quantities, tax, service, tip and discount, checked against its total. Tap who had what, by plate, share, percent or amount; several people can have paid; tags such as No alcohol; the fewest payments, also in parts. Share it live and everybody taps their own dishes on their own phone, end-to-end encrypted.
- **Subscriptions:** ready names, cost in a year, a calendar of renewals, free trials, price increases, pause and resume.
- **Payday:** salary, due bills, installments and savings in one step, with one Undo.
- **Installments and savings circles:** what is paid, what is left, when the next round is due and when the pot is yours, with reminders.
- **Outlook:** the balance and cash flow for up to a year ahead, trends with an estimate, age of money and a loan calculator.
- **Group costs:** trips and shared flats with even, weighted or exact shares, usual shares for a flat, costs in other currencies at a fixed rate, a budget with a warning at 80%, and the fewest payments that settle them.
- **Loyalty and gift cards:** barcodes for the till, points, expiry dates, photos of both sides, and gift cards that count down to zero.
- **IDs Vault:** passports, licenses and other papers behind fingerprint or PIN, encrypted, with reminders before they run out and a password-protected PDF for travel.
- **Receipts:** after a scan, deduct it, sort it yourself or only keep it with its warranty. The search looks into the words on every receipt.
- **Everyday in Iraq:** type 25 and get 25,000, the live market price of 100 dollars from a public channel of your city next to the international rate, a generator bill from amperes and price, and what things cost last time at the bazaar.
- **Checks:** a weekly cash count, alerts when a budget runs low or a price goes up, and a year in review with a picture that shows no amounts.
- **Trying it out:** a demo household with five months of entries that is wiped before your real setup. A weekly recap and a friendly word when spending runs ahead, both optional.
- **Languages:** English and Arabic, with the layout from right to left.
- **Savings:** the total, what was saved each month, which part of the income that is, a goal as a percentage or an amount, and where it leads in 1 and 5 years, with a what-if slider.
- **Family budget:** as many separate families as you like, each an end-to-end encrypted space of its own with roles, contributions, shared budgets and goals. Join with one scan of a QR code; every phone stays in step by itself, and changes made offline wait their turn. Personal data never enters it unless its owner shares it.
- **Getting data in:** Quick Add, one typed or spoken sentence with one or several entries ("50 coffee and 120 gas"), a document scanner for receipts (edges found and straightened, four filters, several pages, Latin and Arabic print), CSV/OFX/QIF import, text shared from other apps, and optional reading of bank notifications or SMS on the phone.
- **Account (optional):** log in with Google, a phone number or an email address. The phone encrypts a copy of everything a minute after each change. After a new login, also on a reinstalled app, all of it comes back by itself, and what a guest wrote before is added to it. **Backup health** shows every way back (login, email, recovery code, password, a second copy in your own Google Drive) and tests it.
- **Getting data out:** Excel, CSV, PDF and an encrypted backup file. Google Drive is optional.
- **Assistant:** can be talked to and answers aloud with the speech services of the phone, draws charts, answers what-if questions and follow-ups, works offline from exact calculations and a built-in help library. It changes anything you ask for, from the note of an entry to a monthly limit: it shows before and after, does it only when you agree, keeps a list and takes it back with one tap. A language model can be downloaded, but it never supplies a figure.

- **Simple mode:** one switch leaves Home, entries, limits and a few tools.
- **Undo history:** every change of the last 180 days, by hand or by a tool, can be taken back.
- **Several phones:** the same account on a phone and a tablet at the same time; both keep what the other changed.
- **Savings plans:** 50/30/20, pay yourself first, zero-based or your own, with a card that compares the plan with the month. Round-ups and what a period leaves over can go to a goal.
- **More tools:** zakat with the nisab of today, gold by karat and mithqal, two futures side by side, expense claims as a PDF, files and voice notes, pocket money with chores, a tile for Wear OS, and a view for the browser in the same Wi-Fi.

There is no live bank connection, on purpose.

## Install

Take the APK from [Releases](../../releases). Most phones need `arm64-v8a`; `universal` runs everywhere.

## Build

Open the folder in Android Studio and press Run, or:

```
./gradlew coreTest                  # calculations, parsers, rules
./gradlew :app:testDebugUnitTest    # database, backup, screens
./gradlew :app:connectedDebugAndroidTest   # needs a phone or emulator
./gradlew :app:assembleRelease
```

Every push to `main` runs all of this on GitHub Actions.

### Release

1. Raise `versionCode` and `versionName` in `app/build.gradle.kts`.
2. On GitHub, open Releases, Draft a new release, type a new tag such as `v1.0.1`, and publish. The build attaches the APKs.

Signing uses four repository secrets: `MIZAN_KEYSTORE_BASE64`, `MIZAN_KEYSTORE_PASSWORD`, `MIZAN_KEY_ALIAS`, `MIZAN_KEY_PASSWORD`. Without them the build signs with a temporary key, and such an APK cannot update an installed one. **Back up the key file.** It cannot be recreated.

## Optional setup

- **Accounts, with Google and phone login,** need a free Supabase project. It takes about ten minutes, once: [`docs/ACCOUNT_SETUP.md`](docs/ACCOUNT_SETUP.md). Until then the page asks for a server.
- **Google Drive backup** needs a free OAuth client. In Google Cloud, enable the Drive API and create an Android client for the package `app.mizan.budget` with your signing key's SHA-1. Until then, the app says that Drive is not set up. Backup files work without it.
- **Family sync** uses the same free Supabase project as the account (`MIZAN_ACCOUNT_URL`, `MIZAN_ACCOUNT_KEY`). Run [`docs/account.sql`](docs/account.sql) and [`docs/family.sql`](docs/family.sql) in its SQL editor, plus [`docs/people.sql`](docs/people.sql) to invite friends by username or email, then turn on **Allow anonymous sign-ins** under Authentication, Sign In / Providers. The server only stores encrypted packets. Without it the family page says what is missing. A free project pauses after a week without use.
- **Crash reports** are off until the user agrees. They hold types of errors, lines of code and names of screens, never data. They go to your own free Supabase project (`docs/diagnostics.sql`), and to Firebase Crashlytics as well if you add `app/google-services.json`. A daily workflow turns them into issues: see [docs/DIAGNOSTICS.md](docs/DIAGNOSTICS.md).

## Good to know

- Receipts are read in Latin and Arabic print with both kinds of digits. Handwriting is not read, and names in Arabic print have a wrong letter now and then.
- Google Play allows `READ_SMS` only after a declaration, and often refuses it. For a Play build, remove that permission; notification reading and sharing still work.
- F-Droid's main repository does not accept ML Kit, Play Services or Firebase, so it would need a separate build without them.
- A forgotten PIN cannot be recovered. A forgotten account password can: by Google, by email or with a recovery code, unless you chose zero-knowledge only. The password of a backup *file* cannot.

## Layout

| Module | Holds |
| --- | --- |
| `core/math` | Money, currencies, dates, budget cycles, recurrence, debt and budget formulas |
| `core/scan` | Finding the paper in a photo, its real shape, scan filters, Eastern Arabic digits |
| `core/parsing` | Amounts, dates, sentences, CSV/OFX/QIF, receipts, bank messages, Excel writer |
| `core/domain` | Models, rules, analytics, assistant |
| `core/data` | Repository contracts and import planning |
| `app` | Room and SQLCipher, security, backup, Android integrations, Compose UI |
| `benchmark` | Baseline profile and start-up and scrolling benchmarks |

The `core` modules use no Android classes, so an iOS or desktop app can share them.

**Money rules:** amounts are whole minor units (`Long`), never floating point. A transfer is two linked entries saved together. Each entry keeps the exchange rate it was saved with.

**Another language:** add `app/src/main/assets/i18n/<code>.json` with the English sentences as keys, list it in `Strings.LANGUAGES`, and add `kb/<code>.md` and `res/values-<code>/strings.xml`. `python3 tools/i18n_keys.py` lists what is missing. Right-to-left layout is automatic.

**Database changes:** raise `MizanDatabase.VERSION`, add a migration to `MIGRATIONS`, and commit the new schema file. A test fails if the migration is missing.

More for developers: [architecture](docs/ARCHITECTURE.md), [privacy policy](docs/PRIVACY.md), [Drive setup](docs/DRIVE_SETUP.md), [Google Play notes](docs/PLAY_STORE.md).

`ITERATION_LOG.md` records what broke while building this and why.
