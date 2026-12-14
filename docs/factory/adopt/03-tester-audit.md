# Tester audit (MODE: AUDIT, 2026-12-14)

Local only: Postgres 15 (`:25432`), Meilisearch v1.8 (`:27700`), backend jar (`:28080`, `AI_ENABLED=false`, dummy JWT/Stripe/Meili secrets), frontend built with `VITE_API_BASE_URL=http://localhost:28080/api/v1` and served by `vite preview` (`:24173`). Seed: 8 fictional movies + 4 emotions (`scratch/tester/seed.sql`). Hardware: 4 vCPU Xeon 2.3 GHz, 15 GB RAM (indicative numbers only). All containers and processes stopped afterwards; `git status` in `app/` clean.

## Test suites

| Suite | Command | Passed | Failed | Skipped | Duration | Notes |
|---|---|---|---|---|---|---|
| Backend (JUnit + Testcontainers) | `AI_ENABLED=false mvn test` (+ JaCoCo via CLI goals, pom untouched) | 11 | 0 | 0 | 35 s | Needs dockerd with `DOCKER_MIN_API_VERSION=1.24` (Testcontainers 1.19.7 vs Docker 29). Log: `test-reports/tester-mvn-test-jacoco.log` |
| Frontend lint | `npm run lint` | - | 4 errors | - | 2 s | Unused imports in `src/pages/Group.jsx:4-5`, `src/pages/Pricing.jsx:4`; deterministic (same as dev run). Log: `tester-npm-lint.log` |
| Frontend unit / e2e | none exist | - | - | - | - | No Vitest, no Playwright |
| Frontend build | `vite build` (to scratch) | ok | - | - | ~20 s | One 815 kB JS chunk, no code splitting |

## Coverage

JaCoCo line coverage 26% (652/2515); `service` 17% (291/1746), `controller` 23%. Report: `test-reports/jacoco/index.html`. Requirement map: `test-reports/coverage.md` (24 IDs: 3 pass, 6 fail, 4 partial, 8 blocked by external APIs, 3 not tested; 12 IDs have no automated test). No test covers access control, Stripe webhooks, OAuth, password reset or concurrency.

## Findings

All `confirmed` = reproduced in this run (evidence in `test-reports/tester-api-probe.json`, `tester-api-probe2.json`, `tester-anon-routes.json`, `tester-ui-audit.json`). `D-xx` = same issue as the developer audit.

| ID | Sev | Area | Where | Observed | Fix | Status |
|---|---|---|---|---|---|---|
| T-01 | high | Functional (REQ-004, REQ-001) | `frontend/src/api/axios.js:40-44` + `AuthContext` `/auth/me` on load | Logged-out visit to `/reset-password?token=…`, `/verify-email?token=…` or `/forgot-password` is redirected to `/login` by the 401 interceptor; the email links cannot be used unless already logged in | Exempt public routes from the 401 redirect (allow-list), or skip `/auth/me` when no token | confirmed |
| T-02 | medium | Functional (REQ-006-009) | same interceptor | `/Search`, `/Trending`, `/Pricing` force login for anonymous users although the API and plan call them public; 404 paths also land on `/login` | Same allow-list; render public pages and `PageNotFound` without auth | confirmed |
| T-03 | high | Limits (NFR-001) D-17 | `service/FavoritesService.java` | 30 parallel adds by one FREE user: 21 x 200, DB holds 21 favorites (limit 15). Sequential 16th add correctly 403 | Enforce limit atomically (row lock on user, or count in a single conditional insert) | confirmed |
| T-04 | high | Data exposure D-04 | `controller/CoupleController.java:34,96` | `POST /couple/invite` and `GET /couple/partner` return bcrypt `password`, `email`, `googleId`, `stripeCustomerId`, `stripeSubscriptionId` of both users | Return a DTO with id, username, display name, avatar | confirmed |
| T-05 | high | Auth D-07 | `/api/v1/auth/authenticate` | 30 wrong passwords in a row: all 400, no lockout or 429 | Rate limit per IP and account (bucket4j or gateway) on login, forgot, resend | confirmed |
| T-06 | medium | API / Auth | `config/SecurityConfiguration.java:43-63` | Unauthenticated protected calls (and unknown `/api/**` paths) get `302` to `/oauth2/authorization/google`, not `401`; browsers follow it cross-origin and the SPA sees a CORS failure instead of a 401 | Add an `authenticationEntryPoint` returning 401 JSON for `/api/**` | confirmed |
| T-07 | medium | Info leak D-06 | `SecurityConfiguration.java:57-63` | `GET /login/oauth2/code/google?code=x&state=y` -> 500 text with exception message and ~42 Spring stack frames | Log server-side; redirect to frontend with a generic error code | confirmed |
| T-08 | medium | Errors D-06 | `exception/GlobalExceptionHandler` | Errors are `{"error": raw message}` with internals: SQL statement text (oversize field), upstream OMDb/TMDB/Stripe URLs and proxy text, Java enum class names; not RFC 7807; group non-member gets 400 not 403; Stripe outage gives 500 | RFC 7807 `ProblemDetail`, generic messages, correct 403/404/409/502 codes | confirmed |
| T-09 | medium | Session | `AuthenticationController.java:66-74` | After `POST /auth/logout` the same JWT still returns 200 on `/auth/me` (24 h validity) | Token denylist/version on user, or short-lived access + refresh | confirmed |
| T-10 | medium | Input / storage | `PUT /auth/me`, `AuthenticationService.updateProfile` | `avatar_url` accepts any scheme (`javascript:` stored) and an 8 MB data URL (200); `/auth/me` then returns 8 MB per call. Client-only 2 MB check | Validate scheme (https/data:image) and size server-side; store images in object storage | confirmed |
| T-11 | medium | Validation D-09 | `CoupleMovieService.java:135,174` | Couple ratings 11, -3, 1e9 and NaN accepted and stored | Bean-validate 0-10 (or 1-5) and reject NaN | confirmed |
| T-12 | medium | Privacy D-10 | `/auth/forgot-password`, `ForgotPassword.jsx` | Unknown email -> 400 "User not found", shown verbatim in UI | Always 200 with a neutral message | confirmed |
| T-13 | low | API D-19 | `/movies/by-genres` etc. | `page=-1` and `size=100000` accepted (200) | Clamp page >= 0, size <= 50 | confirmed |
| T-14 | low | Validation | `PATCH /favorites/{id}` | `watch_status: "BOGUS"` -> 200 "Updated successfully", nothing changed | Reject unknown enum with 400 | confirmed |
| T-15 | low | API | `POST /favorites` duplicate | 200 with `id/title/watchStatus: null`, "Already favorited" | 409 or return the existing row | confirmed |
| T-16 | medium | Reliability | `components/ui/AppleEmoji.jsx:4` | Mood chips (Home main flow) load emoji images from third-party `emojicdn.elk.sh` at runtime; when unreachable every chip shows a broken image (screens `home-*.png`) | Self-host the images or use native emoji/SVG | confirmed (in this network) |
| T-17 | medium | Error state | `pages/Favorites.jsx` | With the API unreachable, Favorites shows "Please log in to view your favorites" to a logged-in user | Distinguish network/5xx from 401; show retry | confirmed |
| T-18 | low | Performance | build output | One 815 kB JS bundle; Lighthouse mobile perf Welcome 83, Login 91, Register 91; LCP 3.0-3.8 s (vite preview, no CDN) | Route-level `lazy()` splitting | confirmed |
| T-19 | medium | Tests D-08 | `src/test`, `frontend/` | 26% line coverage, no frontend or e2e tests, lint failing; STANDARDS section 5 minimums not met | Add access-control, webhook and limit tests first; Vitest + Playwright for main flows | confirmed |
| UX-01 | high | Accessibility | movie cards (`components/movie/*`), header logo/avatar link | axe critical `button-name` (Favorites 3, Couple 1: clickable cards without name); serious `link-name` on every page | `aria-label` on icon links; use `<button>`/`<a>` with the title as name | confirmed |
| UX-02 | medium | Accessibility | Login, Register, Favorites, Couple, Pricing, Group, Profile | axe serious `color-contrast` (1-5 nodes per page): `opacity-70` tab counts, muted text, purple link `#ab30e8` on `#171320` 3.8:1, white on pink gradient 4.3:1 | Raise muted/link tokens to >= 4.5:1 | confirmed |
| UX-03 | medium | Motion | 15 files use framer-motion; no `prefers-reduced-motion` in `src/` | Same running animations with `reducedMotion: reduce` (Home 6, Welcome 1 + 14 animated nodes) | `MotionConfig reducedMotion="user"` and CSS media query | confirmed |
| UX-04 | low | Semantics | Login, Register, Group, Profile | No `h1`; heading-order skips on Home, Favorites, Couple, Pricing | One h1 per page, ordered headings | confirmed |
| UX-05 | medium | Design | `index.css:1,37,65`, `Pagination.jsx:47`, Welcome | No design system file; detector: purple-pink gradients, gradient text (x5), Inter only, glow shadows, eyebrow chip, icon-tile stack. Critique 24/40 (< 30 target) | Define tokens and a product-specific direction (STANDARDS 8) | confirmed |
| UX-06 | low | Copy | `pages/Welcome.jsx` | Stats "50K+ Movies", "32 Emotions", "100% Free" while Home shows 13 moods and a paid Pro plan exists | Use true numbers or remove | confirmed |

Passed checks worth noting: JWT `alg=none` and bad signature -> 401; mass assignment of `subscriptionPlan`/`role`/`email` via `PUT /auth/me` ignored; IDOR delete of another user's favorite does not affect theirs; couple accept/reject by a third user refused; FREE users blocked from groups; non-members cannot view a group; Stripe webhook with a non-default secret rejects missing/forged signatures; CORS refuses a foreign origin; `X-Frame-Options: DENY`, `nosniff` present (no CSP/HSTS on the API). Surprise-me 3/day enforced. API latency (50 sequential calls): by-genres p95 8 ms, favorites p95 15 ms.

## Design review

Method: impeccable `critique` + `audit`, degraded single-context (delegated read-only run, no sub-agents); detector run on `frontend/src` (6 findings) and on `/Welcome` and `/login` at 390x844 (22 and 6 findings). Screens: `test-reports/screens/<page>-<375|768|1024|1440>.png` (14 pages) plus `login-error`, `favorites-empty`, `couple-empty`, `group-free`, `favorites-api-down`.

- **Critique (Nielsen): 24/40, Acceptable.** Status 2, Real world 3, Control 2, Consistency 3, Error prevention 2, Recognition 3, Flexibility 2, Aesthetic 2, Error recovery 2, Help 2.
- **Audit health: 11/20, Acceptable.** Accessibility 2, Performance 2, Theming 3, Responsive 3, Implementation integrity 1.
- **Specificity verdict:** category-interchangeable. Dark purple-to-pink gradient, gradient headline words, Inter, glow and icon tiles read as a generic AI template, not a couples' movie-night product. No logo SVG (PNG only), no social preview image.
- **Top findings:** UX-01 (P1), T-01 (P0 for the reset flow), UX-02 (P1), UX-03 (P2), UX-05 (P2), T-16 (P1 when the CDN is down), T-17 (P2).
- **Strengths:** no horizontal overflow on any page at 375/768/1024/1440; consistent header and active nav state; good empty states with a clear next step (Favorites "No favorites yet" + Discover, Couple invite form, Group Pro upsell); usage visible ("Surprise Me (3 left)"); tab counts on Favorites/Couple; visible default focus ring and logical tab order on Login.

## Not tested

| Area | Why |
|---|---|
| OMDb/TMDB search, details fallback, trending (REQ-006/007/008) | External APIs blocked in this sandbox |
| AI search, chat, recommendations, group recs (REQ-014-016, 018) | Vertex AI/Gemini blocked; ran with `AI_ENABLED=false` |
| Stripe checkout/portal and real webhook events (REQ-019) | Stripe API blocked; no test-mode keys |
| Google OAuth login/linking (REQ-003, D-05) | Google OAuth needs real client; only the failure path was probed |
| Emails (verify, reset, feedback delivery) | No SMTP; tokens not readable without DB access to mail content |
| OWASP ZAP baseline | Image pull from ghcr blob host refused by the proxy |
| k6 load/stress, NFR-004 pool | Not run (time cap); single-request latency only |
| Group size race (NFR-002, D-14), couple accept race (D-11) | Needs 8+ PRO users and parallel joins; outside the action cap |
| Lighthouse on logged-in pages | Lighthouse CLI cannot inject the JWT; run on Welcome, Login, Register only |
