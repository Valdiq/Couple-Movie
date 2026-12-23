# Legal texts (IMP-13, P7.2)

The privacy policy, terms of service and cookies notice were written by the developer and **not checked by a lawyer**.
The owner decided on 2026-12-23 to show them without a draft note.

## Where the texts live
- `frontend/src/legal/texts/<language>.js`, one file per language (en, pl, uk, es, fr). **Change `en.js` first, then every
  other language**, and `LAST_UPDATED` in `documents.js`. `legal.test.jsx` compares the structure of all languages.
  The Terms say the English version applies when they differ.
- Prices come from `frontend/src/lib/pricing.js` and trial length and Group slots from `GET /api/v1/plans`, so the terms
  always match the pricing page.
- Pages: `/privacy`, `/terms` (ends with the film-data credits; `/data-sources` redirects there), `/cookies` (links in the
  footer, on sign-up, on the pricing page and in the Profile "Your data" panel). Headings and buttons: `locales/*/legal.json`.

## Decided by the owner
- The app is run by a private person. No name or postal address is shown anywhere. Contact: couplemovie.info@gmail.com.

## What the texts promise, so the app must keep it
1. Deleted data leaves the backups within 30 days: Neon Free keeps 6 hours of history, and the backup bucket needs the
   30-day delete rule (`docs/factory/deploy.md`, "Nightly backup").
2. The checkout (IMP-18) shows the full price with tax, asks whether the plan starts at once, and refunds the unused days
   when someone in the EU withdraws within 14 days.
3. The database is in the EU, AI runs in Vertex AI's EU multi-region, and mail goes through Gmail (`MAIL_HOST` default).
4. Minimum age 16 in every country.
5. Usage is counted only in our own database (`usage_events`, 180 days) and never from chats, lists or ratings. When
   someone objects by email, delete their `usage_events` rows and leave them out from then on (no switch for this is built
   yet: add one with the first request).
6. The emails on the statistics page are for one message, that paid plans are open. No newsletter, no other use.

## Check before paid plans open
- EU rules generally ask for the name and address of whoever runs a paid service (and the GDPR for the controller's
  identity). The pages leave them out on the owner's decision; get this checked before taking money.
- Have a lawyer read the liability limit, the withdrawal wording and the governing-law section.

## Film data licences
Read `docs/factory/adopt/data-licensing.md` first. It lists what TMDB, JustWatch (via TMDB) and OMDb (CC BY-NC 4.0,
non-commercial) allow, where the app uses each, and the options before paid plans open. The OMDb non-commercial
licence and the TMDB commercial terms must be settled before Stripe is switched on.

## Account rights already built
- `GET /api/v1/me/export`: JSON file of everything stored about the caller (secrets left out).
- `DELETE /api/v1/me` with `{"email": "<account email>"}`: deletes the account and all its data in one
  transaction, cancelling a paid subscription first.
- `UserDataMap.java` lists every user-linked table; `AccountDataIntegrationTest` fails when a new table points at
  users without being listed, so export and deletion stay complete.
