# w1-integrate: wave 1 integration

## Summary

All eleven wave-1 branches were already merged on `main`. I found no cross-module break: the
first gate run (merged tree plus my early integration edits) was GREEN. I did this integration work:

- **Requests folded in.** The packaged open-source notices (#69) are now readable in the app, from
  Settings and from Help. The product CI lane runs the #54 release-policy checker on its unsigned
  APK. `modules.toml` has the #42 account-surface invariants for `:app` and `:data`. The Play policy
  register links the #42 guard and record. The threat-model receipt links the #31 adversarial review.
- **Duplicated helpers unified.** Four areas each had their own way to add a text row (prototype
  `Page.add`, privacy `addText`, `DeploymentPlanView.heading/body`, environment diagnostics rows),
  and `themeColor` sat inside the prototype package. They now use `ui/TextRows.kt` (`addTextRow`,
  `themeColor`). Prototype buttons use the shared `addNavRow`. CONVENTIONS.md tells later screens
  to use these helpers.
- **Emulator walk.** I walked every wave-touched screen on an API 35 emulator and fixed four
  findings:
  1. Privacy item names were larger than their section headings.
  2. The empty status lines in Privacy and Settings left blank rows.
  3. Prototype cards had a doubled top gap.
  4. The prototype bar said "partly priced · unpriced: 0" when only missing parts made the total
     partial.
- **Tracking.** `docs/TODO-MIRROR.md` lists done, next, gaps and upstream notes, one line each with
  its source.

## Acceptance criteria

| Task item | Status | Evidence |
| --- | --- | --- |
| 1. Read every w1 report; fold Requests into code | partly | Done: #69 notices screen, #54 CI step, #42 invariants and register link, #31 threat-model link. Not done because they are outside this repo or need an owner: criterion-evidence (#29), the `core.yml` steps (#59, #69, file is ledger-pinned), a UX/accessibility reviewer (#29), release-owner decisions (#54), the #52 plan view in Summary (needs #113's real summary). See Requests. |
| 1. Unify duplicated helpers | met | `ui/TextRows.kt`; prototype, privacy, summary and environment code use it; `PrototypeUi.kt` no longer has its own `themeColor`/button/text code |
| 1. Fix cross-module breaks | met (none found) | The first gate run started on the merged tree, but its Gradle steps already compiled my first integration edits. It was GREEN with no compile, lint or test failure from the merges. There was no pure merged-tree Gradle run. |
| 2. Build `:app`, install on emulator, walk screens, screenshots, fix breakage | met (emulator only) | 21 screenshots in `reports/w1-screens/`; four fixes with Robolectric tests; process-death restore checked |
| 3. Update docs/TODO-MIRROR.md | met | New file, created here (it did not exist) |
| 4. Gate green, report, commit | met | `gate.sh` GREEN on the final commit; see Evidence |

## Files changed

- New: `app/.../ui/TextRows.kt`, `app/.../notices/NoticesArea.kt`, `res/layout/screen_notices.xml`,
  `res/values/notices_strings.xml`, `app/src/test/.../notices/NoticesScreenTest.kt`,
  `app/src/test/.../settings/SettingsScreenTest.kt`, `docs/TODO-MIRROR.md`, this report,
  `reports/w1-screens/*.png`.
- Shared seam: `navigation/ScreenArea.kt` (new `NOTICES("notices")`; no key renamed),
  `navigation/ScreenRegistry.kt` (`NoticesArea`).
- Areas: `settings/SettingsArea.kt` and `screen_settings.xml` (notices row; status hidden until
  used), `help/HelpArea.kt` (notices link), `privacy/PrivacyArea.kt` and `screen_privacy.xml`
  (shared helper, `ItemTitle`, status hidden until used), `prototype/PrototypeUi.kt` and
  `PrototypeShellScreen.kt` (shared helpers, card top margin, cost wording),
  `prototype_strings.xml`, `summary/DeploymentPlanView.kt`, `environment/EnvironmentGate.kt`.
- Theme: `res/values/themes.xml` (new `TextAppearance.PickYourAI.ItemTitle`).
- Tests: `PrivacyScreenTest` (status visibility), `PrototypeShellScreenTest` (cost wording).
- CI and docs: `.github/workflows/android.yml` (release-policy step; two `--require-class` lines),
  `scripts/tests/test_android_ci_policy.py`, `docs/CI_BASELINE.md`, `docs/PLAY_POLICY_REGISTER.md`,
  `docs/security/DATA_INVENTORY_AND_THREAT_MODEL.md`, `docs/IA_PROTOTYPE.md`, `CONVENTIONS.md`,
  `modules.toml`.

## Evidence

Local build and tests (JVM and Robolectric, SDK 28):

- Baseline `/mnt/nebula/excal/pya-fleet/gate.sh $PWD` on the merged tree plus the first integration
  edits: **GATE GREEN**.
- Final `gate.sh $PWD` at the second commit: **GATE GREEN**. Every step passed:
  `git diff --check`, wrapper sha, `check_contracts.py`, `tests` (242 s), `scripts/tests
  test_android*` (it includes the CI policy test that requires every product test class to be
  named in android.yml), `:core:check :core:assemble`, and `-PandroidPreview=true assembleDebug
  lintDebug testDebugUnitTest`.
- `:app` unit results after the final gate: 15 suites, 84 tests, 0 failures, skips or errors.
  New or extended suites: `NoticesScreenTest` 4, `SettingsScreenTest` 1, `PrivacyScreenTest` 7,
  `PrototypeShellScreenTest` 13.
- `python scripts/check_ci_policy.py`: verified 3 automatic workflows.
  `test_android_ci_*`: 28 tests OK.
- `python scripts/check_android_release_policy.py --aapt2 $ANDROID_HOME/build-tools/35.0.0/aapt2`
  on the built `app-debug-unsigned.apk`: `consistent-with-register`, no failed checks.
- Final unsigned APK sha256: `540c929803a4d399f2a90fb1ac8689882c0b1deb9db9c82c10fbb9dab0a8e107`.

Emulator (API 35 `google_apis` x86_64 Pixel 6 profile, headless; not API 36, not a device):

- The `dictate-test` AVD was already running under someone else's `dictate-emu.service`
  (emulator-5554). Its lock stopped a second instance from starting, even with `-read-only`. I left
  it alone and created a separate AVD `pya-w1-integrate` from the same installed system image. I
  ran it as `pya-emu-1` (`systemd-run --user ... -p MemoryMax=8G`, port 5556). Then I stopped the
  unit and deleted that AVD.
- The APK was signed with a throwaway key generated in `/tmp`, outside the repo, and deleted
  afterwards. I installed it with `adb -s emulator-5556 install -r`.
- Walked: Home, Settings (light and dark), About this build, Privacy & data (top to bottom),
  Open-source notices (from Settings and from Help), Help, and the prototype. Prototype pages
  walked: screen map, part list, model catalog, item detail, choose, Why this status, Price
  details, Full summary, conflict journey (fail → reason → change accelerator → unknown), and the
  landscape side pane (w600dp).
- Process death: on the prototype part list I sent the app to the background, ran
  `am kill ai.pickyour.android` (pidof was then empty) and did a cold relaunch. The inner route
  stack and the incompatible build came back (`22-process-death-restored.png`).
- The compare journey is covered by Robolectric only. My scripted emulator attempt backed out of
  the app and was stopped.
- Screenshots `04-privacy-before-fix`, `09`–`11`, `13`–`15`, `17`, `18` were taken before the
  fixes. `02`, `03`, `05-privacy-after-fix`, `08`, `12`, `16`, `20`, `21`, `22` were taken after
  them.

Not done: no physical device, API 36 or API 26 image, TalkBack, font scale, store submission or
release evidence.

## Deviations

- Emulator: I used a separately created AVD from the same system image instead of `dictate-test`,
  because that AVD was in use by another service (details above).
- A new `NOTICES` screen area instead of a section inside Settings. It keeps Settings short, can be
  reached from both Settings and Help, and Back works as on every other screen.
- The #52 request (mount `DeploymentPlanView` in Summary) is not done. The Summary area is still a
  placeholder with no active draft to plan. Mounting it belongs with #113's real summary.
- The w1-57 request (move diagnostics to Help) is not done. Help is still a placeholder, so
  diagnostics stay in Settings.

## Shared-file edits

`ScreenArea.kt` (new key `notices`), `ScreenRegistry.kt`, `themes.xml` (new `ItemTitle` style),
`modules.toml` (app owns: notices/ and ui/; `notices` leaf package; #42 invariants for app and
data), `CONVENTIONS.md` (ui helpers, `ItemTitle` rule), `android.yml`, `CI_BASELINE.md`
(check-table row, step 5), `PLAY_POLICY_REGISTER.md` (account-deletion row),
`DATA_INVENTORY_AND_THREAT_MODEL.md` (one added receipt row; existing rows unchanged),
`IA_PROTOTYPE.md` (state-matrix wording). `TestDataGraph` is unchanged. I did not touch
`contracts/v1` or `core.yml`.

## Requests

- Owner and receiving reviewer: record wave-1 evidence in `docs/delivery/criterion-evidence.json`.
  I did not touch it, as w1-29 and w1-42 asked.
- Ledger owner (`core.yml` is hash-pinned): add `check_ci_policy.py` and
  `dependency_review.py check` as named Core-lane steps (w1-59, w1-69).
- #113 owner: mount `DeploymentPlanView` in `SummaryArea` with a user-chosen `ACTION_SEND` share (w1-52).
- Release owner: decide publisher identity, Data safety form, policy/support URLs and minSdk 26 acceptance (w1-54, w1-43).
- An Android UX/accessibility reviewer for the #29 prototype and its walk findings (w1-29).

## Follow-ups

- Repeat the walk on API 36 and API 26 images and on a physical phone and tablet, with TalkBack and
  the largest font scale.
- The NavRow button style leaves extra space under the last button in a prototype card; a fix
  belongs in the #64 component library.
- Add `:app` to `runtime_inventory.init.gradle.kts` and the SPDX export (w1-69).
- Prototype walk findings still open: breadcrumb depth, "Unknown" vs "Unconfirmed", end point
  after choosing from a reason page (w1-29).
- Add an emulator lane for `:app` reusing the `android-installed` harness (w1-59).

## Upstream note

Integration of eleven wave-1 prototypes in a private mirror built cleanly together. Shared View
helpers replace four private copies. The packaged license notices are now readable in-app. The
product CI lane checks its unsigned APK against the target-36 policy register. An API 35 emulator
walk found four presentation issues, now fixed with tests. This is emulator-only evidence, with no
device or store claims.
