# Diagnostics: from a crash on a phone to a fix

Everything here is free and optional. Nothing leaves a phone before its owner agrees.

## On the phone

| Part | What it does |
| --- | --- |
| `core/domain/Telemetry.kt` | `SanitizingTelemetryLogger` is the only way into the log. Events and kinds of errors come from fixed lists, screens are cut down to their name, and of an error only types and code lines pass. Tested with random text and with everything that must never get out. |
| `platform/Diagnostics.kt` | The log `files/diagnostic_log.json` (at most 400 lines and 64 KB, errors stay longest), crashes, pages that stopped responding and native crashes of the last run, caught errors of the database, CSV, receipt scan, assistant, Drive and family sync, slow starts. |
| Settings, Security and privacy | The switch (off by default) and "Export debug log". After a crash Mizan asks once. |

## Where reports go

1. **Your Supabase project.** Paste `docs/diagnostics.sql` into its SQL editor once. The function `mizan_report` accepts nothing but names of code and only counts. `mizan_problems` returns the summaries. There is no table anybody can read or write.
2. **Firebase Crashlytics**, if you add `app/google-services.json` (free Spark plan, no limit on reports). Mizan finds it by itself at the next build. It gets the same scrubbed errors, plus crashes and frozen pages it collects itself.

Sentry would be a third copy of the same data with a monthly limit in its free plan, so it is not used.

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
