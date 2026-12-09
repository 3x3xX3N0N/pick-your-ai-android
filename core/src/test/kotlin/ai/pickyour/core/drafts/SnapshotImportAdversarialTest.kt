package ai.pickyour.core.drafts

import ai.pickyour.core.cache.ArtifactHash
import ai.pickyour.core.cache.CacheRead
import ai.pickyour.core.cache.VerifiedArtifactCache
import ai.pickyour.core.contracts.FrozenDocument
import ai.pickyour.core.contracts.FrozenSchemaValidator
import ai.pickyour.core.contracts.FrozenValidation
import ai.pickyour.core.importing.AdversarialMutations
import ai.pickyour.core.preview.PreviewDraftId
import com.fasterxml.jackson.databind.node.ObjectNode
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Assertions.fail
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.nio.ByteBuffer
import java.nio.file.Files
import java.nio.file.Path
import java.util.Random

/**
 * Android #31 cases ADV-SNP-01..05: retained snapshot bundles and stored drafts as untrusted
 * bytes (threat model T02/T09). A tampered or hostile record must fail with a typed reason and
 * leave acknowledged durable state untouched; the adjacent valid record keeps working.
 */
class SnapshotImportAdversarialTest {
    @TempDir lateinit var root: Path
    private val validator = FrozenSchemaValidator()

    private fun sourcePath() = root.resolve("source").also { Files.createDirectories(it) }
    private fun bundle(): ByteArray {
        val store = LocalDraftStore(sourcePath())
        val source = (store.save(null, ProjectionFixtures.content(allKinds = true),
            mapOf("retained/field" to AdversarialMutations.SECRET_SENTINEL)) as DraftSave.Saved).draft
        val review = store.prepareSnapshotCandidate(source.version, ProjectionFixtures.inputs()) as DraftProjectionPreparation.Review
        return SnapshotBundleCodec.encode(DraftSnapshotCandidate(review))
    }

    private class Parts(val manifest: ObjectNode, val members: LinkedHashMap<String, ByteArray>)
    private fun parts(bytes: ByteArray): Parts {
        val input = ByteBuffer.wrap(bytes).position(14) as ByteBuffer
        input.int
        val manifest = ProjectionFixtures.mapper.readTree(ByteArray(input.int).also(input::get)) as ObjectNode
        val members = linkedMapOf<String, ByteArray>()
        manifest["members"].forEach { members[it["kind"].textValue()] = ByteArray(it["bytes"].intValue()).also(input::get) }
        return Parts(manifest, members)
    }
    private fun pack(parts: Parts): ByteArray {
        val manifest = ProjectionFixtures.bytes(parts.manifest)
        val output = ByteArrayOutputStream()
        DataOutputStream(output).use { stream ->
            stream.write("PYAI-SNAPSHOT\u0000".toByteArray()); stream.writeInt(1)
            stream.writeInt(manifest.size); stream.write(manifest); parts.members.values.forEach(stream::write)
        }
        return output.toByteArray()
    }

    /** Decodes [bytes]; any outcome other than a typed archive failure or a fully valid snapshot fails the case. */
    private fun decodeOrReject(bytes: ByteArray, case: String): RetainedDraftSnapshot? {
        val copy = bytes.copyOf()
        val result = try { SnapshotBundleCodec.decode(bytes) } catch (failure: ArchiveFormatFailure) {
            assertNull(failure.message, case)
            null
        } catch (failure: Throwable) {
            fail<Nothing>("$case escaped as ${failure.javaClass.name}")
        }
        assertArrayEquals(copy, bytes, "$case mutated caller input")
        return result
    }

    @Test fun `ADV-SNP-01 re-digested structural mutations either fail typed or decode only schema valid members`() {
        val good = bundle()
        val original = parts(good)
        val random = Random(3101)
        var accepted = 0
        repeat(400) { iteration ->
            val parts = parts(good)
            val kind = if (iteration % 3 == 0) null else original.members.keys.elementAt(random.nextInt(original.members.size))
            val label = if (kind == null) AdversarialMutations.mutate(parts.manifest, random) else {
                val node = ProjectionFixtures.mapper.readTree(parts.members.getValue(kind)) as ObjectNode
                val label = AdversarialMutations.mutate(node, random)
                val bytes = try { ProjectionFixtures.bytes(node) } catch (_: Exception) { return@repeat }
                parts.members[kind] = bytes
                // A forger can always recompute digests; integrity alone is not authority.
                (parts.manifest["members"].single { it["kind"].textValue() == kind } as ObjectNode)
                    .put("bytes", bytes.size).put("sha256", archiveHash(bytes).hex)
                label
            }
            val case = "seed 3101 iteration $iteration ${kind ?: "manifest"} $label"
            val bytes = try { pack(parts) } catch (_: Exception) { return@repeat }
            val decoded = decodeOrReject(bytes, case) ?: return@repeat
            accepted++
            assertEquals(FrozenValidation.Valid, validator.validate(FrozenDocument.BUILD, decoded.bytes().inputStream()), case)
            decoded.pins.forEach { pin ->
                assertEquals(FrozenValidation.Valid, validator.validate(pin.kind.document, decoded.artifactBytes(pin.kind)!!.inputStream()), case)
            }
        }
        assertTrue(accepted < 400)
        assertTrue(decodeOrReject(good, "adjacent valid") != null)
    }

    @Test fun `ADV-SNP-02 byte corruption truncation and hostile framing fail typed without mutating input`() {
        val good = bundle()
        val random = Random(3102)
        repeat(300) { iteration -> decodeOrReject(AdversarialMutations.corrupt(good, random), "seed 3102 iteration $iteration") }
        val framing = listOf(
            good.copyOf().also { ByteBuffer.wrap(it).putInt(14, 2) },
            good.copyOf().also { ByteBuffer.wrap(it).putInt(18, -1) },
            good.copyOf().also { ByteBuffer.wrap(it).putInt(18, Int.MAX_VALUE) },
            good + ByteArray(1),
            ByteArray(SnapshotBundleCodec.MAX_BYTES + 1),
        )
        framing.forEachIndexed { index, bytes -> assertNull(decodeOrReject(bytes, "framing $index")) }
        assertEquals(SnapshotArchiveFailure.UNSUPPORTED_VERSION,
            assertThrows(ArchiveFormatFailure::class.java) { SnapshotBundleCodec.decode(framing[0]) }.reason)
    }

    @Test fun `ADV-SNP-03 unexpected member versions and smuggled members are rejected`() {
        val good = bundle()
        val future = parts(good).also { parts ->
            val node = ProjectionFixtures.mapper.readTree(parts.members.getValue("catalog")) as ObjectNode
            val bytes = ProjectionFixtures.bytes(node.put("schema_version", "2.0.0"))
            parts.members["catalog"] = bytes
            (parts.manifest["members"][2] as ObjectNode).put("bytes", bytes.size).put("sha256", archiveHash(bytes).hex)
        }
        assertEquals(SnapshotArchiveFailure.UNSUPPORTED_VERSION,
            assertThrows(ArchiveFormatFailure::class.java) { SnapshotBundleCodec.decode(pack(future)) }.reason)
        val smuggled = parts(good).also { parts ->
            val payload = AdversarialMutations.INJECTION_STRINGS.joinToString("\n").toByteArray()
            parts.members["../../files/payload"] = payload
            (parts.manifest["members"] as com.fasterxml.jackson.databind.node.ArrayNode).addObject()
                .put("kind", "../../files/payload").put("bytes", payload.size).put("sha256", archiveHash(payload).hex)
        }
        assertNull(decodeOrReject(pack(smuggled), "smuggled member"))
        assertFalse(Files.exists(root.resolve("files")))
    }

    @Test fun `ADV-SNP-04 tampered stored draft fails typed and is never silently replaced`() {
        val store = LocalDraftStore(sourcePath())
        val saved = (store.save(null, ProjectionFixtures.content(allKinds = true), mapOf("k" to "v")) as DraftSave.Saved).draft
        val cache = VerifiedArtifactCache(sourcePath().resolve("revisions"))
        val stored = (cache.active() as CacheRead.Available).bytes
        val revisionFile = Files.list(sourcePath().resolve("revisions")).use { files ->
            files.filter { it.fileName.toString().endsWith(".bin") }.toList().single()
        }
        val random = Random(3104)
        repeat(40) { iteration ->
            val hostile = AdversarialMutations.corrupt(stored, random)
            Files.write(revisionFile, hostile)
            val load = try { store.load() } catch (failure: Throwable) {
                fail<Nothing>("seed 3104 iteration $iteration escaped as ${failure.javaClass.name}")
            }
            assertTrue(load is DraftLoad.Failed, "seed 3104 iteration $iteration")
            // A blind save over unreadable state must not overwrite the acknowledged record.
            val blind = store.save(null, ProjectionFixtures.content(), emptyMap())
            assertFalse(blind is DraftSave.Saved, "seed 3104 iteration $iteration")
            assertArrayEquals(hostile, Files.readAllBytes(revisionFile), "seed 3104 iteration $iteration")
        }
        Files.write(revisionFile, stored)
        val restored = (store.load() as DraftLoad.Available).draft.version
        assertEquals(saved.version.number, restored.number)
        assertEquals(saved.version.hash, restored.hash)
    }

    @Test fun `ADV-SNP-05 hostile object identifiers cannot address storage outside their namespace`() {
        val hostile = listOf("../guest-draft", "guest-draft/../..", "guest-draft\u0000", "GUEST-DRAFT", "guest-draft ",
            "draft-00000000-0000-0000-0000-00000000000g", "draft-00000000-0000-0000-0000-000000000000/..",
            "draft-00000000-0000-0000-0000-000000000000\n", "/data/data/ai.pickyour.android/files", "", ".", "..")
        hostile.forEach { value ->
            val failure = assertThrows(IllegalArgumentException::class.java, { PreviewDraftId(value) }, value)
            if (value.length > 2) assertFalse(failure.message.orEmpty().contains(value), value)
        }
        listOf("../" + "a".repeat(61), "A".repeat(64), "a".repeat(63), "a".repeat(64) + "\n", "*".repeat(64)).forEach { value ->
            val failure = assertThrows(IllegalArgumentException::class.java, { ArtifactHash(value) }, value)
            assertFalse(failure.message.orEmpty().contains(value), value)
        }
        assertEquals("PreviewDraftId", PreviewDraftId("draft-00000000-0000-0000-0000-000000000000").toString())
        assertEquals("guest-draft", PreviewDraftId("guest-draft").value)
    }
}
