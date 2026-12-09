package ai.pickyour.core.prototype

import ai.pickyour.core.contracts.FrozenCatalogKind
import ai.pickyour.core.contracts.FrozenCostCoverage
import ai.pickyour.core.contracts.FrozenFindingOutcome
import ai.pickyour.core.contracts.FrozenFindingSeverity
import java.math.BigDecimal

/** The headline a persistent summary shows. Several conditions can hold; this is the most urgent. */
enum class PrototypeBuildState { EMPTY, INCOMPATIBLE, INCOMPLETE, UNKNOWN, CHECKS_PASSED }

/** One scripted rule applied to the current build. */
data class PrototypeFinding(
    val rule: PrototypeRule,
    val outcome: FrozenFindingOutcome,
    val severity: FrozenFindingSeverity,
    val reason: String,
    val remediation: String?,
) {
    val kinds: List<FrozenCatalogKind> get() = listOf(rule.first, rule.second)
}

/** One part-list row with its chosen item and the most severe outcome touching the slot. */
data class PrototypeSlotRow(val slot: PrototypeSlot, val item: PrototypeItem?, val outcome: FrozenFindingOutcome?)

/** Known subtotal plus what is unpriced; a missing price is never treated as zero. */
data class PrototypeCost(
    val knownSubtotalUsd: BigDecimal,
    val pricedItems: List<PrototypeItem>,
    val unpricedItems: List<PrototypeItem>,
    val coverage: FrozenCostCoverage,
)

data class PrototypeSummary(
    val build: PrototypeBuild,
    val state: PrototypeBuildState,
    val rows: List<PrototypeSlotRow>,
    val findings: List<PrototypeFinding>,
    val missingRequired: List<PrototypeSlot>,
    val cost: PrototypeCost,
) {
    fun finding(ruleId: String): PrototypeFinding? = findings.firstOrNull { it.rule.id == ruleId }
    fun count(outcome: FrozenFindingOutcome): Int = findings.count { it.outcome == outcome }

    companion object {
        /** Most severe first: a fail outranks unknown, which outranks skipped and pass. */
        private val SEVERITY_ORDER = listOf(
            FrozenFindingOutcome.FAIL, FrozenFindingOutcome.UNKNOWN, FrozenFindingOutcome.SKIPPED, FrozenFindingOutcome.PASS,
        )

        fun of(build: PrototypeBuild): PrototypeSummary {
            val findings = PrototypeCatalog.rules.map { evaluate(it, build) }
            val rows = PrototypeCatalog.slots.map { slot ->
                val item = build.itemFor(slot.kind)
                val outcome = if (item == null) null else findings.filter { slot.kind in it.kinds }
                    .map { it.outcome }.filter { it != FrozenFindingOutcome.SKIPPED }
                    .minByOrNull(SEVERITY_ORDER::indexOf)
                PrototypeSlotRow(slot, item, outcome)
            }
            val missing = PrototypeCatalog.slots.filter { it.required && build.itemFor(it.kind) == null }
            val state = when {
                build.isEmpty -> PrototypeBuildState.EMPTY
                findings.any { it.outcome == FrozenFindingOutcome.FAIL } -> PrototypeBuildState.INCOMPATIBLE
                missing.isNotEmpty() -> PrototypeBuildState.INCOMPLETE
                findings.any { it.outcome == FrozenFindingOutcome.UNKNOWN } -> PrototypeBuildState.UNKNOWN
                else -> PrototypeBuildState.CHECKS_PASSED
            }
            return PrototypeSummary(build, state, rows, findings.sortedBy { SEVERITY_ORDER.indexOf(it.outcome) },
                missing, cost(build, missing))
        }

        private fun evaluate(rule: PrototypeRule, build: PrototypeBuild): PrototypeFinding {
            val a = build.itemFor(rule.first)
            val b = build.itemFor(rule.second)
            if (a == null || b == null) {
                return PrototypeFinding(rule, FrozenFindingOutcome.SKIPPED, FrozenFindingSeverity.INFO,
                    "Not checked until both kinds are chosen.", null)
            }
            val result = rule.scripted[a.id to b.id] ?: rule.otherwise
            return PrototypeFinding(rule, result.outcome, result.severity, result.reason, result.remediation)
        }

        private fun cost(build: PrototypeBuild, missing: List<PrototypeSlot>): PrototypeCost {
            val chosen = PrototypeCatalog.slots.mapNotNull { build.itemFor(it.kind) }
            val (priced, unpriced) = chosen.partition { it.price.isKnown }
            val subtotal = priced.fold(BigDecimal.ZERO) { sum, item -> sum + item.price.knownMonthlyUsd!! }
            val coverage = when {
                priced.isEmpty() -> FrozenCostCoverage.UNKNOWN
                unpriced.isEmpty() && missing.isEmpty() -> FrozenCostCoverage.COMPLETE
                else -> FrozenCostCoverage.PARTIAL
            }
            return PrototypeCost(subtotal, priced, unpriced, coverage)
        }
    }
}

/** One candidate in a side-by-side comparison, with what choosing it would do to the build. */
data class PrototypeCandidate(val item: PrototypeItem, val chosen: Boolean, val stateIfChosen: PrototypeBuildState,
                              val outcomeIfChosen: FrozenFindingOutcome?)

object PrototypeComparison {
    const val MAX_ITEMS = 3

    /** Compares up to [MAX_ITEMS] items of one kind against [build]. Foreign or unknown ids are dropped. */
    fun of(build: PrototypeBuild, kind: FrozenCatalogKind, itemIds: List<String>): List<PrototypeCandidate> =
        itemIds.distinct().mapNotNull(PrototypeCatalog::item).filter { it.kind == kind }.take(MAX_ITEMS).map { item ->
            val summary = PrototypeSummary.of(build.choose(item.id))
            PrototypeCandidate(item, build.itemFor(kind)?.id == item.id, summary.state,
                summary.rows.first { it.slot.kind == kind }.outcome)
        }
}
