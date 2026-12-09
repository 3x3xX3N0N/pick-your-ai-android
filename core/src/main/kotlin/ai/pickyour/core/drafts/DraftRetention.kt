package ai.pickyour.core.drafts

import ai.pickyour.core.cache.ArtifactHash
import ai.pickyour.core.cache.CacheDiscard
import ai.pickyour.core.cache.CacheFailure
import ai.pickyour.core.cache.CacheInstall
import ai.pickyour.core.cache.CacheListing
import ai.pickyour.core.cache.CacheRead
import java.util.Collections

/**
 * Why compaction kept a retained revision envelope. Every envelope holds its complete history, so an
 * envelope whose every revision is identical in the current head adds no recoverable user data.
 */
enum class RetainedRevisionReason {
    /** The active head. */
    HEAD,
    /** Named by the caller: a retained build, pending operation or open review still needs these bytes. */
    REQUIRED,
    /** The legacy format-1 source the head records as its provenance identity. */
    LEGACY_SOURCE,
    /** Newest envelope of an older local format, kept so a migration can be rolled back. */
    ROLLBACK_POINT,
    /** Holds revisions the head does not (unacknowledged, diverging or foreign history). */
    NOT_REDUNDANT,
    /** Corrupt, unsupported or unparseable bytes: never discarded, never guessed. */
    UNREADABLE,
}

sealed interface DraftCompaction {
    /** [complete] is false when the bounded scan stopped early; call again to continue. */
    class Compacted(removed: List<ArtifactHash>, kept: Map<ArtifactHash, RetainedRevisionReason>, val complete: Boolean) : DraftCompaction {
        val removed: List<ArtifactHash> = Collections.unmodifiableList(ArrayList(removed))
        val kept: Map<ArtifactHash, RetainedRevisionReason> = Collections.unmodifiableMap(LinkedHashMap(kept))
    }
    /** Head unreadable, busy or I/O failure. Redundant envelopes may already be removed; the head never is. */
    data class Failed(val reason: DraftStorageFailure) : DraftCompaction
}

sealed interface DraftRecoveryScan {
    /** The head is readable (or no draft exists): rollback is refused. */
    class NotNeeded(val head: DraftLoad) : DraftRecoveryScan
    /** Readable retained envelopes, newest revision first. The unreadable head bytes stay on disk. */
    class Recoverable(val headFailure: DraftStorageFailure, candidates: List<StoredDraft>, val complete: Boolean) : DraftRecoveryScan {
        val candidates: List<StoredDraft> = Collections.unmodifiableList(ArrayList(candidates))
    }
    data class Failed(val reason: DraftStorageFailure) : DraftRecoveryScan
}

/** Most retained artifacts one compaction or recovery scan inspects (bounded work per call). */
const val MAX_RETENTION_SCAN = 4 * LocalDraftStore.MAX_HISTORY

private val recoverableHeads = setOf(DraftStorageFailure.CORRUPT, DraftStorageFailure.UNSUPPORTED_VERSION)
private val transientCache = setOf(CacheFailure.BUSY, CacheFailure.IO_FAILURE, CacheFailure.CANCELLED)

private class Scanned(val hash: ArtifactHash, val envelope: DecodedEnvelope?)

/**
 * Bounded retention (Android #67). Removes only envelopes whose complete history is an identical
 * prefix of the readable head, with the same legacy source; their revisions stay available through
 * the head's history and [LocalDraftStore.restore]. Unavailable-version policy: a removed hash then
 * reads as [DraftLoad.Missing] from [LocalDraftStore.revision]. Never removes the head, [required]
 * hashes, the legacy source, the newest envelope of each older format, diverging/unacknowledged
 * envelopes or unreadable bytes. Runs inside the store transaction; the cache rechecks the pointer.
 */
fun LocalDraftStore.compact(required: Set<ArtifactHash> = emptySet()): DraftCompaction =
    guarded({ DraftCompaction.Failed(it) }) {
        val head = when (val loaded = decode(cache.active())) {
            DraftLoad.Missing -> null
            is DraftLoad.Failed -> return@guarded DraftCompaction.Failed(loaded.reason)
            is DraftLoad.Available -> loaded.draft
        }
        val kept = LinkedHashMap<ArtifactHash, RetainedRevisionReason>()
        val redundant = ArrayList<Scanned>()
        val listing = when (val listed = cache.retained(MAX_RETENTION_SCAN)) {
            is CacheListing.Failed -> return@guarded DraftCompaction.Failed(LocalDraftStore.mapFailure(listed.reason))
            is CacheListing.Listed -> listed
        }
        for (hash in listing.hashes) {
            when (hash) {
                head?.version?.hash -> kept[hash] = RetainedRevisionReason.HEAD
                in required -> kept[hash] = RetainedRevisionReason.REQUIRED
                head?.legacySourceHash -> kept[hash] = RetainedRevisionReason.LEGACY_SOURCE
                else -> {
                    val scanned = scan(hash) ?: return@guarded DraftCompaction.Failed(DraftStorageFailure.IO_FAILURE)
                    val envelope = scanned.envelope
                    kept[hash] = when {
                        envelope == null -> RetainedRevisionReason.UNREADABLE
                        head == null || !isPrefixOf(hash, envelope, head) -> RetainedRevisionReason.NOT_REDUNDANT
                        else -> { redundant.add(scanned); continue }
                    }
                }
            }
        }
        val rollbackPoints = redundant.filter { it.envelope!!.format != head!!.localFormatVersion }
            .groupBy { it.envelope!!.format }.values
            .map { group -> group.maxWith(compareBy<Scanned>({ it.envelope!!.history.size }, { it.hash.hex })) }
        rollbackPoints.forEach { kept[it.hash] = RetainedRevisionReason.ROLLBACK_POINT }
        val removable = redundant.map { it.hash } - rollbackPoints.map { it.hash }.toSet()
        if (removable.isEmpty()) return@guarded DraftCompaction.Compacted(emptyList(), kept, listing.complete)
        when (val result = cache.discard(removable)) {
            is CacheDiscard.Failed -> DraftCompaction.Failed(LocalDraftStore.mapFailure(result.reason))
            is CacheDiscard.Discarded -> DraftCompaction.Compacted(result.removed, kept, listing.complete)
        }
    }

/** Lists readable retained envelopes only while the head is corrupt or unsupported. Reads never rewrite. */
fun LocalDraftStore.recoveryCandidates(): DraftRecoveryScan = guarded({ DraftRecoveryScan.Failed(it) }) {
    when (val loaded = decode(cache.active())) {
        DraftLoad.Missing, is DraftLoad.Available -> return@guarded DraftRecoveryScan.NotNeeded(loaded)
        is DraftLoad.Failed -> if (loaded.reason !in recoverableHeads) return@guarded DraftRecoveryScan.Failed(loaded.reason)
            else recover(loaded.reason)
    }
}

private fun LocalDraftStore.recover(headFailure: DraftStorageFailure): DraftRecoveryScan {
    val listing = when (val listed = cache.retained(MAX_RETENTION_SCAN)) {
        is CacheListing.Failed -> return DraftRecoveryScan.Failed(LocalDraftStore.mapFailure(listed.reason))
        is CacheListing.Listed -> listed
    }
    val candidates = listing.hashes.mapNotNull { hash ->
        val scanned = scan(hash) ?: return DraftRecoveryScan.Failed(DraftStorageFailure.IO_FAILURE)
        scanned.envelope?.let { stored(it, hash) }
    }.sortedWith(compareByDescending<StoredDraft> { it.version.number }.thenByDescending { it.history.size }
        .thenBy { it.version.hash.hex })
    return DraftRecoveryScan.Recoverable(headFailure, candidates, listing.complete)
}

/**
 * Explicit rollback: reactivate a readable retained envelope when, and only when, the head is corrupt
 * or unsupported. The unreadable bytes are kept (compaction reports them UNREADABLE), so a newer app
 * can still read them. A readable or missing head yields Conflict; a hash no longer retained yields
 * UnknownRevision. Activation failures follow ordinary save semantics, including Uncertain.
 */
fun LocalDraftStore.rollBack(target: DraftVersion): DraftSave {
    var attempted: ArtifactHash? = null
    return guarded({ reason -> attempted?.let { DraftSave.Uncertain(it) } ?: DraftSave.Failed(reason) }) {
        when (val loaded = decode(cache.active())) {
            DraftLoad.Missing, is DraftLoad.Available -> return@guarded DraftSave.Conflict
            is DraftLoad.Failed -> if (loaded.reason !in recoverableHeads) return@guarded DraftSave.Failed(loaded.reason)
        }
        if (target.store != root) return@guarded DraftSave.Conflict
        val read = cache.pinned(target.hash)
        val bytes = when (read) {
            CacheRead.Missing -> return@guarded DraftSave.UnknownRevision
            is CacheRead.Failed -> return@guarded DraftSave.Failed(LocalDraftStore.mapFailure(read.reason))
            is CacheRead.Available -> read.bytes
        }
        val restored = when (val decoded = decode(read)) {
            is DraftLoad.Available -> decoded.draft
            is DraftLoad.Failed -> return@guarded DraftSave.Failed(decoded.reason)
            DraftLoad.Missing -> return@guarded DraftSave.UnknownRevision
        }
        if (restored.version.number != target.number) return@guarded DraftSave.Conflict
        attempted = target.hash
        when (val result = cache.install(target.hash, bytes.inputStream())) {
            is CacheInstall.Activated -> DraftSave.Saved(restored)
            is CacheInstall.ActivationUncertain -> DraftSave.Uncertain(target.hash)
            is CacheInstall.Failed -> DraftSave.Failed(LocalDraftStore.mapFailure(result.reason))
        }
    }
}

/** Null signals a transient read failure; a null envelope means unreadable-but-retained bytes. */
private fun LocalDraftStore.scan(hash: ArtifactHash): Scanned? = when (val read = cache.pinned(hash)) {
    is CacheRead.Available -> Scanned(hash, try { DraftEnvelope.decode(read.bytes) } catch (_: EnvelopeFailure) { null })
    is CacheRead.Failed -> if (read.reason in transientCache) null else Scanned(hash, null)
    CacheRead.Missing -> Scanned(hash, null)
}

private fun isPrefixOf(hash: ArtifactHash, envelope: DecodedEnvelope, head: StoredDraft): Boolean {
    val legacy = if (envelope.format == 1) hash else envelope.legacySourceHash
    if (legacy != head.legacySourceHash || envelope.history.size > head.history.size) return false
    return envelope.history.indices.all { index -> sameRevision(envelope.history[index], head.history[index]) }
}

private fun sameRevision(a: StoredRevision, b: StoredRevision) = a.number == b.number && a.change == b.change &&
    a.restoredFrom == b.restoredFrom && a.content == b.content && a.metadata == b.metadata && a.selectionChange == b.selectionChange
