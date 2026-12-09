package ai.pickyour.core.contracts

import ai.pickyour.core.importing.BoundedJsonReader
import ai.pickyour.core.importing.JsonInputResult
import com.fasterxml.jackson.databind.JsonNode
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.DynamicTest
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestFactory
import java.io.File

/**
 * The Kotlin models are handwritten, so "regenerate and compare" is this check: every closed
 * enum model is derived again from the bundled frozen schema at a fixed JSON pointer and must
 * match the tracked Kotlin values in order. A schema successor that widens an enum fails here
 * until the model, fixtures and consumers are updated together (docs/CONTRACT_REVISION_HANDOFF.md).
 */
class ContractModelParityTest {
    private fun schema(name: String): JsonNode = requireNotNull(javaClass.getResourceAsStream("/contracts/v1/schemas/$name"))
        .use { (BoundedJsonReader().read(it) as JsonInputResult.Parsed).value }
    private fun values(file: String, pointer: String): List<String> =
        schema(file).at("$pointer/enum").also { check(it.isArray) { "$file$pointer has no enum" } }.map { it.textValue() }

    private val build = "build.schema.json"
    private val item = "catalog-item.schema.json"
    private val cost = "cost-estimate.schema.json"
    private val graph = "dependency-graph.schema.json"
    private val manifest = "deployment-manifest.schema.json"
    private val report = "evaluation-report.schema.json"
    private val event = "event.schema.json"
    private val prices = "pricebook.schema.json"
    private val quality = "quality-evaluation-run.schema.json"
    private val resources = "resource-estimate.schema.json"
    private val rules = "ruleset.schema.json"

    private val models: List<Triple<String, String, List<String>>> = listOf(
        Triple(build, "/properties/lifecycle", FrozenBuildLifecycle.entries.map { it.encoded }),
        Triple(build, "/properties/objectives/properties/data_classification", FrozenBuildDataClassification.entries.map { it.encoded }),
        Triple(build, "/properties/links/items/properties/relation", FrozenBuildRelation.entries.map { it.encoded }),
        Triple(build, "/properties/policy/properties/min_resource_confidence", FrozenBuildResourceConfidence.entries.map { it.encoded }),
        Triple(item, "/properties/kind", FrozenCatalogKind.entries.map { it.encoded }),
        Triple(item, "/properties/tier", FrozenCatalogTier.entries.map { it.name }),
        Triple(item, "/properties/status", FrozenCatalogStatus.entries.map { it.encoded }),
        Triple(item, "/properties/billing_class", FrozenCatalogBillingClass.entries.map { it.encoded }),
        Triple(cost, "/properties/line_items/items/properties/meter", FrozenCostMeter.entries.map { it.encoded }),
        Triple(cost, "/properties/line_items/items/properties/method", FrozenCostMethod.entries.map { it.encoded }),
        Triple(cost, "/properties/line_items/items/properties/confidence", FrozenCostConfidence.entries.map { it.encoded }),
        Triple(cost, "/properties/coverage", FrozenCostCoverage.entries.map { it.encoded }),
        Triple(graph, "/properties/edges/items/properties/relationship", DependencyRelationship.entries.map { it.encoded }),
        Triple(graph, "/properties/edges/items/properties/activation", DependencyActivation.entries.map { it.encoded }),
        Triple(manifest, "/properties/approvals/items/properties/decision", FrozenDeploymentDecision.entries.map { it.encoded }),
        Triple(manifest, "/properties/approvals/items/properties/scope", FrozenDeploymentApprovalScope.entries.map { it.encoded }),
        Triple(manifest, "/properties/rollout_strategy", FrozenRolloutStrategy.entries.map { it.encoded }),
        Triple(manifest, "/properties/status", FrozenDeploymentStatus.entries.map { it.encoded }),
        Triple(report, "/properties/result", FrozenEvaluationResult.entries.map { it.encoded }),
        Triple(report, "/properties/deployment_readiness", FrozenReportReadiness.entries.map { it.encoded }),
        Triple(report, "/properties/findings/items/properties/outcome", FrozenFindingOutcome.entries.map { it.encoded }),
        Triple(report, "/properties/findings/items/properties/severity", FrozenFindingSeverity.entries.map { it.encoded }),
        Triple(event, "/properties/type", FrozenEventType.entries.map { it.encoded }),
        Triple(event, "/properties/subject_type", FrozenEventSubjectType.entries.map { it.encoded }),
        Triple(event, "/properties/payload/properties/affected_kinds/items", FrozenEventAffectedKind.entries.map { it.encoded }),
        Triple(prices, "/properties/rates/items/properties/meter", FrozenPriceMeter.entries.map { it.encoded }),
        Triple(prices, "/properties/rates/items/properties/price_type", FrozenPriceType.entries.map { it.encoded }),
        Triple(quality, "/properties/status", QualityRunStatus.entries.map { it.encoded }),
        Triple(quality, "/properties/measurements/items/properties/comparator", QualityComparator.entries.map { it.encoded }),
        Triple(resources, "/properties/estimates/items/properties/metric", ResourceMetric.entries.map { it.encoded }),
        Triple(resources, "/properties/estimates/items/properties/unit", ResourceUnit.entries.map { it.encoded }),
        Triple(resources, "/properties/estimates/items/properties/confidence", ResourceConfidence.entries.map { it.encoded }),
        Triple(rules, "/properties/rules/items/properties/severity", FrozenRuleSeverity.entries.map { it.encoded }),
        Triple(rules, "/properties/rules/items/properties/on_unknown", FrozenRuleUnknownPolicy.entries.map { it.encoded }),
        Triple(rules, "/properties/rules/items/properties/affected_kinds/items", FrozenRuleKind.entries.map { it.encoded }),
        Triple(rules, "/\$defs/operand/oneOf/1/properties/metric", FrozenRuleMetric.entries.map { it.encoded }),
        Triple(rules, "/\$defs/operand/oneOf/2/properties/ref/properties/scope", FrozenRuleReferenceScope.entries.map { it.encoded }),
        Triple(rules, "/\$defs/expression/oneOf/0/properties/op", FrozenRuleComparison.entries.map { it.encoded }),
        Triple(rules, "/\$defs/expression/oneOf/2/properties/op", FrozenRuleJunction.entries.map { it.encoded }),
    )

    @TestFactory
    fun `every closed Kotlin enum matches its frozen schema enum in order`(): List<DynamicTest> =
        models.map { (file, pointer, kotlin) -> DynamicTest.dynamicTest("$file$pointer") {
            assertEquals(values(file, pointer), kotlin)
        } }

    @Test
    fun `every Kotlin enum in the contracts package is covered by the parity table`() {
        // Source scan, not reflection: a new model enum must be added to the table above.
        val source = File(System.getProperty("user.dir"), "src/main/kotlin/ai/pickyour/core/contracts")
        val declared = source.listFiles { f -> f.extension == "kt" }!!.flatMap { file ->
            Regex("""enum class (\w+)""").findAll(file.readText()).map { it.groupValues[1] }.toList()
        }.toSet()
        // Local, non-wire enums: document keys, boundary sources/problems and value-adapter problems.
        val local = setOf("FrozenDocument", "ContractProblem", "ContractBoundarySource", "ContractBoundaryProblem")
        val covered = setOf(
            "FrozenBuildLifecycle", "FrozenBuildDataClassification", "FrozenBuildRelation", "FrozenBuildResourceConfidence",
            "FrozenCatalogKind", "FrozenCatalogTier", "FrozenCatalogStatus", "FrozenCatalogBillingClass",
            "FrozenCostMeter", "FrozenCostMethod", "FrozenCostConfidence", "FrozenCostCoverage",
            "DependencyRelationship", "DependencyActivation", "FrozenDeploymentDecision", "FrozenDeploymentApprovalScope",
            "FrozenRolloutStrategy", "FrozenDeploymentStatus", "FrozenEvaluationResult", "FrozenReportReadiness",
            "FrozenFindingOutcome", "FrozenFindingSeverity", "FrozenEventType", "FrozenEventSubjectType",
            "FrozenEventAffectedKind", "FrozenPriceMeter", "FrozenPriceType", "QualityRunStatus", "QualityComparator",
            "ResourceMetric", "ResourceUnit", "ResourceConfidence", "FrozenRuleSeverity", "FrozenRuleUnknownPolicy",
            "FrozenRuleKind", "FrozenRuleMetric", "FrozenRuleReferenceScope", "FrozenRuleComparison", "FrozenRuleJunction",
        )
        assertEquals(models.size, covered.size)
        assertEquals(declared - local, covered)
    }

    @Test
    fun `the same canonical kind list is used by every schema that names a kind`() {
        val kinds = FrozenCatalogKind.entries.map { it.encoded }
        assertEquals(29, kinds.size)
        for ((file, pointer) in listOf(
            "selection.schema.json" to "/properties/kind",
            graph to "/properties/edges/items/properties/dependent_kind",
            graph to "/properties/edges/items/properties/depends_on_kind",
            rules to "/\$defs/operand/oneOf/2/properties/ref/properties/kind",
        )) assertEquals(kinds, values(file, pointer), "$file$pointer")
    }
}
