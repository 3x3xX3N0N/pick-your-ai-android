package ai.pickyour.android.app.navigation

/**
 * SDK-free back stack. The root is never popped; pushing the current destination again is
 * a no-op, and depth is bounded so saved instance state stays small.
 */
class BackStack private constructor(entries: List<Destination>) {
    private val entries = entries.toMutableList()

    constructor(root: Destination) : this(listOf(root))

    val current: Destination get() = entries.last()
    val depth: Int get() = entries.size
    val canGoBack: Boolean get() = entries.size > 1
    fun snapshot(): List<Destination> = entries.toList()

    /** Returns false when [destination] is already current. */
    fun push(destination: Destination): Boolean {
        if (destination == current) return false
        if (entries.size == MAX_DEPTH) entries.removeAt(1)
        entries += destination
        return true
    }

    /** Removes the current entry; returns false at the root. */
    fun pop(): Boolean {
        if (!canGoBack) return false
        entries.removeAt(entries.lastIndex)
        return true
    }

    /** Clears everything above the root. Returns the number of removed entries. */
    fun popToRoot(): Int {
        val removed = entries.size - 1
        while (entries.size > 1) entries.removeAt(entries.lastIndex)
        return removed
    }

    companion object {
        const val MAX_DEPTH = 32

        /** Rebuilds a saved stack; an empty or over-deep list falls back to [root]. */
        fun restore(saved: List<Destination>, root: Destination): BackStack =
            if (saved.isEmpty() || saved.size > MAX_DEPTH || saved.first() != root) BackStack(root)
            else BackStack(saved)
    }
}
