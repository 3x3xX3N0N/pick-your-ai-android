package ai.pickyour.android.app.navigation

/**
 * Every screen area the app composes. [key] is persisted in saved instance state, so never
 * rename a key; add a new entry instead. Each area has exactly one [ScreenAreaProvider].
 */
enum class ScreenArea(val key: String) {
    HOME("home"),
    CATALOG("catalog"),
    DETAIL("detail"),
    COMPARE("compare"),
    BUILDER("builder"),
    SUMMARY("summary"),
    LIBRARY("library"),
    SETTINGS("settings"),
    HELP("help"),
    PRIVACY("privacy"),
    PROTOTYPE("prototype"),
    NOTICES("notices");

    companion object {
        fun fromKey(key: String?): ScreenArea? = entries.firstOrNull { it.key == key }
    }
}
