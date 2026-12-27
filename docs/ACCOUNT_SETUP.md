# Account server

Accounts are optional. They keep encrypted copies of a ledger in a free [Supabase](https://supabase.com) project that belongs to whoever publishes the app. This takes about ten minutes, once.

## 1. The project

1. Create a free project at supabase.com.
2. Open **SQL Editor**, paste all of [`account.sql`](account.sql) and press **Run**.
3. Open **Authentication > Sign In / Providers > Email** and turn off **Confirm email**. The free mail service only reaches members of your own project team, so nobody else would ever get the confirmation.
4. Open **Authentication > URL Configuration** and add `mizan://login` to **Redirect URLs**.

## 2. Google login

1. In the [Google Cloud console](https://console.cloud.google.com), create a project, fill in the **OAuth consent screen** (external) and publish it.
2. Under **Credentials**, create an **OAuth client ID** of the type **Web application**. Add `https://YOUR-PROJECT.supabase.co/auth/v1/callback` as an authorized redirect URI.
3. In Supabase, open **Authentication > Sign In / Providers > Google**, turn it on and paste the client ID and the client secret. The secret stays in Supabase and never goes into the app.

## 3. The app

Copy the project address and the **publishable** key (`sb_publishable_...`, or the older `anon` key) from **Project Settings > API Keys**. Both are public by design. Never use the secret or `service_role` key.

- For every build: in the GitHub repository open **Settings > Secrets and variables > Actions > Variables** and add `MIZAN_ACCOUNT_URL` and `MIZAN_ACCOUNT_KEY`. The next build contains them.
- Only on one phone: in the app open **Account > Connect a server** and enter both.

## What the server can see

Email addresses, times and sizes. Amounts, names and notes are encrypted on the phone with a key made from the password, and the password itself is never sent. That is also why nobody can reset it.

Free projects have 1 GB of storage and are paused after a week without any use. A paused project is started again in the Supabase dashboard; nothing is lost on the phones.

The tests run these rules and the app's own code against a real Supabase server (`account` in `.github/workflows/build.yml`).
