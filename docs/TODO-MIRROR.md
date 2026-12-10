# Mirror TODO

Private-mirror tracking list. One line per item, with its source. It records prototype state in
this mirror only: no line here is upstream acceptance, ownership, device or store evidence.
Wave plan: VerdantBloom synthesis of the open Android issues (not published). Last updated by `w1-integrate` (2026-12-09).

## Done (wave 0 and wave 1, merged on main)

- W0: `:app`/`:data` product modules, theme tokens, navigation host with one seam per area — reports/w0-skeleton.md
- #21: `ContractBoundary` typed admission for 13 frozen v1 documents, re-validating `ContractDocumentStore`, enum parity check — reports/w1-21.md
- #29: IA prototype area (screen map, six journeys, persistent summary bar/side pane) over `core.prototype` — reports/w1-29.md
- #31: 22-case adversarial suite (import, snapshots, drafts, links, inbound intents), findings R-1..R-4 — reports/w1-31.md
- #42: account-deferral disposition 14.03 and `check_android_account_surface.py` guard — reports/w1-42.md
- #43: privacy inventory, derived Data safety statement, collection controls, Settings › Privacy & data — reports/w1-43.md
- #52: SDK-free `DeploymentPlanner`, redacted text/JSON export, `DeploymentPlanView` (not yet mounted) — reports/w1-52.md
- #54: `:preview` to target 36, dated release-policy register, APK policy checker — reports/w1-54.md
- #57: product environment admission before storage, launch gate, Settings › About this build — reports/w1-57.md
- #59: `Unsigned Android product modules` CI lane with policy, attendance and provenance guards — reports/w1-59.md
- #67: bounded draft compaction, explicit rollback recovery, v1–v5 migration matrix, `DraftRepository` — reports/w1-67.md
- #69: dependency/license register, packaged notices, offline advisory intake, release inventory — reports/w1-69.md
- Integration: shared `ui/` text-row helpers, Open-source notices screen (Settings, Help), release-policy CI step, emulator walk — reports/w1-integrate.md

## Next (wave 2, from ANDROID-WAVES.tsv)

- #27 evidence and rule semantics (needs #21) — ANDROID-WAVES.tsv W2
- #30 safe import/export (needs #22, #67; upstream status:blocked); must reuse `ContractBoundary.admit(IMPORT)` and update ADV-APP-01..03 — ANDROID-WAVES.tsv W2, reports/w1-21.md, reports/w1-31.md
- #58 data and domain boundaries (needs #21); call `ContractBoundary.admit(NETWORK)` — ANDROID-WAVES.tsv W2, reports/w1-21.md
- #64 accessible component library (needs #29); grow `app/.../ui/` (addNavRow, addTextRow, themeColor) into it — ANDROID-WAVES.tsv W2, reports/w1-integrate.md
- #65 localization; core plan prose and prototype copy are English text from `:core` — ANDROID-WAVES.tsv W2, reports/w1-52.md
- #76 navigation and lifecycle (needs #67); settle the prototype's inner route stack vs one app stack — ANDROID-WAVES.tsv W2, reports/w1-29.md
- #83 workload and deployment inputs (needs #67) — ANDROID-WAVES.tsv W2
- #86 local build library (needs #67); use `host.data.drafts()`, not `draftStore()` — ANDROID-WAVES.tsv W2, reports/w1-67.md
- #88 local deletion, unsynced-data disclosure, unavailable versions (needs #67); extend privacy removal text — ANDROID-WAVES.tsv W2, reports/w1-42.md, reports/w1-43.md
- #89 secure storage and networking (needs #57); endpoints only from an admitted profile — ANDROID-WAVES.tsv W2, reports/w1-57.md
- #74 store listing and #91 signed release pipeline stay blocked on publisher identity #53 — ANDROID-WAVES.tsv W2
- #113 build summary: mount `DeploymentPlanView` in `SummaryArea` with a user-chosen share — reports/w1-52.md

## Gaps (known, not yet addressed)

- No emulator walk on API 36 or API 26 images and no physical-device run; only an API 35 emulator walk exists — reports/w1-integrate.md, reports/w1-54.md
- No TalkBack, font-scale or keyboard pass on any screen — reports/w1-29.md, reports/w1-43.md
- No hosted run of the product CI lane; its name must not enter required statuses yet — reports/w1-59.md, docs/CI_BASELINE.md
- `DeploymentPlanView` is not reachable in the app until #113 mounts it — reports/w1-52.md, reports/w1-integrate.md
- Orphan envelopes from failed writes are kept indefinitely; no recovery UI — reports/w1-67.md
- Rejected stored contract documents are only reported (no quarantine/recovery policy) — reports/w1-21.md
- Privacy-policy and support URLs unpublished (owner decision) — reports/w1-43.md
- `:app` is missing from `runtime_inventory.init.gradle.kts` and the SPDX export — reports/w1-69.md
- `check_ci_policy.py` and `dependency_review.py check` are not named steps in the ledger-pinned `core.yml` — reports/w1-59.md, reports/w1-69.md
- Prototype walk findings still open: breadcrumb depth, "Unknown" vs "Unconfirmed" wording, end point after choosing from a reason page — reports/w1-29.md
- Prototype cards keep extra space below their last button (NavRow insets) — reports/w1-integrate.md
- `LibraryRevisionComparisonActivityTest` lock race seen once under load — reports/w1-54.md
- `docs/delivery/criterion-evidence.json` unchanged for all wave-1 criteria (owner/receiving reviewer) — reports/w1-29.md, reports/w1-42.md

## Upstream notes (offer as evidence, never as ownership)

- #21: typed boundary admission + re-validating store + enum parity; JVM/Robolectric only — reports/w1-21.md
- #29: native-Views IA prototype, six journeys, needs UX/accessibility reviewer — reports/w1-29.md
- #31: adversarial suite; frozen `format: uri` admits privileged schemes (R-1) — reports/w1-31.md
- #42: deferred-account disposition and guard per accepted #25 — reports/w1-42.md
- #43: derived Data safety statement and release review against lockfile/manifest — reports/w1-43.md
- #52: planning summary with allowlisted redacted export — reports/w1-52.md
- #54: target-36 register and APK checker; minSdk 26 still proposed — reports/w1-54.md
- #57: fail-closed product environment admission before storage — reports/w1-57.md
- #59: product-module CI lane with attendance and provenance receipts — reports/w1-59.md
- #67: bounded compaction and explicit rollback on the existing store — reports/w1-67.md
- #69: license register, packaged notices (now shown in-app), release inventory — reports/w1-69.md, reports/w1-integrate.md

## Known red check: delivery ledger (needs maintainer)
`scripts/tests/test_delivery_ledger.py::test_all_fifteen_source_inputs_and_existing_placement_have_their_exact_native_blobs`
fails because adding `:app`/`:data` changes `settings.gradle.kts` and `preview/build.gradle.kts`, which the ledger pins
byte-for-byte. The ledger is a chained, reviewed evidence record; re-pinning is a maintainer action, so the mirror
does not edit it. `scripts/mirror_gate.sh` tolerates exactly this one failure.
