"""Source-bound, unsigned-only artifact provenance for the product lane (#59).

Uses a throwaway local Git repository and tiny synthetic ZIP stand-ins for APKs.
No real APK, key, signing tool or hosted run is involved.
"""

import contextlib
import hashlib
import importlib.util
import io
import json
from pathlib import Path
import subprocess
import tempfile
import unittest
import zipfile

ROOT = Path(__file__).resolve().parents[2]
SPEC = importlib.util.spec_from_file_location("android_ci_provenance", ROOT / "scripts/android_ci_provenance.py")
provenance = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(provenance)

APK = "app/build/outputs/apk/debug/app-debug-unsigned.apk"


def git(root, *args):
    return subprocess.run(["git", "-C", str(root), *args], check=True, capture_output=True,
                          text=True).stdout.strip()


class ProvenanceTest(unittest.TestCase):
    def setUp(self):
        temporary = tempfile.TemporaryDirectory()
        self.addCleanup(temporary.cleanup)
        self.root = Path(temporary.name)
        git(self.root, "init", "-q")
        wrapper = self.root / "gradle/wrapper"
        wrapper.mkdir(parents=True)
        for name in ("gradle-wrapper.jar", "gradle-wrapper.properties", "wrapper.sha256"):
            (wrapper / name).write_text(f"synthetic {name}\n")
        (self.root / ".gitignore").write_text("build/\napp/build/\n")
        git(self.root, "add", ".")
        git(self.root, "-c", "user.name=synthetic", "-c", "user.email=synthetic@example.invalid",
            "-c", "commit.gpgsign=false", "commit", "-q", "-m", "synthetic")
        self.head = git(self.root, "rev-parse", "HEAD")
        self.apk = self.root / APK
        self.apk.parent.mkdir(parents=True)
        self.write_apk({"AndroidManifest.xml": b"synthetic", "classes.dex": b"dex"})

    def write_apk(self, entries, trailer=b""):
        with zipfile.ZipFile(self.apk, "w") as archive:
            for name, data in entries.items():
                archive.writestr(name, data)
        if trailer:
            self.apk.write_bytes(trailer + self.apk.read_bytes())

    def run_cli(self, *argv):
        output = io.StringIO()
        with contextlib.redirect_stdout(output), contextlib.redirect_stderr(output):
            status = provenance.main(["--root", str(self.root), *argv])
        return status, output.getvalue()

    def test_receipt_binds_unsigned_apk_digest_to_source_tree_wrapper_and_run(self):
        out = self.root / "build/ci/provenance.json"
        environ = {"GITHUB_RUN_ID": "1", "GITHUB_EVENT_NAME": "pull_request"}
        receipt = provenance.build_receipt(self.root, self.head, [APK], environ)
        self.assertEqual(receipt["source"], {"commit": self.head, "tree": git(self.root, "rev-parse", "HEAD^{tree}")})
        self.assertEqual(receipt["artifacts"], [{
            "path": APK, "bytes": self.apk.stat().st_size, "unsigned": True,
            "sha256": hashlib.sha256(self.apk.read_bytes()).hexdigest()}])
        self.assertEqual(receipt["run"]["github_event_name"], "pull_request")
        self.assertIsNone(receipt["run"]["github_workflow_ref"])
        self.assertEqual(set(receipt["wrapper"]), set(provenance.WRAPPER_FILES))
        status, output = self.run_cli("--source-sha", self.head, "--artifact", APK, "--output", str(out))
        self.assertEqual(status, 0, output)
        self.assertEqual(json.loads(out.read_text())["schema"], "pyai-android-ci-provenance/v1")

    def test_v1_signed_apk_is_rejected(self):
        self.write_apk({"AndroidManifest.xml": b"x", "META-INF/CERT.RSA": b"sig", "META-INF/CERT.SF": b"sf"})
        with self.assertRaisesRegex(provenance.ProvenanceError, "JAR \\(v1\\) signature"):
            provenance.build_receipt(self.root, self.head, [APK], {})

    def test_apk_signing_block_is_rejected(self):
        self.write_apk({"AndroidManifest.xml": b"x"}, trailer=b"\0" * 8 + provenance.APK_SIGNING_BLOCK_MAGIC)
        with self.assertRaisesRegex(provenance.ProvenanceError, "APK Signing Block"):
            provenance.build_receipt(self.root, self.head, [APK], {})

    def test_source_mismatch_or_changed_tracked_source_is_rejected(self):
        with self.assertRaisesRegex(provenance.ProvenanceError, "differs from the workflow source"):
            provenance.build_receipt(self.root, "0" * 40, [APK], {})
        (self.root / "gradle/wrapper/wrapper.sha256").write_text("tampered\n")
        with self.assertRaisesRegex(provenance.ProvenanceError, "tracked source changed"):
            provenance.build_receipt(self.root, self.head, [APK], {})

    def test_missing_symlinked_or_unreadable_artifacts_are_rejected(self):
        with self.assertRaisesRegex(provenance.ProvenanceError, "no artifacts"):
            provenance.build_receipt(self.root, self.head, [], {})
        with self.assertRaisesRegex(provenance.ProvenanceError, "regular file"):
            provenance.build_receipt(self.root, self.head, ["app/build/missing.apk"], {})
        link = self.apk.with_name("link.apk")
        link.symlink_to(self.apk)
        with self.assertRaisesRegex(provenance.ProvenanceError, "regular file"):
            provenance.build_receipt(self.root, self.head, [str(link.relative_to(self.root))], {})
        self.apk.write_bytes(b"not a zip")
        with self.assertRaisesRegex(provenance.ProvenanceError, "not a readable APK"):
            provenance.build_receipt(self.root, self.head, [APK], {})

    def test_command_line_failure_writes_no_receipt(self):
        out = self.root / "build/ci/provenance.json"
        status, output = self.run_cli("--source-sha", "0" * 40, "--artifact", APK, "--output", str(out))
        self.assertEqual(status, 1)
        self.assertIn("Provenance failure", output)
        self.assertFalse(out.exists())


if __name__ == "__main__":
    unittest.main()
