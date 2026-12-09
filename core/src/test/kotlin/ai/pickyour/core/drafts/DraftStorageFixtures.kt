package ai.pickyour.core.drafts

import ai.pickyour.core.cache.*
import org.junit.jupiter.api.Assertions.*
import java.nio.file.Files
import java.nio.file.Path
import java.security.MessageDigest

/** Synthetic stored-format fixtures (Android #67): every supported local format at three fill levels. */
internal object DraftStorageFixtures {
    enum class Fill { EMPTY, PARTIAL, FULL }
    data class Stored(val format: Int, val fill: Fill, val path: String) {
        val bytes: ByteArray get() = SelectionFixtures.resource(path)
        override fun toString() = "v$format-${fill.name.lowercase()}"
    }

    val SUPPORTED_FORMATS = 1..5
    val ALL: List<Stored> = SUPPORTED_FORMATS.flatMap { format ->
        Fill.entries.map { fill ->
            // The pre-existing v2/v3 fixtures are the full representatives of those formats.
            val path = if (fill == Fill.FULL && format in 2..3) "/drafts/local-format-$format.json"
                else "/drafts/migration/v$format-${fill.name.lowercase()}.json"
            Stored(format, fill, path)
        }
    }

    fun hash(bytes: ByteArray) = ArtifactHash(MessageDigest.getInstance("SHA-256").digest(bytes)
        .joinToString("") { "%02x".format(it.toInt() and 255) })
    fun cache(root: Path) = VerifiedArtifactCache(root.resolve("revisions"), LocalDraftStore.MAX_BYTES)
    fun faulty(root: Path, at: CacheWritePoint) = LocalDraftStore(root) { path ->
        VerifiedArtifactCache(path, LocalDraftStore.MAX_BYTES) { if (it == at) throw java.io.IOException("synthetic fault at $it") }
    }

    /** Activates [bytes] as the head exactly as written by an older or newer app version. */
    fun seed(root: Path, bytes: ByteArray): ArtifactHash {
        LocalDraftStore(root)
        val hash = hash(bytes)
        assertTrue(cache(root).install(hash, bytes.inputStream()) is CacheInstall.Activated)
        return hash
    }
    fun raw(root: Path, hash: ArtifactHash) = (cache(root).pinned(hash) as CacheRead.Available).bytes
    fun artifactCount(root: Path) = Files.list(root.resolve("revisions")).use { s -> s.filter { it.fileName.toString().endsWith(".bin") }.count() }
    fun loaded(store: LocalDraftStore) = (store.load() as DraftLoad.Available).draft
    fun saved(result: DraftSave) = (result as DraftSave.Saved).draft

    fun assertSameRevision(expected: StoredRevision, actual: StoredRevision) {
        assertEquals(expected.number, actual.number)
        assertEquals(expected.change, actual.change)
        assertEquals(expected.restoredFrom, actual.restoredFrom)
        assertEquals(expected.content, actual.content)
        assertEquals(expected.metadata, actual.metadata)
        assertEquals(expected.selectionChange, actual.selectionChange)
    }
}
