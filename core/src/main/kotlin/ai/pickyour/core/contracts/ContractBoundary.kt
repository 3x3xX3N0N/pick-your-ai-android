package ai.pickyour.core.contracts

import ai.pickyour.core.importing.JsonRejection
import java.io.InputStream

/** The only contract version this consumer admits: frozen v1 (research #40). */
const val FROZEN_CONTRACT_VERSION = "1.0.0"
val SUPPORTED_CONTRACT_VERSIONS: Set<String> = setOf(FROZEN_CONTRACT_VERSION)

/** Where an untrusted document enters local authority. Recorded on rejections, never inferred. */
enum class ContractBoundarySource { NETWORK, STORAGE, IMPORT }

/**
 * Sanitized boundary failure classes. UNSUPPORTED_VERSION is explicit and distinct from a
 * schema mismatch so a caller can tell "a newer/other contract" from "a broken v1 document".
 */
enum class ContractBoundaryProblem { INVALID_INPUT, UNSUPPORTED_VERSION, SCHEMA_MISMATCH }

sealed interface ContractAdmission<out T> {
    data class Admitted<T>(val type: ContractDocumentType<T>, val source: ContractBoundarySource, val value: T) :
        ContractAdmission<T>

    /** Carries no input bytes, values, paths or library diagnostics. */
    data class Rejected(
        val document: FrozenDocument,
        val source: ContractBoundarySource,
        val problem: ContractBoundaryProblem,
        /** Present only for [ContractBoundaryProblem.INVALID_INPUT]. */
        val inputRejection: JsonRejection? = null,
    ) : ContractAdmission<Nothing>
}

internal sealed interface DecodeOutcome<out T> {
    data class Value<T>(val value: T) : DecodeOutcome<T>
    data class Problem(val problem: ContractBoundaryProblem, val rejection: JsonRejection? = null) :
        DecodeOutcome<Nothing>
}

private val unsupported = DecodeOutcome.Problem(ContractBoundaryProblem.UNSUPPORTED_VERSION)
private val mismatch = DecodeOutcome.Problem(ContractBoundaryProblem.SCHEMA_MISMATCH)
private fun invalid(reason: JsonRejection) = DecodeOutcome.Problem(ContractBoundaryProblem.INVALID_INPUT, reason)

/** One decoder instance per boundary; each decoder owns its bundled schema validator. */
internal class ContractDecoders {
    val build by lazy { FrozenBuildSnapshotDecoder() }
    val catalog by lazy { FrozenCatalogDecoder() }
    val cost by lazy { FrozenCostEstimateDecoder() }
    val graph by lazy { DependencyGraphDecoder() }
    val manifest by lazy { FrozenDeploymentManifestDecoder() }
    val report by lazy { FrozenEvaluationReportDecoder() }
    val event by lazy { FrozenEventDecoder() }
    val pricebook by lazy { FrozenPricebookDecoder() }
    val quality by lazy { QualityEvaluationRunDecoder() }
    val resources by lazy { ResourceEstimateDecoder() }
    val ruleset by lazy { FrozenRulesetDecoder() }
    val selection by lazy { FrozenSelectionDecoder() }
}

/**
 * A typed key for each of the thirteen frozen document entry points. The caller chooses the
 * expected type; input never selects its own schema, kind or decoder.
 */
class ContractDocumentType<out T> private constructor(
    val document: FrozenDocument,
    /** False only for Selection: its schema has no schema_version, so the enclosing contract supplies it. */
    val carriesVersion: Boolean,
    internal val decode: ContractDecoders.(InputStream, String) -> DecodeOutcome<T>,
) {
    override fun toString() = "ContractDocumentType(${document.schemaName})"

    companion object {
        private fun <T> of(document: FrozenDocument, decode: ContractDecoders.(InputStream) -> DecodeOutcome<T>) =
            ContractDocumentType(document, true) { input, _ -> decode(input) }

        val BUILD = of(FrozenDocument.BUILD) { when (val r = build.decode(it)) {
            is FrozenBuildDecoding.Decoded -> DecodeOutcome.Value(r.build)
            is FrozenBuildDecoding.InvalidInput -> invalid(r.reason)
            FrozenBuildDecoding.UnsupportedVersion -> unsupported
            FrozenBuildDecoding.SchemaMismatch -> mismatch
        } }
        val CATALOG = of(FrozenDocument.CATALOG) { fromCatalog(catalog.decodeSnapshot(it)) }
        val CATALOG_ITEM = of(FrozenDocument.CATALOG_ITEM) { fromCatalog(catalog.decodeItem(it)) }
        val COST_ESTIMATE = of(FrozenDocument.COST_ESTIMATE) { when (val r = cost.decode(it)) {
            is FrozenCostEstimateDecoding.Decoded -> DecodeOutcome.Value(r.estimate)
            is FrozenCostEstimateDecoding.InvalidInput -> invalid(r.reason)
            FrozenCostEstimateDecoding.UnsupportedVersion -> unsupported
            FrozenCostEstimateDecoding.SchemaMismatch -> mismatch
        } }
        val DEPENDENCY_GRAPH = of(FrozenDocument.DEPENDENCY_GRAPH) { when (val r = graph.decode(it)) {
            is DependencyGraphDecoding.Decoded -> DecodeOutcome.Value(r.graph)
            is DependencyGraphDecoding.InvalidInput -> invalid(r.reason)
            DependencyGraphDecoding.UnsupportedVersion -> unsupported
            DependencyGraphDecoding.SchemaMismatch -> mismatch
        } }
        val DEPLOYMENT_MANIFEST = of(FrozenDocument.DEPLOYMENT_MANIFEST) { when (val r = manifest.decode(it)) {
            is FrozenDeploymentManifestDecoding.Decoded -> DecodeOutcome.Value(r.manifest)
            is FrozenDeploymentManifestDecoding.InvalidInput -> invalid(r.reason)
            FrozenDeploymentManifestDecoding.UnsupportedVersion -> unsupported
            FrozenDeploymentManifestDecoding.SchemaMismatch -> mismatch
        } }
        val EVALUATION_REPORT = of(FrozenDocument.EVALUATION_REPORT) { when (val r = report.decode(it)) {
            is FrozenEvaluationReportDecoding.Decoded -> DecodeOutcome.Value(r.report)
            is FrozenEvaluationReportDecoding.InvalidInput -> invalid(r.reason)
            FrozenEvaluationReportDecoding.UnsupportedVersion -> unsupported
            FrozenEvaluationReportDecoding.SchemaMismatch -> mismatch
        } }
        val EVENT = of(FrozenDocument.EVENT) { when (val r = event.decode(it)) {
            is FrozenEventDecoding.Decoded -> DecodeOutcome.Value(r.event)
            is FrozenEventDecoding.InvalidInput -> invalid(r.reason)
            FrozenEventDecoding.UnsupportedVersion -> unsupported
            FrozenEventDecoding.SchemaMismatch -> mismatch
        } }
        val PRICEBOOK = of(FrozenDocument.PRICEBOOK) { when (val r = pricebook.decode(it)) {
            is FrozenPricebookDecoding.Decoded -> DecodeOutcome.Value(r.pricebook)
            is FrozenPricebookDecoding.InvalidInput -> invalid(r.reason)
            FrozenPricebookDecoding.UnsupportedVersion -> unsupported
            FrozenPricebookDecoding.SchemaMismatch -> mismatch
        } }
        val QUALITY_EVALUATION_RUN = of(FrozenDocument.QUALITY_EVALUATION_RUN) { when (val r = quality.decode(it)) {
            is QualityRunDecoding.Decoded -> DecodeOutcome.Value(r.run)
            is QualityRunDecoding.InvalidInput -> invalid(r.reason)
            QualityRunDecoding.UnsupportedVersion -> unsupported
            QualityRunDecoding.SchemaMismatch -> mismatch
        } }
        val RESOURCE_ESTIMATE = of(FrozenDocument.RESOURCE_ESTIMATE) { when (val r = resources.decode(it)) {
            is ResourceEstimateDecoding.Decoded -> DecodeOutcome.Value(r.estimate)
            is ResourceEstimateDecoding.InvalidInput -> invalid(r.reason)
            ResourceEstimateDecoding.UnsupportedVersion -> unsupported
            ResourceEstimateDecoding.SchemaMismatch -> mismatch
        } }
        val RULESET = of(FrozenDocument.RULESET) { when (val r = ruleset.decode(it)) {
            is FrozenRulesetDecoding.Decoded -> DecodeOutcome.Value(r.ruleset)
            is FrozenRulesetDecoding.InvalidInput -> invalid(r.reason)
            FrozenRulesetDecoding.UnsupportedVersion -> unsupported
            FrozenRulesetDecoding.SchemaMismatch -> mismatch
        } }
        val SELECTION = ContractDocumentType(FrozenDocument.SELECTION, false) { input, version ->
            when (val r = selection.decode(input, version)) {
                is FrozenSelectionDecoding.Decoded -> DecodeOutcome.Value(r.selection)
                is FrozenSelectionDecoding.InvalidInput -> invalid(r.reason)
                FrozenSelectionDecoding.UnsupportedVersion -> unsupported
                FrozenSelectionDecoding.SchemaMismatch -> mismatch
            }
        }

        /** Exactly one type per [FrozenDocument]; a missing entry fails class initialization. */
        val ALL: List<ContractDocumentType<*>> = listOf(
            BUILD, CATALOG_ITEM, CATALOG, COST_ESTIMATE, DEPENDENCY_GRAPH, DEPLOYMENT_MANIFEST, EVALUATION_REPORT,
            EVENT, PRICEBOOK, QUALITY_EVALUATION_RUN, RESOURCE_ESTIMATE, RULESET, SELECTION,
        ).also { types -> check(types.map { it.document } == FrozenDocument.entries) }

        private fun <T> fromCatalog(result: FrozenCatalogDecoding<T>): DecodeOutcome<T> = when (result) {
            is FrozenCatalogDecoding.Decoded -> DecodeOutcome.Value(result.value)
            is FrozenCatalogDecoding.InvalidInput -> invalid(result.reason)
            FrozenCatalogDecoding.UnsupportedVersion -> unsupported
            FrozenCatalogDecoding.SchemaMismatch -> mismatch
        }
    }
}

/**
 * The single admission point for frozen contract documents arriving from the network, durable
 * storage or a user import. Every entry runs the bounded reader, an explicit version check and
 * the bundled strict schema before a typed immutable value is returned. Unknown kinds/enums,
 * extra fields, non-string decimals and other versions are rejected; there is no fallback,
 * default injection or best-effort partial value.
 *
 * [contractVersion] is the version the transport or container asserts (for example the `/v1`
 * API base or a stored record's contract version). Self-versioned documents must also carry a
 * matching `schema_version`. Selection has no `schema_version`, so a missing [contractVersion]
 * is an unsupported-version outcome rather than an assumption. Streams stay caller-owned; call
 * off the UI thread and supply transport timeouts at the caller.
 */
class ContractBoundary {
    private val decoders = ContractDecoders()

    fun <T> admit(
        type: ContractDocumentType<T>,
        input: InputStream,
        source: ContractBoundarySource,
        contractVersion: String? = null,
    ): ContractAdmission<T> {
        fun reject(problem: ContractBoundaryProblem, rejection: JsonRejection? = null) =
            ContractAdmission.Rejected(type.document, source, problem, rejection)
        if (contractVersion != null && contractVersion !in SUPPORTED_CONTRACT_VERSIONS)
            return reject(ContractBoundaryProblem.UNSUPPORTED_VERSION)
        if (!type.carriesVersion && contractVersion == null) return reject(ContractBoundaryProblem.UNSUPPORTED_VERSION)
        return when (val outcome = type.decode(decoders, input, contractVersion ?: FROZEN_CONTRACT_VERSION)) {
            is DecodeOutcome.Value -> ContractAdmission.Admitted(type, source, outcome.value)
            is DecodeOutcome.Problem -> reject(outcome.problem, outcome.rejection)
        }
    }
}
