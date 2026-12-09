package ai.pickyour.core.drafts

import ai.pickyour.core.cache.*
import ai.pickyour.core.drafts.DraftStorageFixtures.assertSameRevision
import ai.pickyour.core.drafts.DraftStorageFixtures.faulty
import ai.pickyour.core.drafts.DraftStorageFixtures.loaded
import ai.pickyour.core.drafts.DraftStorageFixtures.saved
import ai.pickyour.core.drafts.DraftStorageFixtures.seed
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.IOException
import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardOpenOption.CREATE
import java.nio.file.StandardOpenOption.WRITE

/**
 * Android #67: inject failures before, during and after a revision transaction, then reopen storage
 * (a new store instance stands in for process recreation) and check head/revision consistency and CAS.
 */
class DraftTransactionFaultTest {
    @TempDir lateinit var temp: Path
    private fun root(name: String) = Files.createDirectory(temp.resolve(name))
    private fun acknowledged(root: Path): StoredDraft {
        val first = saved(LocalDraftStore(root).save(null, DraftContent(objective = "synthetic first"), mapOf("synthetic.key" to "kept")))
        return saved(LocalDraftStore(root).save(first.version, DraftContent(objective = "synthetic second")))
    }

    /** Either the prior head with all its revisions, or the complete new head: never a partial record. */
    private fun assertConsistent(root: Path, prior: StoredDraft, outcome: DraftSave): StoredDraft {
        val reopened = loaded(LocalDraftStore(root))
        prior.history.forEachIndexed { index, revision -> assertSameRevision(revision, reopened.history[index]) }
        when (outcome) {
            is DraftSave.Failed -> assertEquals(prior.version.hash, reopened.version.hash)
            is DraftSave.Uncertain -> assertTrue(reopened.version.hash == prior.version.hash || reopened.version.hash == outcome.hash)
            is DraftSave.Saved -> assertEquals(outcome.draft.version.hash, reopened.version.hash)
            else -> fail("unexpected $outcome")
        }
        if (reopened.version.hash != prior.version.hash) {
            assertEquals(prior.history.size + 1, reopened.history.size)
            assertEquals("synthetic third", reopened.content.objective)
            assertEquals(mapOf("synthetic.key" to "kept"), reopened.metadata)
        }
        return reopened
    }

    @Test fun `faults at every write point leave the prior or the complete new head and CAS stays strict`() {
        val expectations = mapOf(
            CacheWritePoint.STAGED to false,
            CacheWritePoint.ARTIFACT_PUBLISHED to false,
            CacheWritePoint.POINTER_STAGED to false,
            CacheWritePoint.POINTER_ACTIVATED to true,
        )
        for ((point, activated) in expectations) {
            val root = root("during-$point")
            val prior = acknowledged(root)
            val outcome = faulty(root, point).save(prior.version, DraftContent(objective = "synthetic third"))
            if (activated) assertTrue(outcome is DraftSave.Uncertain, "$point") else
                assertEquals(DraftSave.Failed(DraftStorageFailure.IO_FAILURE), outcome, "$point")
            val reopened = assertConsistent(root, prior, outcome)
            assertEquals(activated, reopened.version.hash != prior.version.hash, "$point")
            // CAS: the stale token conflicts once the head moved; otherwise the retry commits exactly once.
            val retry = LocalDraftStore(root).save(prior.version, DraftContent(objective = "synthetic third"))
            if (activated) assertEquals(DraftSave.Conflict, retry) else assertEquals(prior.history.size + 1, saved(retry).history.size)
        }
    }

    @Test fun `fault after the transaction completes reports uncertainty and the reopened head is complete`() {
        val root = root("after")
        val prior = acknowledged(root)
        val failing = LocalDraftStore(root, { VerifiedArtifactCache(it, LocalDraftStore.MAX_BYTES) }, { throw IOException("synthetic post-commit fault") })
        val outcome = failing.save(prior.version, DraftContent(objective = "synthetic third"))
        assertTrue(outcome is DraftSave.Uncertain)
        assertNotEquals(prior.version.hash, assertConsistent(root, prior, outcome).version.hash)
    }

    @Test fun `faults before the transaction leave storage untouched`() {
        val root = root("before")
        val prior = acknowledged(root)
        val store = LocalDraftStore(root)
        Thread.currentThread().interrupt()
        val cancelled = try { store.save(prior.version, DraftContent(objective = "synthetic third")) }
            finally { Thread.interrupted() }
        assertEquals(DraftSave.Failed(DraftStorageFailure.CANCELLED), cancelled)
        assertConsistent(root, prior, cancelled)
        FileChannel.open(root.resolve("transaction.lock"), CREATE, WRITE).use { channel ->
            channel.lock().use {
                assertEquals(DraftSave.Failed(DraftStorageFailure.BUSY), LocalDraftStore(root).save(prior.version, DraftContent()))
                assertEquals(DraftCompaction.Failed(DraftStorageFailure.BUSY), LocalDraftStore(root).compact())
            }
        }
        assertConsistent(root, prior, DraftSave.Failed(DraftStorageFailure.BUSY))
    }

    @Test fun `faults while migrating every older format keep the original record authoritative`() {
        for (format in 1..3) {
            val root = root("migrate-$format")
            val source = seed(root, SelectionFixtures.resource("/drafts/migration/v$format-partial.json"))
            val original = loaded(LocalDraftStore(root))
            val outcome = faulty(root, CacheWritePoint.POINTER_STAGED).save(original.version, DraftContent(objective = "synthetic third"))
            assertEquals(DraftSave.Failed(DraftStorageFailure.IO_FAILURE), outcome)
            val reopened = loaded(LocalDraftStore(root))
            assertEquals(source, reopened.version.hash)
            assertEquals(format, reopened.localFormatVersion)
        }
    }
}
