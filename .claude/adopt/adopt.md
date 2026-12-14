# Adopt orchestrator (`/factory adopt`)

`/factory adopt <path>` brings an existing project, one the factory did not build, into the factory: a read-only audit by every agent, one report with an improvement plan, the user's approval, then the normal change flow, promo videos and ongoing management. `/factory` sends you here; its rules 1 to 9 and its status table apply unchanged. This file is not used by `/factory new`.

## Extra rules for adopt
1. **The audit changes nothing in the project.** Agents read and run the clone in `app/` inside the audit workspace and write only to `docs/factory/adopt/` of the workspace. After every audit agent run, run `<python> <template>/scripts/adopt_project.py verify .` (`template` is in `docs/factory/adopt/target.json`). If it fails, stop and show a gate card (`Approval gate: none, read-only check failed`) with its output. Never commit, push, open PRs, deploy, or change cloud resources, CI settings or repository settings during the audit.
2. **Production and cloud are read-only and passive.** No scanner, load test or attack against the live app or third parties. Read-only cloud CLI commands only if the user allowed them at preflight (`approved: cloud-readonly`).
3. **Secrets.** A secret found in the code or its history is reported by file, line and kind, never by value. Rotating it is the user's job; say so on the gate card.
4. **Agent prompts for audits:** `MODE: AUDIT`, the brief path, `APP_DIR: app/`, `OUT_DIR: docs/factory/adopt/`, and the input files named below. Nothing else.
5. State lives in `docs/factory/adopt/state.md` (section `## Adopt`, edit it, never rewrite). The project-level `docs/factory/state.md` is not used until install. `status`, `pause` and `resume` use the adopt state while its `step` is not `done`; `resume.md` stays in `docs/factory/`.

## Start
- **Not in a workspace** (no `docs/factory/adopt/target.json` here): if `<path>` is missing, ask for the path of the project's git repository. If `scripts/adopt_project.py` exists here (this is the template), run `<python> scripts/adopt_project.py audit "<path>"`, show its last lines, and tell the user in one line to open the printed workspace folder in Claude Code and run `/factory adopt` there (fresh session). Otherwise tell them to run that command in the template folder. Stop.
- **In a workspace, `step: preflight`:** run `verify` once. Then ask in one `AskUserQuestion` call (recommended answer first, prefilled from the repo README where possible):
  1. What the product is for and who pays, in one or two sentences (skip if the README says it).
  2. Project currency and monthly budget for running costs.
  3. The live URL, if it is deployed (used for passive checks only).
  4. May DevOps run read-only cloud CLI commands (list, describe, billing) on the hosting account, if the CLI is signed in on this computer? Recommend yes.
  Write the answers to `docs/factory/adopt/request.md`. Set `approved: [cloud-readonly]` if allowed. Set `step: dev-audit`.

## Audit steps
Each step: start the agent, handle the status (rule 1 of this file, then the `/factory` table), set the next step. `NEEDS_DECISION` during an audit is answered and the same mode re-run. `ISSUES_FOUND` is not a fix loop here: findings go to the report.

1. **dev-audit.** `developer`, `MODE: AUDIT`, brief `.claude/adopt/audit-developer.md`, input `request.md`. Strongest model. Writes `02-developer-audit.md`, `02-developer-summary.md`, `claude-project.md`, `product-summary.md`.
2. **market.** `market-researcher` with the idea from `product-summary.md` (path only), output `docs/factory/adopt/research/market.md`.
3. **product-audit.** `adopt-planner`, `MODE: AUDIT`. Strongest model. Writes `01-product-audit.md` and `plan-draft.md`.
4. **test-audit.** `tester`, `MODE: AUDIT`, brief `.claude/adopt/audit-tester.md`. Writes `03-tester-audit.md`, `03-tester-summary.md`, `test-reports/`.
5. **devops-audit.** `devops`, `MODE: AUDIT`, brief `.claude/adopt/audit-devops.md`. Writes `04-devops-audit.md`, `04-devops-summary.md`, `deployment-plan.md`.
6. **report.** `adopt-planner`, `MODE: REPORT`. Writes `report.md` and `improvement-plan.md`.

After step 6, `pause` (fresh session) and `resume` into the gate.

## Gate: adopt report (gate 10)
Run `verify` and replace the `verify:` line under `## Read-only check` in `report.md` with its output line. Then read only the headings and the `## Verdict` and `## Must do first` parts of `report.md`, and the item table of `improvement-plan.md`. Show a gate card:
- `Action needed: adopt report`, approval gate `10. Adopt report and improvement plan`.
- Summary: the verdict per area (idea, code, tests, security, design, hosting) in one line each, the count of findings by severity, the hosting verdict (stay, tune or move, with monthly cost now and after, in the project currency), any leaked secret that the user must rotate now, and the `verify` result line.
- Files: `docs/factory/adopt/report.md`, `docs/factory/adopt/improvement-plan.md`.
- What you need to do: approve the plan as recommended, or name items to skip, defer or change.
Then ask per item group (at most 4 questions per call): do now, later, or skip. Write each answer into the item's `Decision:` line (`now`, `later`, `skip`) in `improvement-plan.md` with Edit. Items of kind `user` are listed for the user to do; agents never do them. Set `approved: report`.

## Install (gate 10, second question)
Ask: install the factory files into the project now? Show what the script does: a new branch `chore/adopt-software-factory` in the real repo, only files that do not exist there yet (its own files are never overwritten; an existing `CLAUDE.md` gets one marked block at the end), the approved plan and audit files under `docs/factory/`, one commit, no push. On yes:
1. Set `approved: install`. Run `<python> <template>/scripts/adopt_project.py install .` and show its summary lines.
2. Ask whether to push the branch and open a PR (recommended yes). On yes, push and open the PR with `gh` from the repo folder. The user reviews and merges it, unless they tell you to merge.
3. Set `step: install` here and tell the user in one line: from now on work in the project's own folder; this workspace can be deleted after the PR is merged. The adopt state continues in the repo (`docs/factory/adopt/state.md`, `step: improve`).

## Improve (in the project's repo, after the install PR is merged)
`/factory resume` in the repo comes here while `docs/factory/adopt/state.md` has a `step` other than `done`.
1. Take the next item in `improvement-plan.md` order with `Decision: now` and `Status: open`. Set `item:` to its ID.
2. By its `Kind`:
   - `fix` (bug, security, failing or missing test): follow `.claude/commands/fix.md` with the item as the report (its ID, title and the path to its section). Skip the intake questions the item already answers.
   - `feature`, `design`, `ops`: follow `.claude/commands/feature.md` with the item as the request. If the Developer rates it `large`, show the reasons and ask: split it, defer it, or re-plan it with the Planner.
   - `hosting` (moving or reshaping the deployment): run `devops` as in `/factory` Step 6 (PLAN with the item as context, the deployment-plan gate, PREPARE, staging, and production only on an explicit "go").
   - `user`: never done by an agent. Remind the user once, at the end.
3. Set the item's `Status:` to `done` (or `deferred` with the reason), then `pause` (fresh session) before the next item.
4. When no `now` item is open, set `step: marketer`.

## Marketer, retrospective and done
1. **marketer:** follow `.claude/commands/promo.md` with topic `general` (product URL: staging if it exists, else the local app; never production for capture). Its gates apply. Set `approved: marketing-plan, videos` as it records them, then `step: retro`.
2. **retro:** run `/factory` Step 7 if `docs/factory/lessons.md` exists; otherwise skip it in one line.
3. **done:** run `/factory` Step 8 (run report), set `step: done` here, and give a 5-line wrap-up: what the audit found, what was fixed or added, what is deployed where, the open `later` and `user` items, and the commands for ongoing work (`/feature`, `/fix`, `/promo`, `/release`, STANDARDS section 20).
