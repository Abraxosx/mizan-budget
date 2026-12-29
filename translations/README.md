# Translations kept for later

These files are not part of the app. Mizan speaks English and Arabic.

- `ckb.json`: Central Kurdish (Sorani), all 3,919 sentences of version 2.2.0. A native speaker has not read it yet.
- Badini: not started.

To continue: add the sentences that are new since (`python3 tools/i18n_keys.py` lists what is missing once the file is in
`app/src/main/assets/i18n/`), list the language in `Strings.LANGUAGES` (`ui/Formatter.kt`) and `res/xml/locales_config.xml`,
and add `res/values-ckb/strings.xml`. The assistant and the help articles only understand English and Arabic so far, so the
suggested questions must then be sent to it in English.
