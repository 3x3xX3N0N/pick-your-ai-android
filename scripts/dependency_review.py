#!/usr/bin/env python3
"""Dependency, license, notice and advisory review for Android #69.

Offline and deterministic: reads Gradle lockfiles, build scripts, the wrapper properties,
the Python requirements, gradle/verification-metadata.xml, the reviewed register
(docs/security/dependency-register.toml) and the local advisory intake. See
docs/DEPENDENCY_REVIEW.md.

  check              every pin is reviewed, every review is still pinned, every advisory match
                     is triaged, notices and the packaged notices asset are current.
  notices [--write]  print (or write) the generated notices asset.
  release-inventory  bind one built artifact to the inventory and notices, and qualify it
                     against the release criteria. Writes a receipt even when blocked.
"""
from __future__ import annotations

import argparse
import datetime as dt
import hashlib
import json
import re
import subprocess
import sys
import tomllib
import xml.etree.ElementTree as ET
import zipfile
from dataclasses import dataclass, field
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
REGISTER = "docs/security/dependency-register.toml"
NOTICE_DIR = "docs/security/notices"
SCOPES = {"runtime", "build-plugin", "toolchain", "dev-tool", "native"}
FINDING_STATUSES = {"open", "fix-pending", "not-affected", "accepted-risk"}
RELEASABLE_STATUSES = {"not-affected", "accepted-risk"}
VERIFY_NS = {"v": "https://schema.gradle.org/dependency-verification"}
DATE_RE = re.compile(r"^\d{4}-\d{2}-\d{2}$")


class ReviewError(Exception):
    """The register or an input cannot be read; nothing can be qualified."""


@dataclass
class Result:
    errors: list[str] = field(default_factory=list)
    release_blockers: list[str] = field(default_factory=list)
    matches: list[dict] = field(default_factory=list)

    def fail(self, message: str, owner: str = "dependency-maintainer") -> None:
        self.errors.append(f"[{owner}] {message}")


def sha256(data: bytes) -> str:
    return hashlib.sha256(data).hexdigest()


def load_register(root: Path) -> dict:
    path = root / REGISTER
    try:
        return tomllib.loads(path.read_text(encoding="utf-8"))
    except (OSError, tomllib.TOMLDecodeError) as exc:
        raise ReviewError(f"cannot read {REGISTER}: {exc}") from exc


# --------------------------------------------------------------------------- discovery

def discover(root: Path, policy: dict) -> dict[tuple[str, str], str]:
    """Return {(coordinate, version): where} for every pin found in source."""
    found: dict[tuple[str, str], str] = {}
    shipped = set(policy["shipped_configurations"])
    for rel in policy["lockfiles"]:
        path = root / rel
        if not path.is_file():
            raise ReviewError(f"lockfile {rel} is missing")
        for line in path.read_text(encoding="utf-8").splitlines():
            if not line or line.startswith("#") or line.startswith("empty="):
                continue
            gav, _, configs = line.partition("=")
            if shipped & set(configs.split(",")):
                group, name, version = gav.split(":")
                found.setdefault((f"{group}:{name}", version), f"{rel} (shipped runtime)")
    for path in sorted(root.glob("*.gradle.kts")) + sorted(root.glob("*/build.gradle.kts")):
        rel = path.relative_to(root).as_posix()
        text = path.read_text(encoding="utf-8")
        for gav in re.findall(r'classpath\("([^"]+)"\)', text):
            group, name, version = gav.split(":")
            found.setdefault((f"{group}:{name}", version), f"{rel} (buildscript classpath)")
        for _, version in re.findall(r'kotlin\("([^"]+)"\)\s+version\s+"([^"]+)"', text):
            found.setdefault(("org.jetbrains.kotlin:kotlin-gradle-plugin", version), f"{rel} (plugins)")
        for plugin, version in re.findall(r'id\("([^"]+)"\)\s+version\s+"([^"]+)"', text):
            found.setdefault((f"gradle-plugin:{plugin}", version), f"{rel} (plugins)")
    wrapper = root / policy["wrapper_properties"]
    match = re.search(r"gradle-([0-9][^-/]*)-(?:bin|all)\.zip", wrapper.read_text(encoding="utf-8"))
    if not match:
        raise ReviewError(f"no distributionUrl version in {policy['wrapper_properties']}")
    found[("org.gradle:gradle-distribution", match.group(1))] = policy["wrapper_properties"]
    reqs = root / policy["python_requirements"]
    for line in reqs.read_text(encoding="utf-8").splitlines():
        line = line.split("#", 1)[0].strip()
        if line:
            name, sep, version = line.partition("==")
            if not sep:
                raise ReviewError(f"{policy['python_requirements']}: unpinned requirement {line!r}")
            found[(f"pypi:{name.strip()}", version.strip())] = policy["python_requirements"]
    return found


def verified_artifacts(root: Path, policy: dict) -> dict[tuple[str, str], dict[str, str]]:
    tree = ET.parse(root / policy["verification_metadata"])
    out: dict[tuple[str, str], dict[str, str]] = {}
    for comp in tree.getroot().iterfind("v:components/v:component", VERIFY_NS):
        key = (f"{comp.get('group')}:{comp.get('name')}", comp.get("version"))
        for art in comp.iterfind("v:artifact", VERIFY_NS):
            digest = art.find("v:sha256", VERIFY_NS)
            if digest is not None:
                out.setdefault(key, {})[art.get("name")] = digest.get("value")
    return out


# --------------------------------------------------------------------------- policy helpers

def license_terms(expression: str) -> list[str]:
    if not expression or re.search(r"\bOR\b|[()]", expression):
        return []  # choice or grouping needs an explicit exception
    return [term.strip() for term in expression.split(" AND ")]


def parse_date(value: object, label: str, result: Result) -> dt.date | None:
    if not isinstance(value, str) or not DATE_RE.match(value):
        result.fail(f"{label}: expected YYYY-MM-DD date, got {value!r}")
        return None
    return dt.date.fromisoformat(value)


def version_key(version: str) -> tuple[int, ...] | None:
    parts = version.split(".")
    return tuple(int(p) for p in parts) if all(p.isdigit() for p in parts) else None


def advisory_affects(advisory: dict, version: str) -> tuple[bool, str]:
    if version in advisory.get("versions", []):
        return True, "listed version"
    current = version_key(version)
    for rng in advisory.get("ranges", []):
        low, high = rng.get("introduced", "0"), rng.get("fixed")
        bounds = [version_key(low)] + ([version_key(high)] if high else [])
        if current is None or None in bounds:
            return True, "range not evaluable; treated as affected"
        if bounds[0] <= current and (not high or current < bounds[1]):
            return True, f"in range [{low}, {high or 'open'})"
    return False, ""


def notices_text(root: Path, register: dict) -> str:
    """Deterministic notices asset for shipped (runtime and native) components."""
    shipped = sorted(
        (c for c in register.get("component", []) if c.get("scope") in {"runtime", "native"}),
        key=lambda c: (c["coordinate"], c["version"]),
    )
    lines = [
        "Pick Your AI for Android - open-source notices",
        "",
        "Generated by scripts/dependency_review.py from docs/security/dependency-register.toml.",
        "Do not edit by hand.",
        "",
        "Components",
        "",
    ]
    for comp in shipped:
        lines.append(f"- {comp['coordinate']} {comp['version']}: {comp['license']}")
    seen: set[str] = set()
    for comp in shipped:
        for name in comp.get("notices", []):
            if name in seen:
                continue
            seen.add(name)
            users = [f"{c['coordinate']} {c['version']}" for c in shipped if name in c.get("notices", [])]
            body = (root / NOTICE_DIR / name).read_text(encoding="utf-8").rstrip("\n")
            lines += ["", "=" * 72, f"{name}", f"Applies to: {', '.join(users)}", "=" * 72, "", body]
    return "\n".join(lines) + "\n"


# --------------------------------------------------------------------------- check

def check(root: Path, today: dt.date) -> tuple[Result, dict]:
    register = load_register(root)
    result = Result()
    if register.get("schema") != 1:
        raise ReviewError(f"{REGISTER}: unsupported schema {register.get('schema')!r}")
    policy = register["policy"]
    owners = register.get("owners", {})
    allowed = {
        "runtime": set(policy["runtime_licenses"]), "native": set(policy["runtime_licenses"]),
        "build-plugin": set(policy["build_licenses"]), "toolchain": set(policy["build_licenses"]),
        "dev-tool": set(policy["build_licenses"]),
    }
    discovered = discover(root, policy)
    verified = verified_artifacts(root, policy)
    components = register.get("component", [])
    reviewed: dict[tuple[str, str], dict] = {}
    for comp in components:
        key = (comp.get("coordinate", ""), comp.get("version", ""))
        label = f"{key[0]}:{key[1]}"
        if key in reviewed:
            result.fail(f"{label}: duplicate register entry")
        reviewed[key] = comp
        if comp.get("scope") not in SCOPES:
            result.fail(f"{label}: unknown scope {comp.get('scope')!r}")
            continue
        if comp.get("owner") not in owners:
            result.fail(f"{label}: owner role {comp.get('owner')!r} is not declared under [owners]")
        if not comp.get("license_evidence"):
            result.fail(f"{label}: license_evidence is required")
        if "pin_source" in comp:
            pin_path = root / comp["pin_source"]
            if not pin_path.is_file() or comp.get("pin_text", "\0") not in pin_path.read_text(encoding="utf-8"):
                result.fail(f"{label}: pin {comp.get('pin_text')!r} no longer found in {comp['pin_source']}; "
                            "re-review the new version and update the register")
        elif key not in discovered:
            result.fail(f"{label}: reviewed but no longer pinned anywhere; remove the stale entry or restore the pin")
        for artifact in comp.get("artifacts", []):
            if artifact not in verified.get(key, {}):
                result.fail(f"{label}: artifact {artifact} has no SHA-256 in {policy['verification_metadata']}")
        terms = license_terms(comp.get("license", ""))
        if not terms or any(t not in allowed[comp["scope"]] for t in terms):
            exc = license_exception(register, key, comp.get("license", ""), today, result)
            if exc is None:
                result.fail(f"{label}: license {comp.get('license')!r} is not allowed for scope {comp['scope']} "
                            "and has no [[license_exception]]; replace the component or record a reviewed exception")
            elif not exc.get("reviewed_by"):
                result.release_blockers.append(f"{label}: license exception is not reviewed")
        if comp["scope"] in {"runtime", "native"}:
            if not comp.get("notices") and comp.get("artifacts") and not all(a.endswith(".pom") for a in comp["artifacts"]):
                result.fail(f"{label}: shipped component lists no notices")
            for name in comp.get("notices", []):
                if name not in register.get("notices", {}):
                    result.fail(f"{label}: notice {name} is not declared under [notices]")
    for key, where in sorted(discovered.items()):
        if key not in reviewed:
            result.fail(f"{key[0]}:{key[1]} from {where} is not in {REGISTER}; add a reviewed [[component]] "
                        "with license evidence and notices before merging")
    for name, meta in sorted(register.get("notices", {}).items()):
        path = root / NOTICE_DIR / name
        if not path.is_file():
            result.fail(f"notice {name}: file {NOTICE_DIR}/{name} is missing")
        elif sha256(path.read_bytes()) != meta.get("sha256"):
            result.fail(f"notice {name}: bytes do not match the reviewed sha256")
    for exc in register.get("license_exception", []):
        if (exc.get("coordinate"), exc.get("version")) not in reviewed:
            result.fail(f"license exception for {exc.get('coordinate')}:{exc.get('version')} is stale; remove it")
    check_advisories(root, policy, register, reviewed, today, result)
    if not result.errors:
        asset = root / policy["notices_asset"]
        expected = notices_text(root, register)
        if not asset.is_file() or asset.read_text(encoding="utf-8") != expected:
            result.fail(f"{policy['notices_asset']} is stale; run `python3 scripts/dependency_review.py notices --write`")
    return result, register


def license_exception(register: dict, key: tuple[str, str], license_expr: str, today: dt.date,
                      result: Result) -> dict | None:
    for exc in register.get("license_exception", []):
        if (exc.get("coordinate"), exc.get("version")) == key and exc.get("license") == license_expr:
            if not exc.get("rationale"):
                result.fail(f"{key[0]}:{key[1]}: license exception needs a rationale")
            expires = parse_date(exc.get("expires"), f"{key[0]}:{key[1]} license exception expires", result)
            if expires and expires < today:
                result.fail(f"{key[0]}:{key[1]}: license exception expired {expires}; re-review or replace")
            return exc
    return None


def check_advisories(root: Path, policy: dict, register: dict, reviewed: dict, today: dt.date,
                     result: Result) -> None:
    try:
        intake = json.loads((root / policy["advisories"]).read_text(encoding="utf-8"))
    except (OSError, json.JSONDecodeError) as exc:
        raise ReviewError(f"cannot read {policy['advisories']}: {exc}") from exc
    if intake.get("schema") != 1 or not isinstance(intake.get("advisories"), list):
        raise ReviewError(f"{policy['advisories']}: unsupported advisory intake")
    findings = {(f.get("advisory"), f.get("coordinate"), f.get("version")): f for f in register.get("finding", [])}
    matched: set[tuple] = set()
    ids = [a.get("id") for a in intake["advisories"]]
    if len(ids) != len(set(ids)) or not all(isinstance(i, str) and i for i in ids):
        raise ReviewError(f"{policy['advisories']}: advisory ids must be unique non-empty strings")
    for adv in intake["advisories"]:
        for coordinate, version in sorted(reviewed):
            if coordinate != adv.get("package"):
                continue
            hit, why = advisory_affects(adv, version)
            if not hit:
                continue
            key = (adv["id"], coordinate, version)
            matched.add(key)
            label = f"{adv['id']} affects {coordinate}:{version} ({why})"
            finding = findings.get(key)
            result.matches.append({"advisory": adv["id"], "coordinate": coordinate, "version": version,
                                   "reason": why, "disposition": finding})
            if finding is None:
                result.fail(f"{label}: untriaged; record a [[finding]] disposition (docs/SECURITY_RESPONSE.md)",
                            "security-response-coordinator")
                continue
            status, release = finding.get("status"), finding.get("release")
            if status not in FINDING_STATUSES or release not in {"block", "allow"}:
                result.fail(f"{label}: invalid status/release {status!r}/{release!r}", "security-response-coordinator")
                continue
            if not finding.get("rationale"):
                result.fail(f"{label}: disposition needs a rationale", "security-response-coordinator")
            expires = parse_date(finding.get("expires"), f"{label} expires", result)
            if expires and expires < today:
                result.fail(f"{label}: disposition expired {expires}; re-triage", "security-response-coordinator")
            if not finding.get("reviewed_by"):
                result.release_blockers.append(f"{label}: disposition is not independently reviewed")
            if status not in RELEASABLE_STATUSES or release != "allow":
                result.release_blockers.append(f"{label}: status {status}, release {release}")
    for key in sorted(set(findings) - matched, key=str):
        result.fail(f"finding {key[0]} for {key[1]}:{key[2]} matches no current advisory and pin; remove the stale disposition",
                    "security-response-coordinator")


# --------------------------------------------------------------------------- release inventory

def git_source(root: Path) -> dict:
    def git(*args: str) -> str | None:
        try:
            done = subprocess.run(["git", "-C", str(root), *args], capture_output=True, text=True, timeout=30,
                                  env={"GIT_NO_REPLACE_OBJECTS": "1", "PATH": "/usr/bin:/bin"})
        except (OSError, subprocess.TimeoutExpired):
            return None
        return done.stdout.strip() if done.returncode == 0 else None
    top = git("rev-parse", "--show-toplevel")
    if top is None or Path(top).resolve() != root.resolve():
        return {"commit": None, "tree": None, "clean": None}  # not its own checkout (e.g. nested in another)
    status = git("status", "--porcelain", "--untracked-files=normal")
    return {"commit": git("rev-parse", "HEAD"), "tree": git("rev-parse", "HEAD^{tree}"),
            "clean": None if status is None else status == ""}


def release_inventory(root: Path, artifact: Path, output: Path, today: dt.date) -> tuple[dict, bool]:
    result, register = check(root, today)
    policy = register["policy"]
    blockers = [f"check: {e}" for e in result.errors] + list(result.release_blockers)
    for role, meta in sorted(register.get("owners", {}).items()):
        if not meta.get("assignee"):
            blockers.append(f"owner role {role} has no accepted assignee")
    source = git_source(root)
    if not source["commit"] or source["clean"] is not True:
        blockers.append("source is not a clean committed checkout")
    try:
        data = artifact.read_bytes()
    except OSError as exc:
        raise ReviewError(f"cannot read artifact {artifact}: {exc.strerror}") from exc
    expected_notices = notices_text(root, register).encode("utf-8")
    asset_entry = "assets/" + Path(policy["notices_asset"]).name
    native: list[str] = []
    try:
        with zipfile.ZipFile(artifact) as apk:
            names = set(apk.namelist())
            if asset_entry not in names:
                blockers.append(f"artifact does not package {asset_entry}")
            elif apk.read(asset_entry) != expected_notices:
                blockers.append(f"artifact {asset_entry} differs from the register's notices")
            native = sorted(n for n in names if n.startswith("lib/") and n.endswith(".so"))
    except zipfile.BadZipFile:
        blockers.append("artifact is not a zip/APK")
    declared_native = {p for c in register.get("component", []) if c.get("scope") == "native"
                       for p in c.get("apk_paths", [])}
    blockers += [f"native library {n} is not a reviewed native component" for n in native if n not in declared_native]
    verified = verified_artifacts(root, policy)
    components = []
    for comp in sorted(register.get("component", []), key=lambda c: (c["scope"], c["coordinate"], c["version"])):
        key = (comp["coordinate"], comp["version"])
        components.append({
            "coordinate": comp["coordinate"], "version": comp["version"], "scope": comp["scope"],
            "license": comp["license"], "owner": comp["owner"], "notices": comp.get("notices", []),
            "artifacts": {a: verified.get(key, {}).get(a) for a in comp.get("artifacts", [])},
        })
    inputs = {rel: sha256((root / rel).read_bytes()) for rel in
              [REGISTER, policy["advisories"], policy["verification_metadata"], policy["wrapper_properties"],
               policy["python_requirements"], policy["notices_asset"], *policy["lockfiles"]]
              if (root / rel).is_file()}
    receipt = {
        "schema": 1,
        "kind": "android-release-inventory",
        "generated_on": today.isoformat(),
        "artifact": {"name": artifact.name, "bytes": len(data), "sha256": sha256(data),
                     "notices_entry": asset_entry, "native_libraries": native},
        "source": source,
        "inputs": inputs,
        "notices_sha256": sha256(expected_notices),
        "components": components,
        "advisory_matches": result.matches,
        "release_qualified": not blockers,
        "blocking_reasons": blockers,
        "limitations": [
            "Offline: advisories come only from the local intake; an empty intake proves nothing.",
            "Signing, upload, distribution and installed verification are separate evidence.",
            "License values are a maintainer prototype review, not legal acceptance.",
        ],
    }
    output.mkdir(parents=True, exist_ok=True)
    targets = {"release-inventory.json": json.dumps(receipt, indent=2, sort_keys=True) + "\n",
               "NOTICES.txt": expected_notices.decode("utf-8")}
    for name in targets:
        target = output / name
        if target.exists() or target.is_symlink():
            raise ReviewError(f"refusing to overwrite existing {target}")
    for name, text in targets.items():
        (output / name).write_text(text, encoding="utf-8")
    return receipt, not blockers


# --------------------------------------------------------------------------- cli

def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--root", type=Path, default=ROOT)
    parser.add_argument("--today", type=dt.date.fromisoformat, default=dt.datetime.now(dt.timezone.utc).date())
    sub = parser.add_subparsers(dest="command", required=True)
    sub.add_parser("check")
    notices = sub.add_parser("notices")
    notices.add_argument("--write", action="store_true")
    release = sub.add_parser("release-inventory")
    release.add_argument("--artifact", type=Path, required=True)
    release.add_argument("--output", type=Path, default=None)
    args = parser.parse_args(argv)
    root = args.root.resolve()
    try:
        if args.command == "check":
            result, _ = check(root, args.today)
            for line in result.errors:
                print(f"FAIL {line}")
            for line in result.release_blockers:
                print(f"RELEASE-BLOCKER {line}")
            print("dependency review: " + ("FAILED" if result.errors else "ok"))
            return 1 if result.errors else 0
        if args.command == "notices":
            register = load_register(root)
            text = notices_text(root, register)
            if args.write:
                target = root / register["policy"]["notices_asset"]
                target.parent.mkdir(parents=True, exist_ok=True)
                target.write_text(text, encoding="utf-8")
            else:
                sys.stdout.write(text)
            return 0
        output = args.output or root / "build/release-inventory"
        receipt, ok = release_inventory(root, args.artifact, output, args.today)
        for reason in receipt["blocking_reasons"]:
            print(f"BLOCKED {reason}")
        print(f"release inventory {output / 'release-inventory.json'}: "
              + ("release_qualified" if ok else "NOT release qualified"))
        return 0 if ok else 1
    except ReviewError as exc:
        print(f"ERROR {exc}", file=sys.stderr)
        return 2


if __name__ == "__main__":
    sys.exit(main())
