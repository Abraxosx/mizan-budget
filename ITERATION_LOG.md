# Iteration log

What went wrong while building Mizan, why, and what fixed it. Newest last.

| # | Where | Symptom | Root cause | Fix |
|---|---|---|---|---|
| 1 | `:core:math` test | Biweekly occurrence test failed | The expected dates in the test were worked out wrongly by hand; the code was right | Corrected the expectation (2534 days from the anchor is exactly 181 fortnights) |
| 2 | CI run 1 | Job never started | GitHub Actions was blocked by account billing on the private repo | Repo made public, where Actions is free |
| 3 | CI run 2 | Room: `extraneous input '('` in the balance query | First guess (KSP not reading a private constant) was wrong: `current` is a reserved word in SQLite window syntax | Columns renamed to `currentBalance` and `projectedBalance` |
| 4 | String extraction | Some sentences were missing from `en.json` | The scanner took `"*/*"` for the start of a comment | Strings and comments are now read in one pass |
| 5 | CI run 6 | R8 release: `Multiple shrunk-resources files found` | AGP cannot build an app bundle while per-processor APK splits are on | Splits are off when a bundle is built, and CI builds the two in separate steps |
| 6 | CI run 7 | Emulator tests: HTTP 429 from Maven Central | Two jobs downloaded every library at once | The emulator job runs after the build and reuses its cache |
| 7 | CI run 8 | `base64: invalid input` for the signing key | The pasted secret held characters that are not base64 | Stray characters are ignored, and a key that does not open is reported by name |
| 8 | Android Studio emulator | Crash in `atio6axx.dll` at start | AMD OpenGL driver fault with hardware graphics | The virtual phone uses software graphics |
| 9 | Code review | A bill could post twice | The due list was read before the transaction, and the app and the background job can start together | The bill is read again inside the transaction; a test runs four at once |
| 10 | Code review | Changing the main currency turned a 250,000 IQD budget into $2,500.00 | Only the ledger was converted | Budgets, goals, debts, planned purchases and trips are converted too, all or nothing |
| 11 | Code review | Accounts in the trash still took entries | The lookup ignored the deleted mark | Saving looks up open accounts only, and a transfer cannot come back while either account is in the trash |
| 12 | Code review | Smaller ones: a rate kept after switching account, a comma rejected in the rate box, a damaged PIN value that crashed, gaps for empty Home cards | Missing checks | Fixed, with a test for the PIN value |
| 13 | Screenshots | The dinar sign was cut off and wrapped inside English text | Arabic script inside left-to-right text is measured narrower than it is drawn | English shows the code, IQD; the sign stays for right-to-left languages |
| 14 | Screenshots | The monthly note advised spending less on rent | It picked the biggest category | Categories with a regular bill are skipped, and the advice comes from Wants |
| 15 | Screenshots | "1 visits", Transfer cut off in Quick Add, flow chart labels over the bars in right-to-left layout | No singular form, chips wider than the row, label side not mirrored | All three fixed, singulars tested |
| 16 | Device tour | Took over 20 minutes, then every tap failed | The stock screen reader tool waits for an idle screen, and the emulator's launcher froze and covered the app | Faster driver, system error boxes hidden, crashes read from the log |
| 17 | Device tour | "Saved" messages queued up behind each other | The collector waited for each message to end before reading the next | The newest message replaces the current one |
| 18 | Device tour | A dinner "split 3 ways" looked like a full 18,000 expense until saved | The sharing sat under More options | The form says how many share it and what your part is |
| 19 | Emulator tests | Once: `Detected multithreaded access to SnapshotStateObserver` | Most likely the Compose test rule, which resumes effects on the thread that woke them. The same flow in the release build never failed | First try, a different test dispatcher, hung. The smoke test now drives the app from outside with UI Automator |
| 20 | Benchmark module | Did not compile | Arguments in the wrong order, and CI never compiled that module | Named arguments, and CI compiles it on every push |
| 21 | Code review | A typed transfer rate was used the wrong way round when the money left the main currency, and "1,310" was saved as 1.31 | The rate box and the ledger meant different directions, and the comma was read as a decimal point | A typed rate always means one unit of the foreign currency; tested both ways |
| 22 | Code review | An entry could be saved without its receipt, shares or rule | Five separate writes | One transaction for all of it, and the photo file is deleted when it fails |
| 23 | Code review | Losing the Keystore key looked like a broken app | Decrypting quietly made a new key that could never open the old data | Only sealing may create a key, and a recovery screen explains what happened |
| 24 | Family test with three phones | The father could not read his child's entries | The child's key was made after he had joined and was only given to the child | Adults receive every new child key |
| 25 | Migration test | Schema file not found | Unit tests read the assets of the debug build, not of the test source set | Schemas are added to the debug assets |
| 26 | Screenshots | The bucket warning in Quick Add was below 20 category chips | It followed the picker | It sits under the amount now |
| 27 | Device tour | Save was behind the keyboard in long forms | The button scrolled with the form | The button stays above the keyboard |
| 28 | Code review | "Undo import" kept the entries in the trash, so importing the same file again skipped all of it | The bank's fingerprints were still known | Undo removes the imported rows completely |
| 29 | Database rules test | Joining through the sync service would have failed: "new row violates row-level security policy" | An insert that ignores duplicates also has to pass the read rule, and a new member could not read its own request | Everyone may read what they sent; the test now sends exactly what the app sends |
| 30 | Emulator tour | "Income" was tapped but not chosen, once in many runs | The sheet was still sliding in | The tour waits for the result of the tap |
| 31 | Emulator tour | Once, the backup file was 32 bytes long and could not be restored | The app was closed while the password was still being stretched, after the file's header had been written | The backup is prepared completely before the chosen file is touched, and a failed one is removed |
| 32 | Family test, once in five runs | An invitation's QR code could not be read back | The reader finds the corners only at some sizes; measured with 150 random codes, one look read 78% | It tries a clean screenshot and then several sizes: 150 of 150 |
| 33 | Home test | A held card did not move | The gesture sat on the list, and the list took the movement for scrolling | Each card listens for the hold itself |
| 34 | Home test | The app never became idle while a card was held | The code that scrolls at the edge asked for every frame, also away from the edge | Frames are only asked for while the card is at an edge |
| 35 | Screenshots | Names of small flows overlapped in the money-flow chart, and chips touched the row below | Labels sat in the middle of bars only a few pixels high; rows had no space of their own | Labels keep a minimum distance, a tap picks the nearest label, rows are 6 dp apart |
| 36 | Family test again | One invitation in about forty could still not be read | The reader takes some data for corner marks. More sizes only made that rarer (entry 32 was too optimistic) | The code is checked while it is drawn, and drawn with another mask until the reader finds it at once. Reading also tries the picture turned |
| 37 | CI | All tests failed at once: a library could not be downloaded | The Android images of the tests were fetched again on every run | They are cached |
| 38 | Emulator test | Once: `StaleObjectException` on the first tap | The screen redrew between finding the button and clicking it | The button is looked up again |
| 39 | Arabic screenshots | Amounts lost their currency sign or wrapped in the middle | Android breaks a line after the dot in "د.ع"; 13 ways to write it were measured | Amounts are isolated from right to left and the dots are joined to their letters |
| 40 | Review of both prompts | No phone alert for personal budgets, price rises and double charges; the pace chart could not be tapped; some charts had no comparison | They existed only inside the app | Alerts without amounts, once each; every chart opens its entries and shows the change |
| 41 | Data tour | "I have a backup" was not found on the first screen | It stood below a list of categories that had become long | It stands at the top |
| 42 | Screenshots | With 200 subcategories every list of categories was too long to use | Lists were flat | Quick Add shows the parts of a category only after it is chosen, most used first, with a search; long lists open as a searchable window |
| 43 | Test on the real channel page | None: the page of 27 December was read correctly, over TLS 1.3 | – | The format of its posts is now part of the tests |
| 44 | Data tour | The app stopped at every start after a backup was restored | A backup file only says "a number"; long settings were listed by hand and the newest ones were missing, so they came back as short ones | Every setting registers its kind; values of another kind are skipped. A test saves and restores the settings |
| 45 | Review of the whole interface | 32 rows in Settings, most of them not settings; the most important figure looked like every other card; Quick Add was a wall of words | Features had been added one by one | A page for all tools with a search, sorted settings, one hero card per page, icon tiles, days as cards with sums, three views in Insights, first steps for new people |
| 46 | Arabic screenshots | Amounts inside sentences had the currency on the wrong side | Two nested isolates are laid out wrongly | One isolate from right to left with marks around the digits |
| 47 | Family test, once in hundreds of runs | "4242" was found in an encrypted packet | Four digits turn up by chance in random text | The test looks for a nine-digit amount |
| 48 | First use by the owner | There was no login, and the starting setup could not be changed later | Both were left out on purpose or by oversight | An optional account with email or Google, and a page called Starting setup |
| 49 | Prices of the services | Login by SMS cannot be free: Firebase bills every message, and so does every SMS provider | – | The code comes from a Telegram bot of the owner. Telegram vouches for the number, and the rules run inside the free database |
