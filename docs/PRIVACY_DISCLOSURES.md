# Privacy disclosures and collection controls (`:app`)

Prototype contribution to [Android #43](https://github.com/Pick-Your-AI/pick-your-ai-android/issues/43)
for the product module `:app` (`ai.pickyour.android`). It applies the accepted
[#25 decision](delivery/android/work-packages/01.05.md) (guest-local; optional usage
analytics and automatic crash upload deferred, D8) and the
[#23 inventory](security/DATA_INVENTORY_AND_THREAT_MODEL.md). The synthetic `:preview`
module keeps its own read-only disclosure, described in
[LOCAL_PRIVACY_DISCLOSURE.md](LOCAL_PRIVACY_DISCLOSURE.md).

This is not the #43 receiving record (`docs/delivery/android/work-packages/14.04.md`
in `Pick-Your-AI/pickyour.ai`), not a published privacy policy and not a submitted Play
Data safety form. No release build, Play Console access, installed-device network trace
or publisher identity exists for it.

## Where it lives

| Piece | Location |
| --- | --- |
| Inventory types, Data safety derivation, release review, consent gate and outbox (SDK-free) | `core/.../core/privacy/` |
| Stored choices and the collection seam (`DataGraph.collection`) | `data/.../data/privacy/CollectionPreferences.kt` |
| This build's inventory, prepared answers and addresses | `app/.../app/privacy/AppDataInventory.kt` |
| In-app disclosure screen (Settings > Privacy & data) | `app/.../app/privacy/PrivacyArea.kt`, `screen_privacy.xml`, `privacy_strings.xml` |
| Automated release review | `app/src/test/.../privacy/PrivacyReleaseReviewTest.kt` |

## Collection map

Observed from source in this build. Every row is first party; nothing leaves the device.

| Flow | Kind | Where | Purpose | Retention | In build |
| --- | --- | --- | --- | --- | --- |
| `local-drafts` | on device | app-private no-backup storage (`DataGraph.draftStore`) | build plans and revisions | until the plan is deleted or app storage is cleared | yes |
| `local-preferences` | on device | SharedPreferences `pya_settings`, `pya_privacy` | theme and collection choices | until changed or app storage is cleared | yes |
| `local-cache` | on device | app cache directory | temporary working files | Android may clear it; removed with app storage | yes |
| `usage-analytics` | automatic transmission | none selected | usage statistics | not applicable | no (deferred by #25) |
| `crash-reports` | automatic transmission | none selected | automatic crash reports | not applicable | no (deferred by #25) |

The manifest sets `allowBackup=false` and `fullBackupContent=false`, and `backup_rules.xml`
excludes every domain from cloud backup and device transfer. The merged manifest requests no
permission (checked by the release review). There is no account, so no account deletion path
is required; clearing app storage or uninstalling removes all local data.

## Third-party SDK inventory

Every artifact on the app's locked runtime classpath (`app/gradle.lockfile`). Release
variants are disabled, so the review reads `debugRuntimeClasspath` until a
`releaseRuntimeClasspath` exists, then switches to it.

| Artifact | Role | Network |
| --- | --- | --- |
| `com.ethlo.time:itu` | date-time parsing for schema validation | none |
| `com.fasterxml.jackson.core:jackson-annotations` | bundled JSON reading | none |
| `com.fasterxml.jackson.core:jackson-core` | bundled JSON reading | none |
| `com.fasterxml.jackson.core:jackson-databind` | bundled JSON reading | none |
| `com.fasterxml.jackson.dataformat:jackson-dataformat-yaml` | YAML support pulled in by the validator | none |
| `com.fasterxml.jackson:jackson-bom` | version alignment only | none |
| `com.networknt:json-schema-validator` | validates contract JSON | off by configuration: `KnownAnswerSchema` clears the schema loaders and resolves only bundled schemas; no INTERNET permission |
| `org.jetbrains.kotlin:kotlin-stdlib` | Kotlin runtime | none |
| `org.jetbrains:annotations` | compile-time annotations | none |
| `org.slf4j:slf4j-api` | logging facade; no provider packaged, so calls are discarded | none |
| `org.yaml:snakeyaml` | YAML parser pulled in by the validator | none |

No analytics, crash-reporting, advertising, account, billing or remote-configuration SDK
is packaged.

## Prepared Play Data safety answers

Derived by `DataSafetyStatement.from(AppDataInventory.INVENTORY)`; the release review fails if
the prepared answers differ. A test requires this block to match the code exactly.

```text
Collects or shares user data: no
Collected categories: none
Shared categories: none
Optional categories (user choice): none
Encrypted in transit: not applicable
Account deletion: not applicable (no accounts)
Not declared as collection:
- local-drafts: processed only on the device
- local-preferences: processed only on the device
- local-cache: processed only on the device
```

"No" here is derived from the build, not asserted: any enabled automatic transmission (an
analytics or crash SDK, or first-party upload) makes the statement "yes" with its categories,
and `DisclosureReview` reports `DECLARATION_MISMATCH` against a "no" declaration. The Play
form is still required for closed, open and production tracks even when nothing is collected;
only exclusively internal testing is exempt. Recheck the form questions at submission.

## Privacy policy statement (draft input)

Prepared from observed behavior for the policy owner; not published. Unresolved inputs:
developer/publisher identity, privacy contact and the policy's public address.

> PickYour.AI for Android stores your build plans, their earlier versions and your settings
> only on your device, in app-private storage that is excluded from Android backup and device
> transfer. The app has no account and does not request network access. It contains no
> advertising, analytics or crash-reporting software and sends no data to the developer or to
> third parties. Plans stay until you delete them; clearing the app's storage in Android
> settings, or uninstalling the app, removes all of its data from the device.

## Collection controls and their documented behavior

The in-app screen lists each optional purpose (usage statistics, automatic crash reports).

- **Not in the build (the product build today):** shown as "Off - not included in this
  version. Nothing is recorded or sent." There is no switch, and `CollectionControls.setConsent`
  refuses a choice, so nobody consents ahead of a feature.
- **In a build that includes a sink:** a switch, off by default. A missing or unknown stored
  value reads as *not asked*, which behaves as declined.
  - Turning it on stores the choice synchronously (`commit`) before the screen acknowledges it;
    only events recorded afterwards can be queued.
  - Turning it off stores the choice, discards every queued event for the purpose and refuses
    new ones. `CollectionOutbox.drain` never hands out an event whose purpose is no longer
    permitted, so nothing retries after withdrawal. The outbox is in memory only.
  - A failed write changes nothing: the switch returns to its previous position and the screen
    says the choice could not be saved.
  - Choices are stored in `pya_privacy`, excluded from backup; a reinstall starts at *not asked*.
- Any future sink must take events from `DataGraph.collection.outbox` and nowhere else.

## Release review

Automated, in `PrivacyReleaseReviewTest` (runs in `testDebugUnitTest`):

1. Locked runtime artifacts equal the SDK inventory (`UNDECLARED_SDK`, `STALE_SDK_ENTRY`).
2. A transmitting SDK needs an enabled flow; a disabled flow's SDK must not be packaged.
3. The merged manifest requests no INTERNET permission unless a disclosed flow transmits.
4. Enabled automatic collection needs an optional purpose with a user control.
5. Prepared Data safety answers equal the derived ones.
6. Privacy-policy and support addresses are present and `https://`; an account-deletion address
   too once accounts exist.
7. Every enabled flow has on-screen text, and this document carries the current statement.

Current result: blocked only by `URL_MISSING privacyPolicy` and `URL_MISSING support`. No address
is published, and none is invented. Publishing them is an owner decision.

Manual, per release candidate (not done here; needs a signed build and Play access):

- Re-run the review against `releaseRuntimeClasspath` and the signed release's merged manifest.
- Observe network traffic on an installed candidate before and after any preference change and
  compare it with the collection map.
- Check the applicable track's current Data safety questions and the policy page
  (<https://support.google.com/googleplay/android-developer/answer/10787469>), then confirm the
  privacy, support and (if accounts exist) deletion addresses load from the store listing and
  from the in-app screen.
