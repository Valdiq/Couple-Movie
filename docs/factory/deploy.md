# Deploy runbook (IMP-11, staging first)

Backend: Cloud Run `couple-movie-api-<env>` in `europe-central2`. Frontend: Cloudflare Pages. Database: Neon Postgres (pgvector); staging is a Neon branch of production. AI: Vertex AI, location `eu`.

## Release flow
```
push to main --> CI (tests, lint, scans) --success--> Deploy staging (.github/workflows/deploy-staging.yml)
                                                        1. build the image ONCE, tag :<commit sha>, label revision
                                                        2. deploy it BY DIGEST to couple-movie-api-staging
                                                        3. smoke test /actuator/health
                                                        4. frontend of that commit -> https://staging.couple-movie.pages.dev
test on staging
   |
   v
Actions > Promote to production > Run workflow (.github/workflows/promote-production.yml)
   input empty = the digest staging runs now | sha256:<digest> | commit sha
   1. resolve digest + commit (commit must be on main, image must exist: it came from Deploy staging)
   2. approval (GitHub Environment "production", required reviewers)
   3. deploy the SAME digest to couple-movie-api-production, no rebuild; smoke test
   4. frontend built from the same commit with the production API URL -> Pages production branch (main)
```
- Both use `.github/workflows/deploy-environment.yml` (Cloud Run + Pages for one environment, image by digest).
- Concurrency: one staging deploy and one production deploy at a time (`deploy-staging`, `deploy-production`); a newer push waiting for staging replaces an older waiting one. CI on `main` cancels superseded runs, so an older commit can never reach staging after a newer one.
- Deploy staging can also be started by hand (Actions > Deploy staging > Run workflow, on `main`), for example after changing a staging variable; it reuses the image if that commit was already built.
- The job summary of each run shows the image digest and commit. Cloud Run revisions carry the label `commit=<sha>`.

## Promote and roll back
- **Promote:** Actions > Promote to production > Run workflow, leave the input empty. The summary shows what production ran before; keep that digest.
- **Roll back:** run Promote to production with the previous digest (from the last run's summary, or `gcloud run revisions list --service couple-movie-api-production --region europe-central2 --format 'table(name,image,labels.commit)'`) or the previous commit SHA. Same image, same frontend commit, no rebuild. Images built before the staging-first flow have no revision label: promote them by commit SHA.
- Fast backend-only rollback without a workflow: `gcloud run services update-traffic couple-movie-api-production --region europe-central2 --to-revisions <previous-revision>=100` (then promote that digest so the next run does not undo it).
- Schema: migrations are forward-only and must stay compatible with the previous release (STANDARDS 18), so an older image runs on the newer schema. If a migration damaged data, restore the last backup into a new Neon branch and point `datasource-url` at it (new secret version, then promote the previous digest).
- Frontend only: Cloudflare Pages > project > Deployments > previous deployment > Rollback.

## One-time settings (owner)
| Name | Kind | Where | Notes |
|---|---|---|---|
| `GCP_PROJECT_ID`, `GCP_REGION`, `GCP_WIF_PROVIDER`, `GCP_DEPLOY_SA`, `GCP_RUN_SA`, `GCP_ARTIFACT_REPO`, `VERTEX_AI_LOCATION` | variable | repository | exist |
| `FRONTEND_URL` | variable | environment `staging` / `production` | Pages URL of that environment (CORS, mail links, OAuth redirect). Required. Staging: `https://staging.couple-movie.pages.dev` |
| `GOOGLE_CLIENT_ID`, `MAIL_USERNAME`, `STRIPE_PRICE_ID` | variable | environment | optional; empty disables the feature |
| `VAPID_PUBLIC_KEY`, `VAPID_SUBJECT` | variable | environment | optional (F-05 push notifications): the public half of the VAPID key pair and a contact such as `mailto:you@example.com`. Push is on only when both and the secret `vapid-private-key` are set |
| `GCP_SECRET_SUFFIX` | variable | environment `staging` | e.g. `-staging`, so staging reads `jwt-secret-staging`, `datasource-url-staging`, ... and never the production DB. Empty = plain names |
| `AI_CHAT_MODEL`, `AI_ROUTER_MODEL` | variable | optional | defaults `gemini-3.5-flash`, `gemini-3.5-flash-lite` |
| `AI_DAILY_TOKEN_BUDGET` | variable | environment, optional | global AI tokens per UTC day (whole number; `0` = chat off). Empty = app default 3,000,000. A lower value on staging keeps test spend small |
| `API_URL` | variable | environment, optional | custom API domain; default is the Cloud Run URL |
| `CLOUDFLARE_API_TOKEN`, `CLOUDFLARE_ACCOUNT_ID` | secret | repository or environment | token scope: Cloudflare Pages Edit. Missing: frontend job skips with a warning |
| `CF_PAGES_PROJECT` | variable | repository | Pages project name (create it once in Cloudflare, production branch `main`) |
| Secret Manager | secrets | GCP | `jwt-secret`, `mail-password`, `google-client-secret`, `omdb-api-key`, `tmdb-api-key`, `datasource-url`, `datasource-username`, `datasource-password`, `stripe-api-key`, `stripe-webhook-secret`, `vapid-private-key`, `live-swipe-listen-url` (plus `-staging` copies if the suffix is used). `GCP_RUN_SA` needs Secret Accessor and Vertex AI User. `stripe-api-key` and `stripe-webhook-secret` are optional: the deploy mounts them only when they have an enabled version, which it checks with `gcloud secrets versions list`, so give `GCP_DEPLOY_SA` Secret Manager Viewer on those secrets (without it they are skipped and payments stay off). `vapid-private-key` is optional the same way: without it push notifications stay off. `live-swipe-listen-url` is optional the same way: the Neon **direct** (non `-pooler`) JDBC URL for live swipe LISTEN; without it live swipe uses `DATASOURCE_URL` and falls back to the 2 s poll if that is a pooler URL |

- **GitHub Environment `production` with required reviewers (owner, once):** Settings > Environments > New environment `production` > Required reviewers: add yourself. Without it GitHub creates the environment unprotected on the first run and production deploys without approval. Environment `staging` needs no reviewers (it deploys on every green push). Workload Identity must accept both `environment:staging` and `environment:production` subjects (the image is built and resolved in `staging` jobs).
- Staging must never read production data: set `GCP_SECRET_SUFFIX=-staging` on the `staging` environment and point `datasource-url-staging` at the Neon staging branch.
- `GCP_DEPLOY_SA` needs Artifact Registry Writer, Cloud Run Admin (for `--allow-unauthenticated`), and Service Account User on `GCP_RUN_SA`.
- `datasource-url` is the Neon **direct** host in JDBC form: `jdbc:postgresql://<endpoint>.<region>.aws.neon.tech/neondb?sslmode=require`. The app also defaults to `sslmode=require`.
- Google OAuth: add `<backend url>/login/oauth2/code/google` as an authorised redirect URI.

## Push notification keys (F-05, owner, once per environment)
1. Generate a key pair locally: `npx web-push generate-vapid-keys` (prints a public and a private key, both base64url).
   Use a separate pair for staging and production. Never commit, paste into chat, or log the private key.
2. Private key: `printf %s '<private key>' | gcloud secrets create vapid-private-key --data-file=- --project <project>`
   (staging: `vapid-private-key-staging`), and give `GCP_RUN_SA` Secret Accessor on it.
3. Public key and contact: GitHub environment variables `VAPID_PUBLIC_KEY` and `VAPID_SUBJECT` (`mailto:...`).
4. Redeploy. `GET /api/v1/push/config` then answers `enabled: true`. The browser gets the public key from there, so
   the frontend needs no rebuild.
- Keep the pair. A new pair silently ends every existing subscription: browsers re-subscribe only when the user
  opens the app and turns notifications on again (the profile page does this when the key changed).
- Tests generate throwaway keys at runtime (`TestKeys`); no key is stored in the repository.

## First deploy on the existing database (pre-deploy checklist)
The production database was copied from the old Cloud SQL to Neon: old schema (14 tables, created by Hibernate `ddl-auto` before PR #58), about 99k rows, **no** `flyway_schema_history`. Staging is a Neon branch of it. On startup the app:
1. sees tables but no Flyway history, so `LegacySchemaGuard` compares the schema with V1 (`src/main/resources/db/v1-shape.txt`: every V1 table and column with its type, nullability and enum values). On any mismatch it stops with a list of problems **before** anything is written (no history table, no migration).
2. Flyway then baselines at version 1 (V1 is skipped: the tables exist) and applies V2..latest **in one transaction** (`spring.flyway.group: true`). If one fails, none of them stay; only the baseline row remains, and the next start retries from V2 on unchanged data.
3. Hibernate validates the result.

What the migrations change in existing data (by design): V2 lower-cases emails (unless two accounts differ only by case), V3 marks Google-only accounts verified, V4 clears one-sided and self partner links and keeps only the oldest group membership per user, V8 turns `PRO` into `SOLO` and missing plans into `FREE`. Everything else is added (columns, tables, indexes); no row of films, favourites, lists or vectors is removed.

Checklist (staging first, then production):
- [ ] **Back up first.** Create a Neon branch of the database as a snapshot (Neon console > Branches > Create branch from the current state, name `before-flyway-<date>`), and keep a `pg_dump --format=custom --no-owner "<libpq uri>" > before-first-migration.dump` off-platform. Check the dump restores once into a local `pgvector/pgvector:pg17` (`pg_restore --no-owner -d postgres before-first-migration.dump`).
- [ ] Extensions exist (run once as the owner role): `create extension if not exists vector; create extension if not exists pg_trgm; create extension if not exists unaccent;`.
- [ ] `datasource-url-staging` points at the **staging branch**, `datasource-url` at production. Never the other way round.
- [ ] Optional dry run on the backup: `docker run -d -p 5432:5432 -e POSTGRES_PASSWORD=x pgvector/pgvector:pg17`, restore the dump, start the jar against it with `AI_ENABLED=false` and look for "matches the V1 baseline" and "Successfully applied" in the log.
- [ ] Deploy staging (push to main, or run Deploy staging). In the Cloud Run log look for `matches the V1 baseline`, `Successfully baselined schema with version: 1`, `Successfully applied N migrations`. Spot-check counts (`select count(*) from users`, `movies`, `vector_store`) against the backup.
- [ ] If the guard stops startup, read the listed problems. Likely: an old `vector_store` from April 2026 (`vector(768)` / `json`): its vectors are rebuilt by the re-embed anyway, so `drop table vector_store;` and recreate it as in V1 (`create table vector_store (id uuid primary key, content text, metadata jsonb, embedding vector(384)); create index on vector_store using hnsw (embedding vector_cosine_ops);`), then redeploy. Values outside an enum (for example a `watch_status` the app never wrote) must be corrected by hand. Never create `flyway_schema_history` by hand to get past the check.
- [ ] Test staging (login, couple link, search, AI chat, live swipe). Then Promote to production; the production database goes through the same steps on its first start.
- [ ] Re-embed the catalogue once per environment (next section).

## One-time re-embed after the multilingual model (Phase 3 item 5)
The first deploy with `paraphrase-multilingual-MiniLM-L12-v2` must re-embed the catalogue once. Until it finishes, nothing breaks: searches read only vectors of the current model (`metadata.embedding_model` = `AI_EMBEDDING_MODEL_ID`), so old all-MiniLM-L6-v2 vectors are never compared with new queries, and AI search and the chat's search tool add plain text-search results for films not yet re-embedded. Recommendations just have fewer candidates meanwhile.

**Rough cost:** about 1 to 2.5 CPU-hours for ~50k films (12-layer MiniLM, up to 128 tokens per film, fp32 on CPU; an estimate, not measured). On the 1-vCPU Cloud Run instance that is roughly 1 to 2.5 hours of wall time; on a 4-core laptop 20 to 45 minutes. No API calls, no per-film charge.

Cloud Run throttles CPU outside requests, so give the instance CPU for the duration of the run:
1. Deploy as usual (staging first). Flyway adds `V7` (an index only).
2. Keep one instance with CPU always on, for the run only:
   `gcloud run services update couple-movie-api-<env> --region europe-central2 --no-cpu-throttling --min-instances 1`
3. Start it, either way:
   - as an admin: `curl -X POST -H "Authorization: Bearer <admin JWT>" <api url>/api/admin/ai/backfill-vectors` (202; 409 if one already runs on that instance), or
   - at startup: `gcloud run services update couple-movie-api-<env> --region europe-central2 --update-env-vars AI_REEMBED_ON_STARTUP=true` (every new instance starts a run; prefer the admin call so only one instance works).
4. Watch progress: `GET /api/admin/ai/embeddings` (admin) returns `embedded`, `pending`, `running` and the last run's result; the logs show one line per batch of 64.
5. When `pending` is 0 and `lastRun.complete` is true (vectors of the old model have then been deleted), revert: `gcloud run services update couple-movie-api-<env> --region europe-central2 --cpu-throttling --min-instances 0` and, if you used it, `--remove-env-vars AI_REEMBED_ON_STARTUP`. The next Deploy run also resets these flags.

The run is safe to stop at any time (instance restart, scale-down, redeploy) and to start again: it skips films that already have a current-model vector, so nothing is embedded twice. A film that fails stays pending and is retried by the next run. Two instances running at once only waste CPU; the result is the same.

**Changing the model later:** set the new revision and sums in the `Dockerfile` (run the "Embedding model" workflow; it prints the sums and the upstream `main` commit), keep the defaults in `application.yml` in step (a unit test checks this), deploy, and re-embed as above. The model label changes with the revision, which starts the rebuild. A model with a vector size other than 384 also needs a migration of `vector_store.embedding`; the re-embed refuses to start on a size mismatch.

**Rollback note:** the previous release searches without the model filter. After a rollback past this change, its AI search compares old-model queries with new-model vectors and ranks poorly until you run its own backfill (`POST /api/admin/ai/backfill-vectors`, which rebuilds the table with the old model).

## Nightly backup (`.github/workflows/db-backup.yml`)
- Off until the repository variable `BACKUP_BUCKET` is set (a private GCS bucket in the EU, uniform access, no public access; add a lifecycle rule that deletes objects after 30 days).
- 02:17 UTC: keyless auth (`GCP_BACKUP_SA`, or `GCP_DEPLOY_SA` if unset; it needs Secret Accessor on the three `datasource-*` secrets and Storage Object Creator on the bucket), reads the DB connection from Secret Manager, `pg_dump --format=custom` (postgres:17 client), restores it into a throwaway pgvector container and counts `users`, `movies` and the Flyway version (the restore test), then uploads `gs://<bucket>/db/couple-movie-<timestamp>.dump`. A failed run is a GitHub notification.
- Restore for real: `gcloud storage cp gs://<bucket>/db/<file> .` then `pg_restore --no-owner --no-privileges -d "<new Neon branch uri>" <file>`.

## Runtime settings set by the workflow
`SPRING_PROFILES_ACTIVE=prod`, `PROJECT_ID`, `VERTEX_AI_LOCATION` (+ `VERTEX_AI_API_ENDPOINT` derived: `aiplatform.eu.rep.googleapis.com` for `eu`), models, `FRONTEND_URL`, `RATE_LIMIT_FORWARDED_HOPS=1`, `VAPID_PUBLIC_KEY`, `VAPID_SUBJECT`, `AI_DAILY_TOKEN_BUDGET` (only when set); min 0, max 5 instances, 3 GiB, 1 CPU (startup boost), concurrency 40, startup and liveness probes on `/actuator/health`. The image bakes in the multilingual ONNX embedding model and its tokenizer (sha256 checked at build, about 0.5 GB) and caps the heap at 55% of memory (about 1.65 GB), leaving about 1.35 GB for ONNX Runtime. Loading the model reads the whole 0.5 GB file onto the heap once, so 2 GiB with a 40% heap ran out of memory on the first staging start.
