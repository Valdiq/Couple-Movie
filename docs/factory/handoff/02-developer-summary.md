# Developer summary (as the project is today, from the adopt audit)

Findings referenced as `D-xx` are in `02-developer-audit.md`.

## What exists, by requirement
| ID | Feature | Where (backend / frontend) | Tests | Acceptance criteria as implemented |
|---|---|---|---|---|
| REQ-001 | Register + verify email | `AuthenticationController /register, /verify-email, /resend-verification` / `Register.jsx`, `VerifyEmail.jsx` | integration (auth) | Names letters only, username validator, valid email, password >= 8; returns JWT at once; verify token valid 48 h; unverified users are not restricted (D-05). |
| REQ-002 | Login | `/auth/authenticate` / `Login.jsx` | integration | BCrypt check; JWT HS256, 24 h (`JWT_EXPIRATION_MS`); token in `localStorage`. |
| REQ-003 | Google login | `OAuth2LoginSuccessHandler` / `OAuth2Redirect.jsx` | none | Creates user or links by email; redirects to `FRONTEND_URL/oauth2/redirect?token=...`. |
| REQ-004 | Password reset | `/auth/forgot-password`, `/forgot-password-token` / `ForgotPassword.jsx`, `ResetPassword.jsx` | none | Token valid 1 h, single use; new password >= 8. |
| REQ-005 | Profile | `/auth/me` GET/PUT, `/auth/update-password` / `Profile.jsx` | integration (me) | Only `avatar_url` editable; password change needs current password; Google-only accounts refused. |
| REQ-006 | Search | `/movies/search`, `/search-all`, `/advanced-search`, `/autocomplete` / `Search.jsx` | integration (mocked) | Public; OMDb results saved to DB and Meilisearch if >= 1000 votes and has a plot. |
| REQ-007 | Movie details | `/movies/{imdbId}` / `MovieDetails.jsx` | none | Public; DB first, then OMDb. |
| REQ-008 | Trending | `/movies/trending` / `Trending.jsx` | none | Public; TMDB trending mapped to IMDb ids. |
| REQ-009 | Browse/filter | `/movies/by-genres`, `/by-emotion(s)`, `/filter`, `/api/v1/emotions` / `Home.jsx`, `Search.jsx` | none | Public; Meilisearch filters; page/size unbounded (D-19). |
| REQ-010 | Surprise me | `/movies/random` / `Home.jsx` | none | Auth; FREE 3/day (server date). |
| REQ-011 | Favorites | `/favorites` CRUD, `/ids`, `/check` / `Favorites.jsx` | integration + unit | Auth, per-user; FREE max 15; unique per user+movie. |
| REQ-012 | Partner link | `/couple/invite`, `/accept/{id}`, `/reject/{id}`, `/invites`, `/partner`, `/break` / `Couple.jsx` | integration | One partner each; invite by username; only receiver may accept/reject. Leaks entity fields (D-04). |
| REQ-013 | Couple space | `/couple/movies` CRUD, `/rate`, `/stats`, `/my-ids`, `/check` / `Couple.jsx` | integration | Keyed by `min:max` user ids; match = both added; FREE max 15 per couple (checked on the adder's plan); ratings unbounded (D-09). |
| REQ-014 | AI search | `/movies/search/ai` | none | Auth; FREE 2/day; pgvector topK 1000 then paged. |
| REQ-015 | AI chat | `POST /movies/chat` / `ChatWidget.jsx` | none | PRO only; non-empty message; Gemini 2.5 Flash with profile + history context. |
| REQ-016 | Recommendations | `/movies/recommendations` / `RecommendationSection.jsx` | none | Auth; up to 15; cached per user, cleared at midnight and on couple list change. |
| REQ-017 | Watch groups | `/group-watch/**` (17 endpoints) / `Group.jsx` | integration + unit | PRO to create/join/be invited; one group per user; max 7; owner approves; owner leaving dissolves. |
| REQ-018 | Group recommendations | `/group-watch/{key}/recommendations` | none | Members only; cached per group. |
| REQ-019 | Pro subscription | `/subscription/checkout`, `/portal`, `/api/webhook/stripe` / `Pricing.jsx`, `subscriptionService.js` | none | Checkout sets PRO on `checkout.session.completed`; FREE + group cleanup on `customer.subscription.deleted`. |
| REQ-020 | Feedback | `/support/feedback` / `Layout.jsx` | none | Auth; topic + message required; mails the owner address. |
| NFR-001 | Free limits | services above | partly | 15 favorites, 15 couple movies, 2 AI searches/day, 3 rolls/day. |
| NFR-002 | Group size | `WatchGroupService` | unit | max 7 members (not atomic, D-14). |
| NFR-003 | Token lifetimes | `application.yml`, `AuthenticationService` | none | JWT 24 h; verify 48 h; reset 1 h. |
| NFR-004 | DB pool | `application.yml` | none | Hikari max 10. |

## Test environment
- **Start:** no compose file in repo. Locally: Postgres 15 (pgvector image if AI on) and Meilisearch, then `AI_ENABLED=false DATASOURCE_URL=... DATASOURCE_PASSWORD=... MEILISEARCH_URL=... MEILISEARCH_API_KEY=... JWT_SECRET=<base64 256-bit> STRIPE_WEBHOOK_SECRET=<test> java -jar target/couple-movie-1.0.0.jar` (port `SERVER_PORT`, default 8080). Frontend: `cd frontend && npm ci && npm run dev` (5173; Vite proxy points at 8082, so set `VITE_API_BASE_URL=http://localhost:8080/api/v1` or align the port).
- **Seed script / test users:** none. Register users through `/api/v1/auth/register`; make PRO by a test-mode webhook or SQL `UPDATE users SET subscription_plan='PRO'`.
- **Health / OpenAPI:** none (no actuator, no springdoc). Use `GET /api/v1/emotions` (public, 200) as a readiness probe.
- **Test profile:** none. AI must be off (`AI_ENABLED=false`) for offline runs; mail fails silently without SMTP; Stripe and OMDb/TMDB have no mocks.
- **Suites:** `mvn test` (needs Docker; with Docker >= 29 start the daemon with `DOCKER_MIN_API_VERSION=1.24` until Testcontainers is upgraded; export `AI_ENABLED=false`). Frontend: `npm run lint`, no test runner.

## Stack decisions and deviations
See `02-developer-audit.md` "Deviations": Spring Boot 3.3.0, no Flyway, JSX instead of TypeScript, Spring AI milestone, Meilisearch, GCP hosting. No ADRs exist.

## Design system
None persisted. Tailwind + shadcn/ui with a dark "glassmorphic" look (`frontend/src/index.css`, `tailwind.config.js`); logo is a PNG (`frontend/public/logo.png`). No `design-system/` folder, no SVG logo.

## Security
- Threat model: `docs/factory/adopt/threat-model.md`. Open critical: D-01 (public admin backfill), D-02 (default JWT secret), D-03 (default Stripe webhook secret). High: D-04 to D-08.
- No CI, so no security gates, no Dependabot config in the repo. npm audit: 2 critical, 17 high.

## Third-party integrations
Google OAuth2, Stripe (checkout, portal, webhooks), OMDb, TMDB, Vertex AI Gemini (`PROJECT_ID`, `VERTEX_AI_LOCATION`), Meilisearch, SMTP (Gmail), Cloud SQL socket factory. No mock modes besides placeholder defaults.

## Known limitations
Missing pages after Stripe redirect (D-12); verification not enforced; no GDPR export/delete; no pagination caps; N+1 in group view; no timeouts on external calls; ONNX model downloaded at startup.

## Tester focus
Access control on every endpoint (D-04 leak, D-01), Stripe webhook and plan transitions, couple invite races (D-11), group membership races (D-14), free-limit bypass by parallel requests (D-17), OAuth account linking (D-05), bad-input handling (D-06, D-09).

## DevOps notes
Ports: backend 8080, frontend nginx 8080 in its container, Vite 5173. Env vars (names only): DATASOURCE_URL, DATASOURCE_USERNAME, DATASOURCE_PASSWORD, DATASOURCE_DRIVER_CLASS_NAME, JPA_DATABASE_PLATFORM, PROJECT_ID, VERTEX_AI_LOCATION, MAIL_HOST, MAIL_PORT, MAIL_USERNAME, MAIL_PASSWORD, GOOGLE_CLIENT_ID, GOOGLE_CLIENT_SECRET, GOOGLE_SCOPE, GOOGLE_REDIRECT_URI, MEILISEARCH_URL, MEILISEARCH_API_KEY, FRONTEND_URL, JWT_SECRET, JWT_EXPIRATION_MS, OMDB_API_KEY, OMDB_URL, TMDB_API_KEY, AI_ENABLED, SERVER_PORT, STRIPE_API_KEY, STRIPE_PRICE_ID, STRIPE_WEBHOOK_SECRET; frontend build arg VITE_API_BASE_URL (Dockerfile default points to the old Cloud Run URL). Schema is created by Hibernate `ddl-auto: update`; `vector_store` needs the pgvector extension and is (re)created by the backfill endpoint. Backend image ~240 MB fat jar (ONNX runtime).
