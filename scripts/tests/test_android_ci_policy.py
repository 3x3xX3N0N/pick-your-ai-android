"""Workflow credential, pinning and required-check policy (#59).

The real repository must satisfy the policy; each synthetic workflow below breaks
exactly one rule and must be rejected. Source checks only: no hosted run,
repository setting or secret store is observed.
"""

import contextlib
import importlib.util
import io
from pathlib import Path
import shutil
import tempfile
import textwrap
import unittest

import yaml

ROOT = Path(__file__).resolve().parents[2]
SPEC = importlib.util.spec_from_file_location("check_ci_policy", ROOT / "scripts/check_ci_policy.py")
policy = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(policy)

PIN = "11d5960a326750d5838078e36cf38b85af677262"
GOOD = textwrap.dedent(f"""\
    name: Synthetic
    on:
      pull_request:
      push:
        branches: [main]
    permissions:
      contents: read
    jobs:
      lane:
        name: Synthetic lane
        runs-on: ubuntu-24.04
        timeout-minutes: 20
        steps:
          - uses: actions/checkout@{PIN} # v4
            with:
              persist-credentials: false
          - uses: actions/setup-java@{PIN}
            with:
              cache: gradle
          - run: ./gradlew --no-daemon --dependency-verification=strict :core:check
          - uses: actions/upload-artifact@{PIN}
            with:
              name: out
              path: build/
              retention-days: 7
    """)


def violations(text):
    return policy.workflow_violations("synthetic.yml", text)[0]


class WorkflowPolicyTest(unittest.TestCase):
    def assertRejected(self, text, fragment):
        found = violations(text)
        self.assertTrue(any(fragment in item for item in found), f"{fragment!r} not in {found}")

    def test_compliant_synthetic_workflow_passes(self):
        self.assertEqual(violations(GOOD), [])

    def test_repository_workflows_and_check_table_satisfy_policy(self):
        found, automatic, manual = policy.check_repository(ROOT)
        self.assertEqual(found, [])
        self.assertIn("android.yml", automatic)
        self.assertIn("core.yml", automatic)
        self.assertIn("secrets.yml", automatic)

    def test_product_lane_runs_strict_lint_build_and_tests_for_app_and_data(self):
        workflow = yaml.safe_load((ROOT / ".github/workflows/android.yml").read_text())
        job = workflow["jobs"]["android-product"]
        commands = [c for step in job["steps"] for c in policy.gradle_invocations(step.get("run") or "")]
        self.assertEqual(len(commands), 1)
        for task in (":data:lintDebug", ":data:testDebugUnitTest", ":app:assembleDebug",
                     ":app:lintDebug", ":app:testDebugUnitTest", "-PandroidPreview=true"):
            self.assertIn(task, commands[0].split())
        names = [step.get("name", "") for step in job["steps"]]
        order = [next(i for i, n in enumerate(names) if n.startswith(prefix)) for prefix in (
            "Verify workflow credential", "Compile unsigned product app",
            "Require product unit tests", "Check the unsigned product APK against the release-policy register",
            "Record unsigned artifact provenance")]
        self.assertEqual(order, sorted(order))
        policy_step = job["steps"][order[3]]
        self.assertIn("scripts/check_android_release_policy.py", policy_step["run"])
        self.assertIn("app-debug-unsigned.apk", policy_step["run"])
        self.assertEqual(policy_step.get("shell"), "bash")
        upload = job["steps"][-1]
        self.assertEqual(upload["if"], "always()")
        self.assertIn("build/ci/", upload["with"]["path"])

    def test_privileged_untrusted_triggers_are_rejected(self):
        for trigger in ("pull_request_target", "workflow_run"):
            self.assertRejected(GOOD.replace("  pull_request:\n", f"  {trigger}:\n"), trigger)

    def test_write_permissions_are_rejected_at_workflow_and_job_level(self):
        self.assertRejected(GOOD.replace("contents: read", "contents: write"), "contents: write")
        self.assertRejected(GOOD.replace("permissions:\n  contents: read\n", "permissions: write-all\n"),
                            "write-all")
        job_level = GOOD.replace("    timeout-minutes: 20\n",
                                 "    timeout-minutes: 20\n    permissions:\n      id-token: write\n")
        self.assertRejected(job_level, "id-token: write")

    def test_missing_top_level_permissions_are_rejected(self):
        self.assertRejected(GOOD.replace("permissions:\n  contents: read\n", ""), "top-level permissions")

    def test_secrets_and_environments_are_rejected(self):
        step = "      - run: ./gradlew --no-daemon --dependency-verification=strict :core:check\n"
        self.assertIn(step, GOOD)
        for expression in ("${{ secrets.SIGNING_KEY }}", "${{ toJSON(secrets) }}",
                           "${{ secrets['UPLOAD_KEY'] }}"):
            leaked = GOOD.replace(step, step + f"        env:\n          KEY: {expression}\n")
            self.assertRejected(GOOD + f"# {expression}\n", "secrets")
            self.assertRejected(leaked, "secrets")
        self.assertEqual(violations(GOOD + "# ${{ secrets.GITHUB_TOKEN }}\n"), [])
        self.assertRejected(GOOD.replace("    timeout-minutes: 20\n",
                                         "    timeout-minutes: 20\n    environment: production\n"),
                            "deployment environment")

    def test_unpinned_actions_are_rejected(self):
        self.assertRejected(GOOD.replace(f"actions/checkout@{PIN}", "actions/checkout@v4"), "not pinned")
        self.assertRejected(GOOD.replace(f"actions/setup-java@{PIN}", "actions/setup-java@main"), "not pinned")

    def test_persisted_checkout_credentials_are_rejected(self):
        self.assertRejected(GOOD.replace("persist-credentials: false", "persist-credentials: true"),
                            "persist-credentials")
        self.assertRejected(GOOD.replace("        with:\n          persist-credentials: false\n", ""),
                            "persist-credentials")

    def test_unbounded_timeouts_retention_and_caches_are_rejected(self):
        self.assertRejected(GOOD.replace("    timeout-minutes: 20\n", ""), "timeout-minutes")
        self.assertRejected(GOOD.replace("timeout-minutes: 20", "timeout-minutes: 360"), "timeout-minutes")
        self.assertRejected(GOOD.replace("retention-days: 7", "retention-days: 90"), "retention-days")
        self.assertRejected(GOOD.replace("          retention-days: 7\n", ""), "retention-days")
        self.assertRejected(GOOD.replace("cache: gradle", "cache: maven"), "setup-java cache")
        custom = GOOD.replace(f"actions/setup-java@{PIN}", f"actions/cache@{PIN}")
        self.assertRejected(custom, "custom cache")

    def test_gradle_invocations_keep_strict_verification_without_rewrites_or_signing(self):
        strict = "./gradlew --no-daemon --dependency-verification=strict :core:check"
        self.assertRejected(GOOD.replace(strict, "./gradlew --no-daemon :core:check"), "strict")
        self.assertRejected(GOOD.replace(strict, "./gradlew --dependency-verification=lenient x"), "strict")
        for extra in ("--write-locks", "--write-verification-metadata sha256",
                      "-Pandroid.injected.signing.store.file=k.jks"):
            self.assertRejected(GOOD.replace(strict, f"{strict} {extra}"), "forbidden")
        continued = GOOD.replace(strict, "./gradlew --no-daemon \\\n            :core:check")
        self.assertRejected(continued, "strict")

    def test_manual_dispatch_only_workflow_is_classified_privileged_not_untrusted(self):
        manual = GOOD.replace("on:\n  pull_request:\n  push:\n    branches: [main]\n",
                              "on:\n  workflow_dispatch:\n")
        manual = manual.replace(f"actions/checkout@{PIN}", "actions/checkout@v6") + "# ${{ secrets.API_KEY }}\n"
        found, automatic = policy.workflow_violations("manual.yml", manual)
        self.assertEqual((found, automatic), ([], False))
        self.assertRejected(manual.replace("  workflow_dispatch:\n", "  workflow_dispatch:\n  pull_request_target:\n"),
                            "pull_request_target")

    def test_check_table_must_match_actual_job_names(self):
        with tempfile.TemporaryDirectory() as temporary:
            root = Path(temporary)
            (root / ".github/workflows").mkdir(parents=True)
            (root / "docs").mkdir()
            (root / ".github/workflows/synthetic.yml").write_text(GOOD)
            row = "| `Synthetic lane` | [synthetic.yml](../.github/workflows/synthetic.yml), `lane` | x | y |\n"
            table = "# CI\n\n## Checks that exist on main\n\n| a | b | c | d |\n| --- | --- | --- | --- |\n"
            baseline = root / "docs/CI_BASELINE.md"

            baseline.write_text(table + row)
            self.assertEqual(policy.check_repository(root)[0], [])

            baseline.write_text(table + row.replace("Synthetic lane", "Renamed lane"))
            self.assertTrue(any("differs" in v for v in policy.check_repository(root)[0]))

            baseline.write_text(table + row + row.replace("`lane`", "`gone`"))
            self.assertTrue(any("missing job" in v for v in policy.check_repository(root)[0]))

            baseline.write_text(table)
            found = policy.check_repository(root)[0]
            self.assertTrue(any("not documented" in v for v in found))
            self.assertTrue(any("missing or empty" in v for v in found))

            baseline.write_text(table + row + "\n## Later section\n\n" + row.replace("`lane`", "`gone`"))
            self.assertEqual(policy.check_repository(root)[0], [])

    def test_command_line_exit_status_reflects_violations(self):
        with tempfile.TemporaryDirectory() as temporary:
            root = Path(temporary)
            shutil.copytree(ROOT / ".github/workflows", root / ".github/workflows")
            (root / "docs").mkdir()
            shutil.copy(ROOT / "docs/CI_BASELINE.md", root / "docs/CI_BASELINE.md")
            output = io.StringIO()
            with contextlib.redirect_stdout(output), contextlib.redirect_stderr(output):
                self.assertEqual(policy.main(["--root", str(root)]), 0)
                android = root / ".github/workflows/android.yml"
                android.write_text(android.read_text().replace("contents: read", "contents: write"))
                self.assertEqual(policy.main(["--root", str(root)]), 1)
            self.assertIn("android.yml: permission contents: write exceeds read", output.getvalue())


if __name__ == "__main__":
    unittest.main()
