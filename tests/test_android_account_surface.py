"""Android #42: the deferred account branch stays absent from shipped modules."""

from pathlib import Path
import subprocess
import sys
import tempfile
import unittest

ROOT = Path(__file__).resolve().parents[1]
COMMAND = ROOT / "scripts/check_android_account_surface.py"
sys.path.insert(0, str(ROOT / "scripts"))
import check_android_account_surface as surface  # noqa: E402

MANIFEST = """<?xml version="1.0" encoding="utf-8"?>
<manifest xmlns:android="http://schemas.android.com/apk/res/android">
{permissions}
    <application android:label="Synthetic">
{components}
    </application>
</manifest>
"""


class AndroidAccountSurfaceTest(unittest.TestCase):
    def setUp(self):
        temporary = tempfile.TemporaryDirectory()
        self.addCleanup(temporary.cleanup)
        self.root = Path(temporary.name)
        self.write("app/src/main/AndroidManifest.xml",
                   MANIFEST.format(permissions="", components=""))
        self.write("app/build.gradle.kts", 'dependencies { implementation(project(":core")) }\n')
        self.write("app/src/main/res/values/strings.xml",
                   '<resources><string name="home_title">Synthetic</string></resources>\n')
        self.write("app/src/main/kotlin/ai/pickyour/android/app/Home.kt",
                   "package ai.pickyour.android.app\nimport android.view.View\n")

    def write(self, relative, text):
        path = self.root / relative
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(text, encoding="utf-8")

    def run_command(self, root):
        return subprocess.run(
            [sys.executable, str(COMMAND), "--root", str(root)],
            capture_output=True, text=True, timeout=30,
        )

    def test_repository_has_no_account_surface(self):
        result = self.run_command(ROOT)
        self.assertEqual(0, result.returncode, result.stdout + result.stderr)
        self.assertIn("No account, sign-in or signup surface", result.stdout)

    def test_guest_only_synthetic_tree_passes(self):
        self.assertEqual([], surface.scan(self.root))
        self.assertEqual(0, self.run_command(self.root).returncode)

    def test_account_permission_fails(self):
        self.write("app/src/main/AndroidManifest.xml", MANIFEST.format(
            permissions='    <uses-permission android:name="android.permission.GET_ACCOUNTS" />',
            components=""))
        result = self.run_command(self.root)
        self.assertEqual(1, result.returncode)
        self.assertIn("account permission android.permission.GET_ACCOUNTS", result.stdout)
        self.assertIn("14.03.md", result.stdout)

    def test_authenticator_and_sync_adapter_components_fail(self):
        self.write("data/src/main/AndroidManifest.xml", MANIFEST.format(permissions="", components="""
        <service android:name=".Auth" android:exported="false">
            <intent-filter><action android:name="android.accounts.AccountAuthenticator" /></intent-filter>
            <meta-data android:name="android.accounts.AccountAuthenticator" android:resource="@xml/a" />
        </service>
        <service android:name=".Sync" android:exported="false">
            <intent-filter><action android:name="android.content.SyncAdapter" /></intent-filter>
        </service>"""))
        findings = surface.scan(self.root)
        self.assertEqual(3, len(findings), findings)
        self.assertTrue(any("action android.accounts.AccountAuthenticator" in f for f in findings))
        self.assertTrue(any("metadata android.accounts.AccountAuthenticator" in f for f in findings))
        self.assertTrue(any("android.content.SyncAdapter" in f for f in findings))

    def test_identity_dependency_in_build_or_lockfile_fails(self):
        self.write("app/build.gradle.kts",
                   'dependencies { implementation("androidx.credentials:credentials:1.5.0") }\n')
        self.write("data/gradle.lockfile",
                   "com.google.android.gms:play-services-auth:21.3.0=releaseRuntimeClasspath\n")
        findings = surface.scan(self.root)
        self.assertIn("app/build.gradle.kts:1: identity dependency androidx.credentials", findings)
        self.assertIn("data/gradle.lockfile:1: identity dependency "
                      "com.google.android.gms:play-services-auth", findings)

    def test_commented_build_dependency_is_ignored(self):
        self.write("app/build.gradle.kts",
                   '// Not added: implementation("androidx.credentials:credentials")\n')
        self.assertEqual([], surface.scan(self.root))

    def test_identity_api_import_fails(self):
        self.write("app/src/main/kotlin/ai/pickyour/android/app/Login.kt",
                   "package x\n\nimport androidx.credentials.CredentialManager\n"
                   "import android.accounts.AccountManager\n")
        findings = surface.scan(self.root)
        self.assertEqual(
            ["app/src/main/kotlin/ai/pickyour/android/app/Login.kt:3: identity API import androidx.credentials",
             "app/src/main/kotlin/ai/pickyour/android/app/Login.kt:4: identity API import android.accounts"],
            findings)

    def test_external_signup_link_fails_even_in_a_browser_intent(self):
        self.write("app/src/main/kotlin/ai/pickyour/android/app/Links.kt",
                   'package x\nval SIGNUP = "https://synthetic.example/signup?from=app"\n')
        self.write("app/src/main/res/values/links.xml",
                   '<resources><string name="l">https://synthetic.example/account/</string></resources>\n')
        findings = surface.scan(self.root)
        self.assertEqual(2, len(findings), findings)
        self.assertTrue(all("account/signup URL" in f for f in findings))

    def test_unrelated_urls_and_words_pass(self):
        self.write("app/src/main/kotlin/ai/pickyour/android/app/Links.kt",
                   'package x\nval HELP = "https://github.com/synthetic/repo/issues/new"\n'
                   'val AUTHOR = "https://synthetic.example/authors/1"\n'
                   "object ScreenRegistry\n")
        self.write("app/src/main/res/values/more.xml",
                   '<resources><string name="m">Account for unknown capacity separately.</string>'
                   '<string name="n">Logged values stay on this device.</string></resources>\n')
        self.assertEqual([], surface.scan(self.root))

    def test_signup_wording_fails(self):
        for wording in ("Sign in to sync", "Create an account", "Log out",
                        "Delete your account", "Forgot password?", "Sign-up is optional"):
            with self.subTest(wording=wording):
                self.write("app/src/main/res/values/account_strings.xml",
                           f'<resources><string name="cta">{wording}</string></resources>\n')
                findings = surface.scan(self.root)
                self.assertEqual(1, len(findings), findings)
                self.assertIn("string cta offers account wording", findings[0])

    def test_reviewed_disclosure_is_scoped_to_its_module(self):
        text = ('<resources><string name="privacy_browser">GitHub controls its own sign-in.'
                 '</string></resources>\n')
        self.write("preview/src/main/res/values/privacy_strings.xml", text)
        self.assertEqual([], surface.scan(self.root))
        self.write("app/src/main/res/values/privacy_strings.xml", text)
        self.assertEqual(1, len(surface.scan(self.root)))

    def test_unreadable_input_is_an_error_not_a_pass(self):
        self.write("app/src/main/AndroidManifest.xml", "<manifest")
        result = self.run_command(self.root)
        self.assertEqual(2, result.returncode)
        self.assertIn("could not read input", result.stderr)

    def test_check_reads_without_writing(self):
        before = {p: p.read_bytes() for p in self.root.rglob("*") if p.is_file()}
        self.run_command(self.root)
        self.assertEqual(before, {p: p.read_bytes() for p in self.root.rglob("*") if p.is_file()})


if __name__ == "__main__":
    unittest.main()
