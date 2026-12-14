# Developer audit brief (`MODE: AUDIT`)

Read `.claude/adopt/audit-rules.md` first, then `STANDARDS.md` sections 1 to 6 and 13, then `docs/factory/adopt/request.md`. Finding prefix: `D-`.

## Do
1. **Map the project.** Stack and versions, structure, entry points, data model and migrations, external services and APIs, auth, background jobs, configuration and environment variables (names only), size per area (`git ls-files` counts). Note what the README and the code disagree on.
2. **Build it** as the project documents it. Record the commands and whether they work.
3. **As-built features.** List every user-facing feature with where it lives and whether tests cover it. Give each an ID `REQ-001`, `REQ-002`, ... and acceptance criteria as the code implements them today. Add `NFR-` rows only for limits the code really enforces (rate limits, timeouts, sizes).
4. **Code quality.** Architecture and layering, duplication, dead code, error handling, input validation, logging, typing, test structure. Point to the worst examples, not every instance.
5. **Bugs.** Read the risky paths first: auth and permissions (one user reaching another's data), payments, input handling, concurrency and unique keys, time zones, external API failures, migrations. Optional fields, 4xx (never 5xx) on bad input, atomic inserts.
6. **Dependencies.** Outdated and vulnerable packages with the project's own read-only tools (`npm audit`, `mvn versions:display-dependency-updates`, `pip-audit`, `govulncheck`, ...), if they run without changing tracked files.
7. **Security in code** (DevOps covers secrets, CI and hosting): the `STANDARDS.md` section 6 baseline, injection, XSS, CSRF, SSRF, insecure direct object references, mass assignment, weak crypto, missing authorization checks.

## Write to `OUT_DIR`
- `02-developer-audit.md`: `## Overview` (stack, size, build result), `## Deviations from the default stack` (keep or change, why, cost), `## Findings` (table: ID, severity, area, where, observed, fix, confirmed or suspected), `## Code quality` (5-10 lines), `## Dependencies`, `## Strengths` (what is good and must be kept).
- `product-summary.md` (under 40 lines, for the market researcher and the planner): what the product does, for whom, how it makes money if visible, the as-built feature list (IDs and one line each), and what is visibly unfinished.
- `02-developer-summary.md`: the regular summary format of your agent file ("Summary format"), as the project is today, so the Tester, DevOps and later `/feature` and `/fix` runs can start it.
- `threat-model.md`: the short threat model of your PLAN mode, for the system as it is today; the mitigation column says `present`, `partial` or `missing` with the finding ID.
- `claude-project.md`: exactly these lines, filled for this project: `- Name:`, `- Build:`, `- Test:`, `- Run locally:`, `- Ports and URLs:`.

End with `STATUS: DONE` and the file paths, or `BLOCKED` if the code cannot be read at all.
