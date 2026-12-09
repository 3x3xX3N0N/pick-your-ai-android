"""Product-lane JUnit attendance: a failing, skipped, empty or missing run fails the lane (#59).

Synthetic JUnit XML only; no Gradle build or hosted run is exercised here.
"""

import contextlib
import importlib.util
import io
import json
from pathlib import Path
import tempfile
import unittest

ROOT = Path(__file__).resolve().parents[2]
SPEC = importlib.util.spec_from_file_location(
    "check_android_test_results", ROOT / "scripts/check_android_test_results.py")
results = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(results)

DOMAIN = "ai.pickyour.android.data.SyntheticDomainTest"
SCREEN = "ai.pickyour.android.app.SyntheticScreenTest"


def suite(name, cases, failures=0, errors=0, skipped=0, declared=None, classname=None):
    body = "".join(
        f'<testcase name="{case}" classname="{classname or name}" time="0.01">{child}</testcase>'
        for case, child in cases)
    tests = len(cases) if declared is None else declared
    return (f'<?xml version="1.0" encoding="UTF-8"?>\n<testsuite name="{name}" tests="{tests}" '
            f'skipped="{skipped}" failures="{failures}" errors="{errors}">{body}</testsuite>\n')


PASSING = [("unknownCapacityStaysUnknown", ""), ("savedThemeRestores", "")]


class TestResultLaneTest(unittest.TestCase):
    def setUp(self):
        temporary = tempfile.TemporaryDirectory()
        self.addCleanup(temporary.cleanup)
        self.root = Path(temporary.name)
        self.data = self.root / "data"
        self.app = self.root / "app"
        self.data.mkdir()
        self.app.mkdir()
        self.write(self.data, DOMAIN, suite(DOMAIN, PASSING))
        self.write(self.app, SCREEN, suite(SCREEN, [("rendersPlaceholder", "")]))

    def write(self, directory, name, text):
        (directory / f"TEST-{name}.xml").write_text(text)

    def run_lane(self, *extra):
        argv = ["--results", str(self.data), "--results", str(self.app), *extra]
        output = io.StringIO()
        with contextlib.redirect_stdout(output), contextlib.redirect_stderr(output):
            status = results.main(argv)
        return status, output.getvalue()

    def assertLaneFails(self, message, *extra):
        status, output = self.run_lane(*extra)
        self.assertEqual(status, 1, output)
        self.assertIn(message, output)

    def test_clean_results_pass_and_write_summary(self):
        summary = self.root / "ci/tests.json"
        status, output = self.run_lane("--require-class", DOMAIN, "--require-class", SCREEN,
                                       "--summary", str(summary))
        self.assertEqual(status, 0, output)
        recorded = json.loads(summary.read_text())
        self.assertEqual((recorded["result"], recorded["tests"], recorded["suites"]), ("passed", 3, 2))
        self.assertEqual(recorded["required_classes"], sorted([DOMAIN, SCREEN]))

    def test_failing_domain_test_fails_the_lane(self):
        failing = [PASSING[0], ("savedThemeRestores", '<failure message="expected dark">trace</failure>')]
        self.write(self.data, DOMAIN, suite(DOMAIN, failing, failures=1))
        self.assertLaneFails("suite reports failures")

    def test_failing_case_fails_even_when_suite_counters_claim_success(self):
        failing = [PASSING[0], ("savedThemeRestores", '<error message="boom"/>')]
        self.write(self.data, DOMAIN, suite(DOMAIN, failing))
        self.assertLaneFails(f"{DOMAIN}.savedThemeRestores: error")

    def test_skipped_case_fails_the_lane(self):
        self.write(self.app, SCREEN, suite(SCREEN, [("rendersPlaceholder", "<skipped/>")]))
        self.assertLaneFails("rendersPlaceholder: skipped")
        self.write(self.app, SCREEN, suite(SCREEN, [("rendersPlaceholder", "")], skipped=1))
        self.assertLaneFails("failures, errors or skips")

    def test_missing_empty_or_absent_results_fail_the_lane(self):
        self.write(self.app, SCREEN, suite(SCREEN, []))
        self.assertLaneFails("executed no tests")
        (self.app / f"TEST-{SCREEN}.xml").unlink()
        self.assertLaneFails("no JUnit results")
        self.app.rmdir()
        self.assertLaneFails("results directory is missing")

    def test_required_class_that_did_not_run_fails_the_lane(self):
        self.assertLaneFails("did not execute: ai.pickyour.android.app.MissingTest",
                             "--require-class", "ai.pickyour.android.app.MissingTest")

    def test_inconsistent_or_malformed_results_fail_the_lane(self):
        self.write(self.app, SCREEN, suite(SCREEN, [("rendersPlaceholder", "")], declared=2))
        self.assertLaneFails("declares 2 tests but records 1")
        self.write(self.app, SCREEN, suite(SCREEN, [("rendersPlaceholder", "")], classname="other.Test"))
        self.assertLaneFails("does not belong to its suite")
        self.write(self.app, SCREEN, suite(SCREEN, [("a", ""), ("a", "")]))
        self.assertLaneFails("duplicated test case names")
        self.write(self.app, SCREEN, "<testsuite name=")
        self.assertLaneFails("unreadable JUnit XML")
        self.write(self.app, SCREEN, suite(DOMAIN, PASSING))
        self.assertLaneFails("suite reported more than once")

    def test_workflow_requires_the_existing_product_test_classes(self):
        workflow = (ROOT / ".github/workflows/android.yml").read_text()
        for module in ("app", "data"):
            directory = ROOT / module / "src/test/kotlin"
            for source in directory.rglob("*Test.kt"):
                name = ".".join(source.relative_to(directory).with_suffix("").parts)
                self.assertIn(f"--require-class {name}\n", workflow)


if __name__ == "__main__":
    unittest.main()
