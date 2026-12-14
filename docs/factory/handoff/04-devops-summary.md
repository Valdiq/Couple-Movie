# DevOps summary (for you)

**Status today:** CoupleMovie is offline. Nothing is running anywhere that this audit could see. There is no live URL.

**What ran where (from the repo, not checked in the cloud):**
- Backend: Google Cloud Run, Warsaw region (old URL `couple-movie-backend-...europe-central2.run.app`, now dead).
- Frontend: an nginx container, probably also on Cloud Run.
- Database: Cloud SQL for PostgreSQL with pgvector.
- AI chat: Google Vertex AI Gemini, US region by default. Search: Meilisearch, host unknown.
- Deploys were done by hand. There is no CI, no staging, and no release tags.

**Monitoring and backups:** none set up in the repo. No health endpoint, uptime check, error tracking or backup job, and no restore was ever tested. Cloud SQL backups may exist in the old GCP project, but this audit could not check.

**Rollback today:** in the Cloud Run console, send 100 percent of traffic to the previous revision. The database schema is not rolled back (Hibernate changes it on start), so this may fail after a data model change.

**Security:** no secrets were found in the git history or the code (gitleaks, Trivy). But the config has unsafe built-in defaults for the JWT and Stripe secrets, and the dependencies have 15 critical and 86 high known vulnerabilities. Both must be fixed before relaunch.

**Cost and your budget:** the old setup costs about EUR 10 to 12 a month and needs a payment card on Google Cloud, which breaks your rule. You can relaunch for EUR 0 with no card: Cloudflare Pages + Render free + Neon free (Frankfurt) + a free Gemini API key. This is a demo-grade setup: the app sleeps after 15 minutes idle and needs about a minute to wake. The code also needs 3 to 5 days of changes first.

**What only you can do:**
1. Check the old Google Cloud project for anything still billing, and take a final database export if you want the data.
2. If the old deployment ran with the default secrets, treat the JWT and Stripe secrets as compromised and make new ones.
3. Turn on branch protection and Dependabot for `main` on GitHub.
4. Later, for the move: create the Render, Neon and Cloudflare accounts (GitHub sign-in, no card) and the Gemini API key, then enter the secrets in their dashboards.

Details: `04-devops-audit.md`, `deployment-plan.md`.
