# Project Plan: CoupleMovie

**As built, from the adopt audit** (2026-12-14). This file describes the product as it is today, not a target. Sources: `product-summary.md`, `02-developer-audit.md` (findings and strengths), `02-developer-summary.md` (REQ/NFR rows), `research/market.md`, `01-product-audit.md`. Open questions are marked **(Q)** and listed in section 10.

Status: draft (as built). Not yet approved by the user.

## 1. Overview
- Currency (all amounts in this plan): EUR (€). The code charges in USD today. USD figures are converted at about 1 USD = 0.95 EUR (assumption).
- One-line pitch (derived; the owner left it as a placeholder **(Q)**): CoupleMovie helps couples and small friend groups agree on what to watch: link with your partner, add films you both want, get matches, and ask an AI that knows both your tastes.
- Problem it solves: couples lose 12 to 26 minutes per session choosing a film and often give up ([Gracenote](https://gracenote.com/newsroom/new-gracenote-report-highlights-impact-of-ineffective-content-discovery-on-consumer-happiness-with-streaming/)).
- Why now / why us: rivals only match on overlap. CoupleMovie adds an AI chat that reasons over both histories, dual ratings after the film, and groups, all on the web with no install (Inferred gap, `research/market.md`).
- Product description: a website where you and your partner link accounts and each add films you would like to see. Films you both picked show up as matches. After watching, you each rate the film. You can browse by mood or genre, ask for a surprise pick, search in plain words ("a cosy 90s mystery"), and, on Pro, chat with an AI that suggests one film for both of you. Pro also unlocks groups of up to 7 friends.

## 2. Target users
- Primary persona: a couple in their 20s to 40s with several streaming services, both on phones or laptops in the evening. The pain: endless scrolling and disagreement. Today they scroll together, or one of them gives in.
- Secondary persona: a group of friends (up to 7) planning a movie night.
- Main user journey (as built): sign up (email or Google), verify email (not enforced), invite the partner by username, partner accepts, both add films, see matches, mark watched and rate, use AI search (2 a day free), hit a free limit, open Pricing, pay through Stripe Checkout, land on `/pro/success` (missing page, D-12), use AI chat and groups.

## 3. Goals and success metrics
None are defined by the owner **(Q)**. Proposed for a relaunch test (estimates):
- 3-month goals: a safe relaunch, 200 registered couples, first 5 paying couples.
- Metrics: signups; partner-link rate within 7 days (target ≥ 30%); weekly active couples; free-to-paid conversion (target 2% to 3%); 30-day retention; AI chat turns per Pro user.

## 4. Features
### Must have (as built)
| ID | Feature | Description | Acceptance criteria |
|----|---------|-------------|---------------------|
| REQ-001 | Sign-up + verify email | Email/password registration with verification email | Names letters only, valid username and email, password ≥ 8; verify token valid 48 h; JWT returned at once. Unverified users are not restricted today (D-05) |
| REQ-002 | Login | Email/password login | BCrypt check; JWT HS256 valid 24 h; token stored in localStorage |
| REQ-003 | Google sign-in | OAuth2 login | Creates a user or links by email; redirects with a token (D-05, D-16 apply) |
| REQ-004 | Password reset | Forgot/reset by email link | Token valid 1 h, single use; new password ≥ 8 |
| REQ-005 | Profile | View, avatar URL, change password, plan and usage | Only `avatar_url` editable; password change needs the current password; Google-only accounts refused |
| REQ-006 | Movie search | Title search (OMDb), full text and autocomplete (Postgres pg_trgm + full text since IMP-11/F-15) | Public; OMDb results with ≥ 1000 votes and a plot are saved and searchable at once |
| REQ-007 | Movie details | Details page | Public; local DB first, then OMDb |
| REQ-008 | Trending | Trending films | Public; TMDB trending mapped to IMDb ids |
| REQ-009 | Browse/filter | Genre, mood, awarded, nostalgic | Public; Postgres filters, page size capped at 50 (IMP-05) |
| REQ-010 | Surprise me | Random pick | Logged in; free plan 3 a day (server date) |
| REQ-011 | Favorites | Personal list with status and rating | Per user; free plan max 15; one row per user and movie |
| REQ-012 | Partner linking | Invite by username, accept, reject, unlink | One partner each; only the receiver may accept or reject (D-04, D-11 apply) |
| REQ-013 | Couple space | Shared watchlist, matches, watched, dual ratings, stats | A match is a film both partners added; free plan max 15 per couple; ratings must be range-checked (D-09) |
| REQ-014 | AI semantic search | Natural-language search over plots and moods | Logged in; free plan 2 a day |
| REQ-015 | AI chat | Gemini RAG over watch history | Pro only; non-empty message; uses profile and history context |
| REQ-016 | Personal recommendations | Up to 15, cached daily | Cache cleared at midnight and when the couple list changes |
| REQ-017 | Watch groups | Create, join, invite, approve, remove, leave, shared list with per-member ratings | Pro to create, join or be invited; one group per user; max 7; owner leaving dissolves the group |
| REQ-018 | Group recommendations | AI recs for a group | Members only; cached per group |
| REQ-019 | Pro subscription | Stripe Checkout, customer portal, downgrade on cancellation | `checkout.session.completed` sets PRO; `customer.subscription.deleted` sets FREE and cleans up groups. Success and portal return pages are missing (D-12) |
| REQ-020 | Feedback | Form that emails the owner | Logged in; topic and message required |

### Should have
None decided. Candidates are in `01-product-audit.md` (G-01 to G-10) and go into the improvement plan.
### Could have
-
### Out of scope (as built)
Admin UI, native mobile apps, annual plan, trial, data export or account deletion (a legal gap, see section 9).

## 5. Monetization
- Pricing model and plans (as built): freemium per user. The Pricing page shows Pro at $15/month in USD (≈ €14.25). Market benchmark: USD 2 to 3/month or USD 12 to 20/year, often per couple. Price change is an open decision **(Q)**.
- Free tier: 15 favorites, 15 shared watchlist films, 2 AI searches a day, 3 surprise rolls a day, no AI chat, no groups. No trial.
- Payment provider and flows: Stripe Checkout (monthly), Stripe customer portal for changes and cancellation, webhook downgrade on deletion. Not handled: payment failure or past-due (D-13), idempotency, refunds, and invoices beyond Stripe defaults. EUR prices do not exist yet.

## 6. Non-functional requirements
| ID | Requirement | Measurable criterion |
|----|-------------|----------------------|
| NFR-001 | Free plan limits | 15 favorites, 15 couple films, 2 AI searches a day, 3 rolls a day; enforced atomically (today not atomic, D-17) |
| NFR-002 | Group size | Max 7 members; one group per user (not atomic today, D-14) |
| NFR-003 | Token lifetimes | JWT 24 h; email verification 48 h; reset 1 h |
| NFR-004 | DB pool | Hikari max 10 connections |

Not yet defined in the as-built product **(Q)**: API latency targets, load-test traffic (planning estimate: 50 daily active users expected, 500 high), security and privacy criteria (see D-01 to D-07), accessibility, and EUR or EU regional support.

### Estimated monthly running cost
Estimates for the as-built GCP setup. DevOps owns the final hosting choice and figures. Traffic follows the estimate in `01-product-audit.md` (launch about 0, expected 50 daily actives, high 500).

| Item | Launch | Expected | High | Source / assumption |
|------|--------|----------|------|---------------------|
| Frontend hosting | €0 | €0 | €0 | Assumption: static host free tier; how it was hosted before is unknown |
| Backend compute (Cloud Run) | €0 | €0 to 5 | €10 to 30 | Assumption: Cloud Run free tier covers low traffic; the JVM plus ONNX model needs ≥ 1 to 2 GB RAM |
| Database (Cloud SQL Postgres) | €8 to 9 | €8 to 9 | €25+ | db-f1-micro USD 8 to 9 a month in EU, storage extra ([bytebase](https://www.bytebase.com/dbcost/cloudsql/instance/db-f1-micro/)) |
| Meilisearch hosting | unknown | unknown | unknown | Not in the repo config; must be hosted somewhere **(Q)** |
| Domain, DNS, email sending | ~€1 | ~€1 | ~€1 | Assumption: domain about €12 a year; mail provider unknown |
| Monitoring, backups | €0 | €0 | €0 to 10 | Assumption: none configured today |
| Third-party APIs (OMDb, TMDB) | €0 | €0 to 1 | unknown | OMDb commercial/paid tier unverified; TMDB terms unverified (P-05) |
| AI / LLM (Gemini 2.5 Flash) | €0 | ~€1 | ~€10 | USD 0.30 per 1M input and USD 2.50 per 1M output ([price list](https://www.getmaxim.ai/bifrost/llm-cost-calculator/provider/vertex_ai/model/gemini-2.5-flash)); estimate ≈ USD 0.0025 per chat turn |
| **Fixed monthly total** | **~€9 to 10** | **~€10 to 17** | **€45+** | Estimate, excluding Meilisearch |
| Payment fees (Stripe, standard EEA cards) | 1.5% + €0.25 | same | same | [Stripe FR pricing](https://stripe.com/en-fr/payments/pricing); a Billing fee may apply (not verified) |
| **Break-even (paying users)** | 1 at €14.25; 4 at €2.99 | 2 at €14.25; 6 at €2.99 | 4 at €14.25; 17 at €2.99 | Net per charge: €13.79 at €14.25, €2.70 at €2.99 |

Verdict: the variable cost is tiny. The fixed cost (Cloud SQL plus search) breaks the owner's free-tier, no-card budget, because GCP needs a billing account with a payment method (P-07). DevOps should cost a card-free alternative.

## 7. Technical direction (as built)
- Stack: Java 21, Spring Boot 3.3.0 (out of OSS support), Spring Security (JWT HS256 + Google OAuth2), Spring Data JPA on PostgreSQL with pgvector, Meilisearch, Spring AI 1.0.0-M1 (Vertex Gemini 2.5 Flash, local ONNX all-MiniLM-L6-v2 embeddings), Stripe Java. Frontend: React 18 + Vite 6 in JavaScript, Tailwind + shadcn/ui, axios.
- Deviations from STANDARDS (from `02-developer-audit.md`): Spring Boot 3.3 instead of 4.x (change); `ddl-auto: update` instead of Flyway (change); JS instead of strict TypeScript (keep for now); hand-written axios instead of an OpenAPI client (change gradually); Spring AI milestone (upgrade to GA); Meilisearch (keep); GCP instead of Railway + Cloudflare (DevOps decides); `{"error": msg}` errors instead of RFC 7807 (change).
- Architecture notes: a single backend with REST under `/api/v1`. The couple key is `min:max` of the two user ids. Recommendations are cached daily. The AI model downloads at startup (D-18). There is no health endpoint, CI or compose file.
- Main entities: User (plan, partnerId, Stripe ids), CoupleRequest, CoupleMovie (couple_key, imdb_id, per-partner status and rating), UserFavorite, Movie, vector_store, WatchGroup, WatchGroupMember, usage counters.
- Roles: USER with FREE or PRO plan. No ADMIN role is enforced (D-01). No multi-tenancy beyond couple and group scoping.
- Integrations: OMDb (search and details), TMDB (trending), Meilisearch (browse and filter), Vertex AI Gemini (chat), Stripe (Checkout, portal, webhook), SMTP mail (verification, reset, feedback), Google OAuth2.

## 8. Design direction
- Brand name and tone: CoupleMovie; warm, playful, couple-focused (inferred from the product, not stated) **(Q)**.
- Reference products: none given. Market references are Matched, Letterboxd and Taste.
- Design preferences: Tailwind + shadcn/ui and framer-motion as built. The design review is pending (impeccable, per `request.md`).
- Key screens: Home (browse and surprise), Search, Movie details, Favorites, Couple space, Group, Pricing, Profile, auth pages, chat widget.

## 9. Legal and compliance
- GDPR / privacy: none in place. There is no privacy policy, terms, cookie notice, account deletion or data export, and the app stores linked-partner viewing data and emails. Must be added before an EU relaunch (P-04).
- Payment and platform: Stripe requires a business entity, a refund policy and terms. Show prices in EUR including VAT for EU consumers (to confirm with the owner). Check the OMDb and TMDB terms and add TMDB attribution (P-05).

## 10. Risks and open questions
| Risk | Impact | Mitigation |
|------|--------|------------|
| Critical security holes D-01 to D-04 | Account takeover, free Pro, data loss | Fix and rotate secrets before any relaunch |
| Price far above market | No conversions | Test a per-couple EUR plan at market level |
| Two-sided onboarding friction | Low activation | Guest invite link, solo value first |
| No GDPR basics | Legal exposure in the EU | Policy, deletion, export, enforced verification |
| No-card budget vs GCP | Cannot host as built | Free-tier hosting path or explicit owner approval |

Open questions: Q1 to Q7 in `01-product-audit.md` (one-liner, region, past users and data, card for GCP, OMDb/TMDB terms, project goal, price intent), plus: where Meilisearch was hosted; which mail provider was used; brand voice and assets.

## 11. Milestones
Set by the improvement plan after the report gate.

## 12. Instructions per agent
### Developer
- Keep REQ and NFR IDs. Do security first (D-01 to D-07), then payments (D-12, D-13), then data integrity (D-09, D-11, D-14, D-17), then Flyway and the Spring upgrades. Any price change or new paid service needs user approval.
### Tester
- Critical flows: register, login, link a partner, add films, match, rate; free limits; Stripe checkout, webhook and cancellation; group lifecycle. Security focus: access control per endpoint, forged tokens and webhooks, data exposure in couple endpoints, rate limits.
### DevOps
- Budget in EUR, free tiers, never add a payment card **(Q4)**. Needs Postgres with pgvector, Meilisearch, a Java container of ≥ 1 to 2 GB RAM, SMTP, and Gemini access. Add a health endpoint, backups, and a budget alert.
### Marketer
- Product in one sentence: CoupleMovie helps couples and friends agree on what to watch: add films you both like, get matches, and ask an AI that knows both your tastes.
- Target audience and where they spend time: couples aged 20 to 40 who stream at home. They are on TikTok, Instagram Reels and Reddit (r/relationships, r/movies style communities); Product Hunt for the launch. Europe likely **(Q2)**.
- Core problem and emotional hook: "We spent 30 minutes scrolling and watched nothing again." The movie-night argument, ended.
- Key benefits to show on video: the match moment (both added the same film); the AI suggesting one film for both with a reason; dual ratings after the film; a group movie night with up to 7 friends; mood search in plain words.
- Brand voice: warm, light, a bit cheeky; about "us", not about tech. Avoid "Tinder" trademark claims and "AI knows you better than you do"-style hype.
- Call to action and landing URL: "Link your partner and find tonight's movie". URL filled after deployment.
- Competitors / how we are different: Matched, Taste, CineDuo and Twonight are mobile apps that only match overlap. CoupleMovie is on the web, needs no install, and its AI explains why a film suits you both.
- Video ideas or references: none given **(Q)**.
- Platforms and languages: TikTok, Instagram Reels, YouTube Shorts; English (other EU languages to decide) **(Q)**.
- Logo, brand colors and fonts: none known; check the frontend assets **(Q)**.
- Voice-over and music preference, budget for paid tools: unknown; free tools by default **(Q)**.
- Claims that must never be made: no guaranteed agreement or "never argue again"; no streaming-availability claims (not built); no claims of affiliation with Netflix, TMDB or IMDb; no "free forever" while limits apply.
