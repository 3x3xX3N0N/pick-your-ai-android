package ai.pickyour.core.prototype

import ai.pickyour.core.contracts.FrozenCatalogBillingClass
import ai.pickyour.core.contracts.FrozenCatalogKind
import ai.pickyour.core.contracts.FrozenCatalogTier
import ai.pickyour.core.contracts.FrozenFindingOutcome
import ai.pickyour.core.contracts.FrozenFindingSeverity
import ai.pickyour.core.evidence.FrozenVerificationStatus
import java.math.BigDecimal

/*
 * Android #29 information-architecture prototype. Everything in this package is SYNTHETIC,
 * scripted review material: items, prices and findings are invented to exercise empty,
 * incomplete, incompatible, unknown and partial-price states. Nothing here evaluates real
 * compatibility, replaces core.evaluation/core.pricing, or is a production fact. Vocabulary
 * (kinds, tiers, billing classes, outcomes, severities, verification) is the frozen v1 one.
 */

/** One part-list row: a component kind the prototype build can fill. */
data class PrototypeSlot(val kind: FrozenCatalogKind, val tier: FrozenCatalogTier, val required: Boolean)

/** Synthetic price. [monthlyUsd] is present only for METERED, and null means "not measured". */
data class PrototypePrice(val billing: FrozenCatalogBillingClass, val monthlyUsd: BigDecimal?) {
    init {
        require(monthlyUsd == null || billing == FrozenCatalogBillingClass.METERED) { "Only metered prices carry an amount" }
        require(monthlyUsd == null || monthlyUsd.signum() >= 0) { "Negative price" }
    }

    /** Known cost for totals: free/included are zero, metered needs an amount, unknown never counts. */
    val knownMonthlyUsd: BigDecimal?
        get() = when (billing) {
            FrozenCatalogBillingClass.FREE, FrozenCatalogBillingClass.INCLUDED -> BigDecimal.ZERO
            FrozenCatalogBillingClass.METERED -> monthlyUsd
            FrozenCatalogBillingClass.UNKNOWN -> null
        }

    val isKnown: Boolean get() = knownMonthlyUsd != null
}

/** Where a synthetic fact claims to come from. Synthetic sources are never verified. */
data class PrototypeEvidence(
    val source: String,
    val verification: FrozenVerificationStatus,
    val checkedAt: String,
    val note: String,
)

/** A synthetic catalog row. Capacity is never measured in the prototype (see [capacityMeasured]). */
data class PrototypeItem(
    val id: String,
    val kind: FrozenCatalogKind,
    val name: String,
    val blurb: String,
    val price: PrototypePrice,
    val evidence: PrototypeEvidence,
) {
    /** Capacity data does not exist yet (research #61); every row shows it as unknown. */
    val capacityMeasured: Boolean get() = false
}

/** A scripted result for one rule and one pair of chosen items. */
data class ScriptedResult(
    val outcome: FrozenFindingOutcome,
    val severity: FrozenFindingSeverity,
    val reason: String,
    val remediation: String? = null,
)

/**
 * A scripted pairwise rule between two kinds. When either kind is empty the rule is SKIPPED;
 * otherwise the pair's scripted result applies, falling back to [otherwise].
 */
data class PrototypeRule(
    val id: String,
    val title: String,
    val first: FrozenCatalogKind,
    val second: FrozenCatalogKind,
    val otherwise: ScriptedResult,
    val scripted: Map<Pair<String, String>, ScriptedResult> = emptyMap(),
) {
    init { require(first != second) { "A rule relates two different kinds" } }
}

/** The synthetic data set behind every prototype screen. */
object PrototypeCatalog {
    const val SOURCE = "Synthetic prototype fixture (Android #29)"
    const val CHECKED_AT = "2026-12-08"

    val slots: List<PrototypeSlot> = listOf(
        PrototypeSlot(FrozenCatalogKind.WORKLOAD, FrozenCatalogTier.T0, required = true),
        PrototypeSlot(FrozenCatalogKind.DEPLOYMENT_MODE, FrozenCatalogTier.T0, required = true),
        PrototypeSlot(FrozenCatalogKind.MODEL, FrozenCatalogTier.T1, required = true),
        PrototypeSlot(FrozenCatalogKind.ACCELERATOR, FrozenCatalogTier.T2, required = true),
        PrototypeSlot(FrozenCatalogKind.INFERENCE_ENGINE, FrozenCatalogTier.T2, required = true),
        PrototypeSlot(FrozenCatalogKind.STORAGE, FrozenCatalogTier.T2, required = false),
    )

    private fun evidence(note: String) =
        PrototypeEvidence(SOURCE, FrozenVerificationStatus.UNVERIFIED, CHECKED_AT, note)

    private fun metered(amount: String) = PrototypePrice(FrozenCatalogBillingClass.METERED, BigDecimal(amount))
    private val free = PrototypePrice(FrozenCatalogBillingClass.FREE, null)
    private val included = PrototypePrice(FrozenCatalogBillingClass.INCLUDED, null)
    private val unpriced = PrototypePrice(FrozenCatalogBillingClass.UNKNOWN, null)
    private val meteredUnmeasured = PrototypePrice(FrozenCatalogBillingClass.METERED, null)

    val items: List<PrototypeItem> = listOf(
        PrototypeItem("synthetic-workload-1", FrozenCatalogKind.WORKLOAD, "Synthetic chat assistant",
            "Short interactive answers for a small team.", free, evidence("Invented workload profile.")),
        PrototypeItem("synthetic-workload-2", FrozenCatalogKind.WORKLOAD, "Synthetic document summaries",
            "Batch summaries of long documents.", free, evidence("Invented workload profile.")),
        PrototypeItem("synthetic-deployment-1", FrozenCatalogKind.DEPLOYMENT_MODE, "Synthetic self-hosted",
            "Runs on hardware you operate.", free, evidence("Invented deployment mode.")),
        PrototypeItem("synthetic-deployment-2", FrozenCatalogKind.DEPLOYMENT_MODE, "Synthetic managed service",
            "Runs on a hosted platform.", included, evidence("Invented deployment mode.")),
        PrototypeItem("synthetic-model-1", FrozenCatalogKind.MODEL, "Synthetic compact model",
            "Small open-weight model for short prompts.", free, evidence("Invented model card.")),
        PrototypeItem("synthetic-model-2", FrozenCatalogKind.MODEL, "Synthetic large model",
            "Large model with a long context window.", unpriced,
            evidence("Invented model card; no licence price recorded.")),
        PrototypeItem("synthetic-accelerator-1", FrozenCatalogKind.ACCELERATOR, "Synthetic small accelerator",
            "Entry accelerator with a small declared memory.", metered("120.00"), evidence("Invented rental rate.")),
        PrototypeItem("synthetic-accelerator-2", FrozenCatalogKind.ACCELERATOR, "Synthetic large accelerator",
            "Accelerator with a large declared memory.", meteredUnmeasured,
            evidence("Invented rental listing; the rate was not recorded.")),
        PrototypeItem("synthetic-engine-1", FrozenCatalogKind.INFERENCE_ENGINE, "Synthetic serving engine",
            "General-purpose model server.", free, evidence("Invented engine profile.")),
        PrototypeItem("synthetic-engine-2", FrozenCatalogKind.INFERENCE_ENGINE, "Synthetic edge runtime",
            "Lightweight runtime for small models only.", free, evidence("Invented engine profile.")),
        PrototypeItem("synthetic-storage-1", FrozenCatalogKind.STORAGE, "Synthetic object store",
            "Holds model files and logs.", metered("8.50"), evidence("Invented storage rate.")),
    )

    private val pass = ScriptedResult(FrozenFindingOutcome.PASS, FrozenFindingSeverity.INFO,
        "The synthetic records declare a supported pairing.")

    val rules: List<PrototypeRule> = listOf(
        PrototypeRule(
            "prototype-memory-fit", "Model fits accelerator memory",
            FrozenCatalogKind.MODEL, FrozenCatalogKind.ACCELERATOR,
            otherwise = ScriptedResult(FrozenFindingOutcome.UNKNOWN, FrozenFindingSeverity.WARNING,
                "Memory use has not been measured for this pairing, so the fit cannot be confirmed.",
                "Treat the fit as unconfirmed until measured capacity evidence exists."),
            scripted = mapOf(
                ("synthetic-model-2" to "synthetic-accelerator-1") to ScriptedResult(
                    FrozenFindingOutcome.FAIL, FrozenFindingSeverity.ERROR,
                    "The synthetic large model declares more memory than the small accelerator provides.",
                    "Choose the synthetic large accelerator, or the synthetic compact model."),
            ),
        ),
        PrototypeRule(
            "prototype-engine-supports-model", "Engine can serve the model",
            FrozenCatalogKind.INFERENCE_ENGINE, FrozenCatalogKind.MODEL,
            otherwise = pass,
            scripted = mapOf(
                ("synthetic-engine-2" to "synthetic-model-2") to ScriptedResult(
                    FrozenFindingOutcome.FAIL, FrozenFindingSeverity.ERROR,
                    "The synthetic edge runtime only serves small models.",
                    "Choose the synthetic serving engine, or the synthetic compact model."),
            ),
        ),
        PrototypeRule(
            "prototype-deployment-hosts-accelerator", "Deployment mode can host the accelerator",
            FrozenCatalogKind.DEPLOYMENT_MODE, FrozenCatalogKind.ACCELERATOR,
            otherwise = pass,
        ),
    )

    /** Plain-language assumptions shown wherever totals or statuses appear. */
    val assumptions: List<String> = listOf(
        "All items, prices and findings are synthetic prototype data, not catalog facts.",
        "Prices are monthly US dollar figures before tax; unpriced items are not counted as zero.",
        "Capacity (memory, speed) is not measured for any item.",
        "Findings are scripted for this prototype; they are not an evaluation of a real build.",
    )

    private val byId = items.associateBy { it.id }

    init {
        require(byId.size == items.size) { "Duplicate prototype item id" }
        require(items.all { it.id.startsWith("synthetic-") }) { "Prototype ids must be synthetic" }
        val kinds = slots.map { it.kind }.toSet()
        require(items.all { it.kind in kinds }) { "Item kind without a slot" }
        rules.forEach { rule ->
            rule.scripted.keys.forEach { (a, b) ->
                require(byId[a]?.kind == rule.first && byId[b]?.kind == rule.second) { "Bad scripted pair in ${rule.id}" }
            }
        }
    }

    fun item(id: String): PrototypeItem? = byId[id]
    fun slot(kind: FrozenCatalogKind): PrototypeSlot? = slots.firstOrNull { it.kind == kind }
    fun itemsFor(kind: FrozenCatalogKind): List<PrototypeItem> = items.filter { it.kind == kind }
    fun rule(id: String): PrototypeRule? = rules.firstOrNull { it.id == id }
}
