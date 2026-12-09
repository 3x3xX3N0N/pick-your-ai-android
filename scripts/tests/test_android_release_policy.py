"""Android #54: release-policy register and static APK inspection, on synthetic artifacts."""

from contextlib import redirect_stdout
from copy import deepcopy
import io
import json
import os
from pathlib import Path
import struct
import sys
import tempfile
import unittest
import zipfile

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
import check_android_release_policy as policy  # noqa: E402

ROOT = Path(__file__).resolve().parents[2]
A = "      A: http://schemas.android.com/apk/res/android:"


def manifest(*, target=36, back="true", activity_extra="", permissions=(), package="ai.pickyour.android"):
    lines = ["N: android=http://schemas.android.com/apk/res/android (line=2)",
             "  E: manifest (line=2)",
             "    A: http://schemas.android.com/apk/res/android:versionCode(0x0101021b)=1",
             f'    A: package="{package}" (Raw: "{package}")',
             "    E: uses-sdk (line=7)",
             A + "minSdkVersion(0x0101020c)=26",
             A + f"targetSdkVersion(0x01010270)={target}"]
    for permission in permissions:
        lines += ["    E: uses-permission (line=8)",
                  A + f'name(0x01010003)="{permission}" (Raw: "{permission}")']
    lines += ["    E: application (line=11)",
              A + 'name(0x01010003)="ai.pickyour.android.app.PickYourAiApplication" (Raw: "x")']
    if back is not None:
        lines.append(A + f"enableOnBackInvokedCallback(0x0101066c)={back}")
    lines += ["      E: activity (line=24)",
              "        A: http://schemas.android.com/apk/res/android:name(0x01010003)="
              '"ai.pickyour.android.app.MainActivity" (Raw: "x")']
    if activity_extra:
        lines.append("        A: http://schemas.android.com/apk/res/android:" + activity_extra)
    return "\n".join(lines) + "\n"


THEME = ("    resource 0x7f080000 style/Base.Theme.PickYourAI.Dark\n"
         "      () (style) size=2 parent=0x0103022e\n"
         "        0x01010031=@color/pya_dark_bg\n")


def elf(*, bits=64, machine=183, align=0x4000):
    """A minimal little-endian ELF header with one PT_LOAD program header."""
    if bits == 64:
        header = bytearray(64)
        header[:6] = b"\x7fELF\x02\x01"
        struct.pack_into("<HH", header, 16, 3, machine)
        struct.pack_into("<Q", header, 0x20, 64)
        struct.pack_into("<HH", header, 0x36, 56, 1)
        program = struct.pack("<IIQQQQQQ", 1, 5, 0, 0, 0, 0, 0, align)
    else:
        header = bytearray(52)
        header[:6] = b"\x7fELF\x01\x01"
        struct.pack_into("<HH", header, 16, 3, machine)
        struct.pack_into("<I", header, 0x1C, 52)
        struct.pack_into("<HH", header, 0x2A, 32, 1)
        program = struct.pack("<IIIIIIII", 1, 0, 0, 0, 0, 0, 5, align)
    return bytes(header) + program


def write_apk(path, libraries=(), aligned=True):
    """libraries: (name, bytes, stored). Stored entries get padded to a 16 KB data offset."""
    with zipfile.ZipFile(path, "w") as archive:
        archive.writestr("AndroidManifest.xml", b"synthetic")
        for name, data, stored in libraries:
            info = zipfile.ZipInfo(name)
            info.compress_type = zipfile.ZIP_STORED if stored else zipfile.ZIP_DEFLATED
            if stored:
                start = archive.fp.tell() + 30 + len(name.encode()) + 6
                padding = (-start) % 16384 + (0 if aligned else 4096)
                # 0xD935 is the Android zipalign extra field: 2-byte alignment then padding.
                info.extra = struct.pack("<HHH", 0xD935, 2 + padding, 16384) + b"\0" * padding
            archive.writestr(info, data)


class ReleasePolicyRegisterTest(unittest.TestCase):
    def test_repository_register_is_valid_and_dated(self):
        register = json.loads(policy.REGISTER.read_text())
        policy.validate_register(register)
        self.assertEqual(36, register["platform"]["target_api_floor"])
        self.assertTrue(register["platform"]["min_sdk"]["decided_separately_from_target"])
        decisions = {p["id"]: p["decision"] for p in register["conditional_policies"]}
        self.assertEqual(policy.REQUIRED_POLICIES, set(decisions))

    def test_app_runtime_dependencies_match_the_reviewed_list(self):
        register = json.loads(policy.REGISTER.read_text())
        reviewed = register["reviewed_runtime_dependencies"]
        actual = policy.runtime_modules(ROOT / reviewed["lockfile"], reviewed["configuration"])
        self.assertEqual(sorted(reviewed["modules"]), actual,
                         "app runtime dependencies changed: review native libraries and Data safety, then update the register")

    def test_product_modules_declare_target_36_and_reviewed_min_sdk(self):
        register = json.loads(policy.REGISTER.read_text())
        for module in ["app", "preview"]:
            build = (ROOT / module / "build.gradle.kts").read_text()
            with self.subTest(module=module):
                self.assertIn(f"targetSdk = {register['platform']['target_api_floor']}", build)
                self.assertIn(f"minSdk = {register['platform']['min_sdk']['value']}", build)

    def test_malformed_registers_are_usage_errors(self):
        base = json.loads(policy.REGISTER.read_text())

        def broken(change):
            register = deepcopy(base)
            change(register)
            with self.assertRaises(policy.RegisterError):
                policy.validate_register(register)

        def by_id(register, identifier):
            return next(p for p in register["conditional_policies"] if p["id"] == identifier)

        broken(lambda r: r.update(schema="other"))
        broken(lambda r: r["conditional_policies"].pop())
        broken(lambda r: r["platform"]["min_sdk"].update(value=37))
        broken(lambda r: r["platform"]["min_sdk"].update(decided_separately_from_target=False))
        broken(lambda r: r["platform"].update(native_page_size_bytes=4096))
        broken(lambda r: by_id(r, "billing")["fulfillment"].update(evidence=[]))
        broken(lambda r: by_id(r, "billing").update(triggers=[]))
        broken(lambda r: by_id(r, "data-safety")["fulfillment"].update(status="not-required"))
        broken(lambda r: by_id(r, "target-audience")["fulfillment"].pop("needs"))
        broken(lambda r: by_id(r, "personal-account-testing").update(decision="applies-maybe"))
        broken(lambda r: by_id(r, "ugc").update(source="S99"))


class NativeInspectionTest(unittest.TestCase):
    def setUp(self):
        temporary = tempfile.TemporaryDirectory()
        self.addCleanup(temporary.cleanup)
        self.apk = Path(temporary.name) / "fixture.apk"

    def inspect(self, *libraries, aligned=True):
        write_apk(self.apk, libraries, aligned)
        return policy.inspect_native(self.apk, 16384)

    def test_java_kotlin_only_artifact_has_no_native_findings(self):
        self.assertEqual(([], []), self.inspect())

    def test_aligned_64_bit_libraries_pass_stored_and_compressed(self):
        libraries, findings = self.inspect(("lib/arm64-v8a/libsynthetic.so", elf(), True),
                                           ("lib/x86_64/libsynthetic.so", elf(machine=62), False))
        self.assertEqual([], findings)
        self.assertEqual([True, False], [lib["stored"] for lib in libraries])
        self.assertTrue(libraries[0]["zip_offset_aligned"])
        self.assertEqual({16384}, {lib["load_align"] for lib in libraries})

    def test_4kb_elf_load_alignment_fails_on_64_bit_abis(self):
        _, findings = self.inspect(("lib/arm64-v8a/libold.so", elf(align=0x1000), False))
        self.assertEqual(["NATIVE_LOAD_ALIGN_BELOW_16KB:lib/arm64-v8a/libold.so"], findings)

    def test_stored_library_without_16kb_zip_alignment_fails(self):
        _, findings = self.inspect(("lib/arm64-v8a/libsynthetic.so", elf(), True), aligned=False)
        self.assertEqual(["NATIVE_ZIP_ALIGN_BELOW_16KB:lib/arm64-v8a/libsynthetic.so"], findings)

    def test_32_bit_abis_are_recorded_but_not_subject_to_16kb(self):
        libraries, findings = self.inspect(("lib/armeabi-v7a/libsynthetic.so", elf(bits=32, machine=40, align=0x1000), False))
        self.assertEqual([], findings)
        self.assertEqual(32, libraries[0]["bits"])

    def test_abi_mismatch_non_elf_and_stray_libraries_fail(self):
        _, findings = self.inspect(("lib/arm64-v8a/libwrong.so", elf(machine=62), False),
                                   ("lib/arm64-v8a/libtext.so", b"not an elf file at all" * 4, False),
                                   ("assets/libhidden.so", elf(), False))
        self.assertEqual(["NATIVE_ABI_MISMATCH:lib/arm64-v8a/libwrong.so",
                          "NATIVE_NOT_ELF:lib/arm64-v8a/libtext.so",
                          "NATIVE_OUTSIDE_LIB:assets/libhidden.so"], findings)


class ArtifactAssessmentTest(unittest.TestCase):
    def setUp(self):
        temporary = tempfile.TemporaryDirectory()
        self.addCleanup(temporary.cleanup)
        self.directory = Path(temporary.name)
        self.apk = self.directory / "app.apk"
        write_apk(self.apk)
        self.manifest = self.directory / "manifest.txt"
        self.resources = self.directory / "resources.txt"
        self.manifest.write_text(manifest())
        self.resources.write_text(THEME)
        self.aapt2 = self.directory / "aapt2"
        # A stand-in for SDK AAPT2 that prints the synthetic dumps; no SDK or network needed.
        self.aapt2.write_text(f"#!{sys.executable}\nimport sys\n"
                              f"path = {str(self.resources)!r} if sys.argv[2] == 'resources' else {str(self.manifest)!r}\n"
                              "sys.stdout.write(open(path).read())\n")
        os.chmod(self.aapt2, 0o755)
        register = json.loads(policy.REGISTER.read_text())
        self.lockfile = self.directory / "gradle.lockfile"
        self.lockfile.write_text("# synthetic\n" + "".join(
            f"{m}=debugRuntimeClasspath\n" for m in register["reviewed_runtime_dependencies"]["modules"]))

    def run_check(self, *extra):
        output = io.StringIO()
        with redirect_stdout(output):
            code = policy.main(["--apk", str(self.apk), "--aapt2", str(self.aapt2),
                                "--lockfile", str(self.lockfile), "--today", "2026-12-08", *extra])
        receipt = json.loads(output.getvalue())
        failed = [c["id"] for c in receipt.get("checks", []) if c["result"] == "fail"]
        return code, receipt, failed

    def test_conforming_artifact_is_consistent_and_lists_open_fulfillment(self):
        code, receipt, failed = self.run_check("--max-age-days", "30")
        self.assertEqual((0, []), (code, failed))
        self.assertEqual("consistent-with-register", receipt["verdict"])
        self.assertEqual((36, 26), (receipt["target_sdk"], receipt["min_sdk"]))
        native = next(c for c in receipt["checks"] if c["id"] == "native-16kb")
        self.assertEqual("no native libraries packaged", native["detail"]["note"])
        self.assertEqual(["data-safety", "personal-account-testing", "target-audience"], receipt["open_fulfillment"])

    def test_target_35_fails_the_api_36_floor(self):
        self.manifest.write_text(manifest(target=35))
        self.assertEqual((1, ["target-api"]), self.run_check()[::2])

    def test_predictive_back_must_be_explicitly_enabled(self):
        self.manifest.write_text(manifest(back=None))
        self.assertEqual((1, ["predictive-back-enabled"]), self.run_check()[::2])
        self.manifest.write_text(manifest(back="false"))
        self.assertEqual((1, ["predictive-back-enabled", "no-back-resize-orientation-restrictions"]),
                         self.run_check()[::2])
        # A per-activity opt-out is caught even when the application enables it.
        self.manifest.write_text(manifest(activity_extra="enableOnBackInvokedCallback(0x0101066c)=false"))
        self.assertEqual((1, ["no-back-resize-orientation-restrictions"]), self.run_check()[::2])

    def test_orientation_resize_and_aspect_restrictions_fail(self):
        for extra in ["screenOrientation(0x0101001e)=1", "resizeableActivity(0x010104f6)=false",
                      "maxAspectRatio(0x01010530)=2.0"]:
            with self.subTest(extra=extra):
                self.manifest.write_text(manifest(activity_extra=extra))
                self.assertEqual((1, ["no-back-resize-orientation-restrictions"]), self.run_check()[::2])

    def test_edge_to_edge_opt_out_in_a_theme_fails(self):
        self.resources.write_text(THEME + "        0x0101069a=true\n")
        self.assertEqual((1, ["edge-to-edge-not-opted-out"]), self.run_check()[::2])
        self.resources.write_text(THEME + "        0x0101069a=false\n")
        self.assertEqual((0, []), self.run_check()[::2])

    def test_network_permission_contradicts_does_not_apply_decisions(self):
        self.manifest.write_text(manifest(permissions=["android.permission.INTERNET"]))
        code, receipt, failed = self.run_check()
        self.assertEqual(1, code)
        self.assertEqual(["policy-account-deletion", "policy-billing", "policy-ugc"], failed)
        self.assertEqual(["android.permission.INTERNET"], receipt["permissions"])

    def test_notification_and_billing_permissions_trigger_their_policies(self):
        self.manifest.write_text(manifest(permissions=["android.permission.POST_NOTIFICATIONS",
                                                       "com.android.vending.BILLING"]))
        self.assertEqual((1, ["policy-billing", "policy-notifications"]), self.run_check()[::2])

    def test_unreviewed_runtime_dependency_fails(self):
        with self.lockfile.open("a") as lockfile:
            lockfile.write("com.example.synthetic:native-sdk:1.0=debugRuntimeClasspath\n")
        code, receipt, failed = self.run_check()
        self.assertEqual((1, ["runtime-dependencies-reviewed"]), (code, failed))
        detail = next(c for c in receipt["checks"] if c["id"] == "runtime-dependencies-reviewed")["detail"]
        self.assertEqual(["com.example.synthetic:native-sdk:1.0"], detail["added"])

    def test_stale_register_fails_only_when_a_maximum_age_is_requested(self):
        self.assertEqual((0, []), self.run_check()[::2])
        self.assertEqual((1, ["register-freshness"]),
                         self.run_check("--today", "2027-02-01", "--max-age-days", "30")[::2])

    def test_wrong_package_and_missing_inputs(self):
        self.manifest.write_text(manifest(package="ai.pickyour.android.preview"))
        self.assertEqual((1, ["package"]), self.run_check()[::2])
        self.apk.unlink()
        code, receipt, _ = self.run_check()
        self.assertEqual((2, "INPUT_MISSING"), (code, receipt["code"]))


if __name__ == "__main__":
    unittest.main()
