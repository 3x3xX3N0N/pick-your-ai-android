# Information architecture prototype (Android #29)

Status: **prototype on synthetic data**. This file is review material for Android #29 (06.01).
It is not the acceptance record, which stays at `docs/delivery/android/work-packages/06.01.md` in
`Pick-Your-AI/pickyour.ai`. It does not decide the product screens owned by later issues (#82
catalog, #97 detail, #111 comparison, #113 summary, #86 library); they can reuse or discard it.

Code: `core/src/main/kotlin/ai/pickyour/core/prototype` (SDK-free model) and
`app/src/main/kotlin/ai/pickyour/android/app/prototype` (native Views). Open it from Home ->
**Prototype walkthrough**, or navigate to `PrototypeArea.destination(journey)`.

## Inputs and their limits

- Website routes for builder, catalog per kind, component detail with evidence, compare,
  summary with cost coverage and My Builds. They are the journey source.
  The research and website issues named by #29 (research #51, website #31, #32, #33) were not
  read for this prototype. Their accepted outputs still apply and have not been checked here.
- PCPartPicker: "inspired" means the general pattern only. That is one row per part kind, a
  running total that stays on screen, a compatibility note per row, and a detail page per part.
  The repository records the limits of that research. The transfer note did not observe these
  flows directly, and they remain product hypotheses
  ([product scope E4](proposals/01-product-scope.md), [01.05](delivery/android/work-packages/01.05.md)).
  Nothing was copied: no names, layouts, copy, icons, colors or assets. Visuals use this repo's
  own tokens (`?attr/pya*`). Copy is in `values/prototype_strings.xml`.
- Data: the synthetic catalog in `PrototypeCatalog` has 11 items over 6 kinds and 3 scripted
  rules. Ids start with `synthetic-`, all evidence is `unverified` and capacity is never
  measured. Findings are scripted and are not computed by `core.evaluation`. Kind, tier,
  billing, outcome, severity, verification and coverage words come from frozen v1.

## Screen map

All prototype screens live in one app destination with its own route stack. The build
summary therefore stays mounted while the user drills down. Back pops the inner stack
first, then leaves the area.

| Screen | Purpose | Reached from | Leads to | Website analogue |
| --- | --- | --- | --- | --- |
| Screen map | Journeys, seeded states, entry points | Home | Any journey start, part list, saved builds | — |
| Part list | One row per kind: chosen item, price, status, actions | Screen map, journey, choosing, saved build | Catalog, detail, reason, saved builds | `/builder` |
| Catalog (per kind) | Items of one kind with price, capacity and "if chosen" effect | Part list, summary, reason | Detail, compare, choose | `/catalog/:kind` |
| Item detail | Price, capacity, evidence, effect on this build | Part list, catalog, compare, reason | Price reason, choose | `/catalog/:kind/:item` |
| Compare | 2–3 items of one kind: price, capacity, evidence, effect | Catalog (marked items) | Choose, detail | `/compare` |
| Build summary | State, missing parts, checks, cost, assumptions | Summary bar, journey | Reason, catalog, save | `/summary` |
| Reason | Why the status / a check / a price / the total | Summary bar, part list, summary, detail | Catalog (fix), detail | — (new) |
| Saved builds | Session list: save, open, delete | Screen map, part list, summary | Part list | `/builds` |

**Persistent summary**: on every screen it shows the state word and a short detail, the known
subtotal, the coverage and the unpriced count. It has three actions: *Why this status*,
*Price details* and *Full summary*. On phones it is a bottom bar. At `w600dp` and wider it is
a side pane (`layout-w600dp`). The state line is a polite live region.

## Primary journeys

| Journey | Starts from | Steps | States covered |
| --- | --- | --- | --- |
| Start a build part by part | Empty build | Part list → Catalog → Detail → Part list | empty, incomplete |
| Compare options and choose one | Incomplete build | Part list → Catalog → Compare → Part list | incomplete, partial price |
| Resolve a failing check | Build with a failing check | Part list → Reason → Catalog → Reason | incompatible → unknown |
| Understand an unconfirmed check | Build with an unconfirmed check | Summary → Reason → Detail | unknown |
| Review a partly priced total | Build with missing prices | Summary → Reason (price) → Detail | partial price, unknown |
| Save a build and reopen it | Incomplete build | Saved (empty) → Part list → Saved → Part list | empty list, saved, restored |

Choosing an item closes the choice flow (catalog, detail, compare) and returns to the screen
that opened it. A user who fixes a failing check from its reason page lands back on that
page, now updated for the edited build.

## States

| State | Trigger (prototype) | Where it shows |
| --- | --- | --- |
| Empty | Nothing chosen | Bar "○ Empty", part-list hint, summary, cost "No costs yet" |
| Incomplete | A required kind is not chosen | Bar "! Incomplete · N required parts missing", missing list with *Choose* actions; related checks *Skipped* |
| Incompatible | Any scripted check fails | Bar "✕ Incompatible", "✕ Fail" on both rows, reason page with severity and fix |
| Unknown | No failure, but a check is unconfirmed | Bar "? Unconfirmed"; never shown as passing. Memory fit is always unknown because capacity is not measured |
| Partial price | Some chosen item is unpriced, or required parts are missing | "Known subtotal … · partly priced · unpriced: N", or "… partly priced · N parts not chosen" when nothing chosen is unpriced; unpriced items listed first and shown as "Unknown - not measured yet"; never counted as zero |
| Damaged state | Unreadable saved routes/build | Falls back to the screen map / empty build; unknown ids show "Not in the prototype catalog" |

No complete synthetic build reaches "✓ No open checks". Capacity is unmeasured, so memory fit
stays unknown. This is deliberate and matches the product rule that unknown is never
compatible.

## Walk results

The walks below were simulated in Robolectric (SDK 28) at the default phone size
(`w320dp-h470dp`) and an expanded size (`w840dp-h600dp-land`). See
`app/src/test/.../prototype/PrototypeShellScreenTest.kt`. Robolectric does not draw pixels,
so this is evidence about structure and behaviour, not visuals. There is **no** emulator,
physical-device or participant evidence.

Observed in the simulated walk:

1. Every journey above completes end to end with labelled buttons only. No gesture is needed.
2. Status and price reasons open from the bar on any screen. Back returns to the same screen.
   The same comparison ticks are restored and the build is unchanged.
3. The route stack, build and saved builds survive process death through saved instance state.
4. The expanded layout puts the summary beside the content and stacks its actions vertically.
5. Every button and checkbox has at least the 48dp touch minimum, and every status has a
   symbol and a word.

Navigation and comprehension problems found while building the walk:

1. Choosing an item from a reason page returns to the reason page, not the part list. That
   keeps the context, but the journey ends one Back later than a user may expect.
2. The breadcrumb shows only the last three entries. Deep reason → catalog → detail chains
   hide where the user started.
3. Every change scrolls the page to the top, except comparison ticks. Removing a part low on
   a long part list moves the user away from that row.
4. "Unknown" (a check outcome) and "Unconfirmed" (the build state) are two different words
   for related ideas. Reviewers should judge whether that helps or confuses.
5. The prototype has two back stacks: the app stack and the inner prototype stack. A product
   build needs one model (#76) so that predictive back previews the right screen.

Untested hypotheses (need devices or people):

- Whether three bar actions fit on a 320dp phone at the largest font scale without truncation.
- TalkBack reading order, and whether the live-region status is too chatty while choosing.
- Whether people understand "known subtotal" and "partly priced" without the reason page.
- One-handed reach of the bar actions, and landscape phones that cross 600dp: a side pane
  with little height.
- Whether the "If chosen" preview on catalog rows is read before choosing.

## Not covered

- Real catalog, evaluation, pricing or capacity data (later issues and research #61).
- Durable saved builds: saved builds last for the session only. The library is #86 and
  storage is #67.
- Localisation (#65), the component library (#64), adaptive layouts beyond one breakpoint
  (#80), and system/error states such as offline or failed loads (#81).
- Optional tiers T3–T6, workload inputs and settings editors.
