package ai.pickyour.core.contracts

import ai.pickyour.core.importing.BoundedJsonReader
import ai.pickyour.core.importing.JsonInputResult
import ai.pickyour.core.importing.JsonRejection
import com.fasterxml.jackson.databind.node.JsonNodeFactory
import com.fasterxml.jackson.databind.node.ObjectNode
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DynamicTest
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestFactory

class ContractBoundaryTest {
    private val boundary = ContractBoundary()
    private val nodes = JsonNodeFactory.instance

    private fun resource(path: String): ByteArray =
        requireNotNull(javaClass.getResourceAsStream(path)).use { it.readBytes() }
    private fun parse(bytes: ByteArray): ObjectNode =
        (BoundedJsonReader().read(bytes.inputStream()) as JsonInputResult.Parsed).value
    private fun example(name: String): ObjectNode = parse(resource("/contracts/v1/examples/$name.json"))

    /** Positive synthetic input for every type. CatalogItem and Selection are embedded in their examples. */
    private fun positive(type: ContractDocumentType<*>): ObjectNode = when (type) {
        ContractDocumentType.CATALOG_ITEM -> example("catalog")["items"][0].deepCopy()
        ContractDocumentType.SELECTION -> example("build")["selections"][0].deepCopy()
        ContractDocumentType.CATALOG -> example("catalog")
        ContractDocumentType.RULESET -> example("ruleset")
        else -> example(type.document.schemaName)
    }

    private fun <T> admit(
        type: ContractDocumentType<T>, node: ObjectNode, source: ContractBoundarySource = ContractBoundarySource.NETWORK,
        version: String? = if (type.carriesVersion) null else FROZEN_CONTRACT_VERSION,
    ) = boundary.admit(type, node.toString().byteInputStream(), source, version)

    private fun problem(admission: ContractAdmission<*>): ContractBoundaryProblem? =
        (admission as? ContractAdmission.Rejected)?.problem

    @Test
    fun `one typed entry point exists for each frozen document schema`() {
        assertEquals(FrozenDocument.entries, ContractDocumentType.ALL.map { it.document })
        assertEquals(listOf(ContractDocumentType.SELECTION), ContractDocumentType.ALL.filterNot { it.carriesVersion })
        assertEquals(setOf("1.0.0"), SUPPORTED_CONTRACT_VERSIONS)
    }

    @TestFactory
    fun `positive synthetic fixtures are admitted at every boundary source`(): List<DynamicTest> =
        ContractDocumentType.ALL.flatMap { type -> ContractBoundarySource.entries.map { source ->
            DynamicTest.dynamicTest("${type.document.schemaName} from $source") {
                val admission = admit(type, positive(type), source)
                assertTrue(admission is ContractAdmission.Admitted, "$admission")
                admission as ContractAdmission.Admitted
                assertSame(type, admission.type)
                assertEquals(source, admission.source)
            }
        } }

    @TestFactory
    fun `extra top-level fields are rejected as schema mismatch`(): List<DynamicTest> =
        ContractDocumentType.ALL.map { type -> DynamicTest.dynamicTest(type.document.schemaName) {
            val input = positive(type).put("synthetic_extra_field", "x")
            assertEquals(ContractBoundaryProblem.SCHEMA_MISMATCH, problem(admit(type, input)))
        } }

    @TestFactory
    fun `other or missing document versions are explicit unsupported-version rejections`(): List<DynamicTest> =
        ContractDocumentType.ALL.filter { it.carriesVersion }.flatMap { type ->
            listOf<Pair<String, (ObjectNode) -> Unit>>(
                "2.0.0" to { it.put("schema_version", "2.0.0") },
                "1.0" to { it.put("schema_version", "1.0") },
                "numeric" to { it.set<ObjectNode>("schema_version", nodes.numberNode(1)) },
                "missing" to { it.remove("schema_version") },
            ).map { (name, mutate) -> DynamicTest.dynamicTest("${type.document.schemaName} $name") {
                val input = positive(type).also(mutate)
                val rejected = admit(type, input, ContractBoundarySource.STORAGE) as ContractAdmission.Rejected
                assertEquals(ContractBoundaryProblem.UNSUPPORTED_VERSION, rejected.problem)
                assertEquals(ContractBoundarySource.STORAGE, rejected.source)
                assertEquals(type.document, rejected.document)
            } }
        }

    @TestFactory
    fun `a transport or container asserting another contract version is rejected before decoding`(): List<DynamicTest> =
        ContractDocumentType.ALL.map { type -> DynamicTest.dynamicTest(type.document.schemaName) {
            assertEquals(ContractBoundaryProblem.UNSUPPORTED_VERSION, problem(admit(type, positive(type), version = "2.0.0")))
            // Even unparseable bytes are not read once the asserted version is unsupported.
            val garbage = boundary.admit(type, "{".byteInputStream(), ContractBoundarySource.NETWORK, "1.1.0")
            assertEquals(ContractBoundaryProblem.UNSUPPORTED_VERSION, problem(garbage))
        } }

    @Test
    fun `selection requires its enclosing contract version instead of assuming one`() {
        val selection = positive(ContractDocumentType.SELECTION)
        val rejected = admit(ContractDocumentType.SELECTION, selection, version = null)
        assertEquals(ContractBoundaryProblem.UNSUPPORTED_VERSION, problem(rejected))
        assertTrue(admit(ContractDocumentType.SELECTION, selection, version = "1.0.0") is ContractAdmission.Admitted)
    }

    @TestFactory
    fun `malformed bytes are invalid input with a sanitized reason`(): List<DynamicTest> =
        ContractDocumentType.ALL.flatMap { type ->
            listOf(
                "{" to JsonRejection.INVALID_JSON,
                "[]" to JsonRejection.UNSUPPORTED_ROOT,
                "{} {}" to JsonRejection.TRAILING_CONTENT,
                """{"a":1,"a":2}""" to JsonRejection.INVALID_JSON,
            ).map { (text, reason) -> DynamicTest.dynamicTest("${type.document.schemaName} $text") {
                val version = if (type.carriesVersion) null else FROZEN_CONTRACT_VERSION
                val rejected = boundary.admit(type, text.byteInputStream(), ContractBoundarySource.IMPORT, version)
                    as ContractAdmission.Rejected
                assertEquals(ContractBoundaryProblem.INVALID_INPUT, rejected.problem)
                assertEquals(reason, rejected.inputRejection)
            } }
        }

    @Test
    fun `unknown canonical kinds are rejected wherever a kind is recorded`() {
        val item = positive(ContractDocumentType.CATALOG_ITEM).put("kind", "synthetic_teleporter")
        assertEquals(ContractBoundaryProblem.SCHEMA_MISMATCH, problem(admit(ContractDocumentType.CATALOG_ITEM, item)))
        val selection = positive(ContractDocumentType.SELECTION).put("kind", "synthetic_teleporter")
        assertEquals(ContractBoundaryProblem.SCHEMA_MISMATCH, problem(admit(ContractDocumentType.SELECTION, selection)))
        val graph = positive(ContractDocumentType.DEPENDENCY_GRAPH)
        (graph["edges"][0] as ObjectNode).put("depends_on_kind", "synthetic_teleporter")
        assertEquals(ContractBoundaryProblem.SCHEMA_MISMATCH, problem(admit(ContractDocumentType.DEPENDENCY_GRAPH, graph)))
        val build = positive(ContractDocumentType.BUILD)
        (build["selections"][0] as ObjectNode).put("kind", "Workload")
        assertEquals(ContractBoundaryProblem.SCHEMA_MISMATCH, problem(admit(ContractDocumentType.BUILD, build)))
    }

    @Test
    fun `unknown enum values are rejected rather than mapped to a default`() {
        val cases = listOf(
            ContractDocumentType.BUILD to { n: ObjectNode -> n.put("lifecycle", "launched") },
            ContractDocumentType.COST_ESTIMATE to { n: ObjectNode -> n.put("coverage", "mostly") },
            ContractDocumentType.EVALUATION_REPORT to { n: ObjectNode -> n.put("result", "VALID") },
            ContractDocumentType.DEPLOYMENT_MANIFEST to { n: ObjectNode -> n.put("status", "shipped") },
            ContractDocumentType.EVENT to { n: ObjectNode -> n.put("type", "build.exploded") },
            ContractDocumentType.QUALITY_EVALUATION_RUN to { n: ObjectNode -> n.put("status", "") },
        )
        for ((type, mutate) in cases) {
            val input = positive(type).also { mutate(it) }
            assertEquals(ContractBoundaryProblem.SCHEMA_MISMATCH, problem(admit(type, input)), type.toString())
        }
    }

    @Test
    fun `money must be an exact decimal string, never a JSON number or exponent`() {
        val type = ContractDocumentType.COST_ESTIMATE
        fun withTotal(amount: com.fasterxml.jackson.databind.JsonNode) =
            positive(type).also { (it["total"] as ObjectNode).set<ObjectNode>("amount", amount) }
        for (bad in listOf(nodes.numberNode(java.math.BigDecimal("578.50")), nodes.textNode("5.785e2"),
            nodes.textNode("-1.00"), nodes.textNode("1,000.00"), nodes.textNode(" 1.00"), nodes.textNode(""))) {
            assertEquals(ContractBoundaryProblem.SCHEMA_MISMATCH, problem(admit(type, withTotal(bad))), bad.toString())
        }
    }

    @Test
    fun `decimal money and unknown coverage are preserved exactly through admission`() {
        val input = positive(ContractDocumentType.COST_ESTIMATE).put("coverage", "unknown")
        (input["total"] as ObjectNode).put("amount", "578.500000000000")
        val admitted = admit(ContractDocumentType.COST_ESTIMATE, input) as ContractAdmission.Admitted
        assertEquals("578.500000000000", admitted.value.total.amount)
        assertEquals(FrozenCostCoverage.UNKNOWN, admitted.value.coverage)
        assertEquals("0.80", admitted.value.lineItems[0].unitPrice.amount)
    }

    @Test
    fun `rejections carry no input values`() {
        val input = positive(ContractDocumentType.BUILD).put("name", "secret-synthetic-marker").put("lifecycle", "nope")
        val rejected = admit(ContractDocumentType.BUILD, input)
        assertFalse(rejected.toString().contains("secret-synthetic-marker"))
        assertFalse(rejected.toString().contains("nope"))
    }
}
