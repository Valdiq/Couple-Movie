# Tester audit brief (`MODE: AUDIT`)

Read `.claude/adopt/audit-rules.md` first, then `STANDARDS.md` sections 5, 8 and 15, then `docs/factory/adopt/02-developer-summary.md` and `docs/factory/adopt/plan-draft.md` (the REQ and NFR tables only). Finding prefix: `T-` (design findings `UX-`).

## Do
1. **Existing tests.** Run every suite the project has, as it documents them, without changing tracked files. Record per suite: command, passed, failed, skipped, duration. Re-run a failing test once to tell flaky from broken.
2. **Coverage.** Use the project's coverage tool if it has one (output to `docs/factory/adopt/test-reports/`). Then map each `REQ-`/`NFR-` from `plan-draft.md` to the tests that cover it in `docs/factory/adopt/test-reports/coverage.md` (ID, covered by, status, finding ID).
3. **Run the app locally** as the summary says, with dummy values for every secret. If it needs real cloud credentials or keys to start, do not ask for them: mark the affected areas `blocked` and continue with the rest.
4. **Check the running app** (local only, `playwright-cli` headless, at most 40 browser actions per area): the main flows from `plan-draft.md`, API edge cases (bad input gets a 4xx), accessibility with axe on the main pages, Lighthouse once per key page, the OWASP ZAP baseline scan against the local app only. Keep scripts in `docs/factory/adopt/scratch/`, never in `app/`.
5. **Design review** with `impeccable`: `critique` and `audit` on the main pages (score, P0 to P3 findings), responsiveness at 375, 768, 1024 and 1440 px, loading, empty and error states, focus and contrast, and motion against `prefers-reduced-motion`. Note what the design does well.

## Write to `OUT_DIR`
- `03-tester-audit.md`: `## Test suites` (table), `## Coverage` (summary and the path of `coverage.md`), `## Findings` (table: ID, severity, area, where, observed, fix, confirmed or suspected), `## Design review` (score, top findings, strengths), `## Not tested` (area and why).
- `03-tester-summary.md`: the regular Tester summary for later runs: how to run each suite, the verdict, counts, and the saved-test gaps.

End with `STATUS: DONE`, `ISSUES_FOUND` (findings recorded; no fix loop in an audit), or `BLOCKED` if nothing can run.
