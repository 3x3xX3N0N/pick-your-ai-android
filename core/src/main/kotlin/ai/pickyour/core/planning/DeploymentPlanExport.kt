package ai.pickyour.core.planning

import com.fasterxml.jackson.databind.DeserializationFeature
import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.databind.node.JsonNodeFactory
import com.fasterxml.jackson.databind.node.ObjectNode
import ai.pickyour.core.drafts.LocalSelection

/**
 * Export redaction boundary. Only frozen contract 1.0.0 setting fields on the allowlist are reproduced;
 * credential and approval references, unknown fields, selection notes, extensions and draft objective/context
 * are never exported. Any remaining credential-like text is withheld as a second guard.
 */
object PlanRedaction {
    const val WITHHELD_TEXT = "[withheld]"
    const val CREDENTIAL_REFERENCE = "Credential reference recorded - withheld; obtain the credential separately"
    const val PRIVATE_REFERENCE = "Private approval reference - withheld"
    const val UNSUPPORTED_FIELD = "Not exported - field is not in frozen configuration contract 1.0.0"
    const val CREDENTIAL_LIKE = "Value resembles a credential - withheld"

    private val exported: Map<String, Set<String>> = mapOf(
        "deployment_mode" to emptySet(),
        "deployment_target" to setOf("environment", "replicas_min", "replicas_max", "region"),
        "monitoring_stack" to setOf("sample_rate", "retention_days"),
        "cost_policy" to setOf("monthly_budget_amount", "per_request_budget_amount", "enforce_hard_cap", "notify_at_pct"),
        "guardrail" to setOf("enforcement", "failure_action"),
        "evaluation_suite" to setOf("minimum_score", "gate_required", "dataset_size"),
    )
    private val withheld: Map<String, String> = mapOf(
        "credential_ref" to CREDENTIAL_REFERENCE,
        "approval_ticket" to PRIVATE_REFERENCE,
    )
    private val credentialLike = listOf(
        Regex("secret://\\S*"),
        Regex("-----BEGIN[^-]*-----"),
        Regex("\\bAKIA[0-9A-Z]{16}\\b"),
        Regex("\\bAIza[0-9A-Za-z_-]{20,}"),
        Regex("\\b(?:sk|pk|rk)[-_][A-Za-z0-9_-]{8,}"),
        Regex("\\b(?:ghp|gho|ghs|ghu|github_pat)_[A-Za-z0-9_]{8,}"),
        Regex("\\bxox[abprs]-[A-Za-z0-9-]{8,}"),
        Regex("\\beyJ[A-Za-z0-9_-]{8,}\\.[A-Za-z0-9_-]{8,}(?:\\.[A-Za-z0-9_-]*)?"),
        Regex("(?i)\\bbearer\\s+\\S+"),
        Regex("(?i)\\b(?:password|passwd|secret|token|api[_-]?key|client[_-]?secret)\\s*[:=]\\s*\\S+"),
    )

    fun isCredentialLike(text: String): Boolean = credentialLike.any { it.containsMatchIn(text) }

    /** Replaces credential-like spans in free text that a caller supplied (limitations, messages). */
    fun text(value: String): String = credentialLike.fold(value) { acc, pattern -> pattern.replace(acc, WITHHELD_TEXT) }

    internal fun selection(value: LocalSelection): PlanSelection {
        val allowed = exported[value.kind].orEmpty()
        val settings = linkedMapOf<String, PlanValue>()
        value.settings.properties().forEach { (key, node) ->
            settings[key] = when {
                key in withheld -> PlanValue.Withheld(withheld.getValue(key))
                key !in allowed -> PlanValue.Withheld(UNSUPPORTED_FIELD)
                node.isTextual && isCredentialLike(node.textValue()) -> PlanValue.Withheld(CREDENTIAL_LIKE)
                else -> PlanValue.Exported(node.toString())
            }
        }
        return PlanSelection(value.id, value.kind, value.catalogItemId, value.catalogItemVersion, value.role,
            value.enabled, settings)
    }
}

/** Pure rendering of an already-redacted plan. No file, network, clipboard or process side effect. */
object DeploymentPlanExport {
    private val mapper = ObjectMapper().enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS)
        .setNodeFactory(JsonNodeFactory.withExactBigDecimals(true))

    fun text(plan: DeploymentPlan): String = buildString {
        fun section(title: String, lines: List<String>, empty: String) {
            append('\n').append(title).append('\n')
            if (lines.isEmpty()) append("- ").append(empty).append('\n')
            lines.forEach { append("- ").append(PlanRedaction.text(it)).append('\n') }
        }
        append("Deployment and monitoring plan\n")
        append("${PlanEdition.GUIDE} · frozen configuration contract ${PlanEdition.CONTRACT} · ")
        append("${PlanEdition.EXPORT_FORMAT}/${PlanEdition.EXPORT_VERSION}\n")
        append(plan.statement).append('\n')
        append("\nDeployment mode: ${DeploymentPlanGuidance.label(plan.mode)} - ${plan.guidance.meaning}\n")
        section("Readiness findings", plan.findings.map { "${it.ruleId} [${it.outcome}, ${it.severity}]: ${it.message}" },
            "None recorded - readiness is ${DeploymentPlan.UNKNOWN}")
        append("\nCost coverage: ${plan.costCoverageText}\n")
        section("Remaining deployment prerequisites", plan.prerequisites, "None")
        section("Monitoring to establish", plan.monitoring, "None")
        section("Monitoring limitations", plan.monitoringLimitations, "None")
        section("Unresolved operational decisions", plan.unresolvedDecisions, "None recorded")
        section("Credentials to obtain separately (never stored or exported)", plan.credentialsToObtain, "None")
        section("Actions requiring later authorization", plan.operations.map { "${it.label}: ${it.status}" }, "None")
        section("Recorded configuration", plan.configuration.flatMap(::selectionLines), "No planning selections recorded")
        section("Limitations", plan.limitations, "None recorded")
        section("Sources", PlanEdition.sources.map { "${it.name} at commit ${it.commit}, blob ${it.blob}" }, "None")
    }

    fun json(plan: DeploymentPlan): String {
        val root = mapper.createObjectNode()
        root.put("format", PlanEdition.EXPORT_FORMAT).put("format_version", PlanEdition.EXPORT_VERSION)
            .put("guide", PlanEdition.GUIDE).put("contract_version", PlanEdition.CONTRACT)
            .put("statement", plan.statement)
        root.put("deployment_mode", plan.mode?.name?.lowercase())
        root.putArray("readiness_findings").also { array ->
            plan.findings.forEach { array.addObject().put("rule_id", it.ruleId).put("outcome", it.outcome)
                .put("severity", it.severity).put("message", PlanRedaction.text(it.message)) }
        }
        root.putObject("cost_coverage").put("value", plan.costCoverage?.encoded).put("text", plan.costCoverageText)
        fun strings(name: String, values: List<String>) =
            root.putArray(name).also { array -> values.forEach { array.add(PlanRedaction.text(it)) } }
        strings("prerequisites", plan.prerequisites)
        strings("monitoring", plan.monitoring)
        strings("monitoring_limitations", plan.monitoringLimitations)
        strings("unresolved_decisions", plan.unresolvedDecisions)
        strings("credentials_to_obtain_separately", plan.credentialsToObtain)
        root.putArray("unsupported_operations").also { array ->
            plan.operations.forEach { array.addObject().put("id", it.id).put("label", it.label).put("status", it.status) }
        }
        root.putArray("configuration").also { array -> plan.configuration.forEach { array.add(selectionJson(it)) } }
        strings("limitations", plan.limitations)
        root.putArray("sources").also { array ->
            PlanEdition.sources.forEach { array.addObject().put("name", it.name).put("commit", it.commit).put("blob", it.blob) }
        }
        return mapper.writeValueAsString(root)
    }

    private fun selectionLines(value: PlanSelection): List<String> =
        listOf("${value.kind} ${value.catalogItemId}@${value.catalogItemVersion} role=${value.role} " +
            if (value.enabled) "enabled" else "disabled") +
            value.settings.map { (key, setting) -> when (setting) {
                is PlanValue.Exported -> "  $key = ${setting.json}"
                is PlanValue.Withheld -> "  $key: ${setting.reason}"
            } }

    private fun selectionJson(value: PlanSelection): ObjectNode {
        val node = mapper.createObjectNode().put("selection_id", value.selectionId).put("kind", value.kind)
            .put("catalog_item_id", value.catalogItemId).put("catalog_item_version", value.catalogItemVersion)
            .put("role", value.role).put("enabled", value.enabled)
        val settings = node.putObject("settings")
        val withheld = node.putArray("withheld")
        value.settings.forEach { (key, setting) -> when (setting) {
            is PlanValue.Exported -> settings.set<JsonNode>(key, mapper.readTree(setting.json))
            is PlanValue.Withheld -> withheld.addObject().put("field", key).put("reason", setting.reason)
        } }
        return node
    }
}
