package ai.pickyour.android.data.drafts

import ai.pickyour.core.cache.ArtifactHash
import ai.pickyour.core.drafts.DraftCompaction
import ai.pickyour.core.drafts.DraftLoad
import ai.pickyour.core.drafts.DraftRecoveryScan
import ai.pickyour.core.drafts.DraftSave
import ai.pickyour.core.drafts.DraftSelectionIntent
import ai.pickyour.core.drafts.DraftSelectionSave
import ai.pickyour.core.drafts.DraftContent
import ai.pickyour.core.drafts.DraftVersion
import ai.pickyour.core.drafts.LocalDraftStore
import ai.pickyour.core.drafts.SelectionCatalogSnapshot
import ai.pickyour.core.drafts.compact
import ai.pickyour.core.drafts.recoveryCandidates
import ai.pickyour.core.drafts.rollBack

/**
 * Draft persistence seam for screens (Android #67). Every call touches disk: call off the main thread.
 * Semantics (CAS tokens, Uncertain, Conflict, recovery) are the :core LocalDraftStore's; this adds
 * only the Android retention cadence. No network or account service is involved.
 */
interface DraftRepository {
    fun load(): DraftLoad
    fun revision(hash: ArtifactHash): DraftLoad
    fun save(expected: DraftVersion?, content: DraftContent, metadata: Map<String, String>? = null): DraftSave
    fun restore(expected: DraftVersion, revision: Long): DraftSave
    fun applySelection(intent: DraftSelectionIntent, catalog: SelectionCatalogSnapshot? = null): DraftSelectionSave
    /** Only offers candidates while the head is corrupt or unsupported; never resets automatically. */
    fun recoveryCandidates(): DraftRecoveryScan
    /** Explicit user-confirmed rollback; the unreadable head bytes stay retained. */
    fun rollBack(target: DraftVersion): DraftSave
    fun compact(): DraftCompaction
}

/**
 * Compact after every [compactEvery]th acknowledged revision. Keyed on the durable revision number,
 * so the cadence survives process death without in-memory counters.
 */
data class DraftRetentionPolicy(val compactEvery: Long = DEFAULT_COMPACT_EVERY) {
    init { require(compactEvery > 0) }
    fun dueAfter(revision: Long): Boolean = (revision + 1) % compactEvery == 0L
    companion object { const val DEFAULT_COMPACT_EVERY = 16L }
}

/**
 * [required] names artifacts a retained build or pending operation still needs; compaction keeps them.
 * Envelopes of unacknowledged or uncertain writes are never redundant, so core keeps those regardless.
 * A failed compaction never affects an acknowledged save and is retried at the next due revision.
 */
class StoreDraftRepository(
    private val store: LocalDraftStore,
    private val policy: DraftRetentionPolicy = DraftRetentionPolicy(),
    private val required: () -> Set<ArtifactHash> = { emptySet() },
) : DraftRepository {
    override fun load(): DraftLoad = store.load()
    override fun revision(hash: ArtifactHash): DraftLoad = store.revision(hash)
    override fun save(expected: DraftVersion?, content: DraftContent, metadata: Map<String, String>?): DraftSave =
        store.save(expected, content, metadata).also { if (it is DraftSave.Saved) afterCommit(expected, it.draft.version) }
    override fun restore(expected: DraftVersion, revision: Long): DraftSave =
        store.restore(expected, revision).also { if (it is DraftSave.Saved) afterCommit(expected, it.draft.version) }
    override fun applySelection(intent: DraftSelectionIntent, catalog: SelectionCatalogSnapshot?): DraftSelectionSave =
        store.applySelection(intent, catalog).also { if (it is DraftSelectionSave.Saved) afterCommit(intent.expected, it.draft.version) }
    override fun recoveryCandidates(): DraftRecoveryScan = store.recoveryCandidates()
    override fun rollBack(target: DraftVersion): DraftSave = store.rollBack(target)
    override fun compact(): DraftCompaction = store.compact(required())

    private fun afterCommit(expected: DraftVersion?, committed: DraftVersion) {
        // A no-op save returns the current token; it created no artifact and owes no compaction.
        if (expected?.hash == committed.hash || !policy.dueAfter(committed.number)) return
        compact()
    }
}
