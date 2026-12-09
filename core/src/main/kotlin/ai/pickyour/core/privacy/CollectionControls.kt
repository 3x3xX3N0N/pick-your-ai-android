package ai.pickyour.core.privacy

/** The user's choice for one optional purpose. [NOT_ASKED] behaves exactly like [DECLINED]. */
enum class CollectionConsent(val key: String) {
    NOT_ASKED("not_asked"),
    ALLOWED("allowed"),
    DECLINED("declined");

    companion object {
        /** Unknown or missing stored values read as [NOT_ASKED], which never permits collection. */
        fun fromKey(key: String?): CollectionConsent = entries.firstOrNull { it.key == key } ?: NOT_ASKED
    }
}

/**
 * Decides whether an optional purpose may record anything: only when the build includes a
 * sink for it and the user has allowed it. Consent is read on every call, so a stored change
 * applies immediately.
 */
class CollectionGate(
    val included: Set<CollectionPurpose>,
    private val consent: (CollectionPurpose) -> CollectionConsent,
) {
    fun isIncluded(purpose: CollectionPurpose): Boolean = purpose in included

    fun permits(purpose: CollectionPurpose): Boolean =
        isIncluded(purpose) && consent(purpose) == CollectionConsent.ALLOWED
}

/** One queued optional event. [payload] is opaque to the outbox. */
data class CollectionEvent(val purpose: CollectionPurpose, val payload: Map<String, String>)

/**
 * The single, bounded, in-memory queue every optional sink must read from. Nothing is stored
 * on disk, so nothing survives process death. Declining a purpose discards its queued events,
 * and a sink can never drain an event whose purpose is no longer permitted, so withdrawal
 * also stops retries.
 */
class CollectionOutbox(private val gate: CollectionGate, private val capacity: Int = DEFAULT_CAPACITY) {
    private val queue = ArrayDeque<CollectionEvent>()

    init { require(capacity > 0) { "Capacity must be positive" } }

    /** Queues [event] only if permitted now. Drops the oldest event when full. */
    @Synchronized
    fun record(event: CollectionEvent): Boolean {
        if (!gate.permits(event.purpose)) return false
        if (queue.size == capacity) queue.removeFirst()
        queue.addLast(event)
        return true
    }

    @Synchronized
    fun pending(purpose: CollectionPurpose): Int = queue.count { it.purpose == purpose }

    /** Call after a consent change. Discards events no longer permitted; returns how many. */
    @Synchronized
    fun reconcile(): Int {
        val before = queue.size
        queue.removeAll { !gate.permits(it.purpose) }
        return before - queue.size
    }

    /** Hands permitted events to a sink and forgets them; refused events are discarded too. */
    @Synchronized
    fun drain(): List<CollectionEvent> {
        val permitted = queue.filter { gate.permits(it.purpose) }
        queue.clear()
        return permitted
    }

    companion object {
        const val DEFAULT_CAPACITY = 100
    }
}
