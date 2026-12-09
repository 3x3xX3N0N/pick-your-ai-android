"""Android #69 dependency, license, notice and advisory review: seeded synthetic scenarios.

Every scenario runs on a temporary copy of the review inputs. No network, no Gradle.
Seeded coordinates and advisory ids are synthetic (org.synthetic:*, SYNTHETIC-*).
"""
import contextlib
import datetime as dt
import hashlib
import importlib.util
import io
import json
import os
from pathlib import Path
import shutil
import subprocess
import sys
import tempfile
import unittest
import zipfile

ROOT = Path(__file__).resolve().parents[1]
SPEC = importlib.util.spec_from_file_location("dependency_review", ROOT / "scripts/dependency_review.py")
review = importlib.util.module_from_spec(SPEC)
sys.modules[SPEC.name] = review
SPEC.loader.exec_module(review)

TODAY = dt.date(2026, 12, 8)
INPUTS = [
    "docs/security/dependency-register.toml", "docs/security/advisories.json", "docs/security/notices",
    "core/gradle.lockfile", "data/gradle.lockfile", "app/gradle.lockfile", "preview/gradle.lockfile",
    "build.gradle.kts", "app/build.gradle.kts", "gradle/wrapper/gradle-wrapper.properties",
    "gradle/verification-metadata.xml", "requirements-contracts.txt", "scripts/check_secrets.py",
    "app/src/main/assets/open_source_notices.txt",
]
SEEDED_ADVISORY = {
    "id": "SYNTHETIC-2026-0001", "package": "org.yaml:snakeyaml",
    "ranges": [{"introduced": "2.0", "fixed": "2.6"}], "summary": "Synthetic seeded advisory for the exercise.",
}
FINDING = """
[[finding]]
advisory = "SYNTHETIC-2026-0001"
coordinate = "org.yaml:snakeyaml"
version = "2.5"
status = "{status}"
release = "{release}"
rationale = "Synthetic exercise: parser reachable from frozen contract import."
reviewed_by = "{reviewer}"
reviewed_on = "2026-12-08"
expires = "{expires}"
"""
GIT_ENV = {**os.environ, "GIT_CONFIG_GLOBAL": os.devnull, "GIT_CONFIG_NOSYSTEM": "1"}


class Workspace:
    def __init__(self, root: Path):
        self.root = root
        for rel in INPUTS:
            src, dst = ROOT / rel, root / rel
            dst.parent.mkdir(parents=True, exist_ok=True)
            (shutil.copytree if src.is_dir() else shutil.copy2)(src, dst)

    def path(self, rel):
        return self.root / rel

    def edit(self, rel, old, new):
        text = self.path(rel).read_text(encoding="utf-8")
        assert old in text, (rel, old)
        self.path(rel).write_text(text.replace(old, new, 1), encoding="utf-8")

    def append(self, rel, text):
        with self.path(rel).open("a", encoding="utf-8") as handle:
            handle.write(text)

    def advisories(self, *items):
        data = json.loads(self.path("docs/security/advisories.json").read_text(encoding="utf-8"))
        data["advisories"] = list(items)
        self.path("docs/security/advisories.json").write_text(json.dumps(data), encoding="utf-8")

    def regenerate_notices(self):
        with contextlib.redirect_stdout(io.StringIO()):
            self.assertless_main(["notices", "--write"])

    def assertless_main(self, args):
        return review.main(["--root", str(self.root), "--today", TODAY.isoformat(), *args])

    def check(self):
        result, _ = review.check(self.root, TODAY)
        return result

    def git(self, *args):
        subprocess.run(["git", "-c", "user.name=t", "-c", "user.email=t@example.invalid", *args],
                       cwd=self.root, env=GIT_ENV, check=True, capture_output=True)

    def commit_all(self):
        if not (self.root / ".git").exists():
            self.git("init", "-q")
        self.git("add", "-A")
        self.git("commit", "-q", "-m", "fixture")

    def assign_owners(self):
        for role in ("dependency-maintainer", "security-response-coordinator", "release-operator"):
            self.edit("docs/security/dependency-register.toml",
                      f'[owners.{role}]\nassignee = ""', f'[owners.{role}]\nassignee = "synthetic-{role}"')

    def apk(self, *, notices=True, extra=()):
        path = self.root / "out/app-debug.apk"
        path.parent.mkdir(exist_ok=True)
        with zipfile.ZipFile(path, "w") as apk:
            apk.writestr("classes.dex", b"synthetic")
            if notices:
                apk.writestr("assets/open_source_notices.txt",
                             self.path("app/src/main/assets/open_source_notices.txt").read_bytes())
            for name in extra:
                apk.writestr(name, b"\x7fELF")
        return path


class DependencyReviewTest(unittest.TestCase):
    def setUp(self):
        self._tmp = tempfile.TemporaryDirectory()
        self.ws = Workspace(Path(self._tmp.name))

    def tearDown(self):
        self._tmp.cleanup()

    def assertFailsWith(self, fragment, owner="dependency-maintainer"):
        errors = self.ws.check().errors
        self.assertTrue(any(fragment in e and e.startswith(f"[{owner}]") for e in errors), errors)

    # -- the repository itself ---------------------------------------------------------------
    def test_repository_register_covers_every_pin_and_notices_asset_is_current(self):
        result, register = review.check(ROOT, TODAY)
        self.assertEqual([], result.errors)
        self.assertEqual([], result.matches)
        runtime = {c["coordinate"] for c in register["component"] if c["scope"] == "runtime"}
        self.assertIn("org.yaml:snakeyaml", runtime)
        self.assertNotIn("junit:junit", runtime)

    def test_copied_workspace_baseline_passes(self):
        self.assertEqual([], self.ws.check().errors)

    # -- seeded dependency drift -------------------------------------------------------------
    def test_seeded_unreviewed_runtime_dependency_is_detected_and_removal_clears_it(self):
        original = self.ws.path("app/gradle.lockfile").read_text(encoding="utf-8")
        self.ws.append("app/gradle.lockfile", "org.synthetic:seeded-lib:1.0.0=debugRuntimeClasspath\n")
        self.assertFailsWith("org.synthetic:seeded-lib:1.0.0 from app/gradle.lockfile (shipped runtime) is not in")
        self.ws.path("app/gradle.lockfile").write_text(original, encoding="utf-8")
        self.assertEqual([], self.ws.check().errors)

    def test_test_only_dependency_is_outside_the_shipped_review(self):
        self.ws.append("app/gradle.lockfile", "org.synthetic:test-only:1.0.0=debugUnitTestRuntimeClasspath\n")
        self.assertEqual([], self.ws.check().errors)

    def test_version_bump_without_review_reports_new_pin_and_stale_entry(self):
        for rel in ("core", "data", "app", "preview"):
            text = self.ws.path(f"{rel}/gradle.lockfile").read_text(encoding="utf-8")
            self.ws.path(f"{rel}/gradle.lockfile").write_text(
                text.replace("org.yaml:snakeyaml:2.5=", "org.yaml:snakeyaml:2.6="), encoding="utf-8")
        self.assertFailsWith("org.yaml:snakeyaml:2.6 from")
        self.assertFailsWith("org.yaml:snakeyaml:2.5: reviewed but no longer pinned")

    def test_new_build_plugin_and_python_tool_require_review(self):
        self.ws.edit("build.gradle.kts", 'kotlin("jvm") version "2.1.20" apply false',
                     'kotlin("jvm") version "2.1.20" apply false\n    id("org.synthetic.plugin") version "0.1"')
        self.ws.append("requirements-contracts.txt", "synthetic-tool==1.0\n")
        self.assertFailsWith("gradle-plugin:org.synthetic.plugin:0.1 from build.gradle.kts (plugins)")
        self.assertFailsWith("pypi:synthetic-tool:1.0 from requirements-contracts.txt")

    def test_unpinned_python_requirement_is_an_input_error(self):
        self.ws.append("requirements-contracts.txt", "synthetic-tool>=1.0\n")
        with contextlib.redirect_stderr(io.StringIO()) as err:
            self.assertEqual(2, self.ws.assertless_main(["check"]))
        self.assertIn("unpinned requirement", err.getvalue())

    def test_manual_pin_drift_is_detected(self):
        self.ws.edit("scripts/check_secrets.py", 'VERSION = "8.30.1"', 'VERSION = "8.31.0"')
        self.assertFailsWith("github:gitleaks/gitleaks:8.30.1: pin 'VERSION = \"8.30.1\"' no longer found")

    def test_artifact_without_verified_checksum_is_rejected(self):
        self.ws.edit("docs/security/dependency-register.toml",
                     'artifacts = ["snakeyaml-2.5.jar"]', 'artifacts = ["snakeyaml-2.5-unverified.jar"]')
        self.assertFailsWith("artifact snakeyaml-2.5-unverified.jar has no SHA-256")

    # -- licenses and notices ----------------------------------------------------------------
    def test_disallowed_license_needs_exception_and_review_before_release(self):
        reg = "docs/security/dependency-register.toml"
        self.ws.edit(reg, 'license = "Apache-2.0"\nlicense_evidence = "snakeyaml-2.5.pom',
                     'license = "GPL-3.0-only"\nlicense_evidence = "snakeyaml-2.5.pom')
        self.ws.regenerate_notices()
        self.assertFailsWith("license 'GPL-3.0-only' is not allowed for scope runtime")
        self.ws.append(reg, '\n[[license_exception]]\ncoordinate = "org.yaml:snakeyaml"\nversion = "2.5"\n'
                            'license = "GPL-3.0-only"\nrationale = "Synthetic exercise."\nreviewed_by = ""\n'
                            'reviewed_on = "2026-12-08"\nexpires = "2027-01-31"\n')
        result = self.ws.check()
        self.assertEqual([], result.errors)
        self.assertIn("org.yaml:snakeyaml:2.5: license exception is not reviewed", result.release_blockers)
        self.ws.edit(reg, 'expires = "2027-01-31"', 'expires = "2026-12-01"')
        self.assertFailsWith("license exception expired 2026-12-01")

    def test_license_choice_expression_is_not_silently_accepted(self):
        self.ws.edit("docs/security/dependency-register.toml", 'license = "MIT"\nlicense_evidence = "ancestor',
                     'license = "MIT OR GPL-2.0-only"\nlicense_evidence = "ancestor')
        self.ws.regenerate_notices()
        self.assertFailsWith("license 'MIT OR GPL-2.0-only' is not allowed")

    def test_tampered_notice_and_stale_asset_are_detected(self):
        self.ws.append("docs/security/notices/slf4j-api-2.0.16.LICENSE", "tampered\n")
        self.assertFailsWith("notice slf4j-api-2.0.16.LICENSE: bytes do not match")
        self.ws.edit("docs/security/notices/slf4j-api-2.0.16.LICENSE", "tampered\n", "")
        self.ws.append("app/src/main/assets/open_source_notices.txt", "hand edit\n")
        self.assertFailsWith("open_source_notices.txt is stale")

    def test_notices_cover_every_shipped_component_once(self):
        text = self.ws.path("app/src/main/assets/open_source_notices.txt").read_text(encoding="utf-8")
        self.assertIn("- org.slf4j:slf4j-api 2.0.16: MIT", text)
        self.assertIn("Copyright (c) 2004-2022 QOS.ch", text)
        self.assertIn("Schubfach", text)
        self.assertEqual(1, text.count("\nApache-2.0.txt\n"))
        self.assertNotIn("kotlin-gradle-plugin", text)
        self.assertNotIn("\r", text)

    # -- advisory detection, triage and removal ----------------------------------------------
    def test_seeded_advisory_detection_triage_and_remediation(self):
        reg = "docs/security/dependency-register.toml"
        self.ws.advisories(SEEDED_ADVISORY)
        self.assertFailsWith("SYNTHETIC-2026-0001 affects org.yaml:snakeyaml:2.5 (in range [2.0, 2.6)): untriaged",
                             owner="security-response-coordinator")
        # Triage: recorded, blocks release, CI passes.
        self.ws.append(reg, FINDING.format(status="fix-pending", release="block", reviewer="", expires="2027-01-31"))
        result = self.ws.check()
        self.assertEqual([], result.errors)
        self.assertEqual("fix-pending", result.matches[0]["disposition"]["status"])
        self.assertTrue(any("status fix-pending, release block" in b for b in result.release_blockers))
        self.assertTrue(any("not independently reviewed" in b for b in result.release_blockers))
        # Remediation: bump to the fixed version (already checksum-verified) and re-review.
        for rel in ("core", "data", "app", "preview"):
            text = self.ws.path(f"{rel}/gradle.lockfile").read_text(encoding="utf-8")
            self.ws.path(f"{rel}/gradle.lockfile").write_text(
                text.replace("org.yaml:snakeyaml:2.5=", "org.yaml:snakeyaml:2.6="), encoding="utf-8")
        self.ws.edit(reg, 'version = "2.5"\nscope = "runtime"', 'version = "2.6"\nscope = "runtime"')
        self.ws.edit(reg, '"snakeyaml-2.5.pom <licenses>"', '"snakeyaml-2.6.pom <licenses>"')
        self.ws.edit(reg, 'artifacts = ["snakeyaml-2.5.jar"]', 'artifacts = ["snakeyaml-2.6.jar"]')
        self.ws.regenerate_notices()
        self.assertFailsWith("finding SYNTHETIC-2026-0001 for org.yaml:snakeyaml:2.5 matches no current advisory",
                             owner="security-response-coordinator")
        text = self.ws.path(reg).read_text(encoding="utf-8")
        self.ws.path(reg).write_text(text[: text.index("\n[[finding]]")] + "\n", encoding="utf-8")
        result = self.ws.check()
        self.assertEqual([], result.errors)
        self.assertEqual([], result.matches)
        self.assertEqual([], result.release_blockers)

    def test_reviewed_not_affected_disposition_releases_and_expiry_forces_retriage(self):
        reg = "docs/security/dependency-register.toml"
        self.ws.advisories(SEEDED_ADVISORY)
        self.ws.append(reg, FINDING.format(status="not-affected", release="allow",
                                           reviewer="synthetic-reviewer", expires="2027-01-31"))
        result = self.ws.check()
        self.assertEqual(([], []), (result.errors, result.release_blockers))
        self.ws.edit(reg, 'expires = "2027-01-31"', 'expires = "2026-12-07"')
        self.assertFailsWith("disposition expired 2026-12-07", owner="security-response-coordinator")

    def test_unevaluable_and_listed_versions_fail_closed(self):
        self.ws.advisories({"id": "SYNTHETIC-2026-0002", "package": "org.slf4j:slf4j-api",
                            "ranges": [{"introduced": "2.0.0-alpha1", "fixed": "2.0.17"}]},
                           {"id": "SYNTHETIC-2026-0003", "package": "com.ethlo.time:itu", "versions": ["1.10.3"]},
                           {"id": "SYNTHETIC-2026-0004", "package": "org.yaml:snakeyaml",
                            "ranges": [{"introduced": "1.0", "fixed": "2.0"}]})
        self.assertFailsWith("SYNTHETIC-2026-0002 affects org.slf4j:slf4j-api:2.0.16 (range not evaluable",
                             owner="security-response-coordinator")
        self.assertFailsWith("SYNTHETIC-2026-0003 affects com.ethlo.time:itu:1.10.3 (listed version)",
                             owner="security-response-coordinator")
        self.assertFalse(any("SYNTHETIC-2026-0004" in e for e in self.ws.check().errors))

    def test_duplicate_advisory_ids_are_an_input_error(self):
        self.ws.advisories(SEEDED_ADVISORY, SEEDED_ADVISORY)
        with self.assertRaises(review.ReviewError):
            self.ws.check()

    # -- release inventory -------------------------------------------------------------------
    def run_release(self, apk, output="out/inventory"):
        with contextlib.redirect_stdout(io.StringIO()) as out:
            code = self.ws.assertless_main(["release-inventory", "--artifact", str(apk),
                                            "--output", str(self.ws.root / output)])
        receipt = json.loads((self.ws.root / output / "release-inventory.json").read_text(encoding="utf-8"))
        return code, receipt, out.getvalue()

    def test_release_inventory_binds_artifact_to_inventory_and_notices(self):
        self.ws.assign_owners()
        apk = self.ws.apk()
        self.ws.commit_all()
        code, receipt, _ = self.run_release(apk)
        self.assertEqual(0, code, receipt["blocking_reasons"])
        self.assertTrue(receipt["release_qualified"])
        self.assertEqual(hashlib.sha256(apk.read_bytes()).hexdigest(), receipt["artifact"]["sha256"])
        notices = (self.ws.root / "out/inventory/NOTICES.txt").read_bytes()
        self.assertEqual(hashlib.sha256(notices).hexdigest(), receipt["notices_sha256"])
        snake = next(c for c in receipt["components"] if c["coordinate"] == "org.yaml:snakeyaml")
        self.assertEqual("e6682acf1ace77508ef13649cbf4f8d09d2cf5457bdb61d25ffb6ac0233d78dd",
                         snake["artifacts"]["snakeyaml-2.5.jar"])
        self.assertIn("app/gradle.lockfile", receipt["inputs"])
        self.assertTrue(receipt["source"]["clean"])

    def test_release_is_blocked_with_explicit_reasons(self):
        apk = self.ws.apk(notices=False, extra=["lib/arm64-v8a/libsynthetic.so"])
        self.ws.advisories(SEEDED_ADVISORY)
        self.ws.append("docs/security/dependency-register.toml",
                       FINDING.format(status="accepted-risk", release="allow", reviewer="", expires="2027-01-31"))
        code, receipt, out = self.run_release(apk)
        self.assertEqual(1, code)
        self.assertFalse(receipt["release_qualified"])
        reasons = "\n".join(receipt["blocking_reasons"])
        for fragment in ("owner role dependency-maintainer has no accepted assignee",
                         "source is not a clean committed checkout",
                         "artifact does not package assets/open_source_notices.txt",
                         "native library lib/arm64-v8a/libsynthetic.so is not a reviewed native component",
                         "SYNTHETIC-2026-0001 affects org.yaml:snakeyaml:2.5 (in range [2.0, 2.6)): "
                         "disposition is not independently reviewed"):
            self.assertIn(fragment, reasons)
        self.assertIn("NOT release qualified", out)
        self.assertEqual("accepted-risk", receipt["advisory_matches"][0]["disposition"]["status"])

    def test_missing_artifact_is_an_input_error_without_a_receipt(self):
        with contextlib.redirect_stderr(io.StringIO()) as err:
            code = self.ws.assertless_main(["release-inventory", "--artifact", str(self.ws.root / "absent.apk"),
                                            "--output", str(self.ws.root / "out/inventory")])
        self.assertEqual(2, code)
        self.assertIn("cannot read artifact", err.getvalue())
        self.assertFalse((self.ws.root / "out/inventory/release-inventory.json").exists())

    def test_source_inside_another_checkout_is_not_treated_as_committed(self):
        self.ws.commit_all()
        nested = self.ws.root / "nested"
        nested.mkdir()
        self.assertEqual({"commit": None, "tree": None, "clean": None}, review.git_source(nested))
        self.assertTrue(review.git_source(self.ws.root)["clean"])

    def test_release_inventory_refuses_to_overwrite_an_earlier_receipt(self):
        apk = self.ws.apk()
        self.run_release(apk)
        with contextlib.redirect_stderr(io.StringIO()), contextlib.redirect_stdout(io.StringIO()):
            code = self.ws.assertless_main(["release-inventory", "--artifact", str(apk),
                                            "--output", str(self.ws.root / "out/inventory")])
        self.assertEqual(2, code)


if __name__ == "__main__":
    unittest.main()
