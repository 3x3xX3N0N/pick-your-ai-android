# Share/import and API adversarial review (Android #31, prototype)

Status: **prototype evidence from the private mirror**, offered to
[Android #31](https://github.com/Pick-Your-AI/pick-your-ai-android/issues/31). It is not an
acceptance record, does not name reviewers, and claims no installed, emulator, physical-device,
server or release-candidate result. The canonical delivery record remains
`docs/delivery/android/work-packages/14.05.md` in `Pick-Your-AI/pickyour.ai`.

Inputs: the accepted [data inventory and threat model](DATA_INVENTORY_AND_THREAT_MODEL.md)
(flows F04/F05/F06/F11, boundary B3, threats T02/T03/T04/T07/T09/T11). Synthetic fixtures only;
no real catalog, price, account or share data.

## Scope tested and scope restrictions

| Issue area | What exists in this source | Result here |
| --- | --- | --- |
| Imported data | `BoundedJsonReader`, `FrozenSchemaValidator`, `SnapshotBundleCodec`, `LocalDraftStore` | Tested (ADV-IMP, ADV-SNP). |
| Source URLs / external navigation | `ExternalLinkPolicy`; preview `CatalogSourceNavigation` dispatch | Tested (ADV-NAV, ADV-APP-06). |
| Object access by identifier | `PreviewDraftId`, `ArtifactHash`, `Destination` ids from saved state | Tested (ADV-SNP-05, ADV-APP-04/05). |
| Inbound share/import/link intents | `:app` manifest: launcher only | Tested that none resolve (ADV-APP-01..03). |
| Share identifiers, revocation, cross-user access, API parameters, server responses | **Absent**: no account, share, sync or service code exists (owner decision: guest-local scope; #35/#95/#118 undecided) | **Not tested. Reviewed scope restriction**, not a pass. T04 stays open until a service and share design exist. |

The second acceptance criterion ("unauthorized requests cannot read or modify protected builds
or bypass share revocation") is only met vacuously in this build: there is no remote object,
share link or protected build to request. No result here should be read as a server-side result.

## Recorded case catalog

All cases are deterministic (fixed seeds, no network, ephemeral loopback port only, no sleeps).
Each hostile case is paired with an adjacent valid use case in the same test.

| ID | Threat | Hostile input | Expected and observed | Test |
| --- | --- | --- | --- | --- |
| ADV-IMP-01 | T02 | `schema_version` set to `2.0.0`, `1.0.1`, padded, prefixed, empty, null, number, or removed, for all 11 frozen examples | `SchemaMismatch`; original example `Valid` | `core/.../importing/ImportPayloadAdversarialTest` |
| ADV-IMP-02 | T02 | 660 structured mutations (seed `31000+n`): remove/replace/add values, huge strings, `1E+400`, sentinel secrets | Typed result only; no sentinel in result; no network connection | same |
| ADV-IMP-03 | T02 | 880 byte overwrites, bit flips, JSON-significant bytes and truncations (seed `3100+n`) | Typed `JsonInputResult`/`FrozenValidation`; nothing thrown | same |
| ADV-IMP-04 | T02/T11 | 10,000-deep nesting, 200,001-element array, `1e999999999`, 20,000-char string, endless stream claiming `available()=2` | `LIMIT_EXCEEDED`; at most `maxBytes + 1` bytes consumed | same |
| ADV-IMP-05 | T02/T03 | Duplicate and escape-aliased keys, BOM, UTF-16, NUL, two roots, lone surrogate, single quotes, `NaN`, comments, each carrying a secret sentinel | Rejected; no sentinel in output; validator `InvalidInput` | same |
| ADV-IMP-06 | T02 | Script, `javascript:`, SQL, `${jndi:...}`, template, traversal, `intent:`, RTL override, secret strings as build `name` | Preserved byte-for-byte as inert text; still `Valid`; diagnostics redacted | same |
| ADV-IMP-07 | T07 | Input `$schema`/`$ref`/`$id` and `source_uri` pointing at a loopback listener | No connection accepted by the listener | same |
| ADV-IMP-08 | T07 | `javascript:`, `file:`, `content:`, `intent:`, `data:`, `http:` and loopback URLs in catalog `provenance.source_uri` | Frozen schema says `Valid` (finding R-1); `ExternalLinkPolicy` rejects every one | same |
| ADV-SNP-01 | T02/T09 | 400 structured mutations of bundle manifest or members with **recomputed digests** (seed 3101) | `ArchiveFormatFailure` or a snapshot whose build and every artifact pass frozen validation; caller bytes unchanged | `core/.../drafts/SnapshotImportAdversarialTest` |
| ADV-SNP-02 | T02 | 300 byte corruptions (seed 3102), future framing version, negative/huge metadata length, trailing byte, oversize | Typed failure (`UNSUPPORTED_VERSION` for version 2); no exception message | same |
| ADV-SNP-03 | T02 | Member with `schema_version: 2.0.0`; smuggled `../../files/payload` member | `UNSUPPORTED_VERSION`; smuggled member rejected; nothing written | same |
| ADV-SNP-04 | T02/T09 | 40 corruptions of the stored draft revision on disk (seed 3104), then a blind save | `DraftLoad.Failed`; blind save not `Saved`; corrupt bytes not silently replaced; original restores | same |
| ADV-SNP-05 | T09 | Traversal, NUL, newline, case and length variants of draft ids and digests | `IllegalArgumentException` without echoing the value | same |
| ADV-NAV-01 | T07 | 17 schemes x 25 authorities x 10 tails (4,250 URLs): userinfo, ports, trailing dots, encoded delimiters, IP forms, punycode/homoglyph, NUL, backslash, CRLF, RTL | Only 42 exact-host `https` forms accepted; `java.net.URL` agrees on host and userinfo | `core/.../navigation/ExternalLinkAdversarialTest` |
| ADV-NAV-02 | T03 | Secret in query, fragment, userinfo, scheme-specific part, over-length input | Never in any decision string | same |
| ADV-NAV-03 | T07 | All scheme/authority combinations against the default policy | All rejected | same |
| ADV-APP-01 | B3 | Package manifest | Only `MainActivity` exported; no services, receivers, providers or permissions; backup off | `app/.../InboundSurfaceAdversarialTest` |
| ADV-APP-02 | B3/T04/T07 | `VIEW` https/http/custom/javascript/content, `SEND` text/json, `SEND_MULTIPLE`, `OPEN_DOCUMENT` | None resolve to the app; launcher still resolves. Adding a `VIEW` or `SEND` filter fails this case (checked by temporary manifest change) | same |
| ADV-APP-03 | B3/T02 | Those intents launched explicitly and via `onNewIntent`, with forged navigation extras and a secret | Home, no back stack, no onward activity, no draft directory created, no sentinel shown | same |
| ADV-APP-04 | T09 | Forged saved state: huge/negative/mismatched count, unknown or traversal area, missing root, 17 args, 257-char id, non-string id, 33 entries, string count | Falls back to Home without crashing; a valid saved stack still restores | same |
| ADV-APP-05 | T07 | HTML anchor, URL, `intent:`, RTL override and secret as a restored item id | Rendered as plain text: no movement method, no autolink, no `URLSpan`, no activity started | same |
| ADV-APP-06 | T07 | 576 generated links through `android.net.Uri` and an `ACTION_VIEW` intent, as `CatalogSourceNavigation` dispatches | Every accepted link keeps `https`, the exact host, no userinfo, port -1/443 and the same path | same |

## Findings and dispositions

No case required a product code change: every hostile input failed predictably with a typed
result, without code execution, privileged navigation, secret echo or changed durable state.
The review records these limits instead:

- **R-1 (scope note, frozen contract).** Frozen v1 `format: uri` checks syntax only, so
  `javascript:`, `file:`, `content:`, `intent:`, `http:` and loopback URLs are schema-valid in
  `provenance.source_uri` and the other URI fields. Contract validity is not navigation
  authority. Every source link must go through `ExternalLinkPolicy` (closed by default) and a
  user confirmation, as `CatalogSourceNavigation` already does. A schema change would need
  research #40; none is proposed here.
- **R-2 (scope note).** An accepted link can still carry foreign query values such as
  `?next=https://evil.test` or encoded CRLF in its path. Those reach only the allowlisted host's
  browser page. Redirect handling at that host is out of the client's control (threat model T07).
- **R-3 (scope note, future import).** Snapshot digests prove integrity, not origin: anyone can
  recompute them (ADV-SNP-01). The decoder still requires frozen validation and exact
  projection equality. The future import path (#30) must treat a decoded bundle as a proposed
  new draft that needs explicit acceptance, never as trusted state.
- **R-4 (guard).** The app accepts no share, import or link intents today. ADV-APP-02 fails as
  soon as a filter is added, so enabling App Links (#124) or Files import (#30) must update this
  suite deliberately along with verified-link and URI-grant tests.

## Reproduce

```sh
./gradlew --no-daemon :core:test --tests '*AdversarialTest'
./gradlew --no-daemon -PandroidPreview=true :app:testDebugUnitTest --tests '*InboundSurfaceAdversarialTest'
```

A failing generated case names its seed and iteration, and rerunning the test replays it exactly.

## Not covered (evidence still required)

- Server responses, share enumeration, revocation, expiry, cache replay and cross-user access
  (T04). These need the service and share decisions (#35, #95, #118).
- Document-provider transport: cancellation, URI-grant lifetime, export preview (T03, #30).
- Emulator, physical-device, controlled release candidate and verified App Links. None ran here.
