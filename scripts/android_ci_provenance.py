#!/usr/bin/env python3
"""Record source-bound provenance for unsigned Android CI artifacts (#59).

The receipt binds each retained artifact's SHA-256 to the actual checkout commit
and tree, the wrapper integrity file and the workflow run identity. APKs must be
unsigned: a JAR (v1) signature entry or an APK Signing Block (v2+) fails the step,
so the untrusted pull-request lane can never publish a signed artifact. The receipt
is build provenance, not an installation, device or release result.
"""

from __future__ import annotations

import argparse
import hashlib
import json
import os
from pathlib import Path
import re
import subprocess
import sys
import zipfile

APK_SIGNING_BLOCK_MAGIC = b"APK Sig Block 42"
V1_SIGNATURE = re.compile(r"^META-INF/[^/]+\.(?:RSA|DSA|EC|SF)$", re.IGNORECASE)
RUN_FIELDS = ("GITHUB_REPOSITORY", "GITHUB_WORKFLOW_REF", "GITHUB_EVENT_NAME", "GITHUB_REF",
              "GITHUB_RUN_ID", "GITHUB_RUN_ATTEMPT", "GITHUB_JOB", "RUNNER_OS", "RUNNER_ARCH")
WRAPPER_FILES = ("gradle/wrapper/gradle-wrapper.jar", "gradle/wrapper/gradle-wrapper.properties",
                 "gradle/wrapper/wrapper.sha256")


class ProvenanceError(Exception):
    pass


def digest(path: Path) -> str:
    hasher = hashlib.sha256()
    with path.open("rb") as stream:
        for block in iter(lambda: stream.read(1 << 20), b""):
            hasher.update(block)
    return hasher.hexdigest()


def git(root: Path, *args: str) -> str:
    return subprocess.run(["git", "-C", str(root), *args], check=True, capture_output=True,
                          text=True).stdout.strip()


def require_unsigned_apk(path: Path) -> None:
    try:
        with zipfile.ZipFile(path) as archive:
            names = archive.namelist()
    except zipfile.BadZipFile:
        raise ProvenanceError(f"{path}: not a readable APK archive") from None
    if any(V1_SIGNATURE.match(name) for name in names):
        raise ProvenanceError(f"{path}: carries a JAR (v1) signature")
    if APK_SIGNING_BLOCK_MAGIC in path.read_bytes():
        raise ProvenanceError(f"{path}: carries an APK Signing Block")


def artifact_record(root: Path, relative: str) -> dict:
    path = root / relative
    if path.is_symlink() or not path.is_file():
        raise ProvenanceError(f"{relative}: artifact must be a regular file")
    unsigned = None
    if path.suffix == ".apk":
        require_unsigned_apk(path)
        unsigned = True
    record = {"path": relative, "bytes": path.stat().st_size, "sha256": digest(path)}
    if unsigned is not None:
        record["unsigned"] = unsigned
    return record


def build_receipt(root: Path, source_sha: str, artifacts: list[str], environ: dict) -> dict:
    head = git(root, "rev-parse", "HEAD")
    if head != source_sha:
        raise ProvenanceError(f"checkout {head} differs from the workflow source {source_sha}")
    if git(root, "status", "--porcelain", "--untracked-files=no"):
        raise ProvenanceError("tracked source changed during the build")
    if not artifacts:
        raise ProvenanceError("no artifacts named")
    wrapper = {}
    for relative in WRAPPER_FILES:
        path = root / relative
        if not path.is_file():
            raise ProvenanceError(f"{relative}: missing wrapper input")
        wrapper[relative] = digest(path)
    return {
        "schema": "pyai-android-ci-provenance/v1",
        "source": {"commit": head, "tree": git(root, "rev-parse", "HEAD^{tree}")},
        "run": {field.lower(): environ.get(field) for field in RUN_FIELDS},
        "wrapper": wrapper,
        "artifacts": [artifact_record(root, relative) for relative in artifacts],
        "limits": "Unsigned build provenance only; no installation, device, signing or release result.",
    }


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("--root", type=Path, default=Path.cwd())
    parser.add_argument("--source-sha", required=True)
    parser.add_argument("--artifact", action="append", default=[])
    parser.add_argument("--output", type=Path, required=True)
    args = parser.parse_args(argv)
    try:
        receipt = build_receipt(args.root, args.source_sha, args.artifact, dict(os.environ))
    except (ProvenanceError, subprocess.CalledProcessError) as error:
        print(f"Provenance failure: {error}", file=sys.stderr)
        return 1
    args.output.parent.mkdir(parents=True, exist_ok=True)
    args.output.write_text(json.dumps(receipt, indent=2, sort_keys=True) + "\n", encoding="utf-8")
    for artifact in receipt["artifacts"]:
        print(f"{artifact['sha256']}  {artifact['path']}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
