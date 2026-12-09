package ai.pickyour.core.drafts

import ai.pickyour.core.cache.ArtifactHash
import ai.pickyour.core.drafts.DraftStorageFixtures.ALL
import ai.pickyour.core.drafts.DraftStorageFixtures.Fill
import ai.pickyour.core.drafts.DraftStorageFixtures.assertSameRevision
import ai.pickyour.core.drafts.DraftStorageFixtures.loaded
import ai.pickyour.core.drafts.DraftStorageFixtures.raw
import ai.pickyour.core.drafts.DraftStorageFixtures.saved
import ai.pickyour.core.drafts.DraftStorageFixtures.seed
import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.node.ObjectNode
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path

/** Android #67: every supported stored schema version x empty/partial/full, plus corrupt records. */
class DraftMigrationMatrixTest {
    @TempDir lateinit var temp: Path
    private val mapper = SelectionFixtures.mapper
    private fun root(name: String) = Files.createDirectory(temp.resolve(name))
    private fun headJson(bytes: ByteArray, format: Int): JsonNode =
        mapper.readTree(bytes).let { if (format == 1) it else it["history"].last() }

    @Test fun `matrix covers every supported format at every fill level`() {
        assertEquals(DraftStorageFixtures.SUPPORTED_FORMATS.toList(), ALL.map { it.format }.distinct())
        for (fixture in ALL) assertEquals(fixture.format, mapper.readTree(fixture.bytes)["local_format_version"].intValue(), "$fixture")
    }

    @Test fun `every format reopens without rewriting bytes and reports its version key without invented values`() {
        for (fixture in ALL) {
            val root = root("read-$fixture")
            val bytes = fixture.bytes
            val hash = seed(root, bytes)
            val draft = loaded(LocalDraftStore(root))
            assertEquals(fixture.format, draft.localFormatVersion, "$fixture")
            assertEquals(hash, draft.version.hash)
            assertArrayEquals(bytes, raw(root, hash), "$fixture: reads never rewrite")
            val json = headJson(bytes, fixture.format)
            val content = json["content"]
            fun text(name: String) = content[name].let { if (it.isNull) null else it.textValue() }
            assertEquals(text("objective"), draft.content.objective, "$fixture")
            assertEquals(text("context"), draft.content.context, "$fixture")
            assertEquals(text("primaryModel"), draft.content.primaryModel, "$fixture")
            for (tier in OptionalTier.entries) {
                val stored = content["optional"][tier.name]
                assertEquals(stored["activation"].textValue(), draft.content.optional.getValue(tier).activation.name)
                assertEquals(stored["selections"].map { it.textValue() }.toSet(), draft.content.optional.getValue(tier).selections)
                assertEquals(stored["settings"].properties().associate { it.key to it.value.textValue() },
                    draft.content.optional.getValue(tier).settings)
            }
            assertEquals(json["metadata"].properties().associate { it.key to it.value.textValue() }, draft.metadata, "$fixture")
            if (fixture.format < 3) assertEquals(DraftWorkload(), draft.content.workload, "$fixture: no workload is invented")
            if (fixture.format < 4) assertTrue(draft.content.components.selections.isEmpty(), "$fixture: no selection is invented")
            if (fixture.fill == Fill.EMPTY) {
                assertNull(draft.content.objective)
                assertNull(draft.content.primaryModel)
                assertEquals(DraftWorkload(), draft.content.workload)
                assertTrue(draft.content.components.selections.isEmpty())
            }
            assertEquals(fixture.format == 1 && draft.version.number > 0, draft.earlierHistoryUnavailable)
        }
    }

    @Test fun `first edit migrates every format keeping identities settings and artifact locks`() {
        for (fixture in ALL) {
            val root = root("migrate-$fixture")
            val bytes = fixture.bytes
            val source = seed(root, bytes)
            val original = loaded(LocalDraftStore(root))
            val edited = DraftContent("synthetic edit", original.content.context, original.content.primaryModel,
                original.content.optional, original.content.workload, original.content.components)
            val migrated = saved(LocalDraftStore(root).save(original.version, edited))
            assertEquals(if (fixture.format == 5) 5 else 4, migrated.localFormatVersion, "$fixture")
            assertEquals(original.history.size + 1, migrated.history.size)
            original.history.forEachIndexed { index, revision -> assertSameRevision(revision, migrated.history[index]) }
            assertEquals(original.version.number + 1, migrated.version.number)
            // Build identity: a legacy record keeps its own hash as provenance; newer formats keep theirs.
            assertEquals(if (fixture.format == 1) source else original.legacySourceHash, migrated.legacySourceHash, "$fixture")
            assertEquals(original.metadata, migrated.metadata, "$fixture: settings metadata")
            assertEquals(original.content.optional, migrated.content.optional, "$fixture: tier settings")
            assertEquals(original.content.workload, migrated.content.workload)
            val before = original.content.components.selections
            val after = migrated.content.components.selections
            assertEquals(before.map { Triple(it.id, it.catalogItemId, it.catalogItemVersion) },
                after.map { Triple(it.id, it.catalogItemId, it.catalogItemVersion) }, "$fixture: artifact locks")
            assertEquals(before.map { it.settings to it.role }, after.map { it.settings to it.role }, "$fixture: selection settings")
            assertEquals(original.content.components.links, migrated.content.components.links)

            // Recreation: a new store instance sees the acknowledged head and the untouched source.
            val reopened = loaded(LocalDraftStore(root))
            assertEquals(migrated.version.hash, reopened.version.hash)
            assertArrayEquals(bytes, raw(root, source))
            assertEquals(fixture.format, (LocalDraftStore(root).revision(source) as DraftLoad.Available).draft.localFormatVersion)
            val restored = saved(LocalDraftStore(root).restore(reopened.version, original.version.number))
            assertEquals(original.content, restored.content, "$fixture: pre-migration content restorable")
        }
    }

    private fun corruptions(bytes: ByteArray, format: Int): List<Pair<ByteArray, DraftStorageFailure>> {
        val extra = (mapper.readTree(bytes) as ObjectNode).put("future-field", "retain-me")
        val badRevision = (mapper.readTree(bytes) as ObjectNode).put("revision", "synthetic")
        val future = (mapper.readTree(bytes) as ObjectNode).put("local_format_version", 6)
        val cases = mutableListOf(
            bytes.copyOf(bytes.size / 2) to DraftStorageFailure.CORRUPT,
            mapper.writeValueAsBytes(extra) to DraftStorageFailure.CORRUPT,
            mapper.writeValueAsBytes(badRevision) to DraftStorageFailure.CORRUPT,
            mapper.writeValueAsBytes(future) to DraftStorageFailure.UNSUPPORTED_VERSION,
        )
        if (format >= 2) {
            val gap = mapper.readTree(bytes) as ObjectNode
            (gap["history"].first() as ObjectNode).put("number", 99)
            cases += mapper.writeValueAsBytes(gap) to DraftStorageFailure.CORRUPT
        }
        return cases
    }

    @Test fun `corrupt records of every format fail closed keep their bytes and roll back to the prior valid record`() {
        var case = 0
        for (fixture in ALL.filter { it.fill != Fill.EMPTY }) {
            for ((bad, reason) in corruptions(fixture.bytes, fixture.format)) {
                val root = root("corrupt-${case++}")
                val valid = seed(root, fixture.bytes)
                val damaged = seed(root, bad)
                assertEquals(DraftLoad.Failed(reason), LocalDraftStore(root).load(), "$fixture")
                assertEquals(DraftSave.Failed(reason), LocalDraftStore(root).save(null, DraftContent()))
                assertArrayEquals(bad, raw(root, damaged))

                val scan = LocalDraftStore(root).recoveryCandidates() as DraftRecoveryScan.Recoverable
                assertEquals(reason, scan.headFailure)
                assertEquals(listOf(valid), scan.candidates.map { it.version.hash }, "$fixture")
                val recovered = saved(LocalDraftStore(root).rollBack(scan.candidates.single().version))
                assertEquals(valid, recovered.version.hash)
                assertEquals(fixture.format, loaded(LocalDraftStore(root)).localFormatVersion)
                assertArrayEquals(bad, raw(root, damaged), "$fixture: unreadable bytes are preserved")
                val compaction = LocalDraftStore(root).compact() as DraftCompaction.Compacted
                assertEquals(RetainedRevisionReason.UNREADABLE, compaction.kept[damaged])
            }
        }
    }

    @Test fun `legacy anchor numbers stay as stored and an unknown earlier timeline is never fabricated`() {
        val root = root("anchor")
        val source = seed(root, ALL.first { it.format == 1 && it.fill == Fill.FULL }.bytes)
        val original = loaded(LocalDraftStore(root))
        assertEquals(12L, original.version.number)
        val migrated = saved(LocalDraftStore(root).save(original.version, DraftContent()))
        assertEquals(listOf(12L, 13L), migrated.history.map { it.number })
        assertEquals(StoredRevisionChange.LEGACY_ANCHOR, migrated.history.first().change)
        assertTrue(migrated.earlierHistoryUnavailable)
        assertEquals(DraftSave.UnknownRevision, LocalDraftStore(root).restore(migrated.version, 0))
        assertEquals(source, migrated.legacySourceHash)
        assertNotEquals(ArtifactHash("0".repeat(64)), migrated.legacySourceHash)
    }
}
