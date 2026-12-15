# Deploy runbook (IMP-11)

Backend: Cloud Run `couple-movie-api-<env>` in `europe-central2`. Frontend: Cloudflare Pages. Database: Neon Postgres (pgvector). AI: Vertex AI, location `eu`. Workflow: `.github/workflows/deploy.yml`, manual only (Actions > Deploy > Run workflow > `staging` or `production`).

## One-time settings (owner)
| Name | Kind | Where | Notes |
|---|---|---|---|
| `GCP_PROJECT_ID`, `GCP_REGION`, `GCP_WIF_PROVIDER`, `GCP_DEPLOY_SA`, `GCP_RUN_SA`, `GCP_ARTIFACT_REPO`, `VERTEX_AI_LOCATION` | variable | repository | exist |
| `FRONTEND_URL` | variable | environment `staging` / `production` | Pages URL of that environment (CORS, mail links, OAuth redirect). Required |
| `GOOGLE_CLIENT_ID`, `MAIL_USERNAME`, `STRIPE_PRICE_ID` | variable | environment | optional; empty disables the feature |
| `GCP_SECRET_SUFFIX` | variable | environment `staging` | e.g. `-staging`, so staging reads `jwt-secret-staging`, `datasource-url-staging`, ... and never the production DB. Empty = plain names |
| `AI_CHAT_MODEL`, `AI_ROUTER_MODEL` | variable | optional | defaults `gemini-3.5-flash`, `gemini-3.5-flash-lite` |
| `API_URL` | variable | environment, optional | custom API domain; default is the Cloud Run URL |
| `CLOUDFLARE_API_TOKEN`, `CLOUDFLARE_ACCOUNT_ID` | secret | repository or environment | token scope: Cloudflare Pages Edit. Missing: frontend job skips with a warning |
| `CF_PAGES_PROJECT` | variable | repository | Pages project name (create it once in Cloudflare, production branch `main`) |
| Secret Manager | secrets | GCP | `jwt-secret`, `mail-password`, `google-client-secret`, `omdb-api-key`, `tmdb-api-key`, `datasource-url`, `datasource-username`, `datasource-password`, `stripe-api-key`, `stripe-webhook-secret` (plus `-staging` copies if the suffix is used). `GCP_RUN_SA` needs Secret Accessor and Vertex AI User |

- **GitHub Environment `production` with required reviewers (owner, once):** Settings > Environments > New environment `production` > Required reviewers: add yourself. Without it GitHub creates the environment unprotected on the first run and production deploys without approval.
- `GCP_DEPLOY_SA` needs Artifact Registry Writer, Cloud Run Admin (for `--allow-unauthenticated`), and Service Account User on `GCP_RUN_SA`.
- `datasource-url` is the Neon **direct** host in JDBC form: `jdbc:postgresql://<endpoint>.<region>.aws.neon.tech/neondb?sslmode=require`. The app also defaults to `sslmode=require`.
- Google OAuth: add `<backend url>/login/oauth2/code/google` as an authorised redirect URI.

## First deploy
1. **Back up first** (Flyway runs at startup; `V4__race_safe_limits.sql` deletes rows that break the new limits, for example extra group members). For an existing database: `pg_dump --format=custom --no-owner "<libpq uri>" > before-first-migration.dump` and keep it off-platform. Check the restore once into a local `pgvector/pgvector:pg17` (`pg_restore --no-owner -d postgres before-first-migration.dump`). A fresh Neon database needs no backup.
2. Neon: enable the extensions once as the owner role: `create extension if not exists vector; create extension if not exists pg_trgm;` (V1 and V5 also try).
3. Run Deploy with `staging`. Watch the job: build, push, `gcloud run deploy`, smoke test on `/actuator/health`, then Pages.
4. Test staging (login, couple link, search, AI chat). Then run Deploy with `production` and approve it.

## Rollback
- Backend: list revisions, then move all traffic to the previous one:
  `gcloud run revisions list --service couple-movie-api-production --region europe-central2`
  `gcloud run services update-traffic couple-movie-api-production --region europe-central2 --to-revisions <previous-revision>=100`
- Schema: migrations are forward-only and must stay compatible with the previous release (STANDARDS 18), so the old revision runs on the new schema. If a migration damaged data, restore the last backup into a new Neon branch and point `datasource-url` at it (new secret version, then redeploy the previous image).
- Frontend: Cloudflare Pages > project > Deployments > previous deployment > Rollback.

## Nightly backup (`.github/workflows/db-backup.yml`)
- Off until the repository variable `BACKUP_BUCKET` is set (a private GCS bucket in the EU, uniform access, no public access; add a lifecycle rule that deletes objects after 30 days).
- 02:17 UTC: keyless auth (`GCP_BACKUP_SA`, or `GCP_DEPLOY_SA` if unset; it needs Secret Accessor on the three `datasource-*` secrets and Storage Object Creator on the bucket), reads the DB connection from Secret Manager, `pg_dump --format=custom` (postgres:17 client), restores it into a throwaway pgvector container and counts `users`, `movies` and the Flyway version (the restore test), then uploads `gs://<bucket>/db/couple-movie-<timestamp>.dump`. A failed run is a GitHub notification.
- Restore for real: `gcloud storage cp gs://<bucket>/db/<file> .` then `pg_restore --no-owner --no-privileges -d "<new Neon branch uri>" <file>`.

## Runtime settings set by the workflow
`SPRING_PROFILES_ACTIVE=prod`, `PROJECT_ID`, `VERTEX_AI_LOCATION` (+ `VERTEX_AI_API_ENDPOINT` derived: `aiplatform.eu.rep.googleapis.com` for `eu`), models, `FRONTEND_URL`, `RATE_LIMIT_FORWARDED_HOPS=1`; min 0, max 5 instances, 2 GiB, 1 CPU (startup boost), concurrency 40, startup and liveness probes on `/actuator/health`. The image bakes in the ONNX model (sha256 checked at build) and caps the heap at 50% of memory.
