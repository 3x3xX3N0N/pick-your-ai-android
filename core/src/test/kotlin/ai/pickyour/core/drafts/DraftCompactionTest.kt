package ai.pickyour.core.drafts

import ai.pickyour.core.cache.*
import ai.pickyour.core.drafts.DraftStorageFixtures.artifactCount
import ai.pickyour.core.drafts.DraftStorageFixtures.assertSameRevision
import ai.pickyour.core.drafts.DraftStorageFixtures.cache
import ai.pickyour.core.drafts.DraftStorageFixtures.faulty
import ai.pickyour.core.drafts.DraftStorageFixtures.hash
import ai.pickyour.core.drafts.DraftStorageFixtures.loaded
import ai.pickyour.core.drafts.DraftStorageFixtures.saved
import ai.pickyour.core.drafts.DraftStorageFixtures.seed
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path

/** Android #67 bounded retention: compaction never loses a revision or a required artifact. */
class DraftCompactionTest {
    @TempDir lateinit var root: Path
    private fun store() = LocalDraftStore(root)
    private fun edits(count: Int, from: StoredDraft? = null): List<StoredDraft> {
        val out = ArrayList<StoredDraft>()
        var current = from
        repeat(count) { index ->
            current = saved(store().save(current?.version, DraftContent(objective = "synthetic edit $index")))
            out += current!!
        }
        return out
    }

    @Test fun `compaction removes only envelopes the head contains and every revision stays restorable`() {
        val saves = edits(5)
        assertEquals(5L, artifactCount(root))
        val result = store().compact() as DraftCompaction.Compacted
        assertEquals(saves.dropLast(1).map { it.version.hash }.toSet(), result.removed.toSet())
        assertEquals(mapOf(saves.last().version.hash to RetainedRevisionReason.HEAD), result.kept)
        assertTrue(result.complete)
        assertEquals(1L, artifactCount(root))

        // Unavailable-version policy: the removed envelope is Missing, its revision is still in history.
        assertEquals(DraftLoad.Missing, store().revision(saves.first().version.hash))
        val reopened = loaded(LocalDraftStore(root))
        assertEquals(saves.last().version.hash, reopened.version.hash)
        saves.last().history.forEachIndexed { index, revision -> assertSameRevision(revision, reopened.history[index]) }
        val restored = saved(store().restore(reopened.version, 0))
        assertEquals("synthetic edit 0", restored.content.objective)
        assertEquals(DraftSave.Conflict, store().save(saves.first().version, DraftContent()))
    }

    @Test fun `required legacy rollback unreadable and diverging envelopes survive compaction`() {
        val legacy = seed(root, SelectionFixtures.resource("/drafts/migration/v1-partial.json"))
        val anchor = loaded(store())
        val saves = edits(3, anchor)
        val required = saves.first().version.hash
        val garbage = "synthetic unreadable bytes".toByteArray()
        assertTrue(cache(root).install(hash(garbage), garbage.inputStream()) is CacheInstall.Activated)
        val head = saves.last()
        // Installing the stray bytes moved the pointer; re-point the head to its own retained bytes.
        assertTrue(cache(root).install(head.version.hash, DraftStorageFixtures.raw(root, head.version.hash).inputStream())
            is CacheInstall.Activated)
        // A failed save leaves a published, never-activated envelope holding an unacknowledged edit.
        assertEquals(DraftSave.Failed(DraftStorageFailure.IO_FAILURE),
            faulty(root, CacheWritePoint.POINTER_STAGED).save(head.version, DraftContent(objective = "never acknowledged")))

        val result = store().compact(setOf(required)) as DraftCompaction.Compacted
        assertEquals(RetainedRevisionReason.HEAD, result.kept[head.version.hash])
        assertEquals(RetainedRevisionReason.REQUIRED, result.kept[required])
        assertEquals(RetainedRevisionReason.LEGACY_SOURCE, result.kept[legacy])
        assertEquals(RetainedRevisionReason.UNREADABLE, result.kept[hash(garbage)])
        assertEquals(listOf(RetainedRevisionReason.NOT_REDUNDANT), result.kept.values.filter { it == RetainedRevisionReason.NOT_REDUNDANT })
        assertEquals(listOf(saves[1].version.hash), result.removed)
        assertTrue(store().revision(required) is DraftLoad.Available)
        assertTrue(store().revision(legacy) is DraftLoad.Available)
    }

    @Test fun `newest envelope of an older format is kept as the migration rollback point`() {
        val v2 = seed(root, SelectionFixtures.resource("/drafts/migration/v2-partial.json"))
        val saves = edits(3, loaded(store()))
        val result = store().compact() as DraftCompaction.Compacted
        assertEquals(RetainedRevisionReason.ROLLBACK_POINT, result.kept[v2])
        assertEquals(saves.dropLast(1).map { it.version.hash }.toSet(), result.removed.toSet())
        assertEquals(2, (store().revision(v2) as DraftLoad.Available).draft.localFormatVersion)
    }

    @Test fun `failure during compaction leaves the head and every acknowledged revision readable`() {
        val saves = edits(4)
        var faults = 0
        val failing = LocalDraftStore(root) { path ->
            VerifiedArtifactCache(path, LocalDraftStore.MAX_BYTES) {
                if (it == CacheWritePoint.ARTIFACT_DISCARDED && faults++ == 0) throw IOException("synthetic fault mid-removal")
            }
        }
        assertEquals(DraftCompaction.Failed(DraftStorageFailure.IO_FAILURE), failing.compact())
        val reopened = loaded(LocalDraftStore(root))
        assertEquals(saves.last().version.hash, reopened.version.hash)
        assertEquals(4, reopened.history.size)
        val retry = store().compact() as DraftCompaction.Compacted
        assertEquals(1L, artifactCount(root))
        assertEquals(2, retry.removed.size)
        assertEquals(saves.last().version.hash, loaded(LocalDraftStore(root)).version.hash)
    }

    @Test fun `unreadable head blocks compaction and removes nothing`() {
        val saves = edits(3)
        Files.writeString(root.resolve("revisions/${saves.last().version.hash.hex}.bin"), "truncated")
        assertEquals(DraftCompaction.Failed(DraftStorageFailure.CORRUPT), store().compact())
        assertEquals(3L, artifactCount(root))
    }

    @Test fun `artifact quota is bounded and compaction frees room for the next acknowledged edit`() {
        val bounded = { LocalDraftStore(root, CacheRetentionLimits(3, LocalDraftStore.MAX_BYTES.toLong())) }
        var head = saved(bounded().save(null, DraftContent(objective = "a")))
        head = saved(bounded().save(head.version, DraftContent(objective = "b")))
        head = saved(bounded().save(head.version, DraftContent(objective = "c")))
        assertEquals(DraftSave.Failed(DraftStorageFailure.LIMIT_EXCEEDED), bounded().save(head.version, DraftContent(objective = "d")))
        assertEquals(2, (bounded().compact() as DraftCompaction.Compacted).removed.size)
        val next = saved(bounded().save(head.version, DraftContent(objective = "d")))
        assertEquals(listOf("a", "b", "c", "d"), next.history.map { it.content.objective })
    }

    @Test fun `compaction of a missing draft keeps every foreign artifact`() {
        val bytes = "synthetic foreign".toByteArray()
        store()
        assertTrue(cache(root).install(hash(bytes), bytes.inputStream()) is CacheInstall.Activated)
        Files.delete(root.resolve("revisions/active"))
        val result = store().compact() as DraftCompaction.Compacted
        assertTrue(result.removed.isEmpty())
        assertEquals(RetainedRevisionReason.UNREADABLE, result.kept[hash(bytes)])
    }
}
