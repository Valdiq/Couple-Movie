# Deploy runbook (IMP-11)

Backend: Cloud Run `couple-movie-api-<env>` in `europe-central2`. Frontend: Cloudflare Pages. Database: Neon Postgres (pgvector). AI: Vertex AI, location `eu`. Workflow: `.github/workflows/deploy.yml`, manual only (Actions > Deploy > Run workflow > `staging` or `production`).

## One-time settings (owner)
| Name | Kind | Where | Notes |
|---|---|---|---|
| `GCP_PROJECT_ID`, `GCP_REGION`, `GCP_WIF_PROVIDER`, `GCP_DEPLOY_SA`, `GCP_RUN_SA`, `GCP_ARTIFACT_REPO`, `VERTEX_AI_LOCATION` | variable | repository | exist |
| `FRONTEND_URL` | variable | environment `staging` / `production` | Pages URL of that environment (CORS, mail links, OAuth redirect). Required |
| `GOOGLE_CLIENT_ID`, `MAIL_USERNAME`, `STRIPE_PRICE_ID` | variable | environment | optional; empty disables the feature |
| `VAPID_PUBLIC_KEY`, `VAPID_SUBJECT` | variable | environment | optional (F-05 push notifications): the public half of the VAPID key pair and a contact such as `mailto:you@example.com`. Push is on only when both and the secret `vapid-private-key` are set |
| `GCP_SECRET_SUFFIX` | variable | environment `staging` | e.g. `-staging`, so staging reads `jwt-secret-staging`, `datasource-url-staging`, ... and never the production DB. Empty = plain names |
| `AI_CHAT_MODEL`, `AI_ROUTER_MODEL` | variable | optional | defaults `gemini-3.5-flash`, `gemini-3.5-flash-lite` |
| `API_URL` | variable | environment, optional | custom API domain; default is the Cloud Run URL |
| `CLOUDFLARE_API_TOKEN`, `CLOUDFLARE_ACCOUNT_ID` | secret | repository or environment | token scope: Cloudflare Pages Edit. Missing: frontend job skips with a warning |
| `CF_PAGES_PROJECT` | variable | repository | Pages project name (create it once in Cloudflare, production branch `main`) |
| Secret Manager | secrets | GCP | `jwt-secret`, `mail-password`, `google-client-secret`, `omdb-api-key`, `tmdb-api-key`, `datasource-url`, `datasource-username`, `datasource-password`, `stripe-api-key`, `stripe-webhook-secret`, `vapid-private-key` (plus `-staging` copies if the suffix is used). `GCP_RUN_SA` needs Secret Accessor and Vertex AI User. `stripe-api-key` and `stripe-webhook-secret` are optional: the deploy mounts them only when they have an enabled version, which it checks with `gcloud secrets versions list`, so give `GCP_DEPLOY_SA` Secret Manager Viewer on those secrets (without it they are skipped and payments stay off). `vapid-private-key` is optional the same way: without it push notifications stay off |

- **GitHub Environment `production` with required reviewers (owner, once):** Settings > Environments > New environment `production` > Required reviewers: add yourself. Without it GitHub creates the environment unprotected on the first run and production deploys without approval.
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
`SPRING_PROFILES_ACTIVE=prod`, `PROJECT_ID`, `VERTEX_AI_LOCATION` (+ `VERTEX_AI_API_ENDPOINT` derived: `aiplatform.eu.rep.googleapis.com` for `eu`), models, `FRONTEND_URL`, `RATE_LIMIT_FORWARDED_HOPS=1`; min 0, max 5 instances, 2 GiB, 1 CPU (startup boost), concurrency 40, startup and liveness probes on `/actuator/health`. The image bakes in the multilingual ONNX embedding model and its tokenizer (sha256 checked at build, about 0.5 GB) and caps the heap at 40% of memory, leaving room for ONNX Runtime.
