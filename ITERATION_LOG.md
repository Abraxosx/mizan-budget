# Iteration log

What went wrong while building Mizan, why, and what fixed it. Newest last.

| # | Where | Symptom | Root cause | Fix |
|---|---|---|---|---|
| 1 | `:core:math` test | Biweekly occurrence test failed | The expected dates in the test were worked out wrongly by hand; the code was right | Corrected the expectation (2534 days from the anchor is exactly 181 fortnights) |
| 2 | CI run 1 | Job never started | GitHub Actions was blocked by account billing on the private repo | Repo made public, where Actions is free |
| 3 | CI run 2 | Room: `extraneous input '('` in the balance query | First guess (KSP not reading a private constant) was wrong: `current` is a reserved word in SQLite window syntax | Columns renamed to `currentBalance` and `projectedBalance` |
