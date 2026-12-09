package ai.pickyour.core.drafts

import ai.pickyour.core.cache.*
import ai.pickyour.core.drafts.DraftStorageFixtures.faulty
import ai.pickyour.core.drafts.DraftStorageFixtures.loaded
import ai.pickyour.core.drafts.DraftStorageFixtures.raw
import ai.pickyour.core.drafts.DraftStorageFixtures.saved
import ai.pickyour.core.drafts.DraftStorageFixtures.seed
import com.fasterxml.jackson.databind.node.ObjectNode
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path

/** Android #67 rollback/recovery: explicit, data-preserving, never an automatic reset. */
class DraftRecoveryTest {
    @TempDir lateinit var temp: Path
    private fun root(name: String) = Files.createDirectory(temp.resolve(name))
    private fun history(root: Path, count: Int): List<StoredDraft> {
        var head: StoredDraft? = null
        return (0 until count).map { index ->
            saved(LocalDraftStore(root).save(head?.version, DraftContent(objective = "synthetic $index"))).also { head = it }
        }
    }

    @Test fun `a newer app's unsupported head is kept while the user rolls back to the newest readable record`() {
        val root = root("unsupported")
        val saves = history(root, 3)
        val newer = (SelectionFixtures.mapper.readTree(raw(root, saves.last().version.hash)) as ObjectNode)
            .put("local_format_version", 6).put("revision", 3)
        val newerBytes = SelectionFixtures.mapper.writeValueAsBytes(newer)
        val newerHash = seed(root, newerBytes)

        val scan = LocalDraftStore(root).recoveryCandidates() as DraftRecoveryScan.Recoverable
        assertEquals(DraftStorageFailure.UNSUPPORTED_VERSION, scan.headFailure)
        assertEquals(saves.reversed().map { it.version.hash }, scan.candidates.map { it.version.hash })
        assertTrue(scan.complete)
        val recovered = saved(LocalDraftStore(root).rollBack(scan.candidates.first().version))
        assertEquals(saves.last().version.hash, recovered.version.hash)
        val next = saved(LocalDraftStore(root).save(recovered.version, DraftContent(objective = "synthetic after rollback")))
        assertEquals(3L, next.version.number)
        assertArrayEquals(newerBytes, raw(root, newerHash))
        val compaction = LocalDraftStore(root).compact() as DraftCompaction.Compacted
        assertEquals(RetainedRevisionReason.UNREADABLE, compaction.kept[newerHash])
        assertArrayEquals(newerBytes, raw(root, newerHash))
    }

    @Test fun `on-disk corruption of the head can roll back without deleting the damaged file`() {
        val root = root("corrupt")
        val saves = history(root, 2)
        val file = root.resolve("revisions/${saves.last().version.hash.hex}.bin")
        Files.writeString(file, "synthetic damage")
        val scan = LocalDraftStore(root).recoveryCandidates() as DraftRecoveryScan.Recoverable
        assertEquals(DraftStorageFailure.CORRUPT, scan.headFailure)
        assertEquals(listOf(saves.first().version.hash), scan.candidates.map { it.version.hash })
        assertEquals(saves.first().version.hash, saved(LocalDraftStore(root).rollBack(scan.candidates.single().version)).version.hash)
        assertEquals("synthetic damage", Files.readString(file))
    }

    @Test fun `rollback is refused while the head is readable or the target is foreign or gone`() {
        val root = root("refused")
        val saves = history(root, 2)
        assertTrue(LocalDraftStore(root).recoveryCandidates() is DraftRecoveryScan.NotNeeded)
        assertEquals(DraftSave.Conflict, LocalDraftStore(root).rollBack(saves.first().version))
        assertEquals(saves.last().version.hash, loaded(LocalDraftStore(root)).version.hash)

        val other = root("foreign")
        val foreign = history(other, 1).single()
        Files.writeString(root.resolve("revisions/${saves.last().version.hash.hex}.bin"), "synthetic damage")
        assertEquals(DraftSave.Conflict, LocalDraftStore(root).rollBack(foreign.version))
        val target = saves.first().version
        Files.delete(root.resolve("revisions/${target.hash.hex}.bin"))
        assertEquals(DraftSave.UnknownRevision, LocalDraftStore(root).rollBack(target))
        assertTrue(LocalDraftStore(root).load() is DraftLoad.Failed)
    }

    @Test fun `rollback activation faults are failed before the pointer moves and uncertain after`() {
        val root = root("faults")
        val saves = history(root, 2)
        Files.writeString(root.resolve("revisions/${saves.last().version.hash.hex}.bin"), "synthetic damage")
        val target = saves.first().version
        assertEquals(DraftSave.Failed(DraftStorageFailure.IO_FAILURE), faulty(root, CacheWritePoint.POINTER_STAGED).rollBack(target))
        assertEquals(DraftLoad.Failed(DraftStorageFailure.CORRUPT), LocalDraftStore(root).load())
        assertEquals(DraftSave.Uncertain(target.hash), faulty(root, CacheWritePoint.POINTER_ACTIVATED).rollBack(target))
        assertEquals(target.hash, loaded(LocalDraftStore(root)).version.hash)
    }

    @Test fun `empty store and transient failures are not recovery`() {
        val root = root("empty")
        val scan = LocalDraftStore(root).recoveryCandidates() as DraftRecoveryScan.NotNeeded
        assertEquals(DraftLoad.Missing, scan.head)
        val store = LocalDraftStore(root)
        Thread.currentThread().interrupt()
        try { assertEquals(DraftRecoveryScan.Failed(DraftStorageFailure.CANCELLED), store.recoveryCandidates()) }
        finally { Thread.interrupted() }
    }
}
