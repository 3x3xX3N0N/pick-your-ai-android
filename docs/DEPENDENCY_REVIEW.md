# Dependency, license and advisory review

Supports [Android #69](https://github.com/Pick-Your-AI/pick-your-ai-android/issues/69):
pinned dependencies with reviewed licenses and notices, triaged advisories, and a release
artifact that can be traced to its inventory. It adds to the existing
[secret scanning](SECRET_SCANNING.md), [runtime inventory](RUNTIME_INVENTORY.md),
[SPDX export](RUNTIME_SBOM.md) and [security response runbook](SECURITY_RESPONSE.md); it
does not replace them. The canonical receiving record remains
`docs/delivery/android/work-packages/14.06.md` in `Pick-Your-AI/pickyour.ai`.

Everything here is offline and deterministic. It connects no advisory feed, installs no
paid scanner, contacts no provider and rotates no credential.

## Files

| File | Role |
| --- | --- |
| [`security/dependency-register.toml`](security/dependency-register.toml) | Reviewed entry per pin: version, scope, SPDX license expression, license evidence, checksum-verified artifacts, notices, owner role. Also owner roles, license exceptions and advisory dispositions |
| [`security/notices/`](security/notices) | License and NOTICE texts taken from the locked jars; hashes are in the register |
| [`security/advisories.json`](security/advisories.json) | Local advisory intake (OSV-like subset). Empty today; no feed is connected |
| `app/src/main/assets/open_source_notices.txt` | Generated notices, packaged in the `:app` APK |
| [`scripts/dependency_review.py`](../scripts/dependency_review.py) | `check`, `notices`, `release-inventory` |
| [`tests/test_dependency_review.py`](../tests/test_dependency_review.py) | Real-repository check plus seeded synthetic scenarios |

## What is pinned and reviewed

The checker discovers pins from source and requires exactly one register entry for each.
A register entry that no longer matches a pin also fails, so a version bump shows both
the new unreviewed pin and the stale review.

| Scope | Discovered from | Notes |
| --- | --- | --- |
| `runtime` | Components in `runtimeClasspath`, `debugRuntimeClasspath` or `releaseRuntimeClasspath` of every module lockfile | Packaged code. Licenses limited to `Apache-2.0`, `MIT`, `BSD-2-Clause`, `BSD-3-Clause`, `BSL-1.0` |
| `build-plugin` | `classpath("…")`, `kotlin("…") version` and `id("…") version` in root and module build scripts | AGP 8.9.2, Kotlin Gradle plugin 2.1.20 |
| `toolchain` | Wrapper `distributionUrl`; or `pin_source`/`pin_text` | Gradle 8.11.1, JDK 21 (major only), Android SDK platform 36 |
| `dev-tool` | `requirements-contracts.txt` (must be `==` pinned); or `pin_source`/`pin_text` | Python validators; Gitleaks 8.30.1 |
| `native` | Declared with `apk_paths` | None today. Release mode rejects any `lib/**.so` in the APK that is not declared |

Test-only and compiler configurations are still locked and checksum-verified by Gradle,
but they are not distributed and are outside this license review.

Every Maven artifact named in the register must have a SHA-256 in
`gradle/verification-metadata.xml`; that is the provenance link to the bytes Gradle
verified. Build-only scopes also accept `PSF-2.0`, the OpenJDK
`GPL-2.0-only WITH Classpath-exception-2.0` and `LicenseRef-Android-SDK-License`.
Choice (`OR`) or grouped expressions always need an exception.

Review findings on 2026-12-08: all eleven shipped components are Apache-2.0 except
`slf4j-api` (MIT). `jackson-core` bundles shaded FastDoubleParser (MIT, with BSL-1.0,
MIT and BSD-2-Clause portions) and Schubfach (MIT); its expression and notices record
that. Licenses were read from POMs (or the declaring parent), bundled jar files and
installed Python package metadata. This is a maintainer prototype review, not legal
acceptance.

## Ownership and exceptions

Each failure names a role (`dependency-maintainer`, `security-response-coordinator`)
and the action to take. Roles are declared under `[owners]` with an empty `assignee`;
nobody has accepted them. A role is not an owner until a real person accepts it.

`[[license_exception]]` and `[[finding]]` entries need a rationale and an `expires`
date. An expired entry fails `check`. Leaving `reviewed_by` empty is allowed in `check`
(the item is triaged and recorded) but blocks `release-inventory`.

## Advisories

Add an advisory to `advisories.json` after reading its primary source:
`id`, `package` (`group:name`), and either `versions` (exact list) or `ranges`
(`introduced`/`fixed`). Ranges are compared as dotted integers; anything else is treated
as affected until triaged. A match against a pinned version fails `check` until a
`[[finding]]` with the same advisory, coordinate and version records a disposition:

| `status` | Meaning | Releasable |
| --- | --- | --- |
| `open` | Under triage | No |
| `fix-pending` | Affected; repair in progress | No |
| `not-affected` | Reviewed: vulnerable code is not reachable or the configuration is not exposed | With `release = "allow"` and a reviewer |
| `accepted-risk` | Affected, accepted against release criteria | With `release = "allow"` and a reviewer |

After a fix, the old finding matches nothing and `check` asks for it to be removed,
keeping the register current. Containment, disclosure and credential handling follow
[SECURITY_RESPONSE.md](SECURITY_RESPONSE.md).

## Commands

```sh
python3 scripts/dependency_review.py check
python3 scripts/dependency_review.py notices --write   # after any register/notice change
python3 scripts/dependency_review.py release-inventory \
  --artifact app/build/outputs/apk/debug/app-debug.apk --output build/release-inventory
```

`check` also runs in the Python suite (`python -m unittest discover -s tests`), which the
core CI job and the local gate already run.

`release-inventory` writes `release-inventory.json` and `NOTICES.txt`; it refuses to
overwrite earlier files. The receipt records the artifact name, size and SHA-256, its
native libraries, the source commit/tree and cleanliness, SHA-256 of every review input
(lockfiles, register, intake, verification metadata, notices asset), each component with
its verified artifact hashes, every advisory match with its disposition,
`release_qualified` and `blocking_reasons`. It exits 1 and still writes the receipt when
blocked, so an unqualified build is reviewed explicitly rather than silently missing.

Release is blocked by any `check` failure, an unassigned owner role, an unreviewed
exception or disposition, a non-releasable disposition, a dirty or uncommitted source, an
APK without `assets/open_source_notices.txt` or with different bytes, or an undeclared
native library. Today it is blocked by the unassigned roles, as it should be.

## Controlled scenarios

`tests/test_dependency_review.py` runs each scenario on a temporary copy of the inputs with
synthetic coordinates (`org.synthetic:*`) and advisory ids (`SYNTHETIC-*`):

- Seeded unreviewed runtime dependency: detected with owner and action; removal clears it.
- Version bump, new plugin, new Python tool, unpinned requirement, drifted manual pin,
  artifact without verified checksum: each detected.
- Disallowed and choice licenses; exception recorded, unreviewed (release blocker), expired.
- Tampered notice text and hand-edited notices asset.
- Seeded advisory against `org.yaml:snakeyaml` 2.5: detection, triage (`fix-pending`,
  release blocked), remediation by moving to the checksum-verified 2.6, stale disposition
  removed, clean result.
- Release inventory: a qualified synthetic APK traced to inventory and notices; a blocked
  one with every reason listed; refusal to overwrite a receipt.

The leaked-test-credential path is the existing
[security response rehearsal](SECURITY_RESPONSE.md#controlled-local-rehearsal).

## Tabletop: urgent dependency update

A walk-through for the response roles. Running it records nothing; write down actual
participants, decisions and times only when a tabletop really happens.

1. **Intake.** A report names `org.yaml:snakeyaml` 2.5. Confirm the private route per
   [SECURITY_RESPONSE.md](SECURITY_RESPONSE.md) §1. Add the advisory to the intake;
   `check` now fails and names `security-response-coordinator`.
2. **Triage.** Is YAML parsing reachable in the shipped app with untrusted input? Record a
   `[[finding]]` (`open` or `fix-pending`, `release = "block"`) with the reasoning.
   CI goes green again; `release-inventory` stays blocked.
3. **Remediate.** Move to the fixed version in the Gradle build, rewrite locks, add the new
   artifact checksums with strict verification, update the register entry and evidence,
   regenerate notices, remove the stale finding. Run the gate.
4. **Verify.** Independent review of the change; `check` clean; build from the clean
   commit; `release-inventory` on the exact APK shows no advisory match.
5. **Distribute.** The release operator signs, uploads and rolls out under the accepted
   account procedure; verify installed upgrade from the affected version. None of this
   exists yet: release is disabled in `:app` and no signing or Play account is accepted.
6. **Leaked credential variant.** Follow §3 of the runbook: treat the value as compromised,
   the custodian revokes and replaces it, then repeat steps 3-5 for any build that embedded
   it. Removing it from source is not revocation.

## Limits

- No advisory feed is connected; an empty intake proves nothing. Connecting one (for
  example OSV or GitHub advisories) needs an accepted owner and execution authority.
- License review is per declared metadata and bundled files; it is not a source audit.
- `release-inventory` records the checkout it runs in; it does not prove the artifact was
  built from that checkout. Run it in the same clean checkout straight after the build, and
  keep the build-time [runtime inventory](RUNTIME_INVENTORY.md) receipt alongside.
- `release-inventory` was exercised on the unsigned debug APK only. Signing, store upload,
  distribution and installed verification are separate evidence.
- The notices asset is packaged but not yet shown in the app; a Help or Settings screen
  should display it.
