#!/usr/bin/env python3
"""Compare a built Android APK with the dated release-policy register (Android #54).

Checks the packaged manifest (target/min SDK, predictive back, resize and
orientation restrictions), the theme's edge-to-edge opt-out, every packaged
native library (ABI, ELF LOAD alignment, zip alignment for 16 KB pages), the
runtime dependency set against the reviewed list, and that each conditional
Play policy has a recorded decision whose triggers match the artifact.

This is a static local inspection. It is not emulator, device, Play Console or
release evidence. Output is one JSON line; exit 0 when the artifact is
consistent with the register, 1 on a policy finding, 2 on a usage error.
"""
from __future__ import annotations

import argparse
from dataclasses import dataclass, field
from datetime import date
import hashlib
import json
from pathlib import Path
import re
import struct
import subprocess
import sys
import zipfile

ROOT = Path(__file__).resolve().parents[1]
REGISTER = ROOT / "docs/release-policy/android-release-policy-v1.json"
APK = ROOT / "app/build/outputs/apk/debug/app-debug-unsigned.apk"
ANDROID = "http://schemas.android.com/apk/res/android:"
SCHEMA = "pya-android-release-policy-register/v1"
REQUIRED_POLICIES = {"data-safety", "account-deletion", "billing", "notifications", "ugc",
                     "personal-account-testing", "target-audience"}
DECISIONS = {"applies": {"pending", "fulfilled"}, "does-not-apply": {"not-required"},
             "undetermined": {"needs-input"}}
# ELF e_machine per Android ABI; 64-bit ABIs are the ones 16 KB devices run.
ABI_MACHINE = {"arm64-v8a": (183, 64), "x86_64": (62, 64), "armeabi-v7a": (40, 32), "x86": (3, 32)}
# `aapt2 dump resources` prints framework style items by public ID, not name.
EDGE_TO_EDGE_OPT_OUT = "0x0101069a"  # android:attr/windowOptOutEdgeToEdgeEnforcement (API 35)


def edge_to_edge_opt_outs(resources: str) -> list[str]:
    """Style items that set the edge-to-edge opt-out to anything but false."""
    return [value for value in re.findall(r"(?m)^\s*" + EDGE_TO_EDGE_OPT_OUT + r"=(.*)$", resources)
            if value.strip() != "false"]


class RegisterError(ValueError):
    """The register itself is malformed; a usage error, not an artifact finding."""


@dataclass
class Element:
    name: str
    attributes: dict[str, str] = field(default_factory=dict)
    children: list["Element"] = field(default_factory=list)

    def walk(self):
        yield self
        for child in self.children:
            yield from child.walk()


def parse_xmltree(text: str) -> Element:
    """Parse `aapt2 dump xmltree` output. Android attributes keep their local name."""
    roots: list[Element] = []
    stack: list[tuple[int, Element]] = []
    for line in text.splitlines():
        body = line.lstrip(" ")
        level = len(line) - len(body)
        if not body or body.startswith("N: "):
            continue
        element = re.fullmatch(r"E: (\S+) \(line=\d+\)", body)
        if element:
            while stack and stack[-1][0] >= level:
                stack.pop()
            node = Element(element[1])
            (stack[-1][1].children if stack else roots).append(node)
            stack.append((level, node))
            continue
        attribute = re.fullmatch(r"A: ([^=]+?)(?:\(0x[0-9a-f]{8}\))?=(.*)", body)
        if not attribute or not stack:
            raise ValueError("XML_TREE_FORMAT")
        name, value = attribute.groups()
        quoted = re.fullmatch(r'"(.*)" \(Raw: ".*"\)', value)
        value = quoted[1] if quoted else value.strip('"')
        stack[-1][1].attributes[name.removeprefix(ANDROID)] = value
    if len(roots) != 1 or roots[0].name != "manifest":
        raise ValueError("MANIFEST_ROOT")
    return roots[0]


def manifest_facts(root: Element) -> dict:
    sdk = next((n for n in root.children if n.name == "uses-sdk"), Element("uses-sdk"))
    application = next((n for n in root.children if n.name == "application"), Element("application"))
    permissions = sorted({n.attributes.get("name", "") for n in root.walk()
                          if n.name in {"uses-permission", "uses-permission-sdk-23"}})
    components = [n for n in application.children
                  if n.name in {"activity", "activity-alias", "service", "receiver", "provider"}]
    return {"package": root.attributes.get("package"),
            "min_sdk": int(sdk.attributes.get("minSdkVersion", "1")),
            "target_sdk": int(sdk.attributes.get("targetSdkVersion", sdk.attributes.get("minSdkVersion", "1"))),
            "permissions": permissions, "application": application,
            "components": components}


def u16(data: bytes, offset: int, order: str) -> int:
    return struct.unpack_from(order + "H", data, offset)[0]


def elf_load_alignment(data: bytes) -> tuple[int, int, int]:
    """Return (bits, e_machine, smallest PT_LOAD p_align) for an ELF shared object."""
    if len(data) < 52 or data[:4] != b"\x7fELF" or data[4] not in (1, 2) or data[5] not in (1, 2):
        raise ValueError("NATIVE_NOT_ELF")
    bits = 64 if data[4] == 2 else 32
    order = "<" if data[5] == 1 else ">"
    machine = u16(data, 18, order)
    if bits == 64:
        phoff, = struct.unpack_from(order + "Q", data, 0x20)
        entsize, count = u16(data, 0x36, order), u16(data, 0x38, order)
    else:
        phoff, = struct.unpack_from(order + "I", data, 0x1C)
        entsize, count = u16(data, 0x2A, order), u16(data, 0x2C, order)
    aligns = []
    for index in range(count):
        start = phoff + index * entsize
        if start + (56 if bits == 64 else 32) > len(data):
            raise ValueError("NATIVE_TRUNCATED")
        p_type, = struct.unpack_from(order + "I", data, start)
        if p_type == 1:  # PT_LOAD
            aligns.append(struct.unpack_from(order + "Q", data, start + 48)[0] if bits == 64
                          else struct.unpack_from(order + "I", data, start + 28)[0])
    if not aligns:
        raise ValueError("NATIVE_NO_LOAD_SEGMENT")
    return bits, machine, min(aligns)


def zip_data_offset(apk: Path, info: zipfile.ZipInfo) -> int:
    with apk.open("rb") as source:
        source.seek(info.header_offset)
        header = source.read(30)
    if header[:4] != b"PK\x03\x04":
        raise ValueError("ZIP_LOCAL_HEADER")
    name_length, extra_length = struct.unpack_from("<HH", header, 26)
    return info.header_offset + 30 + name_length + extra_length


def inspect_native(apk: Path, page_size: int) -> tuple[list[dict], list[str]]:
    libraries, findings = [], []
    with zipfile.ZipFile(apk) as archive:
        for info in archive.infolist():
            match = re.fullmatch(r"lib/([^/]+)/([^/]+\.so)", info.filename)
            if not match:
                if info.filename.endswith(".so"):
                    findings.append(f"NATIVE_OUTSIDE_LIB:{info.filename}")
                continue
            abi = match[1]
            record = {"path": info.filename, "abi": abi,
                      "stored": info.compress_type == zipfile.ZIP_STORED}
            try:
                bits, machine, align = elf_load_alignment(archive.read(info))
            except (ValueError, struct.error) as error:
                code = str(error) if str(error).startswith("NATIVE_") else "NATIVE_TRUNCATED"
                findings.append(f"{code}:{info.filename}")
                libraries.append(record)
                continue
            record.update(bits=bits, load_align=align)
            expected = ABI_MACHINE.get(abi)
            if expected is None or expected != (machine, bits):
                findings.append(f"NATIVE_ABI_MISMATCH:{info.filename}")
            if bits == 64:
                if align < page_size:
                    findings.append(f"NATIVE_LOAD_ALIGN_BELOW_16KB:{info.filename}")
                if record["stored"]:
                    offset = zip_data_offset(apk, info)
                    record["zip_offset_aligned"] = offset % page_size == 0
                    if not record["zip_offset_aligned"]:
                        findings.append(f"NATIVE_ZIP_ALIGN_BELOW_16KB:{info.filename}")
            libraries.append(record)
    return libraries, findings


def runtime_modules(lockfile: Path, configuration: str) -> list[str]:
    modules = []
    for line in lockfile.read_text(encoding="utf-8").splitlines():
        if line.startswith("#") or "=" not in line:
            continue
        coordinate, configurations = line.split("=", 1)
        if configuration in configurations.split(","):
            modules.append(coordinate)
    return sorted(modules)


def validate_register(register: dict) -> None:
    def need(condition: bool, code: str) -> None:
        if not condition:
            raise RegisterError(code)
    need(register.get("schema") == SCHEMA, "REGISTER_SCHEMA")
    need(re.fullmatch(r"\d{4}-\d{2}-\d{2}", str(register.get("accessed", ""))) is not None, "REGISTER_ACCESS_DATE")
    date.fromisoformat(register["accessed"])
    sources = {s.get("id") for s in register.get("sources", []) if str(s.get("url", "")).startswith("https://")}
    platform = register.get("platform", {})
    need(isinstance(platform.get("target_api_floor"), int), "REGISTER_TARGET_FLOOR")
    minimum = platform.get("min_sdk", {})
    need(isinstance(minimum.get("value"), int) and minimum.get("decided_separately_from_target") is True
         and bool(minimum.get("rationale")), "REGISTER_MIN_SDK_DECISION")
    need(minimum["value"] <= platform["target_api_floor"], "REGISTER_MIN_ABOVE_TARGET")
    need(platform.get("native_page_size_bytes") == 16384, "REGISTER_PAGE_SIZE")
    need({platform.get("target_source"), platform.get("native_source"), platform.get("behavior_source")} <= sources,
         "REGISTER_SOURCE_REFERENCE")
    policies = register.get("conditional_policies", [])
    ids = [p.get("id") for p in policies]
    need(len(ids) == len(set(ids)) and REQUIRED_POLICIES <= set(ids), "REGISTER_POLICY_SET")
    for policy in policies:
        status = policy.get("fulfillment", {}).get("status")
        need(policy.get("source") in sources and bool(policy.get("reason")), "REGISTER_POLICY_SOURCE")
        need(status in DECISIONS.get(policy.get("decision"), set()), "REGISTER_POLICY_DECISION")
        evidence = policy["fulfillment"].get("evidence", [])
        if status in {"not-required", "fulfilled"}:
            need(bool(evidence), "REGISTER_POLICY_EVIDENCE")
        else:
            need(bool(policy["fulfillment"].get("needs")), "REGISTER_POLICY_NEEDS")
        need(isinstance(policy.get("triggers"), list), "REGISTER_POLICY_TRIGGERS")
        if policy["decision"] == "does-not-apply":
            need(bool(policy["triggers"]), "REGISTER_POLICY_TRIGGERS")


def run_aapt2(aapt2: Path, arguments: list[str]) -> str:
    result = subprocess.run([str(aapt2), *arguments], capture_output=True, timeout=60, check=False)
    if result.returncode != 0:
        raise ValueError("AAPT2_FAILED")
    return result.stdout.decode("utf-8", errors="replace")


def assess(register: dict, apk: Path, aapt2: Path, lockfile: Path, today: date,
           max_age_days: int | None) -> dict:
    platform = register["platform"]
    checks: list[dict] = []

    def check(identifier: str, passed: bool, detail: object) -> None:
        checks.append({"id": identifier, "result": "pass" if passed else "fail", "detail": detail})

    age = (today - date.fromisoformat(register["accessed"])).days
    if max_age_days is not None:
        check("register-freshness", 0 <= age <= max_age_days, {"accessed": register["accessed"], "age_days": age})

    facts = manifest_facts(parse_xmltree(run_aapt2(aapt2, ["dump", "xmltree", "--file", "AndroidManifest.xml", str(apk)])))
    check("package", facts["package"] == register["package"], facts["package"])
    check("target-api", facts["target_sdk"] >= platform["target_api_floor"],
          {"target_sdk": facts["target_sdk"], "floor": platform["target_api_floor"]})
    check("min-sdk-decision", facts["min_sdk"] == platform["min_sdk"]["value"],
          {"min_sdk": facts["min_sdk"], "decision": platform["min_sdk"]["value"],
           "status": platform["min_sdk"]["status"]})

    application = facts["application"]
    required = {name: application.attributes.get(name) for name in platform["required_application_attributes"]}
    check("predictive-back-enabled", required == platform["required_application_attributes"], required)
    restricted = []
    for node in [application, *facts["components"]]:
        for name, forbidden in platform["forbidden_manifest_attributes"].items():
            value = node.attributes.get(name)
            if value is not None and (forbidden == "*" or value in forbidden):
                restricted.append(f"{node.name}:{node.attributes.get('name', '')}:{name}={value}")
    check("no-back-resize-orientation-restrictions", not restricted, restricted)

    resources = run_aapt2(aapt2, ["dump", "resources", str(apk)])
    opt_outs = edge_to_edge_opt_outs(resources)
    check("edge-to-edge-not-opted-out", not opt_outs,
          {"attribute": "windowOptOutEdgeToEdgeEnforcement", "values": opt_outs})

    libraries, native_findings = inspect_native(apk, platform["native_page_size_bytes"])
    check("native-16kb", not native_findings,
          {"libraries": len(libraries), "findings": native_findings,
           "note": "no native libraries packaged" if not libraries else "inspected"})

    reviewed = register["reviewed_runtime_dependencies"]
    actual = runtime_modules(lockfile, reviewed["configuration"])
    expected = sorted(reviewed["modules"])
    check("runtime-dependencies-reviewed", actual == expected,
          {"added": sorted(set(actual) - set(expected)), "removed": sorted(set(expected) - set(actual))})

    permissions = set(facts["permissions"])
    policies = []
    for policy in register["conditional_policies"]:
        present = sorted(permissions & set(policy["triggers"]))
        status = policy["fulfillment"]["status"]
        policies.append({"id": policy["id"], "decision": policy["decision"],
                         "fulfillment": status, "triggers_present": present})
        if policy["decision"] == "does-not-apply":
            check(f"policy-{policy['id']}", not present, present)
    opened = [p["id"] for p in policies if p["fulfillment"] in {"pending", "needs-input"}]
    passed = all(c["result"] == "pass" for c in checks)
    return {"schema": "pya-android-release-policy-receipt/v1",
            "register_accessed": register["accessed"],
            "apk_sha256": hashlib.sha256(apk.read_bytes()).hexdigest(),
            "target_sdk": facts["target_sdk"], "min_sdk": facts["min_sdk"],
            "permissions": facts["permissions"], "native_libraries": libraries,
            "runtime_modules": len(actual), "checks": checks, "policies": policies,
            "open_fulfillment": opened,
            "verdict": "consistent-with-register" if passed else "policy-finding",
            "limits": "static local artifact inspection; no emulator, device, Play Console or release evidence"}


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("--register", type=Path, default=REGISTER)
    parser.add_argument("--apk", type=Path, default=APK)
    parser.add_argument("--aapt2", type=Path, required=True)
    parser.add_argument("--lockfile", type=Path)
    parser.add_argument("--today", type=date.fromisoformat, default=date.today())
    parser.add_argument("--max-age-days", type=int)
    args = parser.parse_args(argv)
    try:
        register = json.loads(args.register.read_text(encoding="utf-8"))
        validate_register(register)
        lockfile = args.lockfile or ROOT / register["reviewed_runtime_dependencies"]["lockfile"]
        if not args.apk.is_file() or not lockfile.is_file():
            raise RegisterError("INPUT_MISSING")
        receipt = assess(register, args.apk, args.aapt2, lockfile, args.today, args.max_age_days)
    except (RegisterError, ValueError, KeyError, OSError, json.JSONDecodeError, subprocess.TimeoutExpired) as error:
        print(json.dumps({"verdict": "error", "code": str(error) if isinstance(error, (RegisterError, ValueError))
                          else type(error).__name__}, sort_keys=True))
        return 2
    print(json.dumps(receipt, sort_keys=True))
    return 0 if receipt["verdict"] == "consistent-with-register" else 1


if __name__ == "__main__":
    sys.exit(main())
