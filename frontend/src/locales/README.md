# Translations (P5.2)

The interface text lives here, one folder per language and one JSON file per area (namespace):
`common`, `auth`, `home`, `search`, `favorites`, `couple`, `group`, `profile`, `pricing`, `welcome`, `movie`, `chat`, `errors`,
`import`, `swipe`, `push` (the service worker also bundles `push.json` for notification texts).

- **English (`en`) is the source.** Add or change a key in `en` first, then in every other language.
- **Languages:** `en`, `pl`, `uk`, `es`, `fr`. English is bundled; the others load on demand.
- **Written by meaning, not word for word.** Say what the person gets, short and friendly, without gendered forms. Ukrainian
  was partly corrected by a native speaker and sets the tone; Polish, Spanish and French follow it but had no native review.
  The same words are used in `ai/ReplyLanguage.java` (chat replies) and `night/NightEmailText.java` (emails).
  `npm run i18n:check` also checks the main wording rules below.
- **Ukrainian:** always polite lowercase «ви»; quotes in «»; plans are Solo, Duo and «Група». One word per idea:
  AI = ШІ, Couple Space = Наша пара, Group Space = Наша група, Swipe = Свайп, live swipe = живий свайп,
  Favorites = Обране («Додати в обране», «Видалити з обраного»), Watchlist tab = Подивитися, sealed rating = таємна оцінка,
  Wrapped = кінопідсумки, Surprise Me = «Здивуй мене», username = нікнейм, group owner/host = організатор.
- **Polish:** lowercase «ty/wy», quotes in „”. Nasza para, Nasza grupa, Swipe / swipe na żywo, Ulubione, Do obejrzenia,
  tajna ocena, filmowe podsumowanie, „Zaskocz mnie”, dopasowanie, organizator, plan Grupa.
- **Spanish** (Spain): «tú/vosotros», quotes in «». Nuestra pareja, Nuestro grupo, Swipe / swipe en vivo, match, Favoritos,
  Por ver, la lista de los dos, nota secreta, resumen de cine, «Sorpréndeme», quien organiza el grupo, plan Grupo.
- **French:** always «vous», quotes in « » with no-break spaces (also before ? ! : ; %). Notre couple, Notre groupe,
  Swipe / swipe en direct, match, Favoris, À voir, note secrète, rétro ciné, « Surprends-moi », formule Groupe.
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
