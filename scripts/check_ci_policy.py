#!/usr/bin/env python3
"""Static credential, pinning and required-check policy for GitHub Actions workflows (#59).

The checker reads workflow source only. It does not observe repository secrets,
environments, fork-approval settings or branch-protection rules; those remain
separate settings readbacks (docs/CI_BASELINE.md).

Rules for every workflow that can run without a maintainer's manual dispatch
(pull_request, push, schedule, ...):

- no privileged untrusted-source trigger (pull_request_target, workflow_run);
- top-level and job-level permissions grant only read or none;
- no secret other than the read-only GITHUB_TOKEN, and no deployment environment;
- every action is pinned to a full commit SHA (or a local path / docker digest);
- every checkout disables persisted credentials;
- every job has a bounded timeout and every retained artifact a bounded retention;
- caches are limited to setup-java's Gradle cache, and every Gradle invocation keeps
  strict dependency verification without lock/metadata rewriting or signing injection;
- every job is listed, with its exact check name and source, in the CI_BASELINE.md
  check table, and every listed check exists.

Manual-dispatch-only workflows are reported as privileged manual workflows and
must still avoid the forbidden triggers.
"""

from __future__ import annotations

import argparse
from pathlib import Path
import re
import sys

import yaml

FORBIDDEN_TRIGGERS = frozenset({"pull_request_target", "workflow_run"})
MANUAL_TRIGGERS = frozenset({"workflow_dispatch"})
ALLOWED_PERMISSION_VALUES = frozenset({"read", "none"})
ALLOWED_SECRETS = frozenset({"GITHUB_TOKEN"})
MAX_TIMEOUT_MINUTES = 60
MAX_RETENTION_DAYS = 7
ALLOWED_SETUP_JAVA_CACHE = "gradle"
FORBIDDEN_GRADLE_FLAGS = (
    "--write-locks",
    "--write-verification-metadata",
    "--update-locks",
    "android.injected.signing",
)
PINNED_ACTION = re.compile(r"^[A-Za-z0-9_.-]+/[A-Za-z0-9_./-]+@[0-9a-f]{40}$")
PINNED_DOCKER = re.compile(r"^docker://[^@\s]+@sha256:[0-9a-f]{64}$")
EXPRESSION = re.compile(r"\$\{\{(.*?)\}\}", re.DOTALL)
SECRET_REFERENCE = re.compile(r"\bsecrets\b(?:\s*\.\s*([A-Za-z_][A-Za-z0-9_]*))?")
CHECK_ROW = re.compile(
    r"^\|\s*`(?P<name>[^`]+)`\s*\|\s*\[[^\]]+\]\(\.\./\.github/workflows/(?P<file>[^)]+)\),\s*`(?P<job>[^`]+)`\s*\|")
CHECK_TABLE_HEADING = "## Checks that exist on main"


def triggers(workflow: dict) -> set[str]:
    # PyYAML (YAML 1.1) reads the bare key `on` as boolean True.
    value = workflow.get("on", workflow.get(True))
    if isinstance(value, str):
        return {value}
    if isinstance(value, list):
        return {str(item) for item in value}
    if isinstance(value, dict):
        return {str(key) for key in value}
    return set()


def _permissions_violations(where: str, permissions) -> list[str]:
    if permissions is None:
        return []
    if isinstance(permissions, str):
        if permissions in ("read-all", "{}"):
            return []
        return [f"{where}: permissions '{permissions}' is not read-only"]
    if isinstance(permissions, dict):
        return [f"{where}: permission {scope}: {level} exceeds read"
                for scope, level in permissions.items() if level not in ALLOWED_PERMISSION_VALUES]
    return [f"{where}: unrecognised permissions value"]


def gradle_invocations(script: str) -> list[str]:
    joined = re.sub(r"\\\n\s*", " ", script)
    return [line.strip() for line in joined.splitlines() if "gradlew" in line]


def _step_violations(where: str, step: dict) -> list[str]:
    found = []
    uses = step.get("uses")
    if isinstance(uses, str):
        action = uses.split("@", 1)[0]
        if not (uses.startswith("./") or PINNED_ACTION.match(uses) or PINNED_DOCKER.match(uses)):
            found.append(f"{where}: action '{uses}' is not pinned to a full commit SHA")
        settings = step.get("with") or {}
        if action == "actions/checkout" and settings.get("persist-credentials") is not False:
            found.append(f"{where}: checkout must set persist-credentials: false")
        if action.startswith("actions/cache"):
            found.append(f"{where}: custom cache '{action}' is outside the bounded cache policy")
        if action == "actions/setup-java" and "cache" in settings and settings["cache"] != ALLOWED_SETUP_JAVA_CACHE:
            found.append(f"{where}: setup-java cache '{settings['cache']}' is not '{ALLOWED_SETUP_JAVA_CACHE}'")
        if action == "actions/upload-artifact":
            days = settings.get("retention-days")
            if not isinstance(days, int) or not 1 <= days <= MAX_RETENTION_DAYS:
                found.append(f"{where}: artifact retention-days must be 1..{MAX_RETENTION_DAYS}")
    script = step.get("run")
    if isinstance(script, str):
        for command in gradle_invocations(script):
            if "--dependency-verification=strict" not in command:
                found.append(f"{where}: Gradle invocation lacks --dependency-verification=strict")
            for flag in FORBIDDEN_GRADLE_FLAGS:
                if flag in command:
                    found.append(f"{where}: Gradle invocation uses forbidden '{flag}'")
    return found


def workflow_violations(name: str, text: str) -> tuple[list[str], bool]:
    """Return (violations, automatic) for one workflow file's source text."""
    workflow = yaml.safe_load(text)
    if not isinstance(workflow, dict):
        return [f"{name}: not a workflow mapping"], False
    events = triggers(workflow)
    found = [f"{name}: forbidden privileged trigger '{event}'" for event in sorted(events & FORBIDDEN_TRIGGERS)]
    if not events:
        found.append(f"{name}: no trigger declared")
    automatic = bool(events - MANUAL_TRIGGERS)
    if not automatic:
        return found, False

    if "permissions" not in workflow:
        found.append(f"{name}: top-level permissions must be declared read-only")
    found += _permissions_violations(name, workflow.get("permissions"))
    for expression in EXPRESSION.findall(text):
        for match in SECRET_REFERENCE.finditer(expression):
            if match.group(1) not in ALLOWED_SECRETS:
                found.append(f"{name}: references '{match.group(0)}' in an automatically triggered workflow")
    jobs = workflow.get("jobs") or {}
    if not jobs:
        found.append(f"{name}: no jobs")
    for job_id, job in jobs.items():
        where = f"{name}:{job_id}"
        if not isinstance(job, dict):
            found.append(f"{where}: not a job mapping")
            continue
        found += _permissions_violations(where, job.get("permissions"))
        if "environment" in job:
            found.append(f"{where}: deployment environment is not allowed in an automatic workflow")
        timeout = job.get("timeout-minutes")
        if not isinstance(timeout, int) or not 1 <= timeout <= MAX_TIMEOUT_MINUTES:
            found.append(f"{where}: timeout-minutes must be 1..{MAX_TIMEOUT_MINUTES}")
        if "uses" in job:
            found.append(f"{where}: reusable workflow calls are outside this policy")
        for index, step in enumerate(job.get("steps") or []):
            label = step.get("name") or step.get("uses") or f"step {index + 1}"
            found += _step_violations(f"{where}:{label}", step)
    return found, True


def documented_checks(markdown: str) -> list[tuple[str, str, str]]:
    """Rows (check name, workflow file, job id) of the CI_BASELINE check table."""
    rows, inside = [], False
    for line in markdown.splitlines():
        if line.startswith("## "):
            inside = line.strip() == CHECK_TABLE_HEADING
            continue
        match = CHECK_ROW.match(line) if inside else None
        if match:
            rows.append((match["name"], match["file"], match["job"]))
    return rows


def check_repository(root: Path) -> tuple[list[str], list[str], list[str]]:
    """Return (violations, checked automatic workflows, manual-only workflows)."""
    directory = root / ".github" / "workflows"
    files = sorted(p for p in directory.iterdir() if p.suffix in (".yml", ".yaml"))
    violations, automatic, manual, jobs = [], [], [], {}
    if not files:
        violations.append(".github/workflows: no workflows found")
    for path in files:
        if path.is_symlink() or not path.is_file():
            violations.append(f"{path.name}: workflow must be a regular file")
            continue
        text = path.read_text(encoding="utf-8")
        found, is_automatic = workflow_violations(path.name, text)
        violations += found
        (automatic if is_automatic else manual).append(path.name)
        if is_automatic:
            for job_id, job in (yaml.safe_load(text).get("jobs") or {}).items():
                if isinstance(job, dict):
                    jobs[(path.name, job_id)] = job.get("name", job_id)

    baseline = root / "docs" / "CI_BASELINE.md"
    rows = documented_checks(baseline.read_text(encoding="utf-8")) if baseline.is_file() else []
    if not rows:
        violations.append("docs/CI_BASELINE.md: check table is missing or empty")
    listed = set()
    for name, file, job_id in rows:
        listed.add((file, job_id))
        actual = jobs.get((file, job_id))
        if actual is None:
            violations.append(f"docs/CI_BASELINE.md: '{name}' names missing job {file}:{job_id}")
        elif actual != name:
            violations.append(f"docs/CI_BASELINE.md: '{name}' differs from {file}:{job_id} check name '{actual}'")
    for (file, job_id), name in sorted(jobs.items()):
        if (file, job_id) not in listed:
            violations.append(f"{file}:{job_id}: check '{name}' is not documented in docs/CI_BASELINE.md")
    return violations, automatic, manual


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("--root", type=Path, default=Path(__file__).resolve().parents[1])
    args = parser.parse_args(argv)
    violations, automatic, manual = check_repository(args.root)
    for violation in violations:
        print(f"CI policy violation: {violation}", file=sys.stderr)
    if violations:
        return 1
    print(f"CI policy verified for {len(automatic)} automatic workflows: {', '.join(automatic)}")
    if manual:
        print(f"Manual-dispatch-only privileged workflows (outside untrusted execution): {', '.join(manual)}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
