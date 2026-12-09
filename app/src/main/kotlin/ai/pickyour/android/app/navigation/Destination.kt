package ai.pickyour.android.app.navigation

/**
 * One back-stack entry: an area plus small string arguments (ids, never payloads).
 * Destinations survive process death through saved instance state, which is size-limited;
 * load data from :core/:data by id instead of passing it here.
 */
data class Destination(val area: ScreenArea, val args: Map<String, String> = emptyMap()) {
    init {
        require(args.size <= MAX_ARGS) { "At most $MAX_ARGS arguments" }
        require(args.all { (k, v) -> k.length <= MAX_TEXT && v.length <= MAX_TEXT }) {
            "Argument keys and values are limited to $MAX_TEXT characters"
        }
    }

    fun arg(key: String): String? = args[key]

    companion object {
        const val MAX_ARGS = 16
        const val MAX_TEXT = 256
    }
}
