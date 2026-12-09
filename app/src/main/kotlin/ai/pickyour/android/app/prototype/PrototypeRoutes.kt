package ai.pickyour.android.app.prototype

import ai.pickyour.core.prototype.PrototypeScreen

/**
 * One screen inside the #29 prototype. [arg] is a kind key, item id or reason subject;
 * [marks] holds item ids ticked for comparison. Small strings only.
 */
data class PrototypeRoute(val screen: PrototypeScreen, val arg: String = "", val marks: List<String> = emptyList()) {
    fun encode(): String = listOf(screen.key, arg, marks.joinToString(",")).joinToString("|")

    companion object {
        const val REASON_STATE = "state"
        const val REASON_COST = "cost"
        const val FINDING_PREFIX = "finding:"
        const val PRICE_PREFIX = "price:"

        fun decode(text: String): PrototypeRoute? {
            val parts = text.split('|')
            if (parts.size != 3 || parts.any { it.length > 256 || it.contains('\n') }) return null
            val screen = PrototypeScreen.fromKey(parts[0]) ?: return null
            val marks = if (parts[2].isEmpty()) emptyList() else parts[2].split(',')
            return PrototypeRoute(screen, parts[1], marks)
        }
    }
}

/**
 * The prototype's inner stack. It lives inside one app destination so the persistent summary
 * and the build stay on screen while the user drills into catalog rows, evidence and reasons;
 * the app's Back pops it first. The root is always the screen map.
 */
class PrototypeRoutes(entries: List<PrototypeRoute> = listOf(ROOT)) {
    private val stack = entries.toMutableList()

    init { require(stack.firstOrNull() == ROOT) { "The prototype stack starts at the screen map" } }

    val current: PrototypeRoute get() = stack.last()
    val canPop: Boolean get() = stack.size > 1
    fun snapshot(): List<PrototypeRoute> = stack.toList()

    /** Pushes [route] unless it is already current; drops the oldest non-root entry when full. */
    fun push(route: PrototypeRoute): Boolean {
        if (route == current) return false
        if (stack.size == MAX_DEPTH) stack.removeAt(1)
        stack += route
        return true
    }

    fun pop(): Boolean {
        if (!canPop) return false
        stack.removeAt(stack.lastIndex)
        return true
    }

    /** Updates the current entry in place (e.g. comparison ticks), keeping depth. */
    fun replaceCurrent(route: PrototypeRoute) { stack[stack.lastIndex] = route }

    /** Pops back to the nearest [screen] below the top; pushes it when there is none. */
    fun returnTo(screen: PrototypeScreen) {
        val index = stack.dropLast(1).indexOfLast { it.screen == screen }
        if (index < 0) { push(PrototypeRoute(screen)); return }
        while (stack.lastIndex > index) stack.removeAt(stack.lastIndex)
    }

    fun encode(): ArrayList<String> = ArrayList(stack.map { it.encode() })

    companion object {
        const val MAX_DEPTH = 24
        val ROOT = PrototypeRoute(PrototypeScreen.SCREEN_MAP)

        /** Restores a saved stack; anything unreadable falls back to the screen map. */
        fun decode(saved: List<String>?): PrototypeRoutes {
            if (saved.isNullOrEmpty() || saved.size > MAX_DEPTH) return PrototypeRoutes()
            val routes = saved.map { PrototypeRoute.decode(it) ?: return PrototypeRoutes() }
            return if (routes.first() == ROOT) PrototypeRoutes(routes) else PrototypeRoutes()
        }
    }
}
