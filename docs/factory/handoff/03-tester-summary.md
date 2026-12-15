# Tester summary (adopt audit, 2026-12-14)

**Verdict: not ready.** High issues open: T-01 (password reset / email verification links unusable when logged out), T-03 (free limit bypass by parallel requests), T-04 (partner/invite responses leak password hash, email, Stripe ids), T-05 (no login rate limit), UX-01 (critical axe `button-name` on movie cards). Plus the developer audit's critical D-01, D-02, D-03.

## Counts
- Requirements (`test-reports/coverage.md`): 24 IDs; pass 3, fail 6, partial 4, blocked 8, not tested 3.
- Findings (`03-tester-audit.md`): 25 total; high 5, medium 14, low 6. All confirmed.
- Existing suites: backend 11/11 pass (35 s), 26% line coverage; frontend lint fails (4 errors); no frontend unit or e2e tests.
- Design: critique 24/40, audit 11/20. Lighthouse mobile perf 83-91, a11y 90-100 (public pages).

## How to run each suite (current, after IMP-09)
- Backend: `AI_ENABLED=false mvn -B verify` (Docker; Testcontainers 1.21.4). Includes `AccessControlMatrixIntegrationTest` (every endpoint x anonymous / owner / partner / other user / admin, endpoints discovered from the request mappings; a new endpoint without a rule fails) and `OAuth2LoginSuccessHandlerTest`. JaCoCo report in `target/site/jacoco/`, gate 50% lines (measured 51.5%); CI artifact `jacoco-report`.
- Frontend: `cd frontend && npm ci && npm run lint && npm test` (Vitest, 47 tests).
- End-to-end: `frontend/e2e/` (Playwright, Chromium). Start `docker compose up -d postgres meilisearch`, build the jar, run `frontend/e2e/start-backend.sh` (own database `couple_movie_e2e`, AI off, rate limits off, `FREE_FAVORITES_LIMIT=1`), build the frontend with `VITE_API_BASE_URL=http://localhost:8080/api/v1`, then `npm run test:e2e`. Verification tokens are read from the database (no mail sink). Specs: `auth.spec.js` (register, verify, login, logout + token revoked), `couple.spec.js` (invite/accept, same film -> match, favourite added, free limit). CI job "End-to-end (Playwright)".

## How the audit ran each suite (historical)
- Backend tests: `cd app && AI_ENABLED=false mvn test` (Docker required; on Docker >= 29 start dockerd with `DOCKER_MIN_API_VERSION=1.24` until Testcontainers is upgraded to >= 1.21). Coverage without editing the pom: `mvn org.jacoco:jacoco-maven-plugin:0.8.12:prepare-agent test org.jacoco:jacoco-maven-plugin:0.8.12:report`.
- Frontend: `cd app/frontend && npm ci && npm run lint`.
- Local stack used for the audit: `docker run postgres:15` (db `couple_movie`) and `getmeili/meilisearch:v1.8` with a master key; `java -jar target/couple-movie-1.0.0.jar` with `AI_ENABLED=false SERVER_PORT=… DATASOURCE_URL/PASSWORD MEILISEARCH_URL/API_KEY JWT_SECRET=<random base64 256-bit> STRIPE_WEBHOOK_SECRET=<dummy> FRONTEND_URL=<frontend origin>`; frontend `VITE_API_BASE_URL=http://localhost:<port>/api/v1 npx vite build --outDir <dir>` then `npx vite preview --outDir <dir>`. Seed: `docs/factory/adopt/scratch/tester/seed.sql`, then restart the backend so it syncs Meilisearch. Readiness probe: `GET /api/v1/emotions`.
- Audit probes (reusable as a starting regression set): `python3 -I docs/factory/adopt/scratch/tester/api_probe.py <out.json>` and `api_probe2.py` (expect backend on :28080, Postgres container `tester-pg-audit`); UI pass: `node docs/factory/adopt/scratch/tester/ui_audit.js <out-dir>` and `anon_routes.js` (need `axe-core` from `scratch/tester/node_modules`, frontend on :24173).

## Saved-test gaps (to build when the project enters the factory)
- No `tests/e2e/tester/` Playwright suite; the scratch scripts above are the seed for it (login, favorites, couple match, public routes when logged out, axe per page).
- Missing backend tests: access control per endpoint (unauthenticated must be 401), IDOR on couple/group, Stripe webhook signature and plan transitions, free-limit concurrency, password reset and verification, rating bounds.
- No `test` profile, seed script, health endpoint or OpenAPI spec (STANDARDS 15), so ZAP API scan and k6 have no target contract.

## Not tested
External APIs (OMDb, TMDB, Gemini, Stripe, Google OAuth, SMTP) blocked in the sandbox; ZAP image pull refused by the proxy; k6 load and the group/couple race conditions not run. Details in `03-tester-audit.md` "Not tested".

## For DevOps
Backend port `SERVER_PORT` (default 8080). Unauthenticated `/api/**` calls get a 302 to Google OAuth, not 401 (T-06): health checks must use a public endpoint (`/api/v1/emotions`). The frontend loads Google Fonts and `emojicdn.elk.sh` at runtime (T-16), so CSP and offline environments need those hosts or self-hosting. The OAuth failure path prints stack traces (T-07).
