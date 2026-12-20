# Improvement plan: CoupleMovie

Date: 2026-12-14. Built from `report.md`. Currency: EUR. Owner rule: free tiers only, never add a payment card. The order is security and data loss, then broken flows, then the test gaps that block safe changes, then hosting and operations, then design, then features. Every Decision line is for the owner: now, later or skip.

| ID | Kind | Title | Size | Recommended |
|---|---|---|---|---|
| IMP-01 | user | Rotate secrets, close the old GCP project, protect the repo | small | now |
| IMP-02 | fix | Close the critical holes: admin endpoint and secret fallbacks | small | now |
| IMP-03 | fix | Stop leaking user data and internals | medium | now |
| IMP-04 | fix | Harden accounts and sessions | medium | now |
| IMP-05 | fix | Rate limits and input bounds | medium | now |
| IMP-06 | fix | Upgrade vulnerable dependencies | medium | now |
| IMP-07 | fix | Repair broken public and payment flows | small | now |
| IMP-08 | fix | Make payments and plan limits correct under concurrency | medium | now |
| IMP-09 | fix | Safety-net tests | medium | now |
| IMP-10 | ops | CI, Flyway, health endpoint, container hardening | medium | now |
| IMP-11 | hosting | Move to the zero-card stack, with backups and monitoring | large | now |
| IMP-12 | design | Accessibility fixes and a product-specific design direction | medium | later |
| IMP-13 | feature | GDPR and legal basics | medium | now |
| IMP-14 | feature | One EUR couple plan at market price, with a trial or a taste of AI chat | small | later |
| IMP-15 | feature | Guest invite link for the partner | medium | later |

### IMP-01: Rotate secrets, close the old GCP project, protect the repo
Kind: user
Findings: D-02, D-03, S-01, S-03, S-10
Why: The fallback secrets were public, so any token or webhook signed with them is forgeable; the old GCP resources may still be billing. Branch protection and Dependabot can only be switched on in GitHub settings.
Size: small
Cost: none (it may stop a running GCP charge)
Recommended: now
Decision: now
Status: open

### IMP-02: Close the critical holes: admin endpoint and secret fallbacks
Kind: fix
Findings: D-01, D-02, D-03, S-01, P-01
Why: An anonymous caller can drop the vector table, start unbounded threads, forge logins and grant themselves Pro. The fix removes `/api/admin/ai/**` from `permitAll` (ADMIN only, single-flight), deletes every secret default, and fails startup outside the local and test profiles.
Size: small
Cost: none
Recommended: now
Decision: now
Status: done

### IMP-03: Stop leaking user data and internals
Kind: fix
Findings: D-04, T-04, D-06, T-07, T-08, D-10, T-12, D-22, T-10
Why: Partners receive each other's password hashes and Stripe IDs, and errors expose stack traces and SQL. The fix returns DTOs, moves errors to RFC 7807 with correct status codes, gives neutral answers on forgot-password and register, validates `avatar_url` (https only, size cap) and lower-cases emails.
Size: medium
Cost: none
Recommended: now
Decision: now
Status: done

### IMP-04: Harden accounts and sessions
Kind: fix
Findings: D-05, D-16, T-09, D-20, T-06
Why: Unverified accounts and unsafe Google linking allow pre-account takeover, and tokens survive logout. The fix enforces verification, clears or requires a verified password on Google link, adds a token version that is bumped on logout and reset, uses a one-time code instead of the token in the URL, and returns 401 JSON for `/api/**`.
Size: medium
Cost: none
Recommended: now
Decision: now
Status: done

### IMP-05: Rate limits and input bounds
Kind: fix
Findings: D-07, T-05, P-09, D-09, T-11, D-19, T-13, D-21, T-14, T-15
Why: Without limits there is brute force, email bombing, OMDb quota burn and an uncapped Gemini bill. The fix adds Bucket4j limits on auth, email sending, public search and AI chat, `@Size` caps, rating ranges, page and batch caps, enum validation, escaped Meilisearch filters, and batch queries for the group view.
Size: medium
Cost: none (it caps AI cost)
Recommended: now
Decision: now
Status: done

### IMP-06: Upgrade vulnerable dependencies
Kind: fix
Findings: S-04, D-23
Why: 15 critical and 86 high CVEs, including Tomcat CVE-2025-24813. The fix moves to Spring Boot 3.5.x latest, DJL 0.31.1 or later and pgjdbc 42.7.11 or later; removes about 13 unused frontend packages (jspdf and others); and bumps axios and react-router. Spring AI GA and Spring Boot 4 come later.
Size: medium
Cost: none
Recommended: now
Decision: now
Status: done

### IMP-07: Repair broken public and payment flows
Kind: fix
Findings: T-01, T-02, D-12, T-16, T-17
Why: Reset and verify links do not work for logged-out users, public pages force login, and paying users land on a 404 page. The fix adds a public-route allow-list in the 401 interceptor, success, cancel and portal-return routes, self-hosted emoji, and a network-error state separate from the logged-out state.
Size: small
Cost: none
Recommended: now
Decision: now
Status: done

### IMP-08: Make payments and plan limits correct under concurrency
Kind: fix
Findings: D-13, P-08, D-17, T-03, D-11, D-14
Why: Past-due users stay Pro, double subscriptions are possible, and races break the free limits, couple links and group size. The fix handles `subscription.updated` and `invoice.payment_failed`, stores event IDs, blocks a second checkout, uses atomic conditional updates and row locks, and adds unique constraints.
Size: medium
Cost: none
Recommended: now
Decision: now
Status: done (Stripe parts D-13, P-08 moved to IMP-18)

### IMP-09: Safety-net tests
Kind: fix
Findings: D-08, T-19
Why: Without access-control and webhook tests, none of the fixes above can be changed safely later. The fix upgrades Testcontainers, adds a test profile with AI off, access-control tests per endpoint, Stripe webhook and limit tests, and Vitest plus Playwright for login, couple linking, matching and checkout. It also fixes the 4 lint errors.
Size: medium
Cost: none
Recommended: now
Decision: now
Status: done

### IMP-10: CI, Flyway, health endpoint, container hardening
Kind: ops
Findings: S-02, S-03, D-15, S-07, S-05, S-06, S-13
Why: Today nothing gates a change and the schema drifts silently. The fix adds GitHub Actions (build, tests, gitleaks, Trivy, Dependabot), a Flyway baseline with `ddl-auto: validate`, actuator `health` only, non-root images, `npm ci`, `.dockerignore`, Node 22, a compose file and an `.env.example` listing variable names only.
Size: medium
Cost: none (GitHub Actions free minutes)
Recommended: now
Decision: now
Status: done

### IMP-11: Move to the zero-card stack, with backups and monitoring
Kind: hosting
Findings: S-10, P-07, S-09, S-08, S-11, S-12, D-18
Why: The as-built stack needs a card. Option B (Cloudflare Pages, Render free, Neon free, Gemini API free tier, all in the EU) costs EUR 0. The work: drop the Cloud SQL socket factory, swap the Vertex starter for a Gemini API-key client in an EU location, fit the JVM into 512 MB, bake the ONNX model into the image, set HTTP timeouts, and move search to Postgres. It also adds a staging environment, tag releases, a nightly `pg_dump` to private storage with a restore test, a free uptime monitor and free error tracking.
Size: large
Cost: from about EUR 10 to 12 a month (as built, estimate) to EUR 0
Recommended: now
Decision: now
Status: in progress (code part done: search in Postgres (F-15), Neon JDBC without the Cloud SQL socket factory, ONNX model baked into the image, outbound timeouts, Vertex AI EU endpoint, VITE_API_URL + Cloudflare Pages config, manual deploy workflow, nightly backup workflow (off until BACKUP_BUCKET is set), runbook `docs/factory/deploy.md`. Open: first staging and production deploy, uptime monitor, error tracking and budget alert; the AI spend cap is in IMP-16)

### IMP-12: Accessibility fixes and a product-specific design direction
Kind: design
Findings: UX-01, UX-02, UX-03, UX-04, UX-05, UX-06, T-18
Why: Unnamed buttons and contrast failures shut out screen-reader and low-vision users, and the look is generic. The fix adds names, contrast tokens of at least 4.5:1, `MotionConfig reducedMotion="user"`, one h1 per page, design tokens with a couples' movie-night direction, true numbers on the Welcome page, and route-level code splitting.
Size: medium
Cost: none
Recommended: later
Decision: now
Status: in progress (P5.1 accessibility done: names, labels, AA contrast shades, reduced motion, one h1, dialog keyboard access, axe gate in e2e. P5.2 translation done: react-i18next with en, pl, uk, de, es, fr, pt-BR, it (non-English machine-translated, native review pending), switcher, Accept-Language, AI chat replies in the interface language, stable error codes, CI key and literal-text checks. P5.3 design C restyle and P5.4 backdrops plus the landing ambient loop slot done, waiting for the owner's screenshot review; self-hosted Plus Jakarta Sans. Open: true Welcome numbers, code splitting, TMDB backdrop_path in the film data, the real ambient video in Phase 9)

### IMP-13: GDPR and legal basics
Kind: feature
Findings: P-04, P-05, S-12
Why: The app processes linked-partner data in the EU and has no privacy policy, terms, deletion or export. Add those pages, account deletion and data export endpoints, and TMDB attribution. The owner must also check the OMDb and TMDB commercial terms, and the privacy policy must state where AI prompts are processed.
Size: medium
Cost: none (a paid OMDb tier only if its terms require one: unknown)
Recommended: now
Decision: now
Status: done (P7.1: draft privacy policy, terms, cookies and storage notice, data sources with TMDB, JustWatch and OMDb attribution; links in footer, sign-up and pricing; Profile "Your data" panel with JSON export and account deletion with email confirmation; `GET /api/v1/me/export`, `DELETE /api/v1/me`; schema test keeps both complete. P7.2 owner review open, see `docs/legal/README.md`)

### IMP-14: One EUR couple plan at market price, with a trial or a taste of AI chat
Kind: feature
Findings: P-02, G-04, G-09, G-10
Why: $15/month per user is 5 to 7 times the market rate. Test about EUR 2.99/month or EUR 19.99/year per couple (prices to test, inferred from `research/market.md`), with one payment unlocking both partners and a few free AI chat turns a month.
Size: small
Cost: none (Stripe fees per transaction only)
Recommended: later
Decision: now
Status: done (plan tiers and entitlements, final-plan P4.1 and P4.2; public pricing page P4.4 with monthly/yearly toggle, plan comparison from `GET /api/v1/plans`, group slot calculator, FAQ and in-app Duo trial, profile shows the real plan and price; billing IMP-18 still open)

### IMP-15: Guest invite link for the partner
Kind: feature
Findings: P-03, G-01
Why: The two-account requirement is the biggest onboarding barrier. A partner who can join by link and see matches before signing up drives the key metric: at least 30% of couples linked within 7 days.
Size: medium
Cost: none
Recommended: later
Decision: now
Status: done

### IMP-16: AI chat v2
Kind: feature
Findings: none (owner decision, final-plan.md Phase 3)
Why: The chat answered in one long call with no memory, no tools and no guardrails. v2 streams answers on Vertex AI EU (Flash for answers, Flash-Lite as router), calls tools on our own data, remembers each conversation, shows film cards only for catalogue films, adds to a list only after the user confirms, and keeps personal data out of the model, with per-turn caps, a daily spend cap and quality checks in CI.
Size: large
Cost: Vertex AI usage, capped by AI_DAILY_TOKEN_BUDGET (default 3M tokens a day)
Recommended: now
Decision: now
Status: done (Phase 3 items 1-5; item 5: multilingual embeddings with a resumable one-time re-embed, owner runs it after deploy per `docs/factory/deploy.md`)

### IMP-17: Load test with 100 users on staging
Kind: hardening
Findings: none (owner decision, final-plan.md P2.6)
Why: Nobody knows how the app behaves with 100 people at once on 1-vCPU Cloud Run instances and a Neon branch. A repeatable run on staging shows the slow endpoints before real users do.
Size: medium
Cost: under EUR 1 per run (estimate in docs/factory/deploy.md, Load test); no Vertex AI, OMDb or TMDB calls
Recommended: now
Decision: now
Status: in progress (tooling done: k6 journeys in `loadtest/k6/`, workflows `staging-load-test.yml` and `staging-reembed.yml`, flag-gated admin seeding and cleanup. Open: owner sets the staging secrets and `LOADTEST_SEED_ENABLED`, then the first full run and any performance fixes until it holds. Smoke-run fixes done on `fix/recommendations-speed`: recommendations use stored seed vectors (no per-request embedding), bounded TTL caches, a covering index for mood/genre filters (V22), by-emotions 500 on mapped moods fixed; re-run the smoke and then the 100-user test)

## Not planned
| Candidate | Reason |
|---|---|
| G-02 learn from rejections | Wait for real usage data after the relaunch |
| G-03 where-to-watch per country | Depends on the TMDB terms (IMP-13) |
| G-05 free small-group trial | Revisit with pricing (IMP-14) |
| G-06 compatibility score, G-07 sealed debrief | Cheap and shareable, but after the core is safe; good next candidates |
| G-08 PWA swipe deck | Large; only after the relaunch shows demand |
| P-06 positioning against platform AI | Marketing work, for the Marketer step |
| TypeScript migration, OpenAPI client, Spring Boot 4 / Spring AI GA | High cost, no user-facing gain now; do them while touching code |
| Service duplication refactor (`WatchGroupService`, `MovieSearchService`) | Do alongside IMP-08 tests when that code is touched |

## Owner decisions (2026-12-14)
All 15 items approved as `now`, reshaped and extended by the owner's decisions in `final-plan.md` (the source of truth for order and scope): IMP-08 keeps only the race-safe limits (Stripe parts move to IMP-18), IMP-11 is the lean managed stack (Cloudflare Pages, Cloud Run EU, Neon, Vertex AI EU, no Meilisearch), IMP-12 is design C, IMP-14 is Free/Solo/Duo/Group, and new items IMP-16 (AI chat v2), IMP-17 (load test, 100 users), IMP-18 (payments go-live, later) and IMP-19 (features F-01 to F-14).
