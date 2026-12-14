# DevOps audit brief (`MODE: AUDIT`)

Read `.claude/adopt/audit-rules.md` first, then `STANDARDS.md` sections 6 and 18, then `docs/factory/adopt/request.md`, `docs/factory/adopt/02-developer-summary.md` ("Anything DevOps needs") and the `## Overview` of `docs/factory/adopt/01-product-audit.md` (expected users and budget). Finding prefix: `S-`.

## Do
1. **Secrets in code and history.** Run gitleaks over the full history with redaction and Trivy (`fs --scanners vuln,secret,misconfig`) on `app/`, each in Docker with `app/` mounted read-only (`:ro`). Check that `.env` files are ignored and that an `.env.example` exists. Never print a value (audit rule 6).
2. **CI/CD.** Read the workflows: what runs on PRs and on main, whether tests and security scans gate merges, how deploys are triggered, where secrets come from, pinned action versions, workflow permissions. Read branch protection with `gh api` (read only) if `gh` is signed in; otherwise say it was not checked.
3. **Current hosting.** Find how and where it is deployed from the repo (Dockerfile, `app.yaml`, `cloudbuild.yaml`, Terraform, Cloud Run or Kubernetes manifests, platform configs). If `approved: cloud-readonly` is in `state.md` and the CLI is signed in, confirm it with read-only commands only (`list`, `describe`, billing and budget reads). Select fields with `--format`, never print environment variable values or secret payloads, and never run a command that creates, updates, deletes, deploys, sets, enables or grants. If a command is not plainly read-only, do not run it.
4. **Against STANDARDS section 18:** staging and production separation, release flow, secrets handling, data region, health check and rollback, migrations, monitoring and alerting, backups and a tested restore, vendor exit path, spend limits.
5. **Passive live check** of the URL in `request.md`, if any: HTTPS and the http redirect, TLS expiry, security headers, the health endpoint, response time of the home page. A few GET requests only.
6. **Hosting fit.** Today's monthly cost (from billing if readable, else estimated from the configuration, marked as an estimate) and, with current prices looked up today, two or three alternatives that fit this app, including the factory default and its reliability-first alternative from your agent file. For each: monthly cost at today's and at 10x traffic, what improves, migration effort, and risk. Amounts in the project currency from `request.md`. Recommend stay, tune (what to change where it runs) or move, with the reason.

## Write to `OUT_DIR`
- `04-devops-audit.md`: `## Current deployment`, `## Findings` (table: ID, severity, area, where, observed, fix, confirmed or suspected), `## Section 18 checklist` (item, status, finding ID), `## Hosting fit` (cost table and the recommendation), `## User actions` (what only the user can do, e.g. rotate a leaked key, enable a budget alert).
- `deployment-plan.md`: how the project deploys today, as built, in the layout of your PLAN mode (marked `As built, from the adopt audit`), so `/release` can work. Environment variable names only. If there is no staging, say so.
- `04-devops-summary.md`: for the user only: URLs, what runs where, monitoring and backups status, the rollback steps as they are today.

End with `STATUS: DONE`, `ISSUES_FOUND`, or `BLOCKED` with what is missing.
