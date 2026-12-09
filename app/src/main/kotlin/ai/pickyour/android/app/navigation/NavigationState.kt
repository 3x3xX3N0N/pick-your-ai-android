package ai.pickyour.android.app.navigation

import android.os.Bundle

/** Bundle codec for the back stack plus each entry's saved screen state. */
internal object NavigationState {
    private const val COUNT = "pya.nav.count"
    private const val ENTRY = "pya.nav.entry."
    private const val AREA = "area"
    private const val ARGS = "args"
    private const val STATE = "state"

    data class Entry(val destination: Destination, val state: Bundle?)

    fun write(out: Bundle, entries: List<Entry>) {
        out.putInt(COUNT, entries.size)
        entries.forEachIndexed { index, entry ->
            val args = Bundle().apply { entry.destination.args.forEach { (k, v) -> putString(k, v) } }
            out.putBundle(ENTRY + index, Bundle().apply {
                putString(AREA, entry.destination.area.key)
                putBundle(ARGS, args)
                entry.state?.let { putBundle(STATE, it) }
            })
        }
    }

    /** Returns null when the saved stack is absent or unreadable (e.g. an area was removed). */
    fun read(saved: Bundle?): List<Entry>? {
        if (saved == null || !saved.containsKey(COUNT)) return null
        val count = saved.getInt(COUNT)
        if (count < 1 || count > BackStack.MAX_DEPTH) return null
        return (0 until count).map { index ->
            val entry = saved.getBundle(ENTRY + index) ?: return null
            val area = ScreenArea.fromKey(entry.getString(AREA)) ?: return null
            val argsBundle = entry.getBundle(ARGS) ?: Bundle()
            val args = argsBundle.keySet().associateWith { argsBundle.getString(it) ?: return null }
            val destination = runCatching { Destination(area, args) }.getOrNull() ?: return null
            Entry(destination, entry.getBundle(STATE))
        }
    }
}
