# CoupleMovie: final plan

Date: 14 December 2026. This plan is built from the audit and four rounds of decisions. Prices are in USD. Every item ships as its own branch (`fix/...` or `feat/...`), with short commits and a short PR description. **🟠 YOU** marks your action, and **🔵 APPROVE** marks a point where I stop and wait for your OK.

## Decided
| Topic | Decision |
|---|---|
| Hosting | Cloudflare Pages (frontend), Cloud Run in an EU region (backend), Neon Postgres with pgvector, and AI on Vertex AI in the EU. Meilisearch is removed. Budget alert at $50, plus a daily AI spend cap |
| AI | Gemini 2.5 Flash for reasoning, plus 2.5 Flash-Lite for simple turns, on Vertex AI in the EU. The model is a setting. Names are anonymised before anything is sent |
| Design | C, velvet glass (keeps the violet and neon vibe), accessibility fixes, blurred film backdrops on film and match pages, and an ambient loop on the landing page only |
| Plans | Free · Solo $5.99 a month or $54 a year · Duo $9.99 or $89 (the host pays, the partner is covered) · Group $19.99 for 6 slots + $4.99 per extra slot, up to 10 (yearly at 9 times the monthly price: $179.91 + $44.91 a slot). 7-day trial on paid plans |
| Plan rule | Solo upgrades Me, Duo upgrades both partners plus Us, Group upgrades the group. Plans stack: Solo and Duo users join groups free, and a group host can also have a couple space |
| Free limits | 15 favourites, 15 films on the shared list, 2 live swipe sessions a week, 3 AI searches a day, 3 AI chat messages a week |
| AI search vs chat | Search finds: one description, one list. Chat decides: memory, both tastes, explanations and actions |
| Payments | Stripe stays mocked until the launch item (P11, the last step). Its endpoints are switched off until then |
| Mobile | An installable website (PWA) with push notifications, not store apps |
| Languages | English, Polish, Ukrainian, Spanish and French (German, Italian and Portuguese removed on 2026-12-22, owner's decision). Only one-off translation costs, with no monthly increase |

## Phase 0: Set up
- **P0.1 Install the factory into the repo.** A `chore/adopt-software-factory` branch adds the audit, plan and factory files (nothing existing is overwritten), and I open a PR and merge it myself, as you allowed.
- **P0.2 🟠 YOU (IMP-01):** rotate the production JWT secret and the Stripe keys (treat them as leaked). Check what is left on GCP: is the Cloud SQL instance with the 50,000 films stopped (data kept) or deleted? Turn on branch protection for `main` and Dependabot alerts in GitHub settings. I'll send exact click-paths.
- **P0.3 🔵 APPROVE: how merges work.** Either you merge each PR yourself, or I merge once CI and the tests are green. Your standing rule is "merge only when I say", so tell me which you want for this plan.

## Phase 1: Security and correctness (1 PR each)
1. **IMP-02** Close the critical holes. The admin endpoint becomes admin-only and single-run, the built-in secret fallbacks are removed, the app refuses to start without real secrets, and the Stripe endpoints are off while payments are mocked.
2. **IMP-03** Stop leaking data. Responses go through DTOs (no password hashes or Stripe IDs), errors no longer reveal internals, there's no user enumeration, the avatar URL is validated and emails are lower-cased.
3. **IMP-04** Harden accounts. Email verification is enforced, Google linking is made safe, tokens die on logout and password reset, there's no token in the URL, and the API returns 401 JSON.
4. **IMP-05** Rate limits and input bounds: login, emails, search and AI are rate-limited, ratings must be 1–10, and page sizes are capped, with safe search filters.
5. **IMP-06** Upgrade dependencies: Spring Boot 3.5.x, DJL, pgjdbc, axios and react-router, and unused frontend packages are removed.
6. **IMP-07** Fix the broken public flows: reset and verify links, public pages without login, self-hosted mood icons, and a clear "can't reach the server" state.
7. **IMP-08** Make limits and invariants race-safe: the new free limits (15/15), one partner only, a maximum group size, and unique constraints.
8. **IMP-09** Safety-net tests: access-control tests for every endpoint, limit tests, Vitest and Playwright for login, linking, matching and lists, and the lint errors fixed.
9. **IMP-10** CI and operations: GitHub Actions (build, tests, gitleaks, Trivy, Dependabot), Flyway migrations, a health endpoint, non-root containers, a compose file and `.env.example`.

## Phase 2: Move to the new hosting (IMP-11, IMP-17)
- **P2.1 🔵 APPROVE: deployment plan.** It covers the region, services, monthly cost by scenario, secrets list and rollback.
- **P2.2 🟠 YOU: accounts and keys.** Pick or create the GCP project and billing (a card is fine now) and enable Cloud Run and Vertex AI. Create Neon and Cloudflare accounts. Add the secrets in the places I list. Never paste a key in chat.
- **P2.3 🟠 YOU: the film data.** Give access to export the 50,000 films (a Cloud SQL export or a pg_dump), or OK a fresh import from OMDb and TMDB.
- **P2.4 Build:** remove the Cloud SQL socket factory, swap Meilisearch for Postgres full-text and trigram search plus pgvector (F-15, typo-tolerant), bake the AI model into the image, add HTTP timeouts, and point the frontend at the new API.
- **P2.5 Staging:** a staging environment, nightly database backups with a tested restore, uptime monitoring, error tracking, and the $50 budget alert plus the AI spend cap.
- **P2.6 IMP-17:** load test with 100 simultaneous users on staging, then performance fixes until it holds.
- **P2.7 🔵 APPROVE: production go.** The app goes live privately (no public launch yet).

## Phase 3: AI (IMP-16 and multilingual vectors)
1. **AI chat v2:** Gemini 2.5 Flash with a Flash-Lite router on Vertex EU, the model as a setting, tools (search, details, our history, where to watch, add to list with your confirmation), chat memory, streaming answers, film cards checked against the catalogue, and per-plan quotas.
2. **Guardrails:** name anonymising, a filter for personal data, injection defences, films-only scope, a token and tool-call cap per turn, and a daily spend cap.
3. **Built-in quality checks:** a small set of conversations and attacks runs in CI on every prompt or model change. This is part of the build, not a separate day of testing.
4. **AI search:** stays one-shot, and is clearly different from chat in the interface.
5. **Multilingual embeddings:** swap to a multilingual model and re-embed the catalogue once (free, on our own CPU).

## Phase 4: Plans and pricing (IMP-14, billing still mocked)
- **P4.1** Plan model: Free, Solo, Duo (the host plus a covered partner), and Group with slots (6 to 10, $19.99 + $4.99). Plans stack, and the 7-day trial runs inside the app with no card.
- **P4.2** Limits and features enforced per plan, as shown in the simulator.
- **P4.3 🔵 APPROVE: pricing page mockup.** It has the plan cards, the Me/Us/Group comparison, live previews of locked features and the yearly toggle.
- **P4.4** Build the pricing page, plus "Unlock with Duo" previews inside the app instead of dead ends.

## Phase 5: Design C (IMP-12) and interface translation
- **P5.1** Accessibility fixes first: button names, contrast, reduced motion and one main heading per page.
- **P5.2** Move every interface text into translation files (react-i18next), so the restyle and translation touch each page once.
- **P5.3 🔵 APPROVE: page by page.** Restyle in design C in groups (Home and Search, Couple Space and Favourites, Group, Profile and Auth). I send screenshots before each merge.
- **P5.4** Film backdrops on film and match pages. The landing page gets the ambient loop slot; the real video comes in Phase 9.

## Phase 6: Features
| ID | Feature | Notes |
|---|---|---|
| F-01 (IMP-15) | Guest invite link: the partner swipes before signing up | Status: done (Swipe page share panel, `/invite` page and `/api/v1/invites`, `/api/v1/guest/session`; guest swipes move to the account on sign-up; translations machine-made, native review pending) |
| F-02 | Live swipe session on both phones, with instant matches | Filters on Duo and Group. Status: done (Swipe page and `/api/v1/live-swipe`; couple and group sessions, Postgres NOTIFY plus polling across instances; translations machine-made, native review pending) |
| F-03 | Where to watch by country, plus an "our services" filter | Status: done ("Where to watch" on the film page: stream, free, rent and buy offers from TMDB watch providers in the saved country, else the browser's, else US, each linking to the TMDB watch page, "Streaming data provided by JustWatch" next to it; cached per film in `movie_watch_providers` for 24 h; "My streaming services" panel on the Profile page with country and services; "Only on my services" in Surprise Me; `/api/v1/movies/{id}/watch-providers`, `/api/v1/watch/settings`, `/api/v1/watch/providers`; shows nothing without a TMDB key; translations machine-made, native review pending). 🟠 YOU: TMDB and OMDb commercial terms before live Stripe, see `data-licensing.md` (P7.2) |
| F-04 | Import from Letterboxd or IMDb | Status: done (Import page and `/api/v1/import`; free plan keeps its 15-film list cap, rated films first) |
| F-05 | Installable website (PWA) with push notifications | Status: done (manifest and service worker with offline app shell and update prompt, install card with iOS hint, Web Push via VAPID with per-device subscriptions and per-category settings on the Profile page, `/api/v1/push`; push stays off until the owner adds the VAPID keys, docs/factory/deploy.md; translations machine-made, native review pending) |
| F-06 | Compatibility score and taste insights | Score free, insights paid. Status: done (taste panel on the Couple and Group pages and `/api/v1/taste`; score from ratings, favourites and catalogue vectors with reasons and a 30-day history, cold start below 5 films each; insights on Duo or the host's Group plan, otherwise a locked preview with counts; no AI calls; translations machine-made, native review pending) |
| F-07 | Sealed post-film ratings, revealed together | Status: done ("Rate in secret" on watched films on the Couple and Group pages and `/api/v1/sealed-ratings`; ratings and a one-line note stay sealed until everyone rated or 7 days passed, then a reveal shows them together and copies them into the open ratings for the taste score and recommendations; push on "sealed" and on reveal under one new notification setting; Duo for a couple, the host's Group plan for a group, otherwise a locked preview; translations machine-made, native review pending) |
| F-08 | Couple Wrapped (year in review) | Ready before December. Status: done (`/Wrapped` story cards linked from the Couple and Group pages and `/api/v1/wrapped`; films, hours, genres, moods, decades, most-matched swipe film, biggest sealed-rating gap, compatibility trend, vote winners, movie nights and rule-based fun labels, computed on the server and cached per period; opens Dec 1, past years any time, admin/test preview of any range; free short version with locked cards, full with Solo or Duo, Group Wrapped with the host's Group plan; per-card PNG made in the browser with "hide names"; private link for the couple or group only; "Your Wrapped is ready" push from Dec 1, once per couple or group across instances; no AI one-liner yet; translations machine-made, native review pending) |
| F-09 | Recommendations that learn from skips | Status: done (per-user skip history from live swipe left swipes, Surprise Me "another one", "Not for me" with undo on recommendation cards and imported low ratings; 30-day half-life, films near skips and often-skipped genres ranked lower in recommendations, the live swipe deck, Surprise Me and the AI chat search, a skipped film hidden for a Profile setting of 0 to 365 days; "What you've taught us" panel with reset on the Profile page and `/api/v1/skips`; only the caller's own skips ever count; data export (P7.1) must include them; translations machine-made, native review pending) |
| F-10 | TV series support | Status: done (series are catalogue titles like films, so favourites, the shared and group lists, live swipe, ratings and plan limits apply unchanged; a Films/Series/All type in search, filters and AI search; live swipe decks can deal films (default), series or both on every plan; series cards and lists say "Series"; the details page shows seasons, episodes, status and networks, fetched from TMDB once when a series is first opened; series embeddings say "TV series"; the chat knows series; admin import of TMDB popular series (`/api/admin/series`, workflow `staging-import-series.yml` with the staging URL guard); V21; without a TMDB key series keep their OMDb data. Open: where-to-watch for series, Surprise Me and taste compatibility stay film-only, group list cards show no series label; translations machine-made, native review pending) |
| F-11 | Group voting night (ranked choice) | Status: done (voting card on the Group page and `/api/v1/group-votes`; a member starts a vote on 3 to 8 films from the group list, a live swipe's matches, Surprise Me or search with a 30 min to 48 h deadline (2 h default); everyone ranks in secret with drag and drop or up/down buttons; instant-runoff count when all voted or at the deadline, ties broken by fewer first choices, then group taste fit, then a recorded seeded draw; round-by-round explanation; push on start, 30 minutes before the deadline to non-voters, and on the result; the host's Group plan starts votes, otherwise a locked preview; `GroupVoteDecided` event is the F-12 hook; translations machine-made, native review pending) |
| F-12 | Movie-night planner and reminders | Status: done (Movie nights card on the Couple and Group pages and `/api/v1/movie-nights`; a couple or a group plans a night at a local time in a time zone, weekly nights keep their wall-clock time across daylight saving and can skip a week; a film or "decide on the night" with a live swipe or a group vote whose `GroupVoteDecided` winner fills the film in; yes/maybe/no answers; "Add to calendar" .ics; push in a new `movieNights` setting: planned, changed, cancelled, 24 h before when more than a day away, 1 h before, and a "how was it" prompt that marks the night watched and opens the sealed rating; reminders claimed with `SKIP LOCKED`, sent once across instances; Duo for a couple, the host's Group plan for a group, otherwise a locked preview; translations machine-made, native review pending) |
| F-13 | Languages: translated film data (TMDB translations, Flash-Lite for the gaps, about $2–3 per language once), localised search and AI answers | Status: done (EN, PL, UK, DE, ES, FR, PT-BR, IT: `movie_translations` (V19) filled by a resumable admin backfill from TMDB, Flash-Lite for missing plots within a run and daily token budget; titles, plots and taglines in the request language with the English title alongside, search matches localised titles and plots, AI chat cards and tools localised; TMDB credit in the footer and on translated details. Owner runs `staging-translate.yml` per `docs/factory/deploy.md`) |
| F-14 | Surprise Me using both tastes and your services | Status: done (Surprise Me dialog on Home, Couple and Group pages and `/api/v1/surprise`; blends both tastes with Duo and every member's with the host's Group plan, leaves out what anyone saved, rated or skipped, optional mood, runtime and era, a "why" line, another one, add to the shared or group list, start a live swipe with it; free 3 a day; "your services" filter added by F-03) |

Order: F-01, F-04, F-02, F-05, F-03, F-13, then F-06, F-07, F-14, F-11, F-12, F-09, F-08, F-10.

## Phase 7: Legal basics (IMP-13), before any public launch
- **P7.1** Privacy policy, terms, account deletion, data export, TMDB attribution, and a note on where AI processing happens. I draft them. Status: done (drafts at `/privacy`, `/terms`, `/cookies`, `/data-sources`; export and deletion on the Profile page; see `docs/legal/README.md`)
- **P7.2 🟠 YOU:** check the OMDb and TMDB commercial-use terms (I'll list exactly what to check), and review and approve the legal texts. I'm not a lawyer, so a quick professional check is wise before launch.

## Phase 8: Release flow (staging first)
- Every push to `main` that passes CI is built once and deployed to staging automatically (Cloud Run staging and https://staging.couple-movie.pages.dev). Production is a manual "Promote to production" that deploys an image staging already ran, by digest, never a rebuild; rollback is promoting an older digest. Runbook: `docs/factory/deploy.md`.
- The existing production database (copied from Cloud SQL to Neon, no Flyway history) is checked against the V1 schema and then migrated to the latest version on the first deploy, in one transaction; back it up first (checklist in the runbook).

## Phase 9: Videos (Marketer)
- About 5 vertical promo videos in English: a real-life opening moment, an acting Gemini voice, original music and sound effects, no copyrighted footage and no beat-zoom effect. Plus the landing-page ambient loop. You post them; I never publish.
- **🟠 YOU:** review the videos.

## Phase 10: Retrospective
- **🟠 YOU:** go through the retrospective with me: what worked, what to change in the factory.
- Include: add the staging-first release flow (Phase 8: a free test environment that every change reaches first, production only by promoting what staging ran) to the software-factory template for real business projects (not for throwaway test projects).

## Phase 11: Live Stripe payments, last (IMP-18)
- Real Stripe checkout, prices in USD (monthly and yearly), Group slot quantity, webhooks done properly (past-due, cancellation, no double subscriptions), success and cancel pages, invoices. Built and tested with Stripe test mode on staging before.
- **🟠 YOU:** add the live Stripe keys as secrets and say go.

## Ongoing
- `/feature`, `/fix`, `/promo` and `/release` for new work: always staging first, then promote. Monthly cost and usage checks against the budget.

## Everything that needs you, in order (updated 19 December 2026)
Only three steps wait for you, at the end:
1. P9 Review the videos.
2. P10 The retrospective.
3. P11 Add the live Stripe keys and approve going live.

Everything else (including the earlier 🔵 APPROVE points: production go, pricing page, design groups, language list, legal drafts) no longer waits for your approval. I do it on my own, with a checklist you can follow and a short update when each phase finishes. Earlier list, kept for the record:
1. P0.2 Rotate secrets, check what's left on GCP, turn on branch protection.
2. P0.3 Choose how merges work.
3. P2.1 Approve the deployment plan.
4. P2.2 Set up accounts and add secrets: GCP project and billing, Neon, Cloudflare.
5. P2.3 Give access to the film data or OK a fresh import.
6. P2.7 Give the production go.
7. P4.3 Approve the pricing page mockup.
8. P5.3 Approve the design, page group by page group.
9. F-13 Confirm the language list.
10. P7.2 Check the TMDB and OMDb terms and approve the legal texts.
