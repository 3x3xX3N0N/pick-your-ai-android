# Contract boundary admission

Engineering supplement for criterion 21.1 of
[Android #21](https://github.com/Pick-Your-AI/pick-your-ai-android/issues/21):
"validate canonical kinds, enums, decimal strings and unknown values at API/storage
boundaries". It consumes the [frozen v1 baseline](CONTRACT_ADOPTION.md) and its
[import evidence](CONTRACT_IMPORT_EVIDENCE.md) unchanged. It adopts no successor
contract, changes no wire rule and is not receiving acceptance.

## One admission point

[`ContractBoundary`](../core/src/main/kotlin/ai/pickyour/core/contracts/ContractBoundary.kt)
is the single entry for frozen documents that arrive from the network, durable storage
or a user import (`ContractBoundarySource`). The caller names the expected
`ContractDocumentType` (one per frozen document schema, 13 in total). The input never
selects its own schema or decoder. Each admission runs the existing per-document
decoders in this order:

1. Bounded UTF-8 JSON with unique keys and EOF (`BoundedJsonReader`).
2. Version: `SUPPORTED_CONTRACT_VERSIONS = {"1.0.0"}`. A transport or container that
   claims another contract version is rejected before any bytes are read. A document
   whose `schema_version` is missing, non-string or different is rejected.
   Selection has no `schema_version`, so it is admitted only with an explicit enclosing
   contract version. A missing enclosing version is rejected as unsupported.
3. Strict bundled frozen schema: closed fields, canonical kinds, enums, decimal-string
   patterns and formats.
4. A typed immutable value. Decimal values keep their original string, and `unknown`
   enum members (for example cost `coverage`, catalog `billing_class`, finding
   `outcome`) stay `unknown`.

Results are `Admitted(type, source, value)` or
`Rejected(document, source, problem, inputRejection?)`, where `problem` is one of
`INVALID_INPUT`, `UNSUPPORTED_VERSION` or `SCHEMA_MISMATCH`. Rejections carry no input
values, paths or library diagnostics. There is no fallback, default injection or
partial value.

## Storage boundary

[`ContractDocumentStore`](../core/src/main/kotlin/ai/pickyour/core/contracts/ContractDocumentStore.kt)
is an SDK-free JVM file store. `:data` roots it in no-backup app storage through
`DataGraph.contractStore()` and `AppDirectories.contracts`.

- `put` admits the exact bytes with the caller's origin and persists those original
  bytes only when they are admitted. Money such as `"576.000000000000"` is stored and
  re-read byte for byte.
- `get` re-admits the stored bytes with source `STORAGE` on every read. A tampered,
  truncated or other-version file becomes an explicit rejection. The store neither
  deletes nor repairs it. An absent key is `Missing`, never a default value.
- Writes go through a temporary sibling and an atomic move, so a rejected or
  interrupted write keeps the previous document.
- Keys are local identifiers (`[A-Za-z0-9][A-Za-z0-9._-]{0,127}`), and a key cannot
  escape the store. Selection has no standalone record; it is stored inside its Build.

## Network and import boundaries

No network client or file-import flow exists in this repository yet. Those belong to
[#58](https://github.com/Pick-Your-AI/pick-your-ai-android/issues/58) and
[#30](https://github.com/Pick-Your-AI/pick-your-ai-android/issues/30). Their adapters
pass the response or file stream to `ContractBoundary.admit` with source `NETWORK` or
`IMPORT`. A `/v1` API response passes `contractVersion = "1.0.0"`. This document does
not claim that those adapters exist or have been exercised.

## Model parity ("regenerate and compare")

The Kotlin models are handwritten, so the comparison step is
[`ContractModelParityTest`](../core/src/test/kotlin/ai/pickyour/core/contracts/ContractModelParityTest.kt).
It re-derives every closed wire enum (39 Kotlin enums) from the bundled frozen schemas
at fixed JSON pointers and compares the values in order. A source scan fails when a
new contracts enum is not in the table. A further check confirms that the 29-kind list
is identical in catalog item, selection, dependency graph and ruleset. A successor
schema that widens an enum therefore fails until the model, fixtures and consumers
are updated together under the [revision handoff](CONTRACT_REVISION_HANDOFF.md).

## Tests

| Test | Covers |
| --- | --- |
| `ContractBoundaryTest` | All 13 types admit synthetic positives from each source. Extra fields, other/missing/numeric versions, transport version, Selection without a version, malformed JSON, unknown kinds, unknown enums, non-string or exponent money, exact decimal and `unknown` preservation, and sanitized rejections. |
| `ContractDocumentStoreTest` | Byte-exact round trip, all self-versioned examples, rejected writes that keep the old file, tampered and other-version reads, missing keys, key escape and Selection exclusion, and the size limit. |
| `ContractModelParityTest` | The enum/schema parity described above. |
| `:data` `ContractStoreWiringTest` | The no-backup root and admission across `AndroidDataGraph` instances (Robolectric, SDK 28). |

These are local JVM and Robolectric results on synthetic fixtures. They provide no
emulator, device, network or production evidence.
