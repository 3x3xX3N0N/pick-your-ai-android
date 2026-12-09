#!/usr/bin/env python3
"""Keep the Android #42 account branch absent until #25 selects accounts.

Accepted Android #25 (docs/delivery/android/work-packages/01.05.md) defers account
creation, sign-in and external signup redirects. Google Play's account-deletion
policy (P2) applies as soon as any signup path exists, including an optional one or a
link to external signup. This offline check fails when a shipped Android module gains
an account surface, so the #42 lifecycle (registration, recovery, revocation, in-app
and web deletion, retention disclosure) is decided before such a path can merge.

It reads local files only: manifests, Gradle build and lock files, Kotlin/Java main
sources and main resources of each module in MODULES. It is a source guard, not proof
of installed behavior; the merged-manifest check lives in the :app Robolectric suite.
"""

from __future__ import annotations

import argparse
from pathlib import Path
import re
import sys
import xml.etree.ElementTree as ET

ROOT = Path(__file__).resolve().parents[1]
MODULES = ("app", "data", "preview", "core")
ANDROID_NS = "{http://schemas.android.com/apk/res/android}"
MAX_FILE_BYTES = 2 * 1024 * 1024

ACCOUNT_PERMISSIONS = frozenset({
    "android.permission.GET_ACCOUNTS",
    "android.permission.GET_ACCOUNTS_PRIVILEGED",
    "android.permission.MANAGE_ACCOUNTS",
    "android.permission.AUTHENTICATE_ACCOUNTS",
    "android.permission.USE_CREDENTIALS",
    "android.permission.READ_PROFILE",
    "android.permission.WRITE_PROFILE",
    "android.permission.CREDENTIAL_MANAGER_SET_ORIGIN",
    "android.permission.CREDENTIAL_MANAGER_SET_ALLOWED_PROVIDERS",
    "android.permission.CREDENTIAL_MANAGER_QUERY_CANDIDATE_CREDENTIALS",
})
ACCOUNT_ACTIONS = frozenset({
    "android.accounts.AccountAuthenticator",
    "android.content.SyncAdapter",
    "android.service.credentials.CredentialProviderService",
})
# Group prefixes of identity/sign-in libraries (Gradle coordinates "group:name").
IDENTITY_ARTIFACTS = (
    "androidx.credentials:",
    "com.google.android.gms:play-services-auth",
    "com.google.android.libraries.identity.googleid:",
    "com.google.firebase:firebase-auth",
    "com.firebaseui:firebase-ui-auth",
    "net.openid:appauth",
    "com.auth0.android:",
    "com.facebook.android:facebook-login",
    "com.microsoft.identity",
    "com.okta.",
    "com.amplifyframework:aws-auth",
    "io.github.jan-tennert.supabase:auth-kt",
    "io.github.jan-tennert.supabase:gotrue-kt",
)
IDENTITY_IMPORTS = re.compile(
    r"^[ \t]*import[ \t]+(android\.accounts\.|android\.credentials\.|androidx\.credentials\."
    r"|com\.google\.android\.gms\.auth\.|com\.google\.android\.libraries\.identity\."
    r"|com\.google\.firebase\.auth\.|net\.openid\.appauth\.|com\.auth0\.)",
    re.MULTILINE,
)
ACCOUNT_URL = re.compile(
    r"https?://[^\s\"'<>]*?/(?:sign-?up|sign-?in|log-?in|register|registration"
    r"|accounts?|auth|oauth2?)(?=[/?#\"'<>\s]|$)",
    re.IGNORECASE,
)
SIGNUP_WORDING = re.compile(
    r"\b(?:sign[ -]?(?:up|in|out)|log[ -]?(?:in|out)|create (?:an |your )?account"
    r"|register (?:an |your )?account|delete (?:your |my |the )?account"
    r"|forgot (?:your )?password|password reset)\b",
    re.IGNORECASE,
)
# (module, string name) pairs reviewed under #42: they disclose the absence of an app
# account or a third party's own sign-in, and offer no app signup. Adding one is a
# reviewed #42 change; a link that leads to *app* signup is never exempt (Play P2).
REVIEWED_DISCLOSURE_STRINGS = {
    ("preview", "help_external_disclosure"):
        "GitHub's own sign-in for a user-submitted public report; no app account",
    ("preview", "privacy_browser"):
        "GitHub controls its own sign-in in the user's browser; no app account",
}


def read_text(path: Path) -> str:
    if path.stat().st_size > MAX_FILE_BYTES:
        raise ValueError(f"{path}: larger than {MAX_FILE_BYTES} bytes")
    return path.read_text(encoding="utf-8")


def manifest_findings(path: Path, label: str) -> list[str]:
    findings = []
    root = ET.fromstring(read_text(path))
    for element in root.iter():
        name = element.get(f"{ANDROID_NS}name", "")
        tag = element.tag
        if tag in ("uses-permission", "uses-permission-sdk-23") and name in ACCOUNT_PERMISSIONS:
            findings.append(f"{label}: requests account permission {name}")
        elif tag == "action" and name in ACCOUNT_ACTIONS:
            findings.append(f"{label}: declares account component action {name}")
        elif tag == "meta-data" and name in ACCOUNT_ACTIONS:
            findings.append(f"{label}: declares account component metadata {name}")
    return findings


def dependency_findings(text: str, label: str) -> list[str]:
    findings = []
    for line_number, line in enumerate(text.splitlines(), 1):
        stripped = line.split("//", 1)[0] if label.endswith(".kts") else line
        for artifact in IDENTITY_ARTIFACTS:
            if artifact in stripped:
                findings.append(f"{label}:{line_number}: identity dependency {artifact.rstrip(':.')}")
    return findings


def source_findings(text: str, label: str) -> list[str]:
    findings = []
    for match in IDENTITY_IMPORTS.finditer(text):
        line_number = text.count("\n", 0, match.start()) + 1
        findings.append(f"{label}:{line_number}: identity API import {match.group(1).rstrip('.')}")
    findings.extend(url_findings(text, label))
    return findings


def url_findings(text: str, label: str) -> list[str]:
    return [
        f"{label}:{text.count(chr(10), 0, match.start()) + 1}: account/signup URL {match.group(0)}"
        for match in ACCOUNT_URL.finditer(text)
    ]


def resource_findings(path: Path, label: str, module: str) -> list[str]:
    text = read_text(path)
    findings = url_findings(text, label)
    if path.parent.name.startswith("values"):
        root = ET.fromstring(text)
        for element in root.iter():
            if element.tag not in ("string", "item"):
                continue
            value = "".join(element.itertext())
            name = element.get("name", "")
            if SIGNUP_WORDING.search(value) and (module, name) not in REVIEWED_DISCLOSURE_STRINGS:
                findings.append(f"{label}: string {name or '<item>'} offers account wording: {value.strip()!r}")
    return findings


def scan(root: Path) -> list[str]:
    findings: list[str] = []
    for module in MODULES:
        base = root / module
        if not base.is_dir():
            continue
        for name in ("build.gradle.kts", "gradle.lockfile"):
            path = base / name
            if path.is_file():
                findings += dependency_findings(read_text(path), f"{module}/{name}")
        main = base / "src" / "main"
        if not main.is_dir():
            continue
        for path in sorted(main.rglob("*")):
            if not path.is_file() or path.is_symlink():
                continue
            label = path.relative_to(root).as_posix()
            if path.name == "AndroidManifest.xml":
                findings += manifest_findings(path, label)
                findings += url_findings(read_text(path), label)
            elif path.suffix in (".kt", ".java"):
                findings += source_findings(read_text(path), label)
            elif path.suffix == ".xml" and "res" in path.relative_to(main).parts[:1]:
                findings += resource_findings(path, label, module)
    return findings


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("--root", type=Path, default=ROOT, help="repository root to scan")
    arguments = parser.parse_args(argv)
    try:
        findings = scan(arguments.root.resolve())
    except (OSError, UnicodeDecodeError, ValueError, ET.ParseError) as error:
        print(f"account surface check could not read input: {error}", file=sys.stderr)
        return 2
    if findings:
        print("Account surface found; accounts are deferred by Android #25. Decide the #42 "
              "lifecycle before adding any signup path (docs/delivery/android/work-packages/14.03.md):")
        for finding in findings:
            print(f"  {finding}")
        return 1
    print("No account, sign-in or signup surface in " + ", ".join(MODULES) + ".")
    return 0


if __name__ == "__main__":
    sys.exit(main())
