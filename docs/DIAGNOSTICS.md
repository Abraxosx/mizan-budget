# Diagnostics: from a crash on a phone to a fix

Everything here is free and optional. Nothing leaves a phone before its owner agrees.

## On the phone

| Part | What it does |
| --- | --- |
| `core/domain/Telemetry.kt` | `SanitizingTelemetryLogger` is the only way into the log. Events and kinds of errors come from fixed lists, screens are cut down to their name, and of an error only types and code lines pass. Tested with random text and with everything that must never get out. |
| `platform/Diagnostics.kt` | The log `files/diagnostic_log.json` (at most 400 lines and 64 KB, errors stay longest), crashes, pages that stopped responding and native crashes of the last run, caught errors of the database, CSV, receipt scan, assistant, Drive and family sync, slow starts. |
| Settings, Security and privacy | Two switches (off by default) and "Export debug log". After a crash Mizan asks once. |
| `platform/ReportCenter.kt` | Everything for the developer waits in the table `outbox` of the encrypted database and is sent by `ReportWorker` as soon as there is a connection. `BetaShare` in `core/domain/DeveloperReports.kt` is the list of what may be sent. |
| Report a bug | In Settings, in Tools, and in the help of every page. |

## Where reports go

1. **Your Supabase project.** Paste `docs/diagnostics.sql` and then `docs/console.sql` into its SQL editor once. Phones can only call `mizan_send`. It adds a record, works out from the login who sent it, and refuses fields such as passwords or documents. No phone can read anything.
2. **Firebase Crashlytics**, if you add `app/google-services.json` (free Spark plan, no limit on reports). Mizan finds it by itself at the next build. It gets the same scrubbed errors, plus crashes and frozen pages it collects itself.

Sentry would be a third copy of the same data with a monthly limit in its free plan, so it is not used.

## The developer console

Open the project at supabase.com, Table Editor, schema `mizan`:

| Table or view | What it shows |
| --- | --- |
| `telemetry_events` | Every crash, frozen page and caught error, and one line for each start |
| `bug_reports` | What people wrote. Change `status` and `notes` right there |
| `beta_app_snapshots` | The newest figures of each person who shares them |
| `crashes_by_signature` | The same crash once, with how often and on how many phones |
| `bugs_by_person`, `people_overview` | Sorted by email or phone number |
| `crash_free_sessions` | The share of starts without a crash, for each version |

As a file, in the SQL editor: `select mizan.export_markdown('2.7.0', null, 30);` or `select mizan.export_json(null, 'somebody@example.com', 90);` The parts are version, person and days, and each may be null except the days.

From a computer: `MIZAN_DB_URL=postgresql://... python3 tools/console.py --markdown --version 2.7.0 > reports.md`. The address is under Connect in the project and holds the password of the database, so keep it out of this repository.

## From a report to an issue

`.github/workflows/crash-reports.yml` runs once a day, and by hand under Actions. It calls `tools/pull_crashes.py --issues`, which

- checks every line once more, because it comes from strangers' phones. A report is only a list of names of code, so nobody can write a message, or an instruction for an AI, into an issue;
- turns shortened names back with `tools/mappings/<version code>.txt.gz`;
- drops everything that does not point at a line that exists in this repository;
- opens at most five new issues a day with the code line, the steps before it and what to do, updates open ones, and opens a closed one again if a newer version still has the problem.

`python3 tools/pull_crashes.py` shows the list, `--log` adds it to `ITERATION_LOG.md`.

After every release, keep its mapping, otherwise its reports cannot be read:

```
python3 tools/keep_mapping.py app/build/outputs/mapping/release/mapping.txt 8
```

## Reading Crashlytics from the command line

Crashlytics has no command that lists crashes. Two free ways:

- the MCP server of the Firebase CLI (`npx firebase-tools@latest mcp`) gives an AI assistant tools that read Crashlytics issues;
- the export to BigQuery (Firebase console, Project settings, Integrations). The sandbox of BigQuery is free: `bq query --use_legacy_sql=false 'select issue_title, count(*) from `PROJECT.firebase_crashlytics.app_mizan_budget_ANDROID` group by 1 order by 2 desc limit 20'`

## For whoever fixes it, person or AI

1. Take the code line from the issue. There is no data of the person in it, on purpose, so work out the state from the steps.
2. Write a test that fails for this reason. Then fix it.
3. `./gradlew test`, `./gradlew assembleRelease`, a row in `ITERATION_LOG.md`, a new version number.
4. Close the issue.
