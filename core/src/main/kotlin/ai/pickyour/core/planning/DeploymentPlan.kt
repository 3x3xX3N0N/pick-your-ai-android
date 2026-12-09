package ai.pickyour.core.planning

import ai.pickyour.core.contracts.FrozenCostCoverage
import ai.pickyour.core.drafts.DraftContent
import ai.pickyour.core.evaluation.DraftRuleFinding
import ai.pickyour.core.invalidation.DeploymentMode
import java.util.Collections

private fun <T> frozen(values: List<T>): List<T> = Collections.unmodifiableList(values.toList())

/** A readiness finding retained verbatim. Outcome "unknown" stays unknown; it is never shown as a pass. */
data class PlanFinding(val ruleId: String, val outcome: String, val severity: String, val message: String) {
    companion object {
        fun of(finding: DraftRuleFinding) = PlanFinding(finding.ruleId, finding.outcome, finding.severity, finding.message)
    }
}

/** A recorded setting value: exported as entered, or withheld with a reason. Withheld values are never held. */
sealed interface PlanValue {
    data class Exported(val json: String) : PlanValue
    data class Withheld(val reason: String) : PlanValue
}

/** One recorded planning selection. Selection notes and extensions are private and never copied. */
class PlanSelection internal constructor(
    val selectionId: String,
    val kind: String,
    val catalogItemId: String,
    val catalogItemVersion: String,
    val role: String,
    val enabled: Boolean,
    settings: Map<String, PlanValue>,
) {
    val settings: Map<String, PlanValue> = Collections.unmodifiableMap(LinkedHashMap(settings))
    override fun toString() = "PlanSelection($kind)"
}

/** An operation the plan names but the app never performs. It is a label, not a command. */
data class PlanOperation(val id: String, val label: String) {
    val status: String get() = STATUS
    companion object {
        const val STATUS = "Not performed by this app - requires separate authorization; no command is provided"
    }
}

/** Caller-supplied planning inputs. Mode is resolved from the catalog by the caller; null means unknown. */
class DeploymentPlanInput(
    val content: DraftContent,
    val mode: DeploymentMode?,
    findings: List<PlanFinding> = emptyList(),
    val costCoverage: FrozenCostCoverage? = null,
    limitations: List<String> = emptyList(),
) {
    val findings: List<PlanFinding> = frozen(findings)
    val limitations: List<String> = frozen(limitations)
    override fun toString() = "DeploymentPlanInput"
}

/**
 * Planning summary only. It never provisions, deploys, activates monitoring or resolves a credential.
 * It contains no draft objective, context, title, selection notes, extensions or withheld values.
 */
class DeploymentPlan internal constructor(
    val mode: DeploymentMode?,
    val guidance: ModeGuidance,
    prerequisites: List<String>,
    monitoring: List<String>,
    monitoringLimitations: List<String>,
    unresolvedDecisions: List<String>,
    credentialsToObtain: List<String>,
    operations: List<PlanOperation>,
    configuration: List<PlanSelection>,
    findings: List<PlanFinding>,
    val costCoverage: FrozenCostCoverage?,
    limitations: List<String>,
) {
    val prerequisites = frozen(prerequisites)
    val monitoring = frozen(monitoring)
    val monitoringLimitations = frozen(monitoringLimitations)
    val unresolvedDecisions = frozen(unresolvedDecisions)
    val credentialsToObtain = frozen(credentialsToObtain)
    val operations = frozen(operations)
    val configuration = frozen(configuration)
    val findings = frozen(findings)
    val limitations = frozen(limitations)
    val statement: String get() = STATEMENT
    val costCoverageText: String get() = when (costCoverage) {
        FrozenCostCoverage.COMPLETE -> "Complete (as declared by the cost estimate)"
        FrozenCostCoverage.PARTIAL -> "Partial - some costs are not covered"
        FrozenCostCoverage.UNKNOWN, null -> UNKNOWN
    }
    override fun toString() = "DeploymentPlan"

    companion object {
        const val UNKNOWN = "Unknown - not measured yet"
        const val STATEMENT = "Planning only. Nothing has been provisioned, deployed or activated, and no " +
            "credential has been read. Unknown evidence stays unknown."
    }
}

object DeploymentPlanner {
    /** Planning kinds in order; deployment_mode identity plus the frozen T6 kinds. */
    val kinds: List<String> = frozen(listOf("deployment_mode", "deployment_target", "monitoring_stack",
        "cost_policy", "guardrail", "evaluation_suite"))

    fun plan(input: DeploymentPlanInput): DeploymentPlan {
        val mode = input.mode
        val guidance = DeploymentPlanGuidance.forMode(mode)
        val selections = input.content.components.selections.filter { it.kind in kinds }
        val active = selections.filter { it.enabled }
        fun enabledOf(kind: String) = active.filter { it.kind == kind }
        val target = enabledOf("deployment_target")
        val monitoringStack = enabledOf("monitoring_stack")
        val costPolicy = enabledOf("cost_policy")

        val unresolved = mutableListOf<String>()
        if (mode == null) unresolved += "Deployment mode is not selected or its catalog entry is unavailable."
        if (target.isEmpty()) unresolved += "No enabled deployment target is recorded."
        if (target.isNotEmpty() && target.all { it.settings.path("environment").textValue() == null })
            unresolved += "Deployment environment is not recorded."
        if (target.size > 1) unresolved += "More than one enabled deployment target is recorded; choose which one the plan describes."
        if (monitoringStack.isEmpty()) unresolved += "No enabled monitoring stack is recorded; monitoring coverage is $UNKNOWN_LOWER."
        if (costPolicy.isEmpty()) unresolved += "No enabled cost policy is recorded."
        selections.filter { !it.enabled }.groupingBy { it.kind }.eachCount().forEach { (kind, count) ->
            unresolved += "$count disabled $kind selection(s) are recorded and excluded from this plan."
        }
        input.content.unknownActivations().sortedBy { it.ordinal }.forEach {
            unresolved += "Optional tier ${it.name} activation is unresolved."
        }
        input.findings.filter { it.outcome == "unknown" }.forEach {
            unresolved += "Readiness rule ${it.ruleId} is unknown and needs evidence."
        }
        when (input.costCoverage) {
            FrozenCostCoverage.COMPLETE -> Unit
            FrozenCostCoverage.PARTIAL -> unresolved += "Cost coverage is partial."
            FrozenCostCoverage.UNKNOWN, null -> unresolved += "Cost coverage is $UNKNOWN_LOWER."
        }

        val prerequisites = guidance.prerequisites + DeploymentPlanGuidance.shared +
            input.findings.filter { it.outcome == "fail" }.map { "Resolve failed readiness rule ${it.ruleId}: ${it.message}" }

        val credentials = guidance.credentials.toMutableList()
        if (monitoringStack.any { it.settings.has("credential_ref") })
            credentials += "Monitoring sink credential: a reference is recorded; the credential itself is never stored or exported."
        if (target.any { it.settings.has("approval_ticket") })
            credentials += "Deployment approval: a ticket reference is recorded and withheld; approval is not verified here."

        val operations = mutableListOf(
            PlanOperation("provision", "Provision serving resources"),
            PlanOperation("deploy", "Deploy or update the serving runtime"),
            PlanOperation("traffic", "Shift production traffic or roll out"),
            PlanOperation("monitoring", "Activate monitoring collection and alert routing"),
        )
        if (mode == DeploymentMode.MANAGED) operations += PlanOperation("reserve", "Reserve dedicated capacity")
        if (costPolicy.any { it.settings.path("enforce_hard_cap").asBoolean(false) })
            operations += PlanOperation("spend_cap", "Enforce the recorded hard spend cap")
        if (target.any { it.settings.has("approval_ticket") })
            operations += PlanOperation("approve", "Approve the deployment")

        return DeploymentPlan(
            mode, guidance, prerequisites, guidance.monitoring, guidance.limitations, unresolved, credentials,
            operations, selections.map(PlanRedaction::selection), input.findings, input.costCoverage,
            input.limitations + guidance.limitations,
        )
    }

    private const val UNKNOWN_LOWER = "unknown - not measured yet"
}
