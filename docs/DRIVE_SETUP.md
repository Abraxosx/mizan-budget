# Google Drive backup: one-time setup

Checked against Google's pages on 26 December 2026. Button names in the console can change.

Drive backup needs an entry in Google Cloud that says "the app `app.mizan.budget`, signed with this key, may ask for Drive access". You make it once. Users do nothing.

It costs nothing. Google's [Drive API limits page](https://developers.google.com/workspace/drive/api/guides/limits) says the Standard Tier, which every project gets by default, never causes a charge. Do not switch the project to the Scaled Tier.

You do **not** need a client secret, a web client, an API key or a file in the app. Google finds the right entry by the package name and the signing key.

## 1. Collect the SHA-1 fingerprints

A SHA-1 fingerprint is a short code that identifies a signing key. It is not secret. The key file and its passwords are secret.

You need one fingerprint for each way that people get the app.

| Where the app comes from | Whose key | Where to find the SHA-1 |
| --- | --- | --- |
| APK from GitHub Releases | Your own key | See A |
| Google Play | The Play **app signing key** | See B |
| Android Studio, Run button | The debug key of that computer | See C |

**A. Your own key.** On your computer:

```
keytool -list -v -keystore mizan-release.jks -alias YOUR_ALIAS
```

Type the password when it asks. Copy the line that starts with `SHA1:`. The GitHub build also prints it, near the end of the step "Release APK and bundle (R8)". That one is right only if your signing secrets are set. Otherwise it belongs to a temporary key.

**B. Google Play.** Do this after your first upload to Play Console. Open your app, then Protected with Play, Play Store protection, Manage Play app signing. Copy the SHA-1 under **App signing key**. Do not use the one under "Upload key certificate": phones never see that key. ([Google's page](https://support.google.com/googleplay/android-developer/answer/9842756))

If you gave Play your own key as the app signing key, A and B are the same, and one entry is enough.

**C. Debug key,** only for testing on your own computer:

```
keytool -list -v -keystore ~/.android/debug.keystore -alias androiddebugkey -storepass android
```

On Windows the file is `%USERPROFILE%\.android\debug.keystore`.

## 2. Create the project and turn on the Drive API

1. Open [console.cloud.google.com](https://console.cloud.google.com) and sign in with the Google account that will own the app.
2. In the project list at the top, choose New project. Name it `Mizan`. Create it and select it.
3. Open Menu, APIs & Services, Library. Find **Google Drive API** and click Enable. ([Google's page](https://developers.google.com/workspace/guides/enable-apis))

## 3. Fill in the consent screen

This is what users see when Mizan asks for access. ([Google's page](https://developers.google.com/workspace/guides/configure-oauth-consent))

1. Open Menu, Google Auth Platform, **Branding**. Click Get started if you see it.
2. App name: `Mizan`. User support email: yours.
3. Audience: **External**. Do not choose Personal or Internal. Google says that Personal lets only you in and cannot be changed later.
4. Contact email: yours. Accept the Google API Services User Data Policy. Create.
5. Open **Data Access**, click Add or remove scopes, and add only this one:

   ```
   https://www.googleapis.com/auth/drive.appdata
   ```

   Save. Google lists it as a [non-sensitive scope](https://developers.google.com/workspace/drive/api/guides/api-specific-auth). It opens the app's own hidden folder and nothing else.

## 4. Create the Android clients

1. In Google Auth Platform, open **Clients** and click Create client.
2. Application type: **Android**.
3. Name: something you will recognise, such as `Mizan GitHub`.
4. Package name: `app.mizan.budget`
5. SHA-1: paste the fingerprint from step 1.
6. Click Create.

Repeat for each fingerprint, for example `Mizan Play` and `Mizan debug`. ([Google's page](https://support.google.com/cloud/answer/15549257))

A change can take from 5 minutes to a few hours to work.

## 5. Publish the consent screen

New projects start in **Testing**. Then only people on your test list can connect, up to 100, and their approval ends after seven days. That would pause everyone's backup every week.

Open **Audience** and click **Publish app**. The status changes to In production. ([Google's page](https://support.google.com/cloud/answer/15549945))

Verification: Google asks for it when an app uses sensitive or restricted scopes, or when you want your name and logo to appear on the consent screen. Mizan uses one non-sensitive scope. If the console still asks for something, follow what it says there. Do not add a logo unless you want to go through [brand verification](https://support.google.com/cloud/answer/13463073).

## 6. Test it

Use a phone with Android 10 or newer and Google Play services.

1. Install the app from the source you set up (GitHub or Play).
2. In Mizan open Settings, Backup and restore, Connect Google Drive.
3. Choose a backup password and approve the access.
4. Wait a minute. Leave the screen and open it again. "Last backup" under Google Drive shows a time.
5. Tap "Show backups". The file `mizan-<date>.bak` is there.

You will not see this file in the Drive app, because the folder is hidden.

To restore on a new phone: finish the first-start screen, connect Google Drive with the backup password, tap "Show backups", and tap Restore. Connecting also uploads one backup of the new, empty app. If a backup from the same day already exists, choose the one with the earlier time.

## If it does not work

| What you see | Usual reason |
| --- | --- |
| "Google Drive is not set up for this build of the app" | No client matches this package name and SHA-1. Check which key signed the APK: `apksigner verify --print-certs app.apk` |
| Works from GitHub, not from Play | The client for the Play app signing key is missing (step 1B) |
| "Access blocked" or a list of testers is mentioned | The consent screen is still in Testing (step 5) |
| "Google Drive could not be reached" | No connection, or Android 8 or 9, or the Drive API is not turned on (step 2) |
| Backups stop after seven days | The consent screen is still in Testing (step 5) |
| It worked, then stopped after a long time without users | Google deletes clients that were unused for six months. It emails you 30 days before. |
