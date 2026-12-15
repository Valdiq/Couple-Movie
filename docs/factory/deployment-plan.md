# Deployment plan: CoupleMovie (As built, from the adopt audit)

Date: 2026-12-14. Source: repo config only (no cloud read, app offline). Findings: `04-devops-audit.md` (S-NN).

## 1. What the app needs
- Backend: Java 21 Spring Boot 3.3 fat jar (about 240 MB image), port 8080 (`SERVER_PORT`). Memory: 456 MB RSS measured with AI off; estimate 700 MB to 1 GB with the ONNX embedding model.
- Database: PostgreSQL with the `vector` extension (pgvector, 384 dims, HNSW). Schema created by Hibernate `ddl-auto: update`; `vector_store` created by `POST /api/admin/ai/backfill-vectors`.
- Search: in Postgres (pg_trgm, unaccent, full text; migration V5). Meilisearch was removed (IMP-11/F-15).
- AI: Vertex AI Gemini `gemini-2.5-flash` (`PROJECT_ID`, `VERTEX_AI_LOCATION`, GCP service credentials); local ONNX model in the JVM. `AI_ENABLED=false` turns AI off.
- Background job: daily cache eviction at midnight (`CacheConfiguration.java:16`), in-process.
- Email: SMTP (default Gmail). Payments: Stripe checkout, portal, webhook `/api/webhook/stripe`. OAuth: Google.
- Frontend: React/Vite static build, served by nginx on 8080; API URL baked at build (`VITE_API_BASE_URL`).
- Expected traffic: about 50 active users a day (product audit estimate). Data location: EU expected.

## 2. Hosting as built
| Part | Where | Evidence |
|---|---|---|
| Backend | Google Cloud Run, `europe-central2` (Warsaw), service `couple-movie-backend` | `frontend/Dockerfile:8`, commits "fix cloud run" |
| Frontend | Cloud Run container (nginx), assumed | `frontend/Dockerfile`, README |
| Database | Cloud SQL for PostgreSQL via `postgres-socket-factory` | `pom.xml:72-74`, README |
| Search | unknown (not in repo) | - |
| AI chat | Vertex AI, location default `us-central1` | `application.yml:19-26` |

**There is no staging.** One environment only. The app is turned off today.

## 3. Cost (as built, estimate)
About EUR 10 to 12 a month (Cloud SQL db-f1-micro about EUR 8.3 plus storage, Cloud Run inside the free tier, Gemini tokens under EUR 1, Meilisearch host unknown). Budget: free tiers only, no payment card. **Over budget: the as-built stack needs a GCP billing account with a card (S-10).** Proposed target: zero-card stack, EUR 0 (see `04-devops-audit.md` Hosting fit, option B).

## 4. Reliability mitigations (as built)
- Backups: none in the repo; Cloud SQL automated backups unknown. No off-platform dump, never restore-tested.
- Uptime check: none. Health endpoint: none (no actuator).
- Error tracking: none. Logs: Cloud Run / Cloud SQL platform logs only.
- During a platform outage: the whole app (frontend and backend) is down; data stays in Cloud SQL.
- Exit path: build the same backend image, point `DATASOURCE_URL` to any Postgres with pgvector after a `pg_dump`/`pg_restore`, remove the Cloud SQL socket factory, replace Vertex AI with a Gemini API key client, rebuild the frontend with the new `VITE_API_BASE_URL`. Rough time: 2 to 5 days including code changes (S-11).

## 5. User actions (to relaunch anywhere)
| Variable / item | Where to set it |
|---|---|
| `DATASOURCE_URL`, `DATASOURCE_USERNAME`, `DATASOURCE_PASSWORD`, `DATASOURCE_DRIVER_CLASS_NAME`, `JPA_DATABASE_PLATFORM` | backend host env vars (values from the DB provider dashboard) |
| `JWT_SECRET` (new, random 256-bit), `JWT_EXPIRATION_MS` | backend host env vars (human) |
| `STRIPE_API_KEY`, `STRIPE_PRICE_ID`, `STRIPE_WEBHOOK_SECRET` | backend host env vars; test keys on staging, live keys by the human only |
| `GOOGLE_CLIENT_ID`, `GOOGLE_CLIENT_SECRET`, `GOOGLE_SCOPE`, `GOOGLE_REDIRECT_URI` | backend host env vars; redirect URI registered in Google Cloud console (OAuth client, no billing needed) |
| `MAIL_HOST`, `MAIL_PORT`, `MAIL_USERNAME`, `MAIL_PASSWORD` | backend host env vars (app password from the mail provider) |
| (`MEILISEARCH_URL`, `MEILISEARCH_API_KEY`) | no longer used; delete them from hosts and Secret Manager |
| `PROJECT_ID`, `VERTEX_AI_LOCATION`, `AI_ENABLED` | backend host env vars; Vertex needs GCP billing (card), so replace or set `AI_ENABLED=false` |
| `OMDB_API_KEY`, `OMDB_URL`, `TMDB_API_KEY` | backend host env vars (keys from OMDb/TMDB accounts) |
| `FRONTEND_URL`, `SERVER_PORT` | backend host env vars |
| `VITE_API_BASE_URL` | frontend build variable (Cloudflare Pages or Docker build arg) |
| CI tokens | none today: there is no CI (S-02) |

No `.github/workflows` exist, so no `vars.`/`secrets.` names were found. Every variable above is a human step (secrets) except `FRONTEND_URL`, `SERVER_PORT`, `JPA_DATABASE_PLATFORM`, `DATASOURCE_DRIVER_CLASS_NAME`, `OMDB_URL`, `GOOGLE_SCOPE`, `JWT_EXPIRATION_MS`, `AI_ENABLED`, which an agent may set.

## 6. Release flow and rollback (as built)
- Release flow: manual `docker build` and deploy from a developer machine; no tags (`git tag` is empty), no staging, no promotion. Does not meet STANDARDS 18.2.
- Rollback: route Cloud Run traffic to the previous revision (manual). Schema changes from `ddl-auto: update` are not reverted, so a rollback after an entity change may fail.
- Migrations: none (no Flyway). Backup before migration: not done.

## 7. Decisions needed before `/release` can work
1. Host: stay on GCP (needs a card, breaks the budget rule) or move to the zero-card stack (recommended).
2. Search: decided, moved to Postgres (IMP-11/F-15).
3. AI chat: Gemini API free tier (privacy caveat) or AI off at relaunch.
4. Add CI, staging, health endpoint and Flyway first (S-02, S-06, S-07, S-08).

## Approved decisions
