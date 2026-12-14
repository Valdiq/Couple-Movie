#!/usr/bin/env python3
"""Run report for a factory project: quality numbers and token usage, as JSON plus a short summary.

No AI, no tokens. Run it from the project root at the end of a run (`/factory` Step 8):
    python .claude/scripts/run_report.py
Options:
    --repo owner/name   GitHub repo for the CI numbers (default: the `origin` remote; needs `gh`)
    --logs DIR          Claude Code session logs (default: ~/.claude/projects/<this folder, encoded>)
    --since ISO-TIME    ignore log lines before this time (e.g. the run's start)
Writes docs/factory/run-report.json and docs/factory/run-report.md.

Quality comes from the factory files (issues, fix files, lessons, coverage, state.md) and from
GitHub (merged PRs, failed CI checks before each merge). Tokens and active time come from the
session logs; a gap of more than 10 minutes between model calls counts as 10 (pauses, nights).
"""
import argparse
import datetime as dt
import json
import re
import subprocess
import sys
from collections import Counter
from pathlib import Path

GAP_CAP_S = 600
SEVERITIES = ["critical", "high", "medium", "low"]


# ---------- quality from the factory files ----------

def field(text, name):
    m = re.search(rf"^-\s*{name}:\s*(.+)$", text, re.M | re.I)
    return m.group(1).strip() if m else ""


def read_issues(factory):
    issues = []
    dirs = [factory / "issues"] + sorted((factory / "changes").glob("*/issues"))
    for d in dirs:
        for f in sorted(d.glob("ISSUE-*.md")):
            text = f.read_text(encoding="utf-8", errors="replace")
            severity = field(text, "Severity").lower().split()[0] if field(text, "Severity") else "unknown"
            status = field(text, "Status").lower()
            rounds = len(re.findall(r"^#+\s*Round\s+\d+", text, re.M | re.I))
            issues.append({
                "id": f.stem,
                "severity": severity,
                "area": field(text, "Area"),
                "status": "verified" if "verified" in status else ("withdrawn" if "withdrawn" in status else (status or "open")),
                "failed_retest_rounds": rounds,
                "change": f.parent.parent.name if d != factory / "issues" else None,
            })
    return issues


def read_coverage(factory):
    path = factory / "test-reports" / "coverage.md"
    counts = Counter()
    if not path.is_file():
        return None
    for line in path.read_text(encoding="utf-8", errors="replace").splitlines():
        cells = [c.strip().lower() for c in line.strip().strip("|").split("|")]
        if len(cells) < 4 or not re.match(r"(req|nfr)-\d+", cells[0]):
            continue
        status = cells[3]
        for key in ("not tested", "partial", "fail", "pass"):
            if status.startswith(key):
                counts[key] += 1
                break
        else:
            counts["other"] += 1
    return dict(counts)


def read_state(factory):
    path = factory / "state.md"
    if not path.is_file():
        return {}
    text = path.read_text(encoding="utf-8", errors="replace")
    m = re.search(r"^cycle:\s*(\d+)", text, re.M)
    return {"dev_test_cycles": int(m.group(1)) if m else None}


def count_lessons(factory):
    path = factory / "lessons.md"
    if not path.is_file():
        return 0
    return sum(1 for line in path.read_text(encoding="utf-8", errors="replace").splitlines() if line.startswith("- "))


# ---------- quality from GitHub ----------

def gh(path):
    r = subprocess.run(["gh", "api", path], capture_output=True, text=True)
    if r.returncode != 0:
        raise RuntimeError(r.stderr.strip()[:200])
    return json.loads(r.stdout)


def origin_repo(root):
    try:
        r = subprocess.run(["git", "remote", "get-url", "origin"], cwd=root, capture_output=True, text=True)
    except OSError:
        return None
    m = re.search(r"github\.com[:/]([^/]+/[^/.]+?)(\.git)?$", r.stdout.strip())
    return m.group(1) if m else None


def read_prs(repo):
    prs, page = [], 1
    while True:
        batch = gh(f"repos/{repo}/pulls?state=closed&per_page=100&page={page}")
        prs += [p for p in batch if p.get("merged_at") and p["user"]["login"] != "dependabot[bot]"]
        if len(batch) < 100:
            break
        page += 1
    out = []
    for p in sorted(prs, key=lambda p: p["merged_at"]):
        commits = gh(f"repos/{repo}/pulls/{p['number']}/commits?per_page=100")
        failed = 0
        for c in commits:
            runs = gh(f"repos/{repo}/commits/{c['sha']}/check-runs?per_page=100").get("check_runs", [])
            failed += sum(1 for r in runs if r.get("conclusion") in ("failure", "timed_out"))
        out.append({"number": p["number"], "title": p["title"], "merged_at": p["merged_at"],
                    "commits": len(commits), "failed_checks": failed})
    return out


# ---------- tokens and time from the session logs ----------

def default_logs_dir(root):
    return Path.home() / ".claude" / "projects" / re.sub(r"[^A-Za-z0-9]", "-", str(root))


def ts(value):
    try:
        return dt.datetime.fromisoformat(value.replace("Z", "+00:00"))
    except (AttributeError, ValueError):
        return None


def first_text(message):
    content = (message or {}).get("content")
    if isinstance(content, str):
        return content
    if isinstance(content, list):
        for part in content:
            if isinstance(part, dict) and part.get("type") == "text":
                return part.get("text", "")
    return ""


def label_for(path, lines):
    if "subagents" not in path.parts and not path.name.startswith("agent-"):
        return "main session"
    for d in lines:
        if d.get("type") == "user":
            text = first_text(d.get("message"))
            mode = re.search(r"MODE:\s*([A-Z]+)", text)
            head = " ".join(text.split())[:70]
            return f"agent {mode.group(1)}: {head}" if mode else f"agent: {head}"
    return "agent"


def read_usage(logs_dir, since=None):
    files = sorted(Path(logs_dir).rglob("*.jsonl")) if Path(logs_dir).is_dir() else []
    seen, result = set(), []
    for f in files:
        lines = []
        for raw in f.read_text(encoding="utf-8", errors="replace").splitlines():
            try:
                lines.append(json.loads(raw))
            except json.JSONDecodeError:
                continue
        calls = {}
        for d in lines:
            msg = d.get("message") or {}
            usage, mid, t = msg.get("usage"), msg.get("id"), ts(d.get("timestamp"))
            if d.get("type") != "assistant" or not usage or not mid or (since and t and t < since):
                continue
            # A streamed message can be logged several times; keep the largest numbers per id.
            prev = calls.get(mid, {"t": t})
            for k in ("input_tokens", "output_tokens", "cache_creation_input_tokens", "cache_read_input_tokens"):
                prev[k] = max(prev.get(k, 0), usage.get(k) or 0)
            calls[mid] = prev
        calls = {k: v for k, v in calls.items() if k not in seen}
        seen |= set(calls)
        if not calls:
            continue
        times = sorted(c["t"] for c in calls.values() if c["t"])
        active = sum(min((b - a).total_seconds(), GAP_CAP_S) for a, b in zip(times, times[1:]))
        totals = {k: sum(c.get(k, 0) for c in calls.values())
                  for k in ("input_tokens", "output_tokens", "cache_creation_input_tokens", "cache_read_input_tokens")}
        result.append({"log": f.relative_to(logs_dir).as_posix(), "label": label_for(f.relative_to(logs_dir), lines),
                       "start": times[0].isoformat() if times else None, "end": times[-1].isoformat() if times else None,
                       "model_calls": len(calls), "active_minutes": round(active / 60, 1),
                       "total_tokens": sum(totals.values()), **totals})
    return sorted(result, key=lambda r: r["start"] or "")


# ---------- report ----------

def build(root, repo=None, logs=None, since=None):
    factory = root / "docs" / "factory"
    issues = read_issues(factory)
    by_sev = Counter(i["severity"] for i in issues)
    quality = {
        "issues_total": len(issues),
        "issues_by_severity": {s: by_sev.get(s, 0) for s in SEVERITIES},
        "issues_open": sum(1 for i in issues if i["status"] not in ("verified", "withdrawn")),
        "issues_failed_retest_rounds": sum(i["failed_retest_rounds"] for i in issues),
        "fix_files": len(list((factory / "issues" / "fixes").glob("*.md"))) if (factory / "issues" / "fixes").is_dir() else 0,
        "lessons": count_lessons(factory),
        "coverage": read_coverage(factory),
        **read_state(factory),
        "issues": issues,
    }
    repo = repo or origin_repo(root)
    if repo:
        try:
            prs = read_prs(repo)
            quality["prs_merged"] = len(prs)
            quality["prs_red_before_merge"] = sum(1 for p in prs if p["failed_checks"])
            quality["failed_checks_total"] = sum(p["failed_checks"] for p in prs)
            quality["fix_prs"] = sum(1 for p in prs if p["title"].lower().startswith("fix"))
            quality["prs"] = prs
        except (OSError, RuntimeError) as e:
            quality["github_error"] = str(e)
    logs_dir = Path(logs) if logs else default_logs_dir(root)
    usage = read_usage(logs_dir, since)
    return {
        "generated": dt.datetime.now(dt.timezone.utc).isoformat(timespec="seconds"),
        "project": root.name, "repo": repo, "logs_dir": str(logs_dir),
        "quality": quality,
        "usage": {"total_tokens": sum(u["total_tokens"] for u in usage),
                  "output_tokens": sum(u["output_tokens"] for u in usage),
                  "active_minutes": round(sum(u["active_minutes"] for u in usage), 1),
                  "runs": usage},
    }


def summary(report):
    q, u = report["quality"], report["usage"]
    sev = ", ".join(f"{n} {s}" for s, n in q["issues_by_severity"].items() if n) or "none"
    lines = [f"# Run report: {report['project']}", "", f"Generated {report['generated']}.", "", "## Quality", "",
             f"- Issues found by the Tester: {q['issues_total']} ({sev}); open: {q['issues_open']}.",
             f"- Developer-Tester cycles: {q.get('dev_test_cycles')}; failed retest rounds: {q['issues_failed_retest_rounds']}.",
             f"- Lessons recorded: {q['lessons']}."]
    if q.get("coverage"):
        lines.append("- Requirement coverage: " + ", ".join(f"{n} {k}" for k, n in q["coverage"].items()) + ".")
    if "prs_merged" in q:
        lines.append(f"- PRs merged: {q['prs_merged']}; red CI before merge: {q['prs_red_before_merge']} "
                     f"({q['failed_checks_total']} failed checks); fix PRs: {q['fix_prs']}.")
    elif q.get("github_error"):
        lines.append(f"- GitHub numbers unavailable: {q['github_error']}")
    lines += ["", "## Usage", "",
              f"- Total tokens: {u['total_tokens']:,} (output {u['output_tokens']:,}); active model time: {u['active_minutes']} min.",
              "", "| Run | Calls | Tokens | Active min |", "|---|---|---|---|"]
    for r in sorted(u["runs"], key=lambda r: -r["total_tokens"])[:15]:
        lines.append(f"| {r['label'].replace('|', '/')} | {r['model_calls']} | {r['total_tokens']:,} | {r['active_minutes']} |")
    if not u["runs"]:
        lines.append(f"| no session logs found in {report['logs_dir']} | | | |")
    return "\n".join(lines) + "\n"


def main():
    ap = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    ap.add_argument("root", nargs="?", default=".", help="project folder (default: current folder)")
    ap.add_argument("--repo")
    ap.add_argument("--logs")
    ap.add_argument("--since", help="ISO time; ignore log lines before it")
    args = ap.parse_args()
    root = Path(args.root).resolve()
    since = ts(args.since) if args.since else None
    report = build(root, args.repo, args.logs, since)
    out = root / "docs" / "factory"
    out.mkdir(parents=True, exist_ok=True)
    (out / "run-report.json").write_text(json.dumps(report, indent=2) + "\n", encoding="utf-8")
    (out / "run-report.md").write_text(summary(report), encoding="utf-8")
    try:
        sys.stdout.reconfigure(encoding="utf-8")
    except (AttributeError, ValueError):
        pass
    print(summary(report).split("## Usage")[0].strip())
    print(f"\nWrote {out / 'run-report.json'} and run-report.md")


if __name__ == "__main__":
    main()
