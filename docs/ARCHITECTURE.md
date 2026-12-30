# Mizan for developers

## Modules

```
core/math      money, currencies, dates, budget periods, formulas
   ^
core/scan      paper edges, perspective, scan filters, Eastern Arabic digits
core/parsing   amounts, dates, sentences, bank messages, receipts, CSV/OFX/QIF, Excel
core/domain    models, analytics, safe to spend, rules, assistant
   ^
core/data      repository interfaces, import planning
   ^
app            Room + SQLCipher, security, backup, Android features, Compose screens
benchmark      baseline profile, start-up and scrolling tests
```

An arrow means "is used by". The `core` modules are Kotlin Multiplatform with only the JVM target switched on. They contain no Android classes. Keep it that way.

Inside `app`:

| Package | Holds |
| --- | --- |
| `data` | Entities, DAOs, the repositories, `FinanceStore`, `SettingsStore`, `ReceiptVault` |
| `security` | Keystore encryption, database key, PIN hash |
| `backup` | `.bak` files, safety copies, Drive, exports |
| `platform` | Notifications and SMS, background work, widget, tile, network, private log and crash reports |
| `family` | Keys, signatures, invitations, QR codes, the sync service |
| `ai` | `ReceiptReader` (ML Kit, Tesseract and the digit network), voice, optional language model |
| `scan` | `ReceiptScannerManager`, `ScanActivity` with the camera and the review page. Google's document scanner first, CameraX when it is missing or not wanted |
| `ui/look`, `data/Looks.kt` | Appearance, theme gallery and studio, colour picker, own colours of accounts and categories. The themes themselves are plain Kotlin in `core/theme` |
| `ui`, `ui/screens` | Theme, components, charts, navigation, one or more screens per file |

`MizanApp.kt` connects everything with Koin.

## Data flow

1. A screen calls its view model. The view model calls a repository.
2. The repository checks the input and writes it in one Room transaction.
3. Room tells its flows that a table changed.
4. `FinanceStore` combines ledger, plans, rates and settings into one `FinanceState`. All figures come from this one object, so two screens cannot disagree.
5. Screens draw `FinanceState`. They do not calculate money.

Problems that the user can fix are thrown as `LedgerException` or `BackupException` with an English sentence. `MizanViewModel` shows it translated.

Bank alerts, shared text, voice and receipts never write entries. They fill in Quick Add, and the user saves. Statement import shows a preview first.

All app requests go through `SecureHttp` (HTTPS, TLS 1.3). Do not open a connection in any other way.

## Family space

The family is a list of small signed events (`FamilyEvent`). `FamilyReducer` replays them with the rules in `FamilyRules` and gives the same result on every phone, in any order. An event that breaks a role is ignored everywhere, so a changed app gains nothing.

- `FamilyPrivacy.share` is the only function that turns a personal entry into family fields. `FamilyOp` lists the fields each event may carry. Anything else is refused.
- `FamilyPrivacy.audience` decides who gets the key: all, the adults, or the adults and one child.
- `FamilyCrypto` seals each event with AES-256-GCM and signs it with Ed25519. A member's id is the hash of the signing key. Family keys are handed over with X25519.
- Removing or demoting a member makes new keys. Roles follow the member's own event counter, so backdating does not help.
- Joining: `FamilyLink` is a short link (`mizan://family/join`) with the family id, a token, a key and an end date. The owner's `INVITE` event names the role, the server keeps a hash of the token and the family keys locked with the key in the link. Whoever brings the token gets the locked keys, writes `HELLO` with a proof of the key, and is a member on every phone. The owner's phone need not be on.
- Transport: `FamilyServer` talks to the Supabase project of the build with an anonymous sign-in. The rules in `docs/family.sql` repeat the roles; `tools/family-rules` runs them in a real Postgres, and `FamilyTest` against a real Supabase. Packets are numbered per family without gaps, so a phone asks for "everything after n".
- `FamilySync` pushes at once, listens for new packets over a web socket while the app is in front, and `FamilyWorker` does the same with WorkManager in the background. `family_events.sent` is the queue.
- Conflicts: every event has an id, a Lamport clock and a time. The later one wins, the same on every phone; a deletion is an event too and stays.
- The tables `family_*` are worked out from `family_events` and can be rebuilt.

## Investments

- A holding belongs to an account and never writes to the ledger. `Wealth.value` turns quantities and prices into what each account is worth; `FinanceStore` adds that to the balance.
- `booked` is the part of the account's own entries that paid for a holding. It is subtracted, so a purchase from the bank does not count twice.
- `asset_days` keeps one figure a day for every account. Curves and the net worth history use it for the past.
- `AssetPrices.kt` holds all outside services behind the interface `Web`, so tests answer in their place. Prices are parsed as decimals into whole numbers.

## Account

- Optional, in `account/`. `AccountKeys` stretches the password once and derives two unrelated values: one logs in, the other encrypts the copies and never leaves the phone.
- `AccountService` speaks to the sign-in and storage of a Supabase project prepared with `docs/account.sql`. `AccountRepository` holds the session, sealed with a Keystore key.
- Google login opens the browser with PKCE and comes back to `mizan://login`. Google gives no secret to encrypt with, so a backup password is asked for once.
- Phone login uses the codes of Supabase, but its SMS hook (`mizan_send_code`) hands them to a Telegram bot. The database asks Telegram for messages only while a code waits.
- A copy is a normal encrypted backup. Loading an older copy replaces the ledger after a safety copy. After a login `welcomeBack()` runs by itself: an empty phone gets the newest copy, and `Merger` adds what a guest wrote before. `Merger.LINKS` has to name every column that points at another row; a test compares it with the schema. The file name says which key opens it, so a password changed on another phone is noticed.
- The key of the copies is random (`newKey`) and never leaves the phone in the open. `keys/<key id>-<time>.json` (`KeySlot`) holds it sealed with AES-256-GCM (`KeyWrap`, Tink) up to three times: **password** (with what `AccountKeys` makes of it), **email** (with a random secret in `mizan.recovery` on the server) and **recovery** (with a code on paper). Any one opens the same key, so a new password only seals it again and no copy has to be sent anew. A slot goes up before the first copy does, and a changed one goes up before the old one is deleted.
- `docs/recovery.sql` hands the secret out only if the session proves `oauth`, `otp`, `magiclink` or `recovery` within the last 15 minutes (`amr` of the token). A password login or an old session gets `verify_first`. This is escrow: the operator of the server could open copies that have an email slot. `zeroKnowledge(true)` removes the slot and the secret. Accounts from before 2.3 used what the password gives as the key itself (`random` = false); they get an email slot only when the person asks for it.
- `sendReset` asks for the email with a PKCE challenge, so the link works only on the phone that asked. It returns to `mizan://login` (allowed since the Google login); `mizan://auth/...` is accepted as well. `finishReset` seals the key with the new password first and changes the login second.
- `mirror` puts a whole copy with photos and its slots into the person's own Drive (`drive.appdata`), at most every six hours, three of them. `fromMirror` loads it. An empty account looks there by itself if the permission is still given.
- `drill` loads the newest copy and really opens it, and asks the server which slots are there.
- A password is tried in every way a version ever used it (`keysFor`), first against the names of the copies and then against the newest file itself. If nothing opens, `reason` says why: wrong password, a key that only another phone had, a newer format, or a damaged file.
- `startFresh` copies the old files to `old/` on the server before it deletes the originals. `openOld` adds them back once the password turns up. Skipping changes nothing in the account.
- A ledger without accounts and entries is never uploaded over a copy that has some; the copy is loaded instead.
- Two phones: `LedgerSync` merges three states: what both had at the last meeting (`MetCopies`), what is here, and what is in the account. A row changed on one side wins, a row changed on both sides goes to the newer change, and `updatedAt` decides. `AccountRepository.meet()` does that before every copy, so a copy never replaces what another phone wrote. An empty phone has no last meeting and can therefore never win.
- `KeyKeeper` keeps a random key in Google Block Store for people without a password. Where that does not exist, nothing pretends to be saved.
- `AccountTest` runs against a stand-in, and in CI also against a real Supabase server.

## Shared bills

- `core/math` `BillMath` divides a bill: lines by `SplitMode`, extras in proportion, largest remainder, hand-set shares, rounding. The parts always add up to the bill.
- `SharedSheet` turns a bill or group into fields, each with a Lamport clock; the later one wins. `ShareRepository` sends changed fields as encrypted packets through the tables of `docs/family.sql`. One invitation seats up to 50 people (`uses`). `PeopleRepository` sends invitations by username or email (`docs/people.sql`), sealed with X25519 for the receiver.
- What belongs to one phone only (ledger entries, account ids) is never a field.

## Documents

- `IdVault` seals each document and picture with the key in `vault.keys`, which travels only inside encrypted copies. `LockedPdf` writes the travel pack (PDF 2.0, AES-256, revision 6).

## Links, the journal, and small helpers

- A tool that moves money calls `ledger.saveLinked(draft, kind, ref)`. The entry and its row in `entry_links` are written together, and `followLinks` moves the other side (installment, debt, invoice, IOU, goal) when the entry is deleted, restored or changed.
- `Journal` writes the undo history. Temporary triggers of SQLite note every row before and after, whoever changed it; what happens within a second becomes one step. A new table that a person can change belongs into `Journal.NAMES`.
- `core/domain/Helpers.kt` and `Kids.kt` hold the pure rules: the line under the hero, the trial of a rule, the card envelope, averages of bills, unused subscriptions, price trails, sweeps, scenarios, chores and simple mode. `core/math` has zakat, the Hijri calendar, plans and metals.
- `DesktopServer` serves one page from `assets/desktop`. Browsers offer no cipher without HTTPS, so the page brings SHA-256 and ChaCha20-Poly1305 of its own; the phone uses Tink.

## Money rules

- An amount is a `Long` in the smallest unit: cents for USD, whole dinars for IQD. Never use `Float` or `Double` for money.
- Calculate with `MoneyMath`. It stops on overflow instead of giving a wrong number. Percentages are basis points: 2,000 is 20%.
- An exchange rate is a `Long`: the rate times 1,000,000,000. Convert only with `Fx.convert`.
- Each entry keeps the rate it was saved with, and its value in the main currency.
- Money out is negative in `Transaction`. In `EntryDraft` amounts are positive and the type sets the sign.
- A transfer is two rows with the same `transferGroup`. They are saved, changed and deleted together.
- Split parts must add up to the total. Divide with `MoneyMath.splitEvenly` or `splitByWeights`, so that no unit gets lost.
- Store both the calendar date and the UTC time. Reports use the date.

## Add a language

1. Copy `app/src/main/assets/i18n/en.json` to `<code>.json`. Translate the values, not the keys. Keep `%1`, `%2`.
2. Add the code and name to `Strings.LANGUAGES` in `ui/Formatter.kt`.
3. Translate `assets/kb/en.md` as `kb/<code>.md`, and `res/values/strings.xml` in `res/values-<code>/`.
4. Add the code to `res/xml/locales_config.xml`.
5. For voice and bank messages, add words to `Lexicon` and `BankAlertParser` in `core/parsing/FreeText.kt`. For questions to the assistant, add words in `Copilot.kt`. Add tests.
6. Run `python3 tools/i18n_keys.py --check`.

Right-to-left layout is automatic. In Compose use `start` and `end`, never `left` and `right`.

After any new English sentence, run `python3 tools/i18n_keys.py` and commit `en.json`. CI checks it.

## Add a screen

1. Write a `@Composable` in `ui/screens`, with `Screen` and `ScreenList` from `Components.kt`. Write text as `t("English sentence")`.
2. If it needs new actions, add them to a view model that extends `MizanViewModel`. Register a new view model in `appModule` in `MizanApp.kt`.
3. Add `composable("name") { ... }` to `Graph` in `ui/Navigation.kt`.
4. Add a way in, for example a `NavRow` in `SettingsScreen`.
5. To open it from a notification, add the name to `MainActivity.ROUTES`.
6. Add it to `ScreensTest` and to `tools/device_tour.py`.

## Add a currency

1. Add a line to `Currencies.all` in `core/math/Currency.kt`: code, symbol, number of decimals, name.
2. Add its symbol and words to `Lexicon.currencyWords`, so that sentences and bank messages understand it.
3. Rates arrive by themselves if the provider lists the code. Otherwise users type their own.

Never change the decimals of a currency that people already use. Saved amounts would change their value.

## Add a database column

1. Add the field to the entity in `data/Entities.kt`. Give it a default in the database, and make it nullable or `NOT NULL DEFAULT`:

   ```kotlin
   @ColumnInfo(defaultValue = "0") val reviewed: Boolean = false,
   ```

2. Add it to the model in `core/domain/Models.kt` and to both directions in `data/Mappers.kt`.
3. In `data/MizanDatabase.kt` raise `VERSION` and add the step:

   ```kotlin
   val MIGRATIONS: Array<Migration> = arrayOf(
       object : Migration(1, 2) {
           override fun migrate(db: SupportSQLiteDatabase) =
               db.execSQL("ALTER TABLE transactions ADD COLUMN reviewed INTEGER NOT NULL DEFAULT 0")
       },
   )
   ```

4. Build once. Room writes `app/schemas/.../2.json`. Commit it. The file for the old version must be in the repository too, or the migration cannot be tested.
5. Test with real old data. `MigrationTest` only checks that a step exists for every version.

Backups need no work for a column: missing columns take the database default, and unknown ones are skipped. That is why the default matters. For a new **table**, also add it to `MizanDatabase.TABLES`, parents before children. There is no destructive fallback, on purpose.

## Later: other devices

These are the places where more would connect.

**iOS and desktop.** Add targets in the four `core/*/build.gradle.kts` files. Everything in `core` is shared as it is. Each platform then needs its own `LedgerRepository`, `PlanningRepository` and `FxRepository`, its own key storage, and its own versions of `platform`, `ai` and `security`. Room and Compose exist for more platforms, so parts of `data` and `ui` could move to shared modules. `FinanceStore` needs its Java clock replaced first. The language files can be used unchanged.

**Wear OS.** `wear/` is a tile and one activity without any ledger. `WatchLink` sends ready texts (what is left, three shortcuts) through the Data Layer when the switch in Settings is on; `WatchService` writes what the watch sends. Phone and watch need the same application id and the same signature.
