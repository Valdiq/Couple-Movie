# Legal texts: what to review before launch (IMP-13, P7.2)

The privacy policy, terms of service, cookies and storage notice and data-source page are **drafts written by the
developer, not by a lawyer**. Every page shows "Draft, not legal advice, review before launch". Have them checked
before a public launch or before Stripe goes live.

## Where the texts live
- Text (English, the binding language): `frontend/src/legal/documents.js`. Prices come from
  `frontend/src/lib/pricing.js` and trial length and Group slots from `GET /api/v1/plans`, so the terms always match
  the pricing page.
- Pages: `/privacy`, `/terms`, `/cookies`, `/data-sources` (links in the footer, on sign-up, on the pricing page and
  in the Profile "Your data" panel). Page chrome is translated into all 8 languages (`locales/*/legal.json`); the
  legal body stays English with a note saying so.

## What you must fill in or confirm
Search `documents.js` for `[TO CONFIRM:` and replace each one. They are:
1. Controller: your legal name and postal address; a privacy contact email.
2. Neon region; Cloud Logging retention; Neon restore window (how long deleted data stays in backups).
3. Email provider used for sign-up and reset mails.
4. Each processor's DPA and transfer basis (Google Cloud, Neon, Cloudflare, Stripe later).
5. Vertex AI: that prompts are not used to train Google's models (current Google Cloud terms).
6. Minimum age per market (draft says 16); lead supervisory authority.
7. VAT on prices; EU 14-day withdrawal wording and the consent step at checkout; liability cap; governing law.
8. Whether Cloudflare sets any security cookie on the site (the storage notice says no cookies).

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
