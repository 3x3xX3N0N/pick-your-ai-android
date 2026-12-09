package ai.pickyour.android.data.drafts

import ai.pickyour.core.drafts.DraftCompaction
import ai.pickyour.core.drafts.DraftContent
import ai.pickyour.core.drafts.DraftLoad
import ai.pickyour.core.drafts.DraftRecoveryScan
import ai.pickyour.core.drafts.DraftSave
import ai.pickyour.core.drafts.LocalDraftStore
import ai.pickyour.core.drafts.RetainedRevisionReason
import ai.pickyour.core.drafts.StoredDraft
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.nio.file.Files
import java.nio.file.Path

class StoreDraftRepositoryTest {
    @get:Rule val folder = TemporaryFolder()
    private val root: Path by lazy { folder.newFolder("drafts").toPath() }
    private fun repository(every: Long = 3, required: () -> Set<ai.pickyour.core.cache.ArtifactHash> = { emptySet() }) =
        StoreDraftRepository(LocalDraftStore(root), DraftRetentionPolicy(every), required)
    private fun artifacts() = Files.list(root.resolve("revisions")).use { s -> s.filter { it.toString().endsWith(".bin") }.count() }
    private fun save(repo: DraftRepository, head: StoredDraft?, objective: String) =
        (repo.save(head?.version, DraftContent(objective = objective)) as DraftSave.Saved).draft

    @Test fun retentionCadenceIsKeyedOnTheDurableRevisionNumber() {
        assertEquals(listOf(2L, 5L, 8L), (0L..8L).filter { DraftRetentionPolicy(3).dueAfter(it) })
        var head: StoredDraft? = null
        val counts = (0 until 6).map { index ->
            // A fresh repository per edit stands in for process recreation: no in-memory counter.
            head = save(repository(), head, "synthetic $index")
            artifacts()
        }
        assertEquals(listOf(1L, 2L, 1L, 2L, 3L, 1L), counts)
        val reopened = (repository().load() as DraftLoad.Available).draft
        assertEquals((0 until 6).map { "synthetic $it" }, reopened.history.map { it.content.objective })
    }

    @Test fun conflictsFailuresAndUnchangedSavesNeverCompact() {
        val first = save(repository(), null, "synthetic 0")
        val second = save(repository(), first, "synthetic 1")
        assertEquals(DraftSave.Conflict, repository().save(first.version, DraftContent(objective = "stale")))
        // Revision 1 + unchanged content is a no-op acknowledgement and must not trigger compaction.
        assertEquals(second.version.hash, (repository(every = 2).save(second.version, second.content) as DraftSave.Saved).draft.version.hash)
        assertEquals(2L, artifacts())
    }

    @Test fun requiredArtifactsSurviveCadenceCompaction() {
        val first = save(repository(), null, "synthetic 0")
        val pinned = setOf(first.version.hash)
        val second = save(repository(required = { pinned }), first, "synthetic 1")
        save(repository(required = { pinned }), second, "synthetic 2")
        assertEquals(2L, artifacts())
        assertTrue(repository().revision(first.version.hash) is DraftLoad.Available)
        assertEquals(DraftLoad.Missing, repository().revision(second.version.hash))
        val explicit = repository(required = { pinned }).compact() as DraftCompaction.Compacted
        assertEquals(RetainedRevisionReason.REQUIRED, explicit.kept[first.version.hash])
    }

    @Test fun recoveryIsExplicitThroughTheRepository() {
        val first = save(repository(), null, "synthetic 0")
        val second = save(repository(), first, "synthetic 1")
        assertTrue(repository().recoveryCandidates() is DraftRecoveryScan.NotNeeded)
        Files.write(root.resolve("revisions/${second.version.hash.hex}.bin"), "synthetic damage".toByteArray())
        assertFalse(repository().load() is DraftLoad.Available)
        val scan = repository().recoveryCandidates() as DraftRecoveryScan.Recoverable
        val recovered = (repository().rollBack(scan.candidates.single().version) as DraftSave.Saved).draft
        assertEquals(first.version.hash, recovered.version.hash)
        assertEquals("synthetic damage", String(Files.readAllBytes(root.resolve("revisions/${second.version.hash.hex}.bin"))))
    }
}
