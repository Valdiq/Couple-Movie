# Deploy runbook (IMP-11, staging first)

Backend: Cloud Run `couple-movie-api-<env>` in `europe-central2`. Frontend: Cloudflare Pages. Database: Neon Postgres (pgvector); staging is a Neon branch of production. AI: Vertex AI, location `eu`.

## Fewer CI minutes (standing rule)
- Tests run once per change, on the pull request. The merge to main does not re-run them; it only builds and deploys staging, and only when app code changed (`src/main`, `pom.xml`, `Dockerfile`, `frontend/`). Docs-only merges start nothing.
- In a PR, each job runs only for the part that changed: backend tests for backend files, frontend lint/tests/build for `frontend/`, dependency CVE scans only when `pom.xml`, `package-lock.json` or the Dockerfile changed. gitleaks and Trivy secret/misconfig scans always run, in one job.
- End-to-end (Playwright) runs only for bigger changes: 15+ app code files, changes to `frontend/e2e`, the PR label `full-ci`, or a manual "Run workflow" of CI.
- Before merging a PR whose branch is behind main, update it from main so the tested code is what lands.
- Dependabot opens PRs monthly.

## Release flow
```
PR --> CI (tests, lint, scans; once per change) --green--> merge
push to main (app paths only) --> Deploy staging (.github/workflows/deploy-staging.yml)
                                                        1. build the image ONCE, tag :<commit sha>, label revision
                                                        2. deploy it BY DIGEST to couple-movie-api-staging
                                                        3. smoke test /actuator/health
                                                        4. frontend of that commit -> https://staging.couplemovie.pages.dev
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
| `FRONTEND_URL` | variable | environment `staging` / `production` | Pages URL of that environment (CORS, mail links, OAuth redirect). Required. Staging: `https://staging.couplemovie.pages.dev` |
| `GOOGLE_CLIENT_ID`, `MAIL_USERNAME`, `STRIPE_PRICE_ID` | variable | environment | optional; empty disables the feature |
| `VAPID_PUBLIC_KEY`, `VAPID_SUBJECT` | variable | environment | optional (F-05 push notifications): the public half of the VAPID key pair and a contact such as `mailto:you@example.com`. Push is on only when both and the secret `vapid-private-key` are set |
| `GCP_SECRET_SUFFIX` | variable | environment `staging` | e.g. `-staging`, so staging reads `jwt-secret-staging`, `datasource-url-staging`, ... and never the production DB. Empty = plain names |
| `AI_CHAT_MODEL`, `AI_ROUTER_MODEL` | variable | optional | defaults `gemini-3.5-flash`, `gemini-3.5-flash-lite` |
| `AI_DAILY_TOKEN_BUDGET` | variable | environment, optional | global AI tokens per UTC day (whole number; `0` = chat off). Empty = app default 1,000,000. A lower value on staging keeps test spend small |
| `API_URL` | variable | environment, optional | custom API domain; default is the Cloud Run URL |
| `CLOUDFLARE_API_TOKEN`, `CLOUDFLARE_ACCOUNT_ID` | secret | repository or environment | token scope: Cloudflare Pages Edit. Missing: frontend job skips with a warning |
| `PREVIOUS_FRONTEND_URL` | variable | environment, optional | the address the app moved from; it may still call the API ("Change the address" below) |
| `CF_PAGES_PROJECT` | variable | repository; an environment value wins | Pages project name; the deploy creates the project when it is missing |
| `STAGING_ADMIN_EMAIL`, `STAGING_ADMIN_PASSWORD` | secret | environment `staging` | an ADMIN account on the staging database ("Staging admin user" below). Used by Staging re-embed and Staging load test |
| `LOADTEST_USER_PASSWORD` | secret | environment `staging` | 12 to 72 random characters; the password of the synthetic `loadtest+NNN@example.invalid` users |
| `LOADTEST_SEED_ENABLED` | variable | environment `staging` only | `true` turns on the admin load-test endpoints on staging (IMP-17). Never on `production`: the deploy refuses it there and the app refuses to start on a `*production*` service with it |
| Secret Manager | secrets | GCP | `jwt-secret`, `mail-password`, `google-client-secret`, `omdb-api-key`, `tmdb-api-key`, `datasource-url`, `datasource-username`, `datasource-password`, `stripe-api-key`, `stripe-webhook-secret`, `vapid-private-key`, `live-swipe-listen-url` (plus `-staging` copies if the suffix is used). `GCP_RUN_SA` needs Secret Accessor and Vertex AI User. `stripe-api-key` and `stripe-webhook-secret` are optional: the deploy mounts them only when they have an enabled version, which it checks with `gcloud secrets versions list`, so give `GCP_DEPLOY_SA` Secret Manager Viewer on those secrets (without it they are skipped and payments stay off). `vapid-private-key` is optional the same way: without it push notifications stay off. `live-swipe-listen-url` is optional the same way: the Neon **direct** (non `-pooler`) JDBC URL for live swipe LISTEN; without it live swipe uses `DATASOURCE_URL` and falls back to the 2 s poll if that is a pooler URL |

- **GitHub Environment `production` with required reviewers (owner, once):** Settings > Environments > New environment `production` > Required reviewers: add yourself. Without it GitHub creates the environment unprotected on the first run and production deploys without approval. Environment `staging` needs no reviewers (it deploys on every green push). Workload Identity must accept both `environment:staging` and `environment:production` subjects (the image is built and resolved in `staging` jobs).
- Staging must never read production data: set `GCP_SECRET_SUFFIX=-staging` on the `staging` environment and point `datasource-url-staging` at the Neon staging branch.
- `GCP_DEPLOY_SA` needs Artifact Registry Writer, Cloud Run Admin (for `--allow-unauthenticated`), and Service Account User on `GCP_RUN_SA`.
- `datasource-url` is the Neon **direct** host in JDBC form: `jdbc:postgresql://<endpoint>.<region>.aws.neon.tech/neondb?sslmode=require`. The app also defaults to `sslmode=require`.
- Google OAuth: add `<FRONTEND_URL>/assets/signin/google` as an authorised redirect URI, before the deploy that uses it. Google shows this address in its sign-in window, so it must be the site's; Cloudflare hands the answer to the backend (`frontend/public/_redirects`). Keep `<backend url>/login/oauth2/code/google` listed for a rollback.

## Change the address
A Pages project cannot be renamed, so a new pages.dev address is a new project. Staging first, then production:
1. In the GitHub environment set `FRONTEND_URL` to the new address, `PREVIOUS_FRONTEND_URL` to the old one and, for a pages.dev address, `CF_PAGES_PROJECT` to the new project name. For an own domain, add it to the Pages project in Cloudflare instead.
2. Deploy that environment. Both addresses work now; mails and Google sign-in lead to the new one.
3. Check the new address, then run Actions > Redirect old address. Old links, including invites and mail links, open on the new address, and installed copies of the old app move there on their next start. Undo: roll back the old project's deployment in Cloudflare.
4. Point the UptimeRobot website checks at the new address.

Before step 2 add `<new address>/assets/signin/google` to the authorised redirect URIs of the Google OAuth client, or Google sign-in fails with `redirect_uri_mismatch`. Browsers keep sign-ins, installed apps and push permission per address, so people sign in again, reinstall and turn notifications on again. Keep the old project: deleting it frees its name for anyone.

## System page (admin: traffic, costs, database use, uptime)
`/Statistics?tab=system`, role ADMIN. It asks the sources only while the page is open; nothing runs on a timer, so the
database can sleep. A source without its settings shows "Not connected yet".
| Source | Settings |
|---|---|
| Traffic (Cloud Monitoring) | Monitoring Viewer on the project for `GCP_RUN_SA` |
| Costs (Cloud Billing standard export) | export to the BigQuery dataset in repository variable `BILLING_DATASET` (location EU); BigQuery Job User on the project and Data Viewer on that dataset for `GCP_RUN_SA`. Cost per environment comes from the Cloud Run label `env`, set by the deploy |
| Database use (Neon API) | variables `NEON_PROJECT_ID_PRODUCTION`, `NEON_PROJECT_ID_STAGING`; secrets `neon-api-key`, `neon-api-key-staging`, each a key scoped to its one project. Staging never gets the production key, so only production shows both |
| Uptime (UptimeRobot) | secret `uptimerobot-api-key`, the read-only key. The backend check must use `/actuator/health/liveness` (see "Awake server, sleeping database") |
| AI use | the app's own table `ai_usage`; list prices in `app.system.ai-prices` |

`GCP_RUN_SA` needs Secret Accessor and `GCP_DEPLOY_SA` Secret Manager Viewer on the three secrets.

## Monitoring page outside the app (Grafana Cloud, free plan)
Grafana reads Cloud Run numbers, log-based metrics and logs of the Google project through the read-only service account
`grafana-reader` (Monitoring Viewer, Logs Viewer, Logs View Accessor). Nothing is sent from the app: it only writes log
lines, so a broken Grafana never affects it, and Grafana must never query the database (see below).
The app writes one line per event, `EVENT <name> key=value ...` (`safety/SafetyLog.java`), without emails or texts:
`login_failed`, `login_blocked`, `new_account`, `limit_reached`, `ai_chat`, `ai_tokens`, `ai_switch`, `account_status`,
`duplicate_subscription`, and `measure name= env= value=` for numbers: AI tokens today after each model call, and every
hour this month's database use and costs (`system/MonthlyUseLog.java`). Two log-based metrics in Google Cloud read these
lines, `app_events` (counts, label `event`) and `app_measures` (values, labels `name` and `env`), so rename things in
both places. They count from the moment they are created.

`/Statistics?tab=safety` (role ADMIN) pauses or bans accounts and switches the AI chat off; both work at once, without a
deploy. A pause or ban also ends the person's sessions.

## Awake server, sleeping database
An UptimeRobot check every 5 minutes on `<backend url>/actuator/health/liveness` keeps one Cloud Run instance awake, so
nobody waits for a cold start. Neon's free plan gives a project 100 compute hours a month and an always-awake database
needs about 180, so an idle server must not query it:
- **Never point a repeated check at `/actuator/health`**: it queries the database.
- **Timed jobs that use the database belong in `DueWork`**, not under their own `@Scheduled`. It runs them while the app
  is used, at the time a job asks for (`nextDue`), and otherwise every 6 hours.
- Live swipe holds its LISTEN connection only while somebody has a session open.

Cost: Cloud Run bills an instance only while it answers. 8,640 checks and 86,400 liveness probes a month, 0.1 s each at
1 vCPU and 3 GiB, are about 9,500 vCPU-s and 28,500 GiB-s per environment; the free tier is 180,000 and 360,000.
To check: Neon console > Monitoring shows the compute as idle while the uptime check is on.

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

**Staging, from GitHub (preferred):** Actions > Staging re-embed > Run workflow (`.github/workflows/staging-reembed.yml`). It signs in as the staging admin (`STAGING_ADMIN_EMAIL` / `STAGING_ADMIN_PASSWORD`), sets `--no-cpu-throttling --min-instances 1` first (input `manage_cpu`, default on; Cloud Run must run that way for the whole backfill, because it throttles CPU outside requests and scales an idle instance away), starts `POST /api/admin/ai/backfill-vectors`, prints `embedded` / `pending` every minute from `GET /api/admin/ai/embeddings`, restarts the resumable run if it stops making progress, and always reverts to `--cpu-throttling --min-instances 0` at the end (also on failure or cancel). It shares the `deploy-staging` queue, so a push to `main` waits until it ends. If it times out (input `timeout_minutes`, default 240) just run it again: it continues where it stopped. Cost: the hours below at 1 vCPU and 3 GiB with CPU always on, roughly EUR 0.10 to 0.35 per run (estimate, before the Cloud Run free tier).

By hand (any environment): Cloud Run throttles CPU outside requests, so give the instance CPU for the duration of the run:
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

## Translated film data (F-13, staging)
Film titles, plots and taglines in pl, uk, es and fr live in `movie_translations` (V19). Without rows the app shows English, so nothing breaks before the backfill.

**On demand:** the app also translates films the first time they are shown (`OnDemandTranslator`: TMDB first, then AI for plots TMDB lacks, within the AI budget), up to 40 per response and about 3 s of waiting. The backfill below is optional. Switch off with `TRANSLATION_ON_DEMAND=false`.

**Run:** Actions > Staging translate > Run workflow (`.github/workflows/staging-translate.yml`). It uses the staging admin secrets ("Staging admin user" below) and the `TMDB_API_KEY` the service already has. It works like Staging re-embed: CPU always on for the run (input `manage_cpu`), `POST /api/admin/translations/backfill`, progress every minute from `GET /api/admin/translations/status`, restarts when stalled, and reverts the CPU settings at the end. It shares the `deploy-staging` queue.
- First run with `ai` off (default): TMDB only, free, about 40 requests per 10 s, so roughly 4 films per second. Raise `max_films` (default 1000, max 100000) or run it again; it continues where it stopped and retries failed films up to 3 times.
- Then, if you want the plots TMDB lacks, run with `ai` on (needs `AI_ENABLED=true` on staging), optionally for some `languages` first. Gemini Flash-Lite, about USD 0.8 per 1,000 plots (at most about USD 40 per language if TMDB had none of the 49,000 plots); the run logs its estimate first and stops at `TRANSLATION_AI_RUN_TOKEN_BUDGET` (default 1,000,000 tokens) or at half of today's `AI_DAILY_TOKEN_BUDGET`, whichever comes first, so the chat keeps the rest.
- Check the result in the job summary (films per status, rows per language and source). Rows with source `MANUAL` are never overwritten.
- Production: the same endpoints exist; run them only after staging looks right and with the owner's go (there is no production workflow on purpose).

## TV series (F-10, staging)
Series are catalogue rows like films (`movies.type = 'series'`); V21 adds `seasons`, `episodes`, `series_status`, `networks`, `tmdb_id` and `series_synced_at`. Without `TMDB_API_KEY` nothing breaks: series keep their OMDb data and the details page shows no seasons.
- A series opened in the app gets its seasons, status and networks from TMDB once (two TMDB calls), then never again.
- **Import popular series:** Actions > Staging import series > Run workflow (`.github/workflows/staging-import-series.yml`), input `pages` (20 series each, default 5, max 50). Same pattern and staging URL guard as Staging translate: `POST /api/admin/series/import?pages=N`, progress from `GET /api/admin/series/status`, stop with `POST /api/admin/series/stop`. New series are taken from OMDb first (IMDb ratings; one OMDb call each), else from TMDB alone (no IMDb rating). Runs are safe to repeat: stored series are refreshed, never duplicated. New series are embedded at once when AI is on; run Staging translate afterwards for their translations.
- Production: the same endpoints exist; run them only after staging looks right and with the owner's go.

## Staging admin user (owner, once)
The staging database is a copy of production, so use a separate account for the workflows, for example `<you>+staging-admin@<your domain>`:
1. Register it on https://staging.couplemovie.pages.dev (Sign up) with a long random password. Staging may send no mail; that is fine.
2. In the Neon console open the **staging branch** (never the production branch) > SQL Editor and run:
   ```sql
   update users set is_verified = true, role = 'ADMIN' where email = lower('<admin email>');
   select id, email, role, is_verified from users where email = lower('<admin email>');  -- expect ADMIN, true
   ```
3. GitHub > Settings > Environments > `staging` > add the secrets `STAGING_ADMIN_EMAIL` = `<admin email>` and `STAGING_ADMIN_PASSWORD` = `<its password>`.
To remove it later: `update users set role = 'USER' where email = lower('<admin email>');` on the staging branch.

## Load test (IMP-17, staging only)
`.github/workflows/staging-load-test.yml` + `loadtest/k6/couple-movie.js`. Manual: Actions > Staging load test > Run workflow (`profile` full or smoke, `cleanup` on by default).

**What it does.** Resolves the URL of `couple-movie-api-staging` with gcloud and refuses anything that is not `https://couple-movie-api-staging-<n>.<region>.run.app` (the k6 script checks it again), and refuses to start unless that service has `LOADTEST_SEED_ENABLED=true`. Then it signs in as the staging admin, seeds 140 synthetic users through `POST /api/admin/loadtest/seed` (idempotent: `loadtest+001..140@example.invalid`, verified, Duo plan, password `LOADTEST_USER_PASSWORD`, linked as 70 couples, users 1-24 in 4 groups of 6 whose hosts hold a Group plan, 8 rated favourites each), gets a token per user from `POST /api/admin/loadtest/tokens` (kept in the runner's temp folder, never printed or uploaded), runs k6 in `grafana/k6:1.0.0`, reads Cloud Run instance count, memory and CPU from Cloud Monitoring, deletes every load-test user with their data (`DELETE /api/admin/loadtest/users`, real users are never touched), writes a markdown summary to the job page and uploads `summary.json` / `summary.md` as the artifact `k6-summary-<run id>` (30 days). It shares the `deploy-staging` queue, so no deploy restarts staging mid-run.

**Load.** 100 virtual users: 2 min ramp-up, 10 min steady, 2 min ramp-down (about 15 min). 80 browse: Postgres search (including Polish, Ukrainian, Russian, German, French, Spanish, Italian and Portuguese queries), autocomplete, genre and mood filters, film details, favourites check/add/list/remove, the shared list (list, add, stats, remove), recommendations, couple compatibility, Surprise Me (me and couple), and for group members the group page, group compatibility and group Surprise Me, with 1-6 s think time. 20 drive a couple each through live swipe: start, both partners open the event stream, join, 20 swipes each, state, end.
**Not called:** AI chat and AI search (Vertex AI cost; AI search embeds locally but is left out as agreed), and every endpoint that calls OMDb or TMDB (`/movies/search`, `/search-all`, `/trending`); film details use only films whose data is complete in our database, so they never fall back to OMDb.
**Thresholds** (the run fails when one is crossed): p95 < 800 ms for reads, p95 < 1500 ms for writes, error rate < 1 % for each, event-stream errors < 1 %, checks > 99 %. 404/409 on writes count as fine (a partner may have added or removed the same film a moment earlier). The summary also lists median, p95, p99, max and error rate per endpoint.
**Event stream:** k6 has no SSE client, so each stream is an async request held open while the couple swipes and closed by its timeout (the "request timeout" warnings in the log are expected). It counts as an error only on a non-200 answer or a dropped connection. The time until the partner sees a swipe is not measured.

**Rate limits.** All load comes from one runner address, which the per-IP limits (login 10/min, search 120/min, recommendations 30/min) would block within seconds. Chosen: while `app.loadtest.seed-enabled` is on, a signed-in user whose address is `loadtest+<digits>@example.invalid` skips the **per-IP** limits; per-user limits still apply, so the journeys keep a realistic pace. The test gets tokens from the admin endpoint instead of 140 logins. Why not a bypass header with a shared secret: it would need another secret in Secret Manager and on the runner, and anyone holding it could skip limits for any account; this exemption works only for accounts that only an admin can create (`.invalid` addresses cannot be registered and verified by anyone), and only where the flag is on. Why not 4 parallel runners: 4 addresses still exceed the per-IP search limit with 25 users each, and four starts make the ramp-up uneven.

**Cost guard (estimate, europe-central2 prices, before free tiers):** Cloud Run bills by request: at most 5 instances x 1 vCPU x 900 s = 4,500 vCPU-s (about EUR 0.14) + 5 x 3 GiB x 900 s = 13,500 GiB-s (about EUR 0.05) + roughly 50-100k requests (about EUR 0.04) + egress to the runner (well under 1 GB, about EUR 0.10). The monthly Cloud Run free tier (180,000 vCPU-s, 360,000 GiB-s, 2 M requests) covers all of it unless it is already used up. Neon: the staging branch autoscales for about 15-20 minutes (on the free plan this uses compute hours from the monthly allowance; on Launch about EUR 0.10-0.20). Cloud Monitoring reads are free. No Vertex AI, OMDb or TMDB calls. **Total: under EUR 0.50 per full run**, target under EUR 1. The smoke profile (5 users, 1 min) costs nothing measurable.

**Owner, once:** (1) the staging admin user and its two secrets (above); (2) the staging environment secret `LOADTEST_USER_PASSWORD`; (3) the staging environment variable `LOADTEST_SEED_ENABLED=true`, then Actions > Deploy staging > Run workflow so the service gets it; (4) optional: `roles/monitoring.viewer` for `GCP_DEPLOY_SA` (Cloud Run numbers in the summary; without it the step only warns). Afterwards set `LOADTEST_SEED_ENABLED` to `false` (or delete it) and redeploy staging if you want the endpoints off between runs.
**Locally:** start the app with `LOADTEST_SEED_ENABLED=true AI_ENABLED=false RATE_LIMIT_FORWARDED_HOPS=0`, register an admin and apply the SQL above to your local database, call `/api/admin/loadtest/seed` and `/tokens` with curl, then `docker run --rm --network host -u "$(id -u)" -v "$PWD/loadtest/k6:/scripts:ro" -v "$PWD/tmp:/work" -w /work -e BASE_URL=http://localhost:8080 -e TOKENS_FILE=/work/tokens.json -e PROFILE=smoke grafana/k6:1.0.0 run /scripts/couple-movie.js` (recommendations answer 503 with AI off).

## Nightly backup (`.github/workflows/db-backup.yml`)
- On when the repository variable `BACKUP_BUCKET` is set: a private GCS bucket in the EU (uniform access, public access prevention, objects deleted after 30 days).
- 02:17 UTC every night: keyless auth as `GCP_BACKUP_SA` (Secret Accessor on the three `datasource-*` secrets, Storage Object Creator on the bucket), `pg_dump --format=custom` with the postgres:18 client (it must not be older than the server), restore into a throwaway pgvector container, check that users came back, then upload `gs://<bucket>/db/couple-movie-<nightly|full>-<timestamp>.dump`. A failed run is a GitHub notification.
- **nightly** has everything except the rows of `vector_store`, `movies`, `movie_translations`, `movie_tmdb_sync` and `movie_watch_providers`. **full** has everything and runs on the 1st and 15th, or by hand (Run workflow, input `full`). Reason: a full dump reads about 0.4 GB, and Neon's free plan suspends the database after 5 GB of transfer a month.
- GitHub turns off schedules in a public repository after 60 days without activity; re-enable the workflow under Actions if that happens.
- Restore for real, into a new empty Neon project (`gcloud storage cp` both files first):
  1. `pg_restore --no-owner --no-privileges --exit-on-error -d "<new uri>" <latest nightly>.dump`
  2. Films first (the other tables point at them): `pg_restore --no-owner --data-only --exit-on-error -t movies -d "<new uri>" <latest full>.dump`, then the same command with `-t movie_translations -t movie_tmdb_sync -t movie_watch_providers -t vector_store` instead of `-t movies`.
  3. New versions of the `datasource-*` and `live-swipe-listen-url` secrets, then Promote to production.

## Runtime settings set by the workflow
`SPRING_PROFILES_ACTIVE=prod`, `PROJECT_ID`, `VERTEX_AI_LOCATION` (+ `VERTEX_AI_API_ENDPOINT` derived: `aiplatform.eu.rep.googleapis.com` for `eu`), models, `FRONTEND_URL`, `RATE_LIMIT_FORWARDED_HOPS=1`, `VAPID_PUBLIC_KEY`, `VAPID_SUBJECT`, `AI_DAILY_TOKEN_BUDGET` (only when set), `LOADTEST_SEED_ENABLED` (only when set; staging only); min 0, max 5 instances, 3 GiB, 1 CPU (startup boost), concurrency 40, startup probe on `/actuator/health` (checks the database once), liveness probe on `/actuator/health/liveness` (never does). The image bakes in the multilingual ONNX embedding model and its tokenizer (sha256 checked at build, about 0.5 GB) and caps the heap at 55% of memory (about 1.65 GB), leaving about 1.35 GB for ONNX Runtime. Loading the model reads the whole 0.5 GB file onto the heap once, so 2 GiB with a 40% heap ran out of memory on the first staging start.
