# Conventions

Short rules for code in `:app`, `:data` and `:core`. Boundaries live in
[modules.toml](modules.toml); the architecture is [#34](docs/proposals/02-native-architecture.md).

## Modules and packages

| Module | Package | Holds |
| --- | --- | --- |
| `:core` | `ai.pickyour.core.*` | SDK-free logic: contracts, evidence, evaluation, drafts, pricing, comparison. No `android.*` imports. |
| `:data` | `ai.pickyour.android.data.*` | Android adapters behind interfaces: `DataGraph`, `drafts/`, `settings/`, `storage/`. No UI. |
| `:app` | `ai.pickyour.android.app.*` | Product composition: `MainActivity`, `navigation/`, `ui/` helpers, one package per screen area. |
| `:preview` | `ai.pickyour.android.preview` | Synthetic diagnostic. Do not add product screens here. |

`:app` and `:data` build only with `-PandroidPreview=true`, like `:preview`:

```sh
./gradlew -PandroidPreview=true assembleDebug lintDebug testDebugUnitTest
```

Product UI is Kotlin with native platform Views (no Compose, no AndroidX UI), compile/target
SDK 36, minSdk 26. If logic does not need the Android SDK and is not screen composition, it
belongs in `:core`.

## Adding a screen

Each area already has a seam: `app/.../<area>/<Area>Area.kt`, an object implementing
`ScreenAreaProvider` that returns a `PlaceholderScreen`. To ship the real screen:

1. Implement `navigation.Screen` in the area package (`createView`, optionally `saveState`,
   `consumesBack`/`onBack`, `destroy`). Get storage from `host.data`, never from `Context`.
2. Change only your `<Area>Area.create(...)` to return it. Add destination builders to the same
   object when the area takes arguments (see `DetailArea.destination(itemId)`).
3. Navigate with `host.navigate(OtherArea.destination(...))`, `host.goBack()`, `host.goHome()`.
   Destinations carry small string ids, not payloads; they are saved in instance state.
4. A new area: add a `ScreenArea` entry (new stable `key`), a provider object, and the object
   to `ScreenRegistry.DEFAULT`. Register the package under `leaf_packages.app` in modules.toml.

Do not edit another area's package. `ScreenRegistry`, `NavigationHost` and `MainActivity` are
shared: change them only when the seam itself must change, and say so in your report.

## Resources

- Colors: raw tokens are `pya_dark_*` / `pya_light_*` in `values/colors.xml`. Layouts and code use
  the theme attributes `?attr/pyaBg`, `?attr/pyaText`, `?attr/pyaAccent`, … so both themes work.
- Spacing and type: `@dimen/pya_space_{xxs,xs,s,m,l,xl,xxl,xxxl}`, `@dimen/pya_touch_min` (48dp),
  `@style/TextAppearance.PickYourAI.{Display,Headline,Title,TitleSmall,BodyLarge,ItemTitle,Body,Muted,Label,Caption,Mono}`.
  Section headings use `Label`; a named item inside a section uses `ItemTitle`, not a larger title.
- Names: `screen_<area>[_<part>].xml` for layouts, `<area>_<thing>` for ids and strings,
  one `values/<area>_strings.xml` per area to avoid merge conflicts.
- Code-built views use the shared helpers in `app/.../ui/`: `addNavRow` (labelled full-width
  button), `addTextRow` (type-scale text row, optional heading/top margin) and `themeColor`.
  Do not add a private copy in an area package.
- Status is icon/word plus color, never color alone. Unknown capacity or price shows
  `@string/unknown_not_measured` ("Unknown - not measured yet").
- Headings set `android:accessibilityHeading="true"` (`tools:targetApi="28"`); controls carry
  visible labels; touch targets are at least `pya_touch_min`.

## Tests

- Plain JUnit 4 for SDK-free code (`BackStackTest`). Robolectric with `@Config(sdk = [28])` and
  `@LooperMode(PAUSED)` for Views (`MainActivityTest`). Only SDK 28 is available offline; a new
  Robolectric SDK needs a locked, checksum-verified `robolectricRuntime` entry.
- Use `TestDataGraph` (in `app/src/test`) for `:data`; never touch real app storage in `:app` tests.
- Deterministic, no network, no sleeps. Test names state behavior.
- `:core` uses JUnit 5 (`./gradlew :core:check`).

## Fixtures

- Frozen contract examples: `contracts/v1/examples` (never edit `contracts/v1`).
- Shared fixtures and reference outputs: `tests/fixtures`, `tests/reference`; Kotlin test
  resources under each module's `src/test/resources`.
- Synthetic values only, ids like `synthetic-item-1`. No real prices, catalog data or secrets.

## Dependencies and registration

- Every module locks all configurations (`gradle.lockfile`) and Gradle verifies checksums against
  `gradle/verification-metadata.xml`. After changing dependencies run
  `./gradlew -PandroidPreview=true :<module>:dependencies --write-locks` and commit the lockfile.
- A new module or package goes into modules.toml in the same change: `[module.<name>]` with
  `path`, `status`, `depends_on`, `owns`, `does_not_own`, `invariants`; packages in
  `[leaf_packages.<module>]`.
