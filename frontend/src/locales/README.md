# Translations (P5.2)

The interface text lives here, one folder per language and one JSON file per area (namespace):
`common`, `auth`, `home`, `search`, `favorites`, `couple`, `group`, `profile`, `pricing`, `welcome`, `movie`, `chat`, `errors`,
`import`, `swipe`, `push` (the service worker also bundles `push.json` for notification texts).

- **English (`en`) is the source.** Add or change a key in `en` first, then in every other language.
- **Languages:** `en`, `pl`, `uk`, `es`, `fr`. English is bundled; the others load on demand.
- **Machine-translated:** every non-English file was written by an AI model, not by a native speaker.
  Each language needs a native review before a marketing launch in that market (tone, gender agreement, plurals).
  The AI chat's fixed replies in `src/main/java/.../ai/ReplyLanguage.java` are machine-translated too.
- **Ukrainian** is written by meaning, not word for word (checked by `npm run i18n:check`): always polite lowercase «ви»; no
  gender brackets («Хто додав: {{name}}», not «Додав(ла)»); film titles and quotes in «»; plans are Solo, Duo and «Група».
  One word per idea: AI = ШІ, Couple Space = Наша пара, Group Space = Наша група, Swipe/live swipe = Обираємо разом,
  Favorites = Мій список, Watchlist tab = Подивитися, sealed rating = таємна оцінка, Wrapped = кінопідсумки,
  Surprise Me = «Здивуй мене», username = нікнейм, group owner/host = організатор.
- **Placeholders and tags:** keep `{{name}}` placeholders and `<em>`, `<strong>` tags exactly as in English.
- **Plurals:** use i18next suffixes (`_one`, `_few`, `_many`, `_other`). Polish and Ukrainian need `_one`, `_few`,
  `_many` and `_other`; Spanish and French need `_one`, `_many` and `_other`; English
  needs `_one` and `_other` (from `Intl.PluralRules`).
- **Server errors:** the API sends a stable `code` with every problem. `errors.codes.*` are exact translations;
  `errors.generic.*` are shown only outside English, where the server's more specific English text would not fit.

Checks (both run in CI):

- `npm run i18n:check`: same keys, plural forms, placeholders and tags in every language.
- `npm run lint`: `i18next/no-literal-string` fails on hard-coded text in JSX.

Language choice: the saved choice (`localStorage` key `lang`), else the browser language, else English. The switcher is
in the header (desktop and mobile menu) and on the profile page. Every API request sends `Accept-Language`, and the
AI chat answers in that language.
