package ai.pickyour.core.contracts

import ai.pickyour.core.importing.BoundedJsonReader
import ai.pickyour.core.importing.JsonInputLimits
import ai.pickyour.core.importing.JsonInputResult
import ai.pickyour.core.importing.JsonRejection
import com.fasterxml.jackson.databind.node.ObjectNode
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path

class ContractDocumentStoreTest {
    @TempDir lateinit var root: Path
    private val store by lazy { ContractDocumentStore(root) }

    private fun resource(path: String): ByteArray =
        requireNotNull(javaClass.getResourceAsStream(path)).use { it.readBytes() }
    private fun example(name: String) = resource("/contracts/v1/examples/$name.json")
    private fun parse(bytes: ByteArray): ObjectNode =
        (BoundedJsonReader().read(bytes.inputStream()) as JsonInputResult.Parsed).value

    private fun <T> read(type: ContractDocumentType<T>, key: String): ContractAdmission<T> =
        (store.get(type, key) as ContractStoreRead.Read).admission

    @Test
    fun `admitted documents round-trip byte for byte including decimal spelling`() {
        // Synthetic money with trailing zeroes; a binary float would print 578.5.
        val text = String(example("cost-estimate")).replace("\"576.00\"", "\"576.000000000000\"")
        val written = store.put(ContractDocumentType.COST_ESTIMATE, "synthetic-estimate-1", text.byteInputStream(),
            ContractBoundarySource.NETWORK)
        assertTrue(written is ContractAdmission.Admitted)
        assertArrayEquals(text.toByteArray(), store.rawBytes(ContractDocumentType.COST_ESTIMATE, "synthetic-estimate-1"))
        val reread = read(ContractDocumentType.COST_ESTIMATE, "synthetic-estimate-1") as ContractAdmission.Admitted
        assertEquals(ContractBoundarySource.STORAGE, reread.source)
        assertEquals("576.000000000000", reread.value.lineItems[0].amount.amount)
        assertEquals(listOf("synthetic-estimate-1"), store.keys(ContractDocumentType.COST_ESTIMATE))
    }

    @Test
    fun `every self-versioned example can be stored and re-admitted`() {
        val examples = mapOf(
            ContractDocumentType.BUILD to "build", ContractDocumentType.CATALOG to "catalog",
            ContractDocumentType.COST_ESTIMATE to "cost-estimate", ContractDocumentType.DEPENDENCY_GRAPH to "dependency-graph",
            ContractDocumentType.DEPLOYMENT_MANIFEST to "deployment-manifest",
            ContractDocumentType.EVALUATION_REPORT to "evaluation-report", ContractDocumentType.EVENT to "event",
            ContractDocumentType.PRICEBOOK to "pricebook", ContractDocumentType.QUALITY_EVALUATION_RUN to "quality-evaluation-run",
            ContractDocumentType.RESOURCE_ESTIMATE to "resource-estimate", ContractDocumentType.RULESET to "ruleset",
        )
        for ((type, name) in examples) {
            assertTrue(store.put(type, "synthetic-1", example(name).inputStream(), ContractBoundarySource.IMPORT)
                is ContractAdmission.Admitted, name)
            assertTrue(read(type, "synthetic-1") is ContractAdmission.Admitted, name)
        }
        val item = parse(example("catalog"))["items"][0].toString().toByteArray()
        assertTrue(store.put(ContractDocumentType.CATALOG_ITEM, "synthetic-item-1", item.inputStream(),
            ContractBoundarySource.NETWORK) is ContractAdmission.Admitted)
    }

    @Test
    fun `rejected writes persist nothing and keep the previous document`() {
        val good = example("build")
        store.put(ContractDocumentType.BUILD, "b1", good.inputStream(), ContractBoundarySource.IMPORT)
        val future = parse(good).put("schema_version", "2.0.0").toString()
        val rejected = store.put(ContractDocumentType.BUILD, "b1", future.byteInputStream(), ContractBoundarySource.IMPORT)
        assertEquals(ContractBoundaryProblem.UNSUPPORTED_VERSION, (rejected as ContractAdmission.Rejected).problem)
        assertEquals(ContractBoundarySource.IMPORT, rejected.source)
        assertArrayEquals(good, store.rawBytes(ContractDocumentType.BUILD, "b1"))
        val extra = parse(good).put("synthetic_extra", true).toString()
        store.put(ContractDocumentType.BUILD, "b2", extra.byteInputStream(), ContractBoundarySource.NETWORK)
        assertNull(store.rawBytes(ContractDocumentType.BUILD, "b2"))
        assertEquals(listOf("b1"), store.keys(ContractDocumentType.BUILD))
        Files.list(root.resolve("build")).use { files -> assertTrue(files.allMatch { it.fileName.toString() == "b1.json" }) }
    }

    @Test
    fun `tampered or other-version stored files are explicit storage rejections`() {
        store.put(ContractDocumentType.PRICEBOOK, "p1", example("pricebook").inputStream(), ContractBoundarySource.NETWORK)
        val file = root.resolve("pricebook").resolve("p1.json")
        Files.write(file, parse(example("pricebook")).put("schema_version", "1.1.0").toString().toByteArray())
        val other = read(ContractDocumentType.PRICEBOOK, "p1") as ContractAdmission.Rejected
        assertEquals(ContractBoundaryProblem.UNSUPPORTED_VERSION, other.problem)
        assertEquals(ContractBoundarySource.STORAGE, other.source)
        Files.write(file, example("pricebook").copyOf(40))
        val truncated = read(ContractDocumentType.PRICEBOOK, "p1") as ContractAdmission.Rejected
        assertEquals(ContractBoundaryProblem.INVALID_INPUT, truncated.problem)
        // The store reports; it never deletes or repairs the evidence of a bad file.
        assertTrue(Files.exists(file))
    }

    @Test
    fun `absent documents are missing, not defaults`() {
        assertSame(ContractStoreRead.Missing, store.get(ContractDocumentType.RULESET, "absent"))
        assertNull(store.rawBytes(ContractDocumentType.RULESET, "absent"))
        assertEquals(emptyList<String>(), store.keys(ContractDocumentType.RULESET))
    }

    @Test
    fun `keys cannot escape the store and selection has no standalone record`() {
        for (key in listOf("../escape", "a/b", "", ".hidden", "x".repeat(129), "a\\b")) {
            assertThrows<IllegalArgumentException>(key) {
                store.put(ContractDocumentType.BUILD, key, example("build").inputStream(), ContractBoundarySource.IMPORT)
            }
        }
        assertThrows<IllegalArgumentException> { store.get(ContractDocumentType.SELECTION, "s1") }
    }

    @Test
    fun `oversized input is rejected before admission and not stored`() {
        val small = ContractDocumentStore(root, limits = JsonInputLimits(maxBytes = 64))
        val rejected = small.put(ContractDocumentType.BUILD, "b1", example("build").inputStream(),
            ContractBoundarySource.NETWORK) as ContractAdmission.Rejected
        assertEquals(ContractBoundaryProblem.INVALID_INPUT, rejected.problem)
        assertEquals(JsonRejection.LIMIT_EXCEEDED, rejected.inputRejection)
        assertNull(small.rawBytes(ContractDocumentType.BUILD, "b1"))
    }
}
