# Deployment plan: CoupleMovie (as built after IMP-11, code part)

Date: 2026-12-15. Source: repo config (`Dockerfile`, `.github/workflows/deploy-staging.yml`, `promote-production.yml`, `deploy-environment.yml`, `db-backup.yml`, `application.yml`). Nothing is deployed yet. Runbook: `docs/factory/deploy.md`. The previous as-built audit (Cloud SQL, Meilisearch, no CI) is in git history and `04-devops-audit.md`.

## 1. What the app needs
- Backend: Java 21 Spring Boot 3.5 fat jar in `eclipse-temurin:21-jre-noble`, non-root, port 8080, health `/actuator/health`. The ONNX embedding model (all-MiniLM-L6-v2, 90 MB) is baked into the image at build time (sha256 checked) and loaded from `file:/app/models/...`, so startup never downloads it. Heap capped at 50% of the container (about 1 GiB of 2 GiB), the rest for ONNX Runtime native memory.
- Database: PostgreSQL 15+ with `vector`, `pg_trgm`, `unaccent` (search and vectors live in Postgres). Schema by Flyway (V1 to V5). Plain JDBC, `sslmode=require` by default, Hikari pool 5, min idle 0, idle timeout 4 min (below Neon's 5 min scale-to-zero), keepalive 2 min, max lifetime 10 min. No Cloud SQL socket factory.
- AI: Vertex AI Gemini, location `eu`, endpoint `aiplatform.eu.rep.googleapis.com`, models `gemini-3.5-flash` (chat) and `gemini-3.5-flash-lite` (router), all overridable (`VERTEX_AI_LOCATION`, `VERTEX_AI_API_ENDPOINT`, `AI_CHAT_MODEL`, `AI_ROUTER_MODEL`). Credentials: the Cloud Run service account (no key file).
- Outbound timeouts: OMDb and TMDB 5 s connect / 10 s read; SMTP 5 s connect / 10 s read and write; Vertex AI 60 s per call (`AI_REQUEST_TIMEOUT`).
- Frontend: React/Vite static build. API origin only from `VITE_API_URL` at build time (the build fails without it). Cloudflare Pages files: `public/_redirects` (SPA routing), `public/_headers` (CSP with `connect-src` filled with the API origin at build, HSTS, nosniff, Referrer-Policy, `frame-ancestors 'none'`).

## 2. Hosting
| Part | Where |
|---|---|
| Backend | Cloud Run `couple-movie-api-staging` / `couple-movie-api-production`, `europe-central2`, min 0, max 5, 2 GiB, 1 CPU + startup boost, concurrency 40, startup and liveness probes on `/actuator/health` |
| Images | Artifact Registry `${GCP_REGION}-docker.pkg.dev/${GCP_PROJECT_ID}/${GCP_ARTIFACT_REPO}/couple-movie-api:<sha>` |
| Frontend | Cloudflare Pages project `${CF_PAGES_PROJECT}`: branch `main` = production, `staging` = preview alias |
| Database | Neon Postgres (EU), direct host |
| AI | Vertex AI, EU multi-region |
| Secrets | GCP Secret Manager, mounted as env vars by `--set-secrets` |

## 3. Release flow and rollback
- Deploy (staging first, 2026-12-19): every push to main that passes CI builds the image once and deploys it by digest to staging (`deploy-staging.yml`); production is a manual `Promote to production` (`promote-production.yml`) of an image staging already ran, never a rebuild. Keyless: GitHub OIDC to Workload Identity (`GCP_WIF_PROVIDER`, `GCP_DEPLOY_SA`); runtime identity `GCP_RUN_SA`. Steps per environment (`deploy-environment.yml`): `gcloud run deploy` by digest, smoke test `/actuator/health`, then the frontend of the same commit against that API and `wrangler pages deploy`. Flow and rollback: `docs/factory/deploy.md`.
- Production approval: GitHub Environment `production` with required reviewers. **Owner action: add the reviewer** (Settings > Environments); otherwise GitHub creates it unprotected.
- Rollback: `gcloud run services update-traffic couple-movie-api-<env> --region europe-central2 --to-revisions <previous>=100`; Pages rollback in the dashboard. Migrations are forward-only and backward compatible (STANDARDS 18).
- Migrations: Flyway at startup. Back up before the first run on an existing database: V4 deletes rows that break the new limits.

## 4. Secrets and variables
| Name | Kind | Maps to |
|---|---|---|
| `jwt-secret`, `mail-password`, `google-client-secret`, `omdb-api-key`, `tmdb-api-key`, `datasource-url`, `datasource-username`, `datasource-password`, `stripe-api-key`, `stripe-webhook-secret` | Secret Manager (optional suffix `GCP_SECRET_SUFFIX`, e.g. `-staging`) | `JWT_SECRET`, `MAIL_PASSWORD`, `GOOGLE_CLIENT_SECRET`, `OMDB_API_KEY`, `TMDB_API_KEY`, `DATASOURCE_URL`, `DATASOURCE_USERNAME`, `DATASOURCE_PASSWORD`, `STRIPE_API_KEY`, `STRIPE_WEBHOOK_SECRET` |
| `GCP_PROJECT_ID`, `GCP_REGION`, `GCP_WIF_PROVIDER`, `GCP_DEPLOY_SA`, `GCP_RUN_SA`, `GCP_ARTIFACT_REPO`, `VERTEX_AI_LOCATION` | repo variables (exist) | deploy settings; `PROJECT_ID`, `VERTEX_AI_LOCATION` |
| `FRONTEND_URL` (required), `GOOGLE_CLIENT_ID`, `MAIL_USERNAME`, `STRIPE_PRICE_ID`, `API_URL`, `AI_CHAT_MODEL`, `AI_ROUTER_MODEL` | environment variables | same names |
| `CLOUDFLARE_API_TOKEN`, `CLOUDFLARE_ACCOUNT_ID` / `CF_PAGES_PROJECT` | secrets / variable | frontend job (skips with a warning when missing) |
| `BACKUP_BUCKET`, optional `GCP_BACKUP_SA`, `BACKUP_SECRET_SUFFIX` | repo variables | nightly backup (off until `BACKUP_BUCKET` is set) |

Set by the workflow: `SPRING_PROFILES_ACTIVE=prod`, `VERTEX_AI_API_ENDPOINT` (derived), `RATE_LIMIT_FORWARDED_HOPS=1`.

## 5. Reliability
- Backups: `db-backup.yml`, nightly `pg_dump` (custom format) to a private GCS bucket, restore-tested into a throwaway pgvector container each run. Off until `BACKUP_BUCKET` is set. Neon also keeps its own point-in-time history.
- Still open (IMP-11 operations part): uptime monitor, error tracking, $50 budget alert and the AI spend cap.

## 6. Cost
Not re-estimated in this change. The approved budget and alerts are in `final-plan.md` (Hosting row).

## Approved decisions
- Hosting: Cloudflare Pages, Cloud Run in the EU, Neon Postgres with pgvector, Vertex AI in the EU; Meilisearch removed (`final-plan.md`).
