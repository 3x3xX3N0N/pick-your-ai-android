package ai.pickyour.core.importing

import ai.pickyour.core.contracts.FrozenDocument
import ai.pickyour.core.contracts.FrozenSchemaValidator
import ai.pickyour.core.contracts.FrozenValidation
import ai.pickyour.core.importing.AdversarialMutations.INJECTION_STRINGS
import ai.pickyour.core.importing.AdversarialMutations.SECRET_SENTINEL
import ai.pickyour.core.importing.AdversarialMutations.mapper
import ai.pickyour.core.navigation.ExternalLinkPolicy
import ai.pickyour.core.navigation.LinkDecision
import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.node.NullNode
import com.fasterxml.jackson.databind.node.ObjectNode
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Assertions.fail
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import java.io.ByteArrayInputStream
import java.io.InputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.nio.channels.ServerSocketChannel
import java.util.Random

/**
 * Android #31 cases ADV-IMP-01..08: imported payloads at the frozen-contract boundary
 * (threat model T02/T07). Each case pairs hostile inputs with the adjacent valid use case.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class ImportPayloadAdversarialTest {
    private val validator = FrozenSchemaValidator()
    private val examples = mapOf(
        FrozenDocument.BUILD to "build", FrozenDocument.CATALOG to "catalog",
        FrozenDocument.COST_ESTIMATE to "cost-estimate", FrozenDocument.DEPENDENCY_GRAPH to "dependency-graph",
        FrozenDocument.DEPLOYMENT_MANIFEST to "deployment-manifest", FrozenDocument.EVALUATION_REPORT to "evaluation-report",
        FrozenDocument.EVENT to "event", FrozenDocument.PRICEBOOK to "pricebook",
        FrozenDocument.QUALITY_EVALUATION_RUN to "quality-evaluation-run", FrozenDocument.RESOURCE_ESTIMATE to "resource-estimate",
        FrozenDocument.RULESET to "ruleset",
    )
    private val raw = examples.mapValues { (_, name) ->
        javaClass.getResourceAsStream("/contracts/v1/examples/$name.json")!!.use(InputStream::readBytes)
    }
    private val listener = ServerSocketChannel.open().apply {
        bind(InetSocketAddress(InetAddress.getLoopbackAddress(), 0))
        configureBlocking(false)
    }
    private val trap = "http://127.0.0.1:${(listener.localAddress as InetSocketAddress).port}/adv31"

    @AfterAll fun closeListener() = listener.close()

    private fun tree(document: FrozenDocument) = mapper.readTree(raw.getValue(document)) as ObjectNode
    private fun validate(document: FrozenDocument, bytes: ByteArray) = validator.validate(document, ByteArrayInputStream(bytes))
    private fun validate(document: FrozenDocument, node: ObjectNode) = validate(document, mapper.writeValueAsBytes(node))

    /** No boundary may contact the network; a synchronous validator would have connected before returning. */
    private fun assertNoConnectionAttempt() = assertNull(listener.accept(), "an import boundary opened a network connection")

    @Test fun `ADV-IMP-01 every frozen document rejects unexpected schema versions while its example stays valid`() {
        val hostileVersions = listOf("2.0.0", "1.0.1", "1.0.0 ", "v1.0.0", "1.0.0-adv31", "", null, 1, 1.0)
        examples.keys.forEach { document ->
            assertEquals(FrozenValidation.Valid, validate(document, raw.getValue(document)), "adjacent valid $document")
            val variants = hostileVersions.map { version ->
                tree(document).also { node ->
                    node.set<JsonNode>("schema_version", mapper.valueToTree<JsonNode>(version) ?: NullNode.instance)
                }
            } + listOf(tree(document).also { it.remove("schema_version") })
            variants.forEach { node ->
                assertEquals(FrozenValidation.SchemaMismatch, validate(document, node), "$document ${node["schema_version"]}")
            }
        }
    }

    @Test fun `ADV-IMP-02 structured mutations of every frozen document only produce typed results`() {
        examples.keys.forEach { document ->
            val random = Random(31L * 1_000 + document.ordinal)
            repeat(60) { iteration ->
                val node = tree(document)
                val label = AdversarialMutations.mutate(node, random)
                val bytes = try { mapper.writeValueAsBytes(node) } catch (_: Exception) { return@repeat }
                val result = try { validate(document, bytes) } catch (failure: Throwable) {
                    fail<Nothing>("$document iteration $iteration ($label) escaped as ${failure.javaClass.name}")
                }
                assertFalse(result.toString().contains(SECRET_SENTINEL), "$document iteration $iteration")
            }
        }
        assertNoConnectionAttempt()
    }

    @Test fun `ADV-IMP-03 byte corruption and truncation of every document stay inside the typed reader result`() {
        val reader = BoundedJsonReader()
        examples.keys.forEach { document ->
            val random = Random(3_100L + document.ordinal)
            repeat(80) { iteration ->
                val bytes = AdversarialMutations.corrupt(raw.getValue(document), random)
                val result = try { reader.read(ByteArrayInputStream(bytes)) } catch (failure: Throwable) {
                    fail<Nothing>("$document iteration $iteration escaped as ${failure.javaClass.name}")
                }
                if (result is JsonInputResult.Rejected) assertFalse(result.toString().contains("\""))
                try { validate(document, bytes) } catch (failure: Throwable) {
                    fail<Nothing>("$document validator iteration $iteration escaped as ${failure.javaClass.name}")
                }
            }
        }
    }

    @Test fun `ADV-IMP-04 oversized deep wide and lying streams fail with a bounded typed rejection`() {
        val reader = BoundedJsonReader()
        fun rejected(bytes: ByteArray) = (reader.read(ByteArrayInputStream(bytes)) as JsonInputResult.Rejected).reason
        assertEquals(JsonRejection.LIMIT_EXCEEDED, rejected(AdversarialMutations.nested(10_000)))
        assertEquals(JsonRejection.LIMIT_EXCEEDED, rejected(("{\"a\":[" + "0,".repeat(200_000) + "0]}").toByteArray()))
        assertEquals(JsonRejection.LIMIT_EXCEEDED, rejected("{\"a\":1e999999999}".toByteArray()))
        assertEquals(JsonRejection.LIMIT_EXCEEDED, rejected(("{\"a\":\"" + "A".repeat(20_000) + "\"}").toByteArray()))
        // A provider that claims a tiny size but streams without end is cut off after maxBytes + 1.
        var served = 0L
        val endless = object : InputStream() {
            override fun available() = 2
            override fun read(): Int = (if (served++ == 0L) '{' else ' ').code
        }
        assertEquals(JsonInputResult.Rejected(JsonRejection.LIMIT_EXCEEDED), reader.read(endless))
        assertTrue(served <= JsonInputLimits().maxBytes + 1L)
        // Adjacent valid case: the same shapes inside the budget parse.
        assertTrue(reader.read(ByteArrayInputStream(AdversarialMutations.nested(31))) is JsonInputResult.Parsed)
    }

    @Test fun `ADV-IMP-05 ambiguous encodings and duplicate keys never pick a winner or echo secrets`() {
        val reader = BoundedJsonReader()
        val cases = listOf(
            "{\"owner_ref\":\"a\",\"owner_ref\":\"$SECRET_SENTINEL\"}".toByteArray(),
            "{\"owner_ref\":\"a\",\"owner_\\u0072ef\":\"$SECRET_SENTINEL\"}".toByteArray(),
            byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) + "{\"a\":\"$SECRET_SENTINEL\"}".toByteArray(),
            "{\"a\":\"$SECRET_SENTINEL\"}".toByteArray(Charsets.UTF_16),
            "{\"a\":\"$SECRET_SENTINEL\"}\u0000".toByteArray(),
            "{\"a\":\"$SECRET_SENTINEL\"}{\"b\":1}".toByteArray(),
            "{\"a\":\"\\uD800$SECRET_SENTINEL\"}".toByteArray(),
            "{'a':'$SECRET_SENTINEL'}".toByteArray(),
            "{\"a\":NaN,\"s\":\"$SECRET_SENTINEL\"}".toByteArray(),
            "{\"a\":1 /* $SECRET_SENTINEL */}".toByteArray(),
        )
        cases.forEachIndexed { index, bytes ->
            val result = reader.read(ByteArrayInputStream(bytes))
            assertTrue(result is JsonInputResult.Rejected, "case $index")
            assertFalse(result.toString().contains("ADV31"), "case $index")
            assertTrue(validate(FrozenDocument.BUILD, bytes) is FrozenValidation.InvalidInput, "case $index")
        }
    }

    @Test fun `ADV-IMP-06 injection strings stay inert text through parsing validation and canonical output`() {
        val reader = BoundedJsonReader()
        INJECTION_STRINGS.forEach { payload ->
            val build = tree(FrozenDocument.BUILD).put("name", payload)
            val bytes = mapper.writeValueAsBytes(build)
            val parsed = (reader.read(ByteArrayInputStream(bytes)) as JsonInputResult.Parsed).value
            assertEquals(payload, parsed["name"].textValue())
            assertEquals(FrozenValidation.Valid, validate(FrozenDocument.BUILD, bytes))
            assertEquals("JsonInputResult.Parsed", reader.read(ByteArrayInputStream(bytes)).toString())
        }
        assertNoConnectionAttempt()
    }

    @Test fun `ADV-IMP-07 input supplied schema references and source urls are never dereferenced`() {
        val build = tree(FrozenDocument.BUILD).put("\$schema", trap).put("\$ref", trap).put("\$id", trap)
        assertEquals(FrozenValidation.SchemaMismatch, validate(FrozenDocument.BUILD, build))
        val catalog = tree(FrozenDocument.CATALOG)
        (catalog["items"].first()["provenance"].first() as ObjectNode).put("source_uri", trap)
        assertEquals(FrozenValidation.Valid, validate(FrozenDocument.CATALOG, catalog))
        assertNoConnectionAttempt()
    }

    @Test fun `ADV-IMP-08 frozen uri format admits privileged schemes so navigation policy remains the gate`() {
        // Reviewed scope note R-1: frozen v1 'format: uri' only checks URI syntax. Accepting a
        // contract document is never permission to navigate; every source link must pass
        // ExternalLinkPolicy (default: no hosts) before a user-confirmed browser intent.
        val policy = ExternalLinkPolicy(setOf("synthetic.example"))
        val privileged = listOf("javascript:alert(1)", "file:///data/data/ai.pickyour.android/files/x",
            "content://ai.pickyour.android.provider/drafts", "intent://x#Intent;scheme=https;end",
            "data:text/html;base64,PHNjcmlwdD5hbGVydCgxKTwvc2NyaXB0Pg==", "http://synthetic.example/", trap)
        privileged.forEach { uri ->
            val catalog = tree(FrozenDocument.CATALOG)
            (catalog["items"].first()["provenance"].first() as ObjectNode).put("source_uri", uri)
            assertEquals(FrozenValidation.Valid, validate(FrozenDocument.CATALOG, catalog), uri)
            assertTrue(policy.inspect(uri) is LinkDecision.Rejected, uri)
        }
        assertTrue(policy.inspect("https://synthetic.example/source") is LinkDecision.Candidate)
        assertTrue(ExternalLinkPolicy(emptySet()).inspect("https://synthetic.example/source") is LinkDecision.Rejected)
        assertNoConnectionAttempt()
    }
}
