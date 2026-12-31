# Mizan privacy policy

This privacy policy covers the Android app **Mizan** (package `app.mizan.budget`).

- Developer: **[Abraxosx](https://github.com/Abraxosx)** on GitHub
- Privacy contact: [open an issue](https://github.com/Abraxosx/mizan-budget/issues). Issues are public, so leave out private details.
- Last updated: 1 January 2027

## The short version

- Your budget data stays on your phone, in an encrypted database.
- An account is optional. It keeps copies that are encrypted on your phone before they leave it. The key is random and lies next to the copies, sealed up to three times: with your password, with a recovery code only you have, and, for email recovery, with a random secret on the account server.
- **Email recovery is on for new accounts, and it has a price.** The server hands that secret out only within 15 minutes after you proved who you are with Google, a phone code or the link in an email. But whoever runs the server holds both the secret and the sealed key, so they could technically open your copies. If you do not want that, turn on **Zero-knowledge only** under Account. The secret is deleted, and then nobody but you can open them, not even after a lost password. Accounts from before version 2.3 have no such secret until you turn email recovery on.
- There are no ads. There is no analytics service of another company. Reports to the developer are off until you switch them on or write one yourself; see "What the developer gets".
- Only exchange rates are downloaded from the start, and you can turn that off. Nothing about you is sent with it. Every other online feature is off until you use it.
- Two Google libraries inside the app send technical usage numbers to Google when you use them. They never send your photos, text or amounts. See "Technical numbers sent to Google".

## What Mizan stores on your phone

| What | Where | Protection |
| --- | --- | --- |
| Accounts, entries, notes, tags, budgets, goals, debts, bills, shared bills and the names you type for them, business trips, invoices, rules, exchange rates, edit history | Database file | Encrypted with SQLCipher (AES-256). The key is itself encrypted by a key in the Android Keystore. |
| Coins, gold, shares, their daily worth, purchases, sales and alerts, payments of debts and loans, group costs with the names you type, loyalty and gift cards, subscriptions with their earlier prices, the words on scanned receipts | The same database | The same |
| IDs Vault: documents, their numbers and scans | The same database and folder | Encrypted a second time (AES-256-GCM, Tink) with a key of its own. The page opens only after fingerprint, face, PIN or the lock of the phone, every time. The kind of document and its expiry date are kept apart for reminders. |
| Bills and groups you share live, with their keys | The same database | The same |
| Shopping lists, category buckets and the family space, with its keys | The same database | The same |
| Suggestions from bank alerts that wait for your review | The same database | The same |
| Receipt photos | The app's private folder | Only the paper is cut out of the photo and drawn anew, so the place, the time and the phone model in the photo are gone. Then it is encrypted (AES-256) with a Keystore key |
| Safety copies, saved before imports, bulk changes, restores and currency changes | The app's private folder | Encrypted. The newest five are kept. Receipt photos are not included. |
| Settings, such as theme, main currency, impulse limit, saved filters and the folder you chose for reports | The app's private folder | Not encrypted by Mizan. Other apps cannot read this folder. A saved filter can contain a shop name. |
| Your PIN, if you set one | Settings | Only a salted, slow hash that is tied to this phone. The PIN itself is never stored. |
| Your account login and the key of its copies, if you log in | A file outside Android's own backups | Encrypted with a Keystore key |
| Keys of exchanges, if you link one | A file outside Android's own backups | Encrypted with a Keystore key. Never part of a backup. |
| Your Drive backup password, if you connect Drive | A file outside Android's own backups | Encrypted with a Keystore key |

While an entry with a scanned receipt is not saved yet, its photos lie as unencrypted temporary files in the app's private cache. They are deleted when you save, and after a day at the latest. While you restore a backup, an unencrypted temporary copy exists in the same cache. It is deleted when the restore ends.

Android's own cloud backup and phone-to-phone copy are switched off for Mizan. To move to a new phone, use a Mizan backup file.

The home-screen widget shows your "safe to spend" amount. If you set an app lock, the widget hides it.

## Bank notifications and SMS (optional)

Both are off by default. Mizan explains each one first and asks you to agree.

**Notifications.** If you turn on "Read bank notifications" and give access in the phone's settings, Mizan asks which apps it may read. It reads the title and text of notifications from those apps only, also while Mizan is closed. It looks for payments. Until you choose an app, nothing is read.

**SMS.** If you tap "Scan bank SMS" and allow access, Mizan reads SMS in your inbox from the last 60 days at most. It does this only when you tap the button. Later scans read only messages that arrived after the last scan.

For both:

- Reading happens on the phone, in memory.
- Text that is not about a payment is dropped at once.
- From a payment, Mizan keeps the amount, currency, type of payment, shop, date and time, a guessed category and the last four digits of the card or account.
- The text of the message is not stored.
- Nothing becomes an entry until you confirm it. "Dismiss" deletes the suggestion.

To stop, switch it off in Settings, Bank alerts, or take the access away in the phone's settings.

You can also share one message to Mizan from another app. If Mizan cannot find an amount in it, up to 500 characters go into the note of a new entry. You can change or clear the note before you save.

## Receipts, photos and PDFs

The paper is found, straightened and read on the phone. Where Google Play services are installed, their document scanner takes the picture; it works on the phone too. Under Settings, Security and privacy you can choose Mizan's own camera instead, which asks for the camera permission. The picture is saved with the entry when you save it. Mizan never sends pictures to the developer or to Google for reading. If you turn on Drive backup, the photos are part of the encrypted backup.

## Voice

A voice note is something else: it is recorded only while you hold the page open and see "Recording", stays encrypted on your phone, and is sent nowhere.

Voice entry uses the speech service of your phone, not one of ours. Mizan uses on-device recognition where the phone offers it, and asks for offline recognition elsewhere. On some phones the speech service may still send the sound to its provider, for example Google. Their privacy policy applies then. Mizan receives only the recognised text and does not store the sound. If you do not want this, type instead. Answers are read aloud by the text-to-speech engine installed on your phone. Mizan listens only while the panel for talking is open.

## When Mizan uses the internet

Mizan connects only over HTTPS with TLS 1.3. The features below need Android 10 or newer, because older versions do not have TLS 1.3. Any server you connect to can see your IP address.

| Feature | Starts when | Connects to | What is sent |
| --- | --- | --- | --- |
| Exchange rates | When Mizan comes to the front and the rates are older than 30 minutes, and from time to time in the background, unless you turn off "Keep rates up to date" | `open.er-api.com` ([ExchangeRate-API](https://www.exchangerate-api.com)), and `api.frankfurter.dev` when that one does not answer | A request for the public list of US dollar rates. Nothing about you or your money. |
| Account | You log in or create an account | The Supabase project of whoever published the app, or your own. With Google login also Google, with a phone number also [Telegram](https://telegram.org/privacy) | Your email address or phone number, a value made from your password, and encrypted copies of your data. Not the password, and nothing readable about your money. While you are logged in, a new copy is sent after changes; you can turn that off. "Delete account" on the same page removes the account and all copies at once. |
| Sharing a bill or a group | You tap Share live or join one | The same Supabase project as the account, with an anonymous login | Encrypted packets with names, dishes, costs and payments of that bill or group. The server cannot read them. Nothing else of your wallet is in them. |
| Friends can find me | You switch it on under Account | The same Supabase project | Your username or the choice to be found by email, and a public key. Invitations are encrypted for their receiver. |
| Market price of the dollar | On from the start if your main currency is the dinar. The switch is under Exchange rates | `t.me` ([Telegram](https://telegram.org/privacy)), the public web page of the channel you chose | A request for that page, without any account. Nothing about you or your money. While it is on, this happens every ten minutes while the app is open, and once an hour. |
| Prices of coins, gold and shares | You added some or opened Investments or Zakat, and then when you open that page and from time to time | `api.coingecko.com`, `api.coinbase.com`, `api.gold-api.com`, and for shares `query1.finance.yahoo.com` | Always the same list of coins, so nobody learns which ones you own. For shares, their symbols. Never how many. |
| Chart of your coins for the last year | You tap "Load the last year" under Investments | `api.coingecko.com` | The names of the coins you own, one request for each. Never how many. |
| Watched prices | You add a coin or share to the list of alerts | The same services as for prices | For shares, their symbols. Coins come with the list everybody gets. |
| Look things up on Wikipedia | You turn it on under the settings of the assistant, or tap "Look it up" below an answer | `en.wikipedia.org` or `ar.wikipedia.org` | Only the subject of that question. No figures of yours, and no names from your entries. |
| Linked wallet | You paste a public address | A public explorer of that network: `mempool.space`, `litecoinspace.org`, `api.blockcypher.com`, `publicnode.com`, `api.trongrid.io`, `toncenter.com` or `s1.ripple.com` | That address. Everybody can look up a public address, but the explorer can connect it with your IP address. |
| The key for your copies | You are logged in without a password of your own | Google Block Store, a part of Google Play services on your phone | The key that opens your encrypted copies. Google keeps it encrypted for this app and your phone, and gives it back after Mizan is installed again. With a password of your own it is not used. |
| On your computer | You open that page, and only while it is open | Nothing on the internet. The phone answers browsers in the same Wi-Fi | Your month, categories, accounts and entries, encrypted with the code on your screen. Whoever does not have the code sees nothing. |
| Watch | You turn on "Show Mizan on my watch" | Your own watch, through Google Play services | What is left to spend and the names of three shortcuts. Back come the shortcut you tapped or the sentence you said. |
| Linked exchange | You enter a key that may only read | Binance, Bybit or OKX | The key, signed with its secret. The secret itself is never sent. |
| New versions | You turn on "Tell me about new versions" or tap "Check now" | `api.github.com` ([GitHub](https://docs.github.com/site-policy/privacy-policies/github-general-privacy-statement)) | A request for the number of the newest release. Nothing about you, your phone or your money. |
| Language model | You tap "Download on Wi-Fi" | [Hugging Face](https://huggingface.co/privacy), or another address that you type | A request for the model file. The model then runs on your phone. Your questions stay on the phone. |
| Google Drive backup | You connect Google Drive | Google | The backup file, already encrypted with your password, and its name, which contains the date. |
| Family sync | You create or join a family | The Supabase project of whoever built the app | Encrypted packets. See "Family space". |
| Crash and error reports | You turn them on, or say yes when Mizan asks after a crash | The Supabase project of the developer, and Google Firebase Crashlytics in versions that have it | See "What the developer gets". |
| Report a bug | You write a report and tap Send | The Supabase project of the developer | See "What the developer gets". |
| Figures for the beta | You turn on "Share my figures for the beta" and have an account | The Supabase project of the developer | See "What the developer gets". |

### Google Drive backup

The backup is encrypted on the phone before upload. Google cannot read it, and neither can the developer. It goes to a hidden folder in your own Google Drive that only Mizan can use. Mizan asks for access to that folder only. It cannot see your other files. The newest ten backups are kept.

"Disconnect" in Mizan stops new uploads and deletes the saved password from the phone. It does not delete backups that are already in Drive.

### Technical numbers sent to Google

Mizan contains two Google libraries that work on the phone: ML Kit, which reads receipts, and MediaPipe, which runs the optional language model. Google says that your pictures and text are not sent, but that these libraries send Google technical numbers about how they run. For ML Kit these are:

- phone maker, model and Android version
- app name and version
- an identifier for this installation of the app, which is not meant to identify you
- speed, settings, size of the input and output, and error codes

This can happen when you scan a receipt or use the language model. Mizan has no switch for it. To avoid it, do not use these two features. Google explains it here: [ML Kit data](https://developers.google.com/ml-kit/android-data-disclosure), [MediaPipe privacy](https://developers.google.com/edge/mediapipe/solutions/privacy), [Google privacy policy](https://policies.google.com/privacy).

### What the developer gets

Three things can go to the developer. Each has its own switch or button, all of them are off at first, and they never include the IDs Vault, document numbers, photos of documents, files, names, shops, notes, passwords, tokens or keys. The app only sends fields from a fixed list, and the server refuses a message that contains any other of these.

**1. Crash and error reports** (switch "Send crash and error reports"). Mizan keeps a small log on your phone, `diagnostic_log.json`, at most 64 KB: names of screens you opened, names of actions such as "entry saved", types of errors and the lines of program code where they happened. With the switch on, Mizan sends for each error, and once for each start of the app:

- the type of error, the lines of code, and the names of the last screens and actions before it
- the version of Mizan, the theme, the version of Android, the model and the language of the phone, whether it was online, and the time
- a random number of this installation. If "Share my figures for the beta" is on as well and you have an account, its email address or phone number stands in its place

They are deleted after 180 days. Some versions also contain Google Firebase Crashlytics, which then gets the same errors without their text.

**2. A report you write** (Report a bug). It holds your text, the kind of problem, the details above, and the last errors of the log. A screenshot is added only if you choose one; it is drawn anew, so place and time in the file are gone, but it shows what you see on it. Your login is added only if its switch is on. Without a connection the report waits in the encrypted database.

**3. Figures for the beta** (switch "Share my figures for the beta", only with an account). Once a day, under the email address or phone number of the account: accounts, categories, limits, entries, subscriptions, installments and goals with their amounts, currencies and dates, and settings such as language, currency and theme. No names you typed, no shops, no notes. Only the newest state is kept.

All of it goes to a database of the developer at [Supabase](https://supabase.com/privacy). Nobody else can read it: phones can only add to it. Like every server, Supabase sees the IP address of the phone while something arrives; it is not stored with it. A count of each error without any number, name or time of day is public, because it is turned into issues on GitHub.

Turning a switch off deletes what waits on the phone and what was sent because of it. Deleting your account deletes everything stored under it, also your reports. To have a report without a login deleted, contact the developer.

### Family space (optional)

The family space holds only what someone puts into it: shared expenses and income, contributions, family budgets, goals and shared shopping lists. If you turn on "Share with family" for one of your own entries, a copy with the amount, day and category goes into the family space. Who you paid is included only if you switch that on. Your accounts, balances, notes, tags, budgets and other entries are never part of it.

- Everything is signed and encrypted on the phone. Each family has its own keys, and children do not get the keys to the adults' records.
- The encrypted packets go to the Supabase project of whoever built the app. The phone signs in there without a name, address or phone number, and gets a random number. The server can see the times, sizes, random member numbers and which group a packet is for. It cannot read names, amounts or notes. It also sees the IP address of the phone, like any server.
- An invitation holds the key that unlocks the family keys. The server only gets a hash of its token and the locked keys, so it cannot open them. Whoever holds an unused invitation can join, so send it to the right person. It works once, for 3 days, and can be cancelled.
- Scanning a code happens on the phone. No picture is stored or sent.
- Someone who is removed keeps what they already received but cannot read anything written later.
- "Leave the family" ends your access on the server and deletes the family space from your phone. What you wrote there stays with the others. When the owner deletes the family, everything about it is deleted from the server at once, and the other phones say so. Copies that are already on them stay until they are closed there.

## Who gets your data

Mizan does not sell data and does not give your entries to anyone. Data leaves the phone only in the ways described above, and when you export or share a file yourself.

Exported Excel, CSV and PDF files are **not encrypted**. Mizan warns you before you save one. A monthly PDF report, if you turn it on, is not encrypted either.

## Permissions

| Permission | Why |
| --- | --- |
| Internet, network state | The optional online features above, and the technical numbers above |
| Notifications | Reminders, summaries and "alerts to review". They never show amounts. Asked when you turn one on. |
| Microphone | Voice entry. Asked the first time you use it. |
| Read SMS | "Scan bank SMS". Asked only after Mizan explains it and you agree. Some versions of the app do not contain this permission. |
| Biometrics | Unlock with fingerprint or face. Android checks it. Mizan never receives your fingerprint or face. |
| Vibration | Touch feedback |
| Run at start-up, keep the phone awake, foreground service | Added by Android's background work library, so that due bills, reminders, rates and backups run on time |
| Notification access | A special access that you give in the phone's settings. See "Bank notifications and SMS". |

Mizan does not ask for your location, contacts, call log, or access to all your files. It does not ask for the camera permission: the phone's own camera app takes the picture.

## How long data is kept, and how to delete it

- Your data stays until you delete it. Deleted entries, accounts, budgets, goals and categories stay in the trash for about 30 days and are then removed. An account stays longer if it still has entries. You can empty the trash earlier.
- Unconfirmed bank alert suggestions are deleted after 30 days.
- A receipt photo is deleted together with its entry when the trash is emptied. You can also delete a single photo.
- Older safety copies and backups can still contain entries that you deleted later.

**Delete everything on the phone:** open Settings, Security and privacy, Delete everything. This erases entries, photos, safety copies, settings, the language model and all keys. It cannot be undone. Removing the app does the same.

**Delete Drive backups:** on a computer, open [drive.google.com](https://drive.google.com), Settings, Manage apps. Find Mizan, open Options, choose to delete its hidden app data if that is offered, and then disconnect it.

**Delete exported files and backup files:** delete them in the folder where you saved them.

The developer has no copy of your data and so cannot delete or return it for you. A forgotten PIN or backup password cannot be recovered.

## Children

Mizan is not made for children and is not aimed at them. It asks nobody for their age, name or contact details.

## Security

Mizan offers a PIN, fingerprint or face unlock, and a switch that blocks screenshots. No app can promise perfect safety. Keep your phone's screen lock on, and keep a backup.

## Changes

If the app starts to handle data in another way, this page changes first, and the date at the top changes with it.

## Contact

Questions about privacy: [open an issue](https://github.com/Abraxosx/mizan-budget/issues). Issues are public, so leave out private details. People who log in with Google also find an email address on Google's login page.
