# W0 skeleton report

## Summary

Merged upstream CI-fix PRs #790, #791 and #792 (all clean). Created the #34-registered product
modules `:data` (Android storage adapters behind interfaces) and `:app` (`ai.pickyour.android`,
compile/target SDK 36, minSdk 26, native platform Views). Both are included with
`-PandroidPreview=true`, exactly like `:preview`, and are now `status = "active"` in
modules.toml. `:app` launches to an empty home screen styled with the website's design tokens
(dark and light themes, type scale, spacing), lays out edge-to-edge, handles predictive back,
and has a navigation host with a seam (interface + working placeholder default) for catalog,
detail, compare, builder/selection, summary, library, settings and help. CONVENTIONS.md
describes how later agents add screens. AGP 8.9.2 / Kotlin 2.1.20 / Gradle 8.11.1 are
unchanged: AGP 8.9.2 compiles against API 36 without warnings.

## Acceptance criteria

| Criterion | Status | Evidence |
| --- | --- | --- |
| Apply upstream PRs #790, #791, #792 | met | Merge commits `2049146`, `203a299`, `cba41ac`; no conflicts |
| `:app` and `:data` created at modules.toml paths, opt-in like `:preview`, depending on `:core`, marked active | met | `settings.gradle.kts`; `app/build.gradle.kts`, `data/build.gradle.kts`; `[module.app]`/`[module.data]` in modules.toml |
| `:app`: applicationId `ai.pickyour.android`, compile/target 36, min 26, native Views | met | `app/build.gradle.kts`; no Compose/AndroidX dependency (`app/gradle.lockfile`) |
| Edge-to-edge | met (local + Robolectric API 28) | `ui/EdgeToEdge.kt`: platform-enforced on API 35+, `setDecorFitsSystemWindows(false)` on 30–34, layout flags on 26–29; root padded by system-bar + cutout + IME insets; transparent bars and per-theme bar icon contrast in themes. `MainActivityTest.contentIsLaidOutEdgeToEdge` |
| Predictive back | partly | `android:enableOnBackInvokedCallback="true"`; `MainActivity` registers an `OnBackInvokedCallback` on API 33+ only while the stack can go back (system back-to-home animation at the root); `onBackPressed` below 33. Tests cover the API 28 path only; the API 33+ registration has no test (no offline Robolectric SDK ≥ 33) and no emulator/device run |
| Launchable `:app`, empty home screen, design tokens as resources (dark/light, type scale, spacing) | met (local + Robolectric) | `res/values/{colors,attrs,dimens,themes}.xml`, `values-night`, `values-v27`, `values-v29`; `MainActivityTest.launchesToAnEmptyHomeWithOneEntryPerTopLevelArea`, `storedThemeSelectsThePalette`. Not installed on an emulator or device (see Evidence) |
| Navigation host + seam per screen area | met | `navigation/*`, one `<Area>Area.kt` per area; `MainActivityTest.everyAreaRendersAndBackReturnsHome`, `stackSurvivesProcessDeathThroughSavedState`, `ScreenRegistryTest` |
| CONVENTIONS.md | met | `CONVENTIONS.md` |
| `./gradlew -PandroidPreview=true assembleDebug lintDebug testDebugUnitTest` covers `:app` and `:data` | met | Root tasks run in every included project; both modules are included under the flag. 0 lint errors in either module |
| Gate green | see Evidence | `/mnt/nebula/excal/pya-fleet/gate.sh $PWD` |

## Screen-seam interfaces (for later agents)

`app/src/main/kotlin/ai/pickyour/android/app/navigation/Screen.kt`:

```kotlin
interface Screen {
    fun createView(parent: ViewGroup, savedState: Bundle?): View
    fun saveState(out: Bundle) {}
    val consumesBack: Boolean get() = false
    fun onBack(): Boolean = false
    fun destroy() {}
}

interface ScreenHost {
    val activity: Activity
    val data: DataGraph                    // from :data
    fun navigate(destination: Destination) // no-op if already current
    fun goBack(): Boolean                  // false at the root
    fun goHome()
    fun backHandlingChanged()              // call when consumesBack changes
}

interface ScreenAreaProvider {
    val area: ScreenArea
    val titleRes: Int                      // window/pane title announced on navigation
    fun create(host: ScreenHost, destination: Destination): Screen
}

data class Destination(val area: ScreenArea, val args: Map<String, String> = emptyMap()) // ≤16 args, ≤256 chars
enum class ScreenArea(val key: String) { HOME, CATALOG, DETAIL, COMPARE, BUILDER, SUMMARY, LIBRARY, SETTINGS, HELP }
```

Per-area providers (replace the body of `create` to ship a screen; defaults return `PlaceholderScreen`):

| Area | Object | Destination builders |
| --- | --- | --- |
| catalog | `catalog.CatalogArea` | `destination()` |
| detail | `detail.DetailArea` | `destination(itemId)`, `itemId(destination)`, `ARG_ITEM_ID` |
| compare | `compare.CompareArea` | `destination(itemIds: List<String>)`, `itemIds(destination)` |
| builder/selection | `builder.BuilderArea` | `destination(draftId: String? = null)`, `ARG_DRAFT_ID` |
| summary | `summary.SummaryArea` | `destination(draftId: String? = null)`, `ARG_DRAFT_ID` |
| library | `library.LibraryArea` | `destination()` |
| settings | `settings.SettingsArea` | `destination()`; default is a working theme chooser (System/Dark/Light) stored via `:data` |
| help | `help.HelpArea` | `destination(topic: String? = null)`, `ARG_TOPIC` |
| home (root) | `home.HomeArea` | root `NavigationHost.ROOT` |

`:data` seam (`data/src/main/kotlin/ai/pickyour/android/data`):

```kotlin
interface DataGraph {
    val directories: AppDirectories       // drafts: Path, cache: Path (app-private, no-backup)
    val settings: SettingsStore           // theme: ThemePreference; setTheme(v): Boolean (commit)
    fun draftStore(): LocalDraftStore     // the :core store, rooted in directories.drafts; disk I/O
}
```

Defaults: `AndroidDataGraph(context)`; test stand-ins `InMemorySettingsStore` (`:data` main) and
`TestDataGraph` (`app/src/test`). `PickYourAiApplication.data` is assignable for tests.

## Files changed

- Merged from upstream PRs: `.github/workflows/core.yml`, three `core/.../preview/*Settings.kt`,
  `core/src/test/.../PreviewTypedFieldBudgetTest.kt`, `scripts/check_typed_settings_report_shapes_test.py`,
  `docs/EMULATOR_SMOKE.md`, `scripts/android_emulator_smoke.py`, `scripts/tests/test_android_taskbar_recapture.py`.
- `settings.gradle.kts`: include `:data`, `:app` under the existing opt-in.
- `app/**`: build file, lockfile, manifest, Kotlin (`MainActivity`, `PickYourAiApplication`,
  `navigation/`, `ui/`, nine area packages), resources (`values`, `values-night`, `values-v27`,
  `values-v29`, layouts, launcher vector, backup rules), tests.
- `data/**`: build file, lockfile, manifest, `DataGraph.kt`, `settings/`, `storage/`, tests.
- `modules.toml`: `module.app`/`module.data` active with owns/does_not_own/invariants;
  `leaf_packages.app`, `leaf_packages.data`; "future module:data/app" references updated.
- `CONVENTIONS.md`, `reports/w0-skeleton.md` (new).

## Evidence

Local build only. No emulator, physical device, store or production evidence exists for `:app`.

- `./gradlew --no-daemon -Pkotlin.compiler.execution.strategy=in-process -PandroidPreview=true --continue :data:assembleDebug :data:lintDebug :data:testDebugUnitTest :app:assembleDebug :app:lintDebug :app:testDebugUnitTest`
  → BUILD SUCCESSFUL. JUnit XML: `:app` MainActivityTest 9, BackStackTest 6, DestinationTest 3,
  ScreenRegistryTest 2; `:data` AndroidDataGraphTest 4, ThemePreferenceTest 4 — 28 tests,
  0 failures/errors/skips. Lint: 0 errors in `:app` and `:data`.
- Robolectric runs at SDK 28 only (the one offline, checksum-verified runtime). It simulates
  Views; it is not emulator evidence.
- Output: `app/build/outputs/apk/debug/app-debug-unsigned.apk` (unsigned, not installed).
- `/mnt/nebula/excal/pya-fleet/gate.sh $PWD` at `df3109b` → `GATE GREEN` (all 7 steps ok:
  diff check, wrapper checksum, contracts, Python `tests` (247 s), `scripts/tests` Android
  (58 s), `:core:check :core:assemble` strict verification (98 s), and
  `-PandroidPreview=true assembleDebug lintDebug testDebugUnitTest` across `:core`, `:data`,
  `:app`, `:preview` (349 s)). This report commit changes only Markdown.

## Deviations

- **SDK platform install:** the shared SDK had platforms 35, 37.0 and 37.2 but not 36. I ran
  `sdkmanager --install "platforms;android-36"` (revision 2), an additive install into
  `~/Android/Sdk` that later agents also need. No other SDK component changed.
- **Toolchain:** no AGP/Kotlin/Gradle bump. AGP 8.9.2 built, linted and tested against API 36
  without a compatibility warning. `:preview` stays at compile/target 35 (its policy scripts
  and emulator lane pin 35).
- **Signing:** `:app` debug is unsigned (`signingConfig = null`) and release is disabled, matching
  the repository's `:preview` policy (no key created by the build). "Launchable" is shown by the
  launcher activity and Robolectric launch; installing needs signing with a disposable key
  outside source, as `docs/EMULATOR_SMOKE.md` does.
- **Theme default:** follows the system night mode (`ThemePreference.SYSTEM`); the website
  defaults to dark. Users can choose Dark/Light in Settings.
- **Fonts:** Space Grotesk / DM Sans / IBM Plex Mono are not bundled (asset reuse waits for the
  website #18 handoff, per #34's reuse audit); platform `sans-serif`, `sans-serif-medium` and
  `monospace` stand in. Sizes follow the website scale.
- **Touch target:** 48dp (Android guidance) instead of the website's 42px button height.

## Shared-file edits

`settings.gradle.kts` (one include line), `modules.toml` (new entries; wording of two
"future module" references). The three upstream PR merges touched `.github/workflows/core.yml`
and `core` preview settings files as merged, unmodified.

## Requests

- None for `gate.sh`: its root `assembleDebug lintDebug testDebugUnitTest` already covers
  `:app`/`:data` (dependency verification applies by default since
  `gradle/verification-metadata.xml` exists; no new artifacts were needed).
- Docs owned elsewhere (`docs/REPOSITORY_SCOPE.md`, `docs/ANDROID_PREVIEW.md`, #34 record) still
  describe `:app`/`:data` as future and SDK 35 as the only pin; they need a reviewed update.

## Follow-ups

- Robolectric SDK 33+ runtime (locked + verified) to test `OnBackInvokedCallback` registration
  and API 30+/35+ inset paths; then emulator runs on API 26, 30, 35 and 36.
- Back-gesture progress animation (`OnBackAnimationCallback`, API 34) between screens.
- Status components (Pass/Fail/Unknown/Skipped icon + word) as shared `ui/` views using the
  `pyaPass*`/`pyaFail*`/`pyaUnknown*` attributes.
- Bundle fonts and the brand mark after the website #18 asset handoff.
- Decide the product signing/publisher identity before enabling a release variant.

## Upstream note

Added opt-in `:app` (`ai.pickyour.android`, compile/target 36, min 26, platform Views) and `:data`
modules per the #34 record, with a single-activity navigation host, one provider seam per screen
area, website design tokens as dark/light themes, edge-to-edge and predictive back. Local build,
lint and 28 Robolectric/JUnit tests pass on AGP 8.9.2 without a toolchain bump; no emulator,
device or release evidence yet.
