package ai.pickyour.core.planning

import ai.pickyour.core.contracts.FrozenCostCoverage
import ai.pickyour.core.drafts.Activation
import ai.pickyour.core.drafts.DraftContent
import ai.pickyour.core.drafts.DraftSelections
import ai.pickyour.core.drafts.LocalSelection
import ai.pickyour.core.drafts.OptionalTier
import ai.pickyour.core.drafts.TierDraft
import ai.pickyour.core.invalidation.DeploymentMode
import com.fasterxml.jackson.databind.DeserializationFeature
import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.databind.node.JsonNodeFactory
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path

/** Synthetic fixtures only. Planning output names steps; it never executes, resolves or emits commands. */
class DeploymentPlanTest {
    @TempDir lateinit var root: Path
    private val mapper = ObjectMapper().enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS)
        .setNodeFactory(JsonNodeFactory.withExactBigDecimals(true))

    private val privateObjective = "PRIVATE-OBJECTIVE synthetic note"
    private val privateContext = "PRIVATE-CONTEXT password=synthetic-hunter2"
    private val privateNote = "PRIVATE-SELECTION-NOTE"
    private val fakeKey = "sk" + "-synthetic0000fixture0000key" // split so secret scanners see no literal key

    private fun selection(kind: String, settings: String, enabled: Boolean = true, id: String = "sel_$kind",
        extra: String = "", role: String = "primary") = LocalSelection.fromJson(("""{"id":"$id","kind":"$kind",""" +
        """"catalog_item_id":"synthetic.$kind.1","catalog_item_version":"1","role":"$role","enabled":$enabled,""" +
        """"settings":$settings$extra}""").toByteArray())

    private val target = """{"environment":"production","replicas_min":1,"replicas_max":3,"region":"synthetic-region-1",""" +
        """"approval_ticket":"CHG-SYNTHETIC-42"}"""
    private val monitoring = """{"sample_rate":0.123456789123456789,"retention_days":30,""" +
        """"credential_ref":"secret://synthetic/monitoring:reference-1"}"""
    private val cost = """{"monthly_budget_amount":"100.000000000001","enforce_hard_cap":true,"notify_at_pct":80}"""

    private fun content(vararg selections: LocalSelection, optional: Map<OptionalTier, TierDraft> = emptyMap()) =
        DraftContent(privateObjective, privateContext, "synthetic-model", optional, components = DraftSelections(selections.toList()))

    private fun full() = content(
        selection("deployment_mode", "{}"),
        selection("deployment_target", target, extra = ""","notes":"$privateNote","extensions":{"x_private":"$privateNote"}"""),
        selection("monitoring_stack", monitoring),
        selection("cost_policy", cost),
        selection("guardrail", """{"enforcement":"block"}""", enabled = false),
    )

    private val findings = listOf(
        PlanFinding("rule.synthetic.fail", "fail", "error", "Synthetic failed check"),
        PlanFinding("rule.synthetic.unknown", "unknown", "warning", "Synthetic unmeasured check"),
        PlanFinding("rule.synthetic.pass", "pass", "info", "Synthetic passed check"),
    )

    private fun plan(mode: DeploymentMode?, content: DraftContent = full(), coverage: FrozenCostCoverage? = FrozenCostCoverage.PARTIAL,
        limitations: List<String> = listOf("Synthetic catalog only.")) =
        DeploymentPlanner.plan(DeploymentPlanInput(content, mode, findings, coverage, limitations))

    @Test fun everySupportedModeIdentifiesPrerequisitesAndMonitoringLimitationsWithoutClaimingExecution() {
        for (mode in DeploymentMode.entries) {
            val plan = plan(mode)
            val guidance = DeploymentPlanGuidance.forMode(mode)
            assertEquals(mode, plan.mode)
            assertTrue(plan.prerequisites.containsAll(guidance.prerequisites), "$mode prerequisites")
            assertTrue(plan.prerequisites.containsAll(DeploymentPlanGuidance.shared))
            assertTrue(plan.monitoring.isNotEmpty() && plan.monitoringLimitations.isNotEmpty(), "$mode monitoring")
            assertTrue(plan.credentialsToObtain.isNotEmpty())
            assertEquals(DeploymentPlan.STATEMENT, plan.statement)
            val text = DeploymentPlanExport.text(plan)
            assertTrue(text.contains("Nothing has been provisioned, deployed or activated"))
            assertTrue(text.contains("Remaining deployment prerequisites") && text.contains("Monitoring limitations"))
            listOf("successfully deployed", "is deployed", "is live", "monitoring is active", "has been deployed")
                .forEach { assertFalse(text.contains(it, ignoreCase = true), "$mode claims execution: $it") }
        }
        assertTrue(plan(DeploymentMode.MANAGED).operations.any { it.id == "reserve" })
        assertFalse(plan(DeploymentMode.API).operations.any { it.id == "reserve" })
    }

    @Test fun modeIsDecodedFromTheFrozenSpecAndNeverGuessed() {
        assertEquals(DeploymentMode.SELF_HOSTED, DeploymentPlanGuidance.mode("self_hosted"))
        listOf(null, "", "unknown", "API", "self-hosted").forEach { assertNull(DeploymentPlanGuidance.mode(it)) }
        val plan = plan(null)
        assertNull(plan.mode)
        assertTrue(plan.unresolvedDecisions.first().startsWith("Deployment mode is not selected"))
        assertTrue(plan.prerequisites.first().startsWith("Select a deployment mode"))
        assertTrue(plan.monitoringLimitations.single().contains(DeploymentPlan.UNKNOWN))
    }

    @Test fun readinessFindingsCostCoverageAndLimitationsAreRetainedInBothExports() {
        val plan = plan(DeploymentMode.API)
        assertEquals(findings, plan.findings)
        assertTrue(plan.prerequisites.contains("Resolve failed readiness rule rule.synthetic.fail: Synthetic failed check"))
        assertTrue(plan.unresolvedDecisions.contains("Readiness rule rule.synthetic.unknown is unknown and needs evidence."))
        assertTrue(plan.unresolvedDecisions.contains("Cost coverage is partial."))
        assertTrue(plan.limitations.first() == "Synthetic catalog only.")

        val text = DeploymentPlanExport.text(plan)
        findings.forEach { assertTrue(text.contains("${it.ruleId} [${it.outcome}, ${it.severity}]: ${it.message}")) }
        assertTrue(text.contains("Cost coverage: Partial - some costs are not covered"))
        assertTrue(text.contains("- Synthetic catalog only."))

        val json = mapper.readTree(DeploymentPlanExport.json(plan))
        assertEquals(PlanEdition.EXPORT_FORMAT, json["format"].textValue())
        assertEquals("api", json["deployment_mode"].textValue())
        assertEquals(findings.map { it.ruleId }, json["readiness_findings"].map { it["rule_id"].textValue() })
        assertEquals(listOf("fail", "unknown", "pass"), json["readiness_findings"].map { it["outcome"].textValue() })
        assertEquals("partial", json["cost_coverage"]["value"].textValue())
        assertEquals("Synthetic catalog only.", json["limitations"][0].textValue())
        assertEquals(PlanEdition.sources.map { it.blob }, json["sources"].map { it["blob"].textValue() })
    }

    @Test fun unknownCostCoverageAndMissingFindingsStayUnknown() {
        val plan = DeploymentPlanner.plan(DeploymentPlanInput(content(), DeploymentMode.API))
        assertEquals(DeploymentPlan.UNKNOWN, plan.costCoverageText)
        assertEquals(plan.costCoverageText, DeploymentPlanner.plan(DeploymentPlanInput(content(), DeploymentMode.API,
            costCoverage = FrozenCostCoverage.UNKNOWN)).costCoverageText)
        val text = DeploymentPlanExport.text(plan)
        assertTrue(text.contains("Cost coverage: Unknown - not measured yet"))
        assertTrue(text.contains("None recorded - readiness is Unknown - not measured yet"))
        assertTrue(plan.unresolvedDecisions.containsAll(listOf("No enabled deployment target is recorded.",
            "No enabled cost policy is recorded.")))
        assertTrue(plan.unresolvedDecisions.any { it.startsWith("No enabled monitoring stack") })
        assertTrue(mapper.readTree(DeploymentPlanExport.json(plan))["cost_coverage"]["value"].isNull)
    }

    @Test fun unresolvedOperationalDecisionsNameDisabledSelectionsAndUnknownOptionalTiers() {
        val optional = mapOf(OptionalTier.T4 to TierDraft(Activation.UNKNOWN))
        val plan = plan(DeploymentMode.SELF_HOSTED, content(
            selection("deployment_target", """{"region":"synthetic-region-1"}"""),
            selection("deployment_target", """{"environment":"staging"}""", enabled = false, id = "sel_target_two", role = "secondary"),
            optional = optional))
        assertTrue(plan.unresolvedDecisions.contains("1 disabled deployment_target selection(s) are recorded and excluded from this plan."))
        assertTrue(plan.unresolvedDecisions.contains("Deployment environment is not recorded."))
        assertTrue(plan.unresolvedDecisions.contains("Optional tier T4 activation is unresolved."))
        assertFalse(plan.unresolvedDecisions.contains("No enabled deployment target is recorded."))
    }

    @Test fun detailedExportReproducesSupportedConfigurationAndOmitsSecretsAndPrivateNotes() {
        val plan = plan(DeploymentMode.HYBRID, limitations = listOf("Synthetic note with $fakeKey inside"))
        val text = DeploymentPlanExport.text(plan)
        val jsonText = DeploymentPlanExport.json(plan)
        for (export in listOf(text, jsonText)) {
            listOf(privateObjective, privateContext, "hunter2", privateNote, "x_private", "CHG-SYNTHETIC-42",
                "secret://", fakeKey, "synthetic-model").forEach { assertFalse(export.contains(it), "leaked $it") }
        }
        assertTrue(text.contains("Synthetic note with [withheld] inside"))

        val json = mapper.readTree(jsonText)
        val byKind = json["configuration"].associateBy { it["kind"].textValue() }
        val original = full().components.selections.associateBy { it.kind }
        val targetJson = byKind.getValue("deployment_target")
        val expectedTarget = original.getValue("deployment_target").settings.deepCopy().also { it.remove("approval_ticket") }
        assertEquals(expectedTarget.toString(), targetJson["settings"].toString())
        assertEquals("synthetic.deployment_target.1", targetJson["catalog_item_id"].textValue())
        assertEquals("1", targetJson["catalog_item_version"].textValue())
        assertEquals(listOf("approval_ticket" to PlanRedaction.PRIVATE_REFERENCE), targetJson["withheld"].pairs())

        val monitoringJson = byKind.getValue("monitoring_stack")
        assertEquals("0.123456789123456789", monitoringJson["settings"]["sample_rate"].decimalValue().toPlainString())
        assertEquals(30, monitoringJson["settings"]["retention_days"].intValue())
        assertEquals(listOf("credential_ref" to PlanRedaction.CREDENTIAL_REFERENCE), monitoringJson["withheld"].pairs())
        assertEquals(original.getValue("cost_policy").settings.toString(), byKind.getValue("cost_policy")["settings"].toString())
        assertFalse(byKind.getValue("guardrail")["enabled"].booleanValue())
        assertTrue(plan.credentialsToObtain.any { it.startsWith("Monitoring sink credential") })
    }

    @Test fun credentialLikeValuesInExportableFieldsAreWithheld() {
        val plan = plan(DeploymentMode.API, content(
            selection("deployment_target", """{"environment":"production","region":"$fakeKey"}""")))
        val settings = plan.configuration.single().settings
        assertEquals(PlanValue.Exported("\"production\""), settings["environment"])
        assertEquals(PlanValue.Withheld(PlanRedaction.CREDENTIAL_LIKE), settings["region"])
        listOf("-----BEGIN " + "PRIVATE KEY-----", "AK" + "IA0000SYNTHETIC000", "Bearer synthetic.token", "api_" + "key=synthetic",
            "ghp_synthetic00000000", "eyJsynthetic0.eyJsynthetic0.sig").forEach {
            assertTrue(PlanRedaction.isCredentialLike(it), it)
        }
        listOf("synthetic-region-1", "production", "Prepare a least-privilege runtime identity outside this app.")
            .forEach { assertFalse(PlanRedaction.isCredentialLike(it), it) }
        (DeploymentPlanGuidance.shared + DeploymentMode.entries.flatMap { mode ->
            DeploymentPlanGuidance.forMode(mode).let { it.prerequisites + it.monitoring + it.limitations + it.credentials }
        }).forEach { assertFalse(PlanRedaction.isCredentialLike(it), "guidance text redacted: $it") }
    }

    @Test fun unsupportedOperationsAreLabelledNotEmittedAsCommands() {
        val plan = plan(DeploymentMode.MANAGED)
        assertEquals(listOf("provision", "deploy", "traffic", "monitoring", "reserve", "spend_cap", "approve"),
            plan.operations.map { it.id })
        plan.operations.forEach { assertEquals(PlanOperation.STATUS, it.status) }
        val text = DeploymentPlanExport.text(plan)
        plan.operations.forEach { assertTrue(text.contains("- ${it.label}: ${PlanOperation.STATUS}")) }
        val json = mapper.readTree(DeploymentPlanExport.json(plan))
        assertTrue(json["unsupported_operations"].all { it["status"].textValue() == PlanOperation.STATUS })
        val commandLike = Regex("(?m)^\\s*(\\$|#!|kubectl|helm|terraform|gcloud|aws |az |curl|docker|ssh )")
        assertFalse(commandLike.containsMatchIn(text))
        json.findValues("status").forEach { assertFalse(commandLike.containsMatchIn(it.textValue())) }
    }

    @Test fun exportIsPureAndDeterministicWithNoFileSideEffects() {
        val before = Files.list(root).use { it.count() }
        val input = DeploymentPlanInput(full(), DeploymentMode.SELF_HOSTED, findings, FrozenCostCoverage.COMPLETE)
        val first = DeploymentPlanner.plan(input)
        val second = DeploymentPlanner.plan(input)
        assertEquals(DeploymentPlanExport.text(first), DeploymentPlanExport.text(second))
        assertEquals(DeploymentPlanExport.json(first), DeploymentPlanExport.json(second))
        assertEquals(before, Files.list(root).use { it.count() })
        assertFalse(first.unresolvedDecisions.any { it.startsWith("Cost coverage") })
        assertEquals("DeploymentPlan", first.toString())
    }

    private fun JsonNode.pairs() = map { it["field"].textValue() to it["reason"].textValue() }
}
