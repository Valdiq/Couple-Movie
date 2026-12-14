# Adopt report: CoupleMovie

Date: 2026-12-14. Sources: `01-product-audit.md` (P-, G-), `02-developer-audit.md` (D-), `03-tester-audit.md` (T-, UX-), `04-devops-audit.md` (S-). Currency: EUR. Owner rule: free tiers only, never add a payment card. Findings that more than one agent reported are merged into one row, with all their IDs listed.

**Product one-liner (derived, please confirm):** CoupleMovie is a web app that helps couples, and groups of up to 7 friends, agree on what to watch: link with your partner, add films you both want, get matches, and ask an AI that knows both your tastes. Who pays (derived from the code): individual users, for a Pro plan through Stripe, shown as $15/month per user.

## Verdict
- **Idea: needs work.** The problem is real but minor. The market is small and full of cheap swipe apps. The price is 5 to 7 times the market rate and charged per user. Both partners must sign up before either sees any value. Score about 4/10.
- **Code: needs work.** The code is well layered, with real product depth, ownership checks and BCrypt passwords. But 3 critical holes are open: a forgeable JWT, forged Pro upgrades and a public endpoint that drops a table. High-severity issues are open too, including exposed password hashes.
- **Tests: poor.** 11 backend tests with 26% line coverage. Nothing covers access control, webhooks or OAuth. There are no frontend or end-to-end tests, and the suite only runs after workarounds.
- **Security: poor.** The holes above, plus no rate limiting, stack traces sent to the browser, and 15 critical and 86 high dependency vulnerabilities. No secret was ever committed: gitleaks over the full history is clean.
- **Design: needs work.** Critique 24/40, audit 11/20. Layouts hold at every width, but there are accessibility failures (unnamed buttons, low contrast) and a generic purple-gradient look.
- **Hosting: poor for your rules.** Cloud Run + Cloud SQL + Vertex AI needs a GCP card (about EUR 10 to 12 a month). There is no CI, no backup, no monitoring and no health endpoint.

**Overall:** worth continuing as a relaunch test of about 60 days, but not as it is. Fix security first, then the payment flow, the GDPR basics and the price. **The current hosting is not right**, because it needs a card. Move to the zero-card stack (option B below) once the security items are fixed.

## Must do first
1. **You: rotate secrets and close the old GCP project** (IMP-01). When an environment variable is missing, the code falls back to a widely published JWT key and to placeholder Stripe secrets. Treat the production `JWT_SECRET`, Stripe webhook secret and Stripe API key as compromised and rotate them. Check that nothing on GCP is still billing (Cloud SQL, Artifact Registry, the Meilisearch host). Take a final `pg_dump` first if the data matters.
2. **Close the critical holes before any public URL** (IMP-02). These are the unauthenticated admin endpoint that drops `vector_store` (D-01), and the secret fallbacks that allow forged logins and free Pro (D-02, D-03, S-01).
3. **Stop exposing user data** (IMP-03). Partner password hashes, Google IDs and Stripe IDs are returned to other users (D-04/T-04). Error responses carry stack traces and SQL text (D-06/T-07/T-08).
4. **Block account takeover and abuse** (IMP-04, IMP-05). Email verification is not enforced and Google linking is unsafe (D-05). Login, email sending and AI chat have no rate limits (D-07/T-05).
5. **Patch dependencies** (IMP-06). Spring Boot 3.3.0 ships Tomcat CVE-2025-24813 among 15 critical CVEs (S-04).
6. **Add the GDPR basics before an EU relaunch** (IMP-13). There is no privacy policy, account deletion or data export (P-04).

## Findings
| ID | Sev | Area | Summary | Item |
|---|---|---|---|---|
| D-01 | critical | AuthZ | Public `/api/admin/ai/backfill-vectors` drops and rebuilds the vector table, starting a new thread on every call | IMP-02 |
| D-02, D-03, S-01 | critical | Secrets | JWT, Stripe, Meilisearch and DB secrets have fallback values in code; a forged JWT and a forged Pro upgrade were both proven | IMP-01, IMP-02 |
| P-01 | critical | Business | A relaunch with the holes open leads to account takeover, free Pro and data loss | IMP-02 to IMP-05 |
| D-04, T-04 | high | Data exposure | Couple endpoints return the partner's bcrypt hash, email, googleId and Stripe IDs | IMP-03 |
| D-06, T-07, T-08 | high | Errors | Stack traces, SQL text and upstream URLs reach clients; every error maps to 400 | IMP-03 |
| D-05 | high | Auth | Email verification is not enforced; Google login links to an unverified account (pre-account takeover) | IMP-04 |
| D-07, T-05, P-09 | high | Abuse, cost | No rate limits on login, email sending, OMDb search or Gemini chat | IMP-05 |
| S-04, D-23 | high | Dependencies | 15 critical and 86 high CVEs; about 13 unused frontend dependencies | IMP-06 |
| T-01 | high | Broken flow | Password-reset and verify-email links send logged-out users to the login page | IMP-07 |
| D-17, T-03 | high | Limits | Free-plan limits are racy: 21 favorites were stored against a limit of 15 | IMP-08 |
| D-08, T-19 | high | Tests | 26% coverage; no access-control, webhook or frontend tests; the suite needs workarounds | IMP-09 |
| S-02, S-03 | high | CI, repo | No CI; `main` is unprotected; no Dependabot | IMP-10 |
| S-09 | high | Operations | No backup, restore test, uptime check or error tracking | IMP-11 |
| S-10, P-07 | high | Cost | The as-built stack needs a GCP card (Cloud SQL has no free tier) | IMP-11 |
| UX-01 | high | Accessibility | Clickable cards and icon links have no accessible name (axe critical) | IMP-12 |
| P-04 | high | Legal | No privacy policy, terms, account deletion or data export | IMP-13 |
| P-02 | high | Pricing | $15/month per user, against about EUR 2 to 3 per couple at rivals; USD only, no trial | IMP-14 |
| P-03 | high | Onboarding | Both partners need accounts before they see any value | IMP-15 |
| D-16, T-09 | medium | Session | JWT is passed in the redirect URL and kept in localStorage; it stays valid for 24 h after logout or reset | IMP-04 |
| D-20, T-06 | medium | API | The protected API answers 302 to Google instead of 401 | IMP-04 |
| D-10, T-12 | medium | Privacy | User enumeration on forgot-password, resend and register | IMP-03 |
| D-22, T-10 | medium | Input | `avatar_url` accepts `javascript:` and 8 MB data URLs; emails are not lower-cased | IMP-03 |
| D-09, T-11 | medium | Validation | Ratings of 1e9, -3 and NaN are accepted | IMP-05 |
| D-19, T-13 | medium | Performance | Page and batch sizes are unbounded; the group view runs N+1 queries | IMP-05 |
| D-12 | medium | Payments UX | After paying, users land on a 404 page | IMP-07 |
| T-02 | medium | Broken flow | Public pages and the 404 page force login | IMP-07 |
| T-16 | medium | Reliability | Mood chips load emoji images from a third-party CDN and break when it is down | IMP-07 |
| T-17 | medium | Error state | When the API is down, a logged-in user sees "Please log in" | IMP-07 |
| D-13, P-08 | medium | Payments | Past-due users stay Pro; webhooks are not idempotent; double subscriptions are possible | IMP-08 |
| D-11, D-14 | medium | Integrity | Races in couple accept and group join (two partners, more than 7 members) | IMP-08 |
| D-15, S-07 | medium | Migrations | Schema by `ddl-auto: update`, no Flyway, vector table DDL in Java code | IMP-10 |
| S-05 | medium | Containers | Images run as root; no `.dockerignore`; `npm install` instead of `npm ci`; Node 20 is end of life | IMP-10 |
| S-06 | medium | Health | No health endpoint | IMP-10 |
| D-18 | medium | Reliability | No HTTP timeouts; the ONNX model is downloaded at startup | IMP-11 |
| S-08 | medium | Environments | One environment only, no release tags | IMP-11 |
| S-11 | medium | Portability | The frontend defaults to the dead Cloud Run URL; the backend is tied to GCP libraries | IMP-11 |
| S-12 | medium | Data region | Gemini location defaults to `us-central1`, so partner data leaves the EU | IMP-11 |
| UX-02, UX-03 | medium | Accessibility | Contrast failures; no support for reduced motion | IMP-12 |
| UX-05 | medium | Design | No design tokens; generic AI-template look | IMP-12 |
| P-05 | medium | Legal | OMDb and TMDB commercial terms not checked; no TMDB attribution | IMP-13 |
| P-06 | medium | Market | Platforms such as Netflix are adding AI discovery for single viewers | Not planned |
| D-21 | low | Injection | Meilisearch filter is built by string concatenation | IMP-05 |
| T-14, T-15 | low | API | An unknown enum value is silently accepted; a duplicate favorite returns nulls | IMP-05 |
| T-18 | low | Performance | One 815 kB bundle; LCP 3.0 to 3.8 s | IMP-12 |
| UX-04, UX-06 | low | Semantics, copy | Pages lack an h1; the Welcome page shows untrue stats | IMP-12 |
| S-13 | low | Onboarding | README points to a compose file that is missing; no `.env.example` | IMP-10 |

## Strengths
- Real product depth: couple matching, dual ratings, groups of up to 7, Pro limits, and AI chat over both partners' history. This is ahead of most rivals.
- Clear layering from controller to service to repository. Ownership checks hold in tests: IDOR, a third person accepting a couple invite, and non-members opening a group were all refused.
- BCrypt passwords. The JWT signature and expiry are checked (`alg=none` is rejected). CORS allows one origin. Attempts to set plan or role through the profile update are ignored.
- The Stripe webhook signature check works when a real secret is set. Checkout takes `userId` from the server, not from the client.
- Unique constraints on email, username, couple movies and favorites. Queries are parameterised everywhere.
- Embeddings run locally (no per-call cost) and recommendations are cached. Variable cost is about EUR 0.25 per Pro user a month (estimate).
- The frontend has no horizontal overflow from 375 to 1440 px, good empty states and visible usage counters.
- No secret was ever committed.

## Hosting
DevOps recommendation, unchanged: **move to option B** after IMP-02 and IMP-06. It is the only option that costs EUR 0, needs no card and runs in the EU. It is demo grade: cold starts of about 1 minute, 512 MB of RAM, and Neon compute limits at 10x traffic. Prefer Postgres full-text search plus pgvector over Meilisearch. The move takes 3 to 5 developer days. If you ever accept a card, Cloud Run + Neon is the next step for reliability, with the same image. Prices were looked up on 2026-12-13 and 2026-12-14; sources are in `04-devops-audit.md`.

| Option | Card? | Today (50 DAU) | 10x (500 DAU) | Main risk |
|---|---|---|---|---|
| A. As built: Cloud Run + Cloud SQL + Vertex AI | yes | about EUR 10 to 12 (estimate) | about EUR 15 to 30 | breaks the no-card rule |
| **B. Cloudflare Pages + Render free (Frankfurt) + Neon free (Frankfurt) + Gemini API free tier** | no | EUR 0 | EUR 0 within limits; Neon's 100 CU-h and 5 GB egress will likely be hit | 512 MB RAM (ONNX fit untested); spin-down when idle; Neon keeps 6 h of PITR only, so you need your own nightly dump; on the Gemini free tier, prompts may be used to improve Google products |
| C. Supabase free instead of Neon | not stated | EUR 0 | EUR 0 | 500 MB DB, paused after 7 idle days, no backups |
| D. Meilisearch Cloud | trial only | EUR 18.4 after trial | EUR 18.4+ | not free: excluded |
| E. Oracle Cloud Always Free VM | yes | EUR 0 | EUR 0 | card verification: excluded |
| F. Koyeb free | possibly | EUR 0 | EUR 0 | may demand a card; 0.1 vCPU |
| G. Fly.io, Railway, or Cloud Run + Neon | yes, for real use | EUR 0 to 5 | EUR 5 to 15 | card: excluded |

## Read-only check
verify: Read-only check passed: repo unchanged at 05d96fda8bf9, clone clean, push disabled.
