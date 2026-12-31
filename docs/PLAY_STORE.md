# Publishing Mizan on Google Play

Checked against Google's pages on **26 December 2026**. Google changes these rules often. Open the linked page before you act on a rule.

## Before the first upload

Do these first. Google can refuse the app without them.

- [ ] **Decide about SMS.** Recommended: remove `READ_SMS` from the Play build. See "SMS" below.
- [ ] **Publish the privacy policy.** Fill in the marked places in [PRIVACY.md](PRIVACY.md) and put it at a public web address. It must open without a login, must not be a PDF, and must not be editable by visitors. GitHub Pages works.
- [ ] **Add a link to the privacy policy inside the app.** Google asks for a link in Play Console **and** in the app ([User Data policy](https://support.google.com/googleplay/android-developer/answer/10144311)). The app does not have this link yet. A good place is Settings, Security and privacy.
- [ ] **Tell users about the language model's technical numbers.** Google asks developers to [get informed consent](https://developers.google.com/edge/mediapipe/solutions/privacy) for them where the law requires it. One sentence next to "Download on Wi-Fi" is enough to inform: "While the model runs, a Google library sends technical usage numbers to Google, never your text."
- [ ] **Check native libraries for 16 KB pages.** Apps that target Android 15 or higher must support them ([page sizes](https://developer.android.com/guide/practices/page-sizes)). In Android Studio choose Build, Analyze APK, open `lib` and look at the Alignment column. Mizan contains native code from SQLCipher, ML Kit and MediaPipe.
- [ ] **Back up the signing key** in two places that are not your computer.

Already fine: the app targets API 36. Since 31 August 2026 that is the [minimum for new phone apps](https://support.google.com/googleplay/android-developer/answer/11926878).

## 1. Create the developer account

1. Open [play.google.com/console](https://play.google.com/console) and sign up. The fee is **US$25, once** ([details](https://support.google.com/googleplay/android-developer/answer/6112435)). Prepaid cards are not accepted. If your identity details are wrong, the fee is not returned.
2. Check that your country is on the [list of supported locations](https://support.google.com/googleplay/android-developer/answer/9306917). A free app needs developer registration only, not merchant registration.
3. Choose **Personal** or **Organization**. An organization needs a D-U-N-S number. Google requires an organization account for apps that offer banking, loans, trading, funds or crypto wallets ([list](https://support.google.com/googleplay/android-developer/answer/13634885)). Mizan only records what the user types and moves no money, so the examples on that list do not fit it.
4. Have a government ID ready. A personal account must also prove that you have a real Android phone, with the Play Console app.
5. Know what becomes public. Google shows a developer email, and depending on the account also your legal name and address ([details](https://support.google.com/googleplay/android-developer/answer/10841920)). Use an email address made for this.

## 2. Create the app

1. Click Create app.
2. App name: the text in `fastlane/metadata/android/en-US/title.txt`. Package name: `app.mizan.budget`. Language: English (United States). Type: App. Price: **Free**. A free app [can never become a paid one](https://support.google.com/googleplay/android-developer/answer/6334373).
3. Accept the declarations and the Play App Signing terms.

## 3. Signing

There are two keys:

- The **upload key** is yours. You sign the file that you send to Google.
- The **app signing key** signs what phones install. Google keeps it. This is [Play App Signing](https://support.google.com/googleplay/android-developer/answer/9842756).

If you do not have a key yet:

```
keytool -genkeypair -v -keystore mizan-release.jks -alias mizan -keyalg RSA -keysize 4096 -validity 10000
```

The GitHub build uses it through the four secrets listed in the README. Never put the key file or its password in the repository.

Choose the app signing key before the first open test or production release. After that you cannot simply switch.

| Choice | Good | Bad |
| --- | --- | --- |
| **Let Google create it** (the default) | Nothing to do. Your own key is only the upload key. If you lose it, Google can reset it. | The Play app and the GitHub APK have different signatures. One cannot update the other. A user who switches must save a backup file, remove the app, install the other and restore. |
| **Give Google your GitHub key** ("Change key" on the Play app signing page) | Users can move between GitHub and Play without losing data. One Drive client is enough. | If this key leaks, both are affected. Make a separate upload key as well. |

If people already use the GitHub APK, the second choice is kinder to them. In both cases, add the SHA-1 to Google Cloud as described in [DRIVE_SETUP.md](DRIVE_SETUP.md).

## 4. Build the file for Google

Google Play wants an app bundle (`.aab`), not an APK.

- **From GitHub:** open the last successful build under Actions and download the artifact `apks`. The file is in `bundle/release/`, named `app-release.aab`.
- **On your computer:** set `MIZAN_KEYSTORE` (path to the key file), `MIZAN_KEYSTORE_PASSWORD`, `MIZAN_KEY_ALIAS` and `MIZAN_KEY_PASSWORD`, then run `./gradlew :app:bundleRelease`.

Without the key, the build uses a debug key, and Google refuses such a file. Every upload needs a higher `versionCode` in `app/build.gradle.kts`.

## 5. Internal test first

1. Open Test and release, Testing, **Internal testing**. Create a release and upload the `.aab`.
2. Release name: keep the suggestion. Release notes: `changelogs/1.txt` (500 characters at most).
3. On the Testers tab, make an email list with yourself and a few friends. The limit is 100 people ([details](https://support.google.com/googleplay/android-developer/answer/9845334)).
4. Send them the link. The build is usually ready quickly.

Test on a phone that installed the app **from Play**: first start, add an entry, scan a receipt, save and restore a backup, connect Drive, set a PIN. The Play build is signed by another key, so Drive needs its own entry.

## 6. Closed test: 12 people, 14 days

This rule is for **personal accounts created after 13 November 2023** ([Google's page](https://support.google.com/googleplay/android-developer/answer/14151465)).

1. Finish the store page and all declarations in steps 7 to 11.
2. Open Closed testing and create a release.
3. At least **12 testers** must opt in and stay opted in for **14 days without a break**. Someone who leaves and returns starts again. Invite about 20, to be safe.
4. Ask them to use the app and to write to you. Google also looks at whether they really use it. Keep a list of what they said and what you changed.
5. After 14 days open Dashboard, **Apply for production**. Google asks about the test, about the app and its users, and about why it is ready. Answer from your list. The answer usually comes within 7 days.

The internal test does not count towards the 14 days.

## 7. Store page

Copy the texts from `fastlane/metadata/android/en-US/`: `title.txt` (30 characters at most), `short_description.txt` (80), `full_description.txt` (4,000).

Pictures ([sizes](https://support.google.com/googleplay/android-developer/answer/9866151)):

- App icon: PNG, 512 × 512, at most 1 MB
- Feature graphic: JPEG or PNG without transparency, 1024 × 500
- Phone screenshots: 2 to 8, 9:16 or 16:9. Use invented entries, never your own.

Category: Finance. Contact: the same email as in the privacy policy.

Do not write "#1", "best" or a price in the title, and do not use emoji there ([Metadata policy](https://support.google.com/googleplay/android-developer/answer/9898842)). If you edit the description, promise only what the app does.

## 8. App content

Find it under Monitor and improve, Policy and programs, **App content**.

| Form | Answer |
| --- | --- |
| Privacy policy | The public address of PRIVACY.md |
| Ads | No, the app does not contain ads |
| App access (sign-in details) | All functionality is available without special access |
| Target audience | **18 and over** only. This keeps the app out of the rules for children's apps. |
| Government app | No |
| News app | No |
| Health | No health features |
| Advertising ID | No. The app does not use it. |
| Financial features | See below |

**Financial features.** Everyone must fill in [this form](https://support.google.com/googleplay/android-developer/answer/13849271). It has no choice for budgeting. Mizan offers no loans, payments, transfers, trading, wallet, insurance or credit scores. The account type "crypto" is only a label for an amount that the user types. The assistant shows rules of thumb and says that it gives no financial advice. The answer that fits best is **"My app doesn't provide any financial features"**. If a reviewer disagrees, choose "Other" and write: "Personal budget tracker. Users record their own income and spending. No money is moved."

## 9. Data safety form

[Google's explanation](https://support.google.com/googleplay/android-developer/answer/10787469). An app that is only in internal testing does not need it yet.

"Collected" means that data leaves the phone, even when a library sends it. Data that stays on the phone does not count. Data that is encrypted end to end, so that nobody but the user can read it, does not count either.

**The answers below are for the app as it is.**

| Question | Answer | Why |
| --- | --- | --- |
| Does your app collect or share any of the required user data types? | **Yes** | Google's ML Kit (receipt scan) and MediaPipe (language model) send technical numbers to Google. |
| Is all of the user data collected by your app encrypted in transit? | **Yes** | HTTPS only |
| Which account creation methods do you support? | **Username and password**, and **OAuth** | The optional account. Without an account server in the build (docs/ACCOUNT_SETUP.md), choose "does not allow users to create an account". |
| Do you provide a way for users to request that their data is deleted? | **Yes** | Settings, Account, Delete account removes the account and its copies at once. Google also asks for a [web address](https://support.google.com/googleplay/android-developer/answer/13327111) where people can ask for this without the app; a page with your contact email is enough. |

Data types to tick:

| Data type | Collected | Shared | Ephemeral | Required or optional | Purpose |
| --- | --- | --- | --- | --- | --- |
| Personal info: **Phone number**, if you turn on phone login | Yes | No | No | Optional | Account management |
| Personal info: **Email address** | Yes | No | No | Optional | Account management, app functionality |
| App info and performance: **Diagnostics** | Yes | No | No | Required (there is no switch) | Analytics |
| **Device or other IDs** (an identifier for the installation) | Yes | No | No | Required (there is no switch) | Analytics |

Source: [ML Kit data disclosure](https://developers.google.com/ml-kit/android-data-disclosure). It says that ML Kit does not pass this data to third parties. MediaPipe's page gives no such list, so these answers treat it like ML Kit.

Data types to leave empty, and why:

| Data type | Why not |
| --- | --- |
| Financial info: everything but "Other financial info" | Stays on the phone. The Drive backup is encrypted with the user's password and goes to the user's own Drive. |
| Messages: SMS | Read only on the phone. Payment details stay there. |
| Photos | Read only on the phone. Leaves it only inside the encrypted backup. |
| Audio | The phone's speech service listens, after the user taps the microphone. Mizan gets only text. If you want to be extra careful, declare "Voice or sound recordings": collected, ephemeral, optional, app functionality. |
| Copies in the account | End-to-end encrypted, so only the user can read them. |
| Location, contacts, calendar, web history | The app does not read them. |

The exchange rate and model servers see an IP address, as every server does. Mizan does not use it for anything.

Also tick, because of the two switches under "Shared with the developer" and of Report a bug (with and without `google-services.json`):

| Data type | Collected | Shared | Required or optional | Purpose |
| --- | --- | --- | --- | --- |
| App info and performance: **Crash logs** | Yes | No | Optional (off until the user turns it on) | Analytics |
| App activity: **App interactions** (names of the last screens before an error) | Yes | No | Optional (off until the user turns it on) | Analytics |
| Financial info: **Other financial info** (figures for the beta, linked to the email or phone number) | Yes | No | Optional (off until the user turns it on) | Analytics |
| App activity: **Other user-generated content** and **Photos** (the text of a report, and a screenshot if one is attached) | Yes | No | Optional | App functionality |

Diagnostics and Device or other IDs are already ticked. See [Firebase's list](https://firebase.google.com/docs/android/play-data-disclosure).

The answers must match PRIVACY.md. If you change one, change the other.

## 10. Content rating

Open App content, Content ratings, and enter your email ([Google's page](https://support.google.com/googleplay/android-developer/answer/9859655)). For the category, choose the one for tools and all other apps, not games and not social apps.

| Question about | Answer |
| --- | --- |
| Violence, blood, fear | No |
| Sexual content or nudity | No |
| Bad language | No |
| Drugs, alcohol, tobacco | No |
| Gambling, real or simulated | No |
| Can users talk to each other or share content with each other? | No |
| Does the app share the user's location with others? | No |
| Can users buy digital goods? | No |
| Is it a web browser or search engine? | No |

The result should be the lowest age rating in every region. That is separate from the target audience in step 8.

## 11. SMS and notification access

### SMS: what Google asks

`READ_SMS` is a restricted permission. Normally only the phone's main SMS app may use it. There is an exception named **"SMS-based money management"**, for "apps that track and manage budget" ([Google's page](https://support.google.com/googleplay/android-developer/answer/10208820)). Conditions:

- The permission serves the core function of the app, and the store page says so clearly.
- There is no other way to do it.
- The app does not send out or share messages that are not about money.
- You fill in the Permissions Declaration Form and link a video ([how](https://support.google.com/googleplay/android-developer/answer/9214102)). The review can take several weeks, and the release waits for it.

The second condition is the weak point. Mizan **has** other ways: notification reading, and sharing a single message. A refusal is likely.

### Recommended: remove `READ_SMS` from the Play build

Then there is no form, no video and no long wait. Notification reading and sharing a message still work.

**One build for everyone.** In `app/src/main/AndroidManifest.xml`, delete these two lines:

```xml
    <!-- Opt-in, requested only after the in-app disclosure. Google Play needs a declaration for it. -->
    <uses-permission android:name="android.permission.READ_SMS" />
```

This removes SMS scanning from the GitHub APK too.

**Two builds, if you want to keep SMS on GitHub.** This has not been tried in a build yet.

1. Create `app/src/play/AndroidManifest.xml`:

   ```xml
   <?xml version="1.0" encoding="utf-8"?>
   <manifest xmlns:android="http://schemas.android.com/apk/res/android"
       xmlns:tools="http://schemas.android.com/tools">
       <uses-permission android:name="android.permission.READ_SMS" tools:node="remove" />
   </manifest>
   ```

2. In `app/build.gradle.kts`, inside `android { }`:

   ```kotlin
   // Google Play build without SMS: ./gradlew :app:bundleRelease -Pmizan.play
   if (providers.gradleProperty("mizan.play").isPresent) {
       sourceSets.getByName("release").manifest.srcFile("src/play/AndroidManifest.xml")
   }
   ```

3. Build the bundle for Google with `./gradlew :app:bundleRelease -Pmizan.play`.

**In both cases** hide the "Bank SMS" card in `AlertsScreen` (`ToolsScreens.kt`) when the permission is missing. Otherwise the button stays and only says "SMS access was not given". For example:

```kotlin
val hasSms = remember {
    context.packageManager.getPackageInfo(context.packageName, PackageManager.GET_PERMISSIONS)
        .requestedPermissions.orEmpty().contains(Manifest.permission.READ_SMS)
}
```

Check the result before you upload: `bundletool dump manifest --bundle=app-release.aab | grep permission` must not show `READ_SMS`. Every active test track must hold a build without it, or the form stays open.

### If you keep `READ_SMS`

1. Add this to the full description, near the top: "Mizan can read bank SMS on your phone and turn payments into entries for you to confirm. It reads only when you tap Scan bank SMS. Messages stay on your phone."
2. In the form, tick **SMS-based money management**.
3. Paste this text:

   > Mizan is a personal budget tracker. In many places banks report card payments only by SMS. When the user taps "Scan bank SMS", Mizan reads the inbox from the last 60 days at most and looks for payment messages. It suggests an entry with the amount, currency, date, shop and last four card digits. The user confirms or dismisses each suggestion.
   >
   > The app shows its own explanation and asks for agreement before the system permission dialog. It does not read SMS in the background. Messages that are not about a payment are discarded in memory. The text of messages is never stored, logged or sent anywhere. There is no server, no advertising and no analytics on this data.
   >
   > READ_SMS is needed because the user wants to add payments that already happened, and some banks do not send app notifications. The SMS Retriever and User Consent APIs handle only single verification messages. Sharing messages one by one is possible but not practical for weeks of payments.

4. Review instructions: "No login is needed. Finish the first screen, open Settings (gear on Home), Bank alerts, Scan bank SMS, I agree, Allow. Then open Alerts to review. Use a phone that has an SMS such as: Purchase of USD 12.50 at City Market with card ending 1234."
5. Video, one to two minutes, on YouTube as unlisted. Show the explanation, the system dialog, the scan, the suggestion and the saved entry. Use an invented message.

### Notification access

`CAMERA` needs no form. It is asked for only when the app's own scanner or the barcode camera opens, and the photo stays on the phone.

The [permissions policy](https://support.google.com/googleplay/android-developer/answer/16558241) and the declaration pages that we checked do not name a form for notification access. The general rule for sensitive data still applies: explain it in the app first, and get a clear yes. Mizan does that before it opens the phone's settings.

If a reviewer asks, use this text:

> Notification access is optional and off by default. Mizan reads notification text on the phone to find payments reported by the user's bank app, and suggests a budget entry. Before the system screen opens, the app explains that it reads notifications from all apps, also while closed, and the user must tap "I agree". Text that is not about a payment is dropped in memory. The text of notifications is never stored or sent. The user confirms every entry and can turn this off in Mizan or in the phone's settings.

### Wording of the explanation in the app

Google suggests this pattern: "[This app] collects/transmits/syncs/stores [type of data] to enable [feature], [in what scenario]". The current text says what is read, but not in the first sentence that details are stored. Closer to the pattern:

- Notifications: "Mizan reads the text of notifications from all apps and stores the payment details it finds, to suggest budget entries, even when the app is closed or not in use."
- SMS: "Mizan reads your SMS from the last 60 days and stores the payment details it finds, to suggest budget entries, when you tap Scan bank SMS."

## 12. After production access

1. Create a production release and add the tested bundle from the library.
2. Choose countries. Start the rollout.
3. For updates, raise `versionCode` and `versionName`, add `changelogs/<versionCode>.txt`, and use the internal test first. Later updates can go out to a small share of users first.
4. Check the [list of coming policy dates](https://developer.android.com/distribute/play-policies) every few months.

**The APK on GitHub.** Google is also introducing [developer verification](https://developer.android.com/developer-verification) for apps installed outside Play. It started on 30 September 2026 in Brazil, Indonesia, Singapore and Thailand, and Google plans to extend it worldwide in 2027. Look at the Play Console home page to see whether `app.mizan.budget` is registered, also for the key that signs the GitHub APK.
