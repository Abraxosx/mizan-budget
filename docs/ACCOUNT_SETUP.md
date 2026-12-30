# Account server

Accounts are optional. They keep encrypted copies of a ledger in a free [Supabase](https://supabase.com) project that belongs to whoever publishes the app. This takes about ten minutes, once.

## 1. The project

1. Create a free project at supabase.com.
2. Open **SQL Editor**, paste all of [`account.sql`](account.sql) and press **Run**.
3. Open **Authentication > Sign In / Providers > Email** and turn off **Confirm email**. The free mail service only reaches members of your own project team, so nobody else would ever get the confirmation.
4. Open **Authentication > URL Configuration** and add `mizan://login` to **Redirect URLs**.

5. For family sync and shared bills, run [`family.sql`](family.sql) and [`people.sql`](people.sql) in the SQL editor too, and then turn on **Allow anonymous sign-ins** under **Authentication > Sign In / Providers**. Run `account.sql` first: it keeps such sign-ins out of the backups.

## 2. Google login

1. In the [Google Cloud console](https://console.cloud.google.com), create a project, fill in the **OAuth consent screen** (external) and publish it.
2. Under **Credentials**, create an **OAuth client ID** of the type **Web application**. Add `https://YOUR-PROJECT.supabase.co/auth/v1/callback` as an authorized redirect URI.
3. In Supabase, open **Authentication > Sign In / Providers > Google**, turn it on and paste the client ID and the client secret. The secret stays in Supabase and never goes into the app.

## 3. Login by phone number

An SMS is never free, so the code comes as a message from your own Telegram bot, which is.

1. In Telegram, open **@BotFather**, send `/newbot`, and choose a name. It answers with a token.
2. In the SQL editor of Supabase, run `select mizan.telegram('THE_TOKEN');`. It answers "Phone login is on". Never put the token anywhere else.
3. Open **Authentication > Hooks**, add a **Send SMS hook** of the type **Postgres**, schema `public`, function `mizan_send_code`.
4. Open **Authentication > Sign In / Providers > Phone** and turn it on. If the page insists on the details of an SMS provider, type anything: the hook replaces it. Set **SMS OTP Expiry** to `600` seconds, because the first login includes a visit to Telegram.

The first time, a person presses **Start** in the bot and then **Share my number**. Telegram itself vouches that the number is theirs. From then on, codes arrive directly.

## 4. The app

Copy the project address and the **publishable** key (`sb_publishable_...`, or the older `anon` key) from **Project Settings > API Keys**. Both are public by design. Never use the secret or `service_role` key.

- For every build: in the GitHub repository open **Settings > Secrets and variables > Actions > Variables** and add `MIZAN_ACCOUNT_URL` and `MIZAN_ACCOUNT_KEY`. The next build contains them.
- Only on one phone: in the app open **Account > Connect a server** and enter both.

## What the server can see

Email addresses or phone numbers, times and sizes. Amounts, names and notes are encrypted on the phone with a key made from the password, and the password itself is never sent. With email recovery the server also keeps a secret that opens the sealed key next to the copies; see `recovery.sql` and the privacy policy.

Because email addresses are not confirmed, somebody could register an address that is not theirs. They could never read a copy, but if that matters to you, set up your own mail server in Supabase and turn **Confirm email** on again.

Free projects have 1 GB of storage and are paused after a week without any use. A paused project is started again in the Supabase dashboard; nothing is lost on the phones.

The tests run these rules and the app's own code against a real Supabase server (`account` in `.github/workflows/build.yml`).

## Forgotten passwords

1. Run [`recovery.sql`](recovery.sql) in the SQL editor, after `account.sql`. Without it the app works as before, but only a password or a recovery code opens copies.
2. **Emails.** The built-in sender of Supabase only writes to members of your own Supabase team, two emails an hour ([Supabase's page](https://supabase.com/docs/guides/auth/auth-smtp)). That is enough to try it with your own address. For everybody else, enter a sender of your own under **Authentication > Emails > SMTP Settings**. Any provider with a free plan and SMTP works, for example Brevo or Resend. Then raise the limit under **Authentication > Rate Limits**.
3. **Redirect.** The link returns to `mizan://login`, which the Google login already needs under **Authentication > URL Configuration > Redirect URLs**. Add `mizan://auth/**` too if you change the link in the template.
4. The template "Reset Password" can stay as it is.

A login with Google proves who somebody is without any email, so people who use Google never depend on step 2.
