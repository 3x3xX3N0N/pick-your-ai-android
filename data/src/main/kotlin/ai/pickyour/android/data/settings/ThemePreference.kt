package ai.pickyour.android.data.settings

/** The user's theme choice. Stored by its [key]; unknown stored keys read as [SYSTEM]. */
enum class ThemePreference(val key: String) {
    SYSTEM("system"),
    DARK("dark"),
    LIGHT("light");

    /** Whether the dark palette applies, given the platform's current night mode. */
    fun isDark(systemNight: Boolean): Boolean = when (this) {
        SYSTEM -> systemNight
        DARK -> true
        LIGHT -> false
    }

    companion object {
        fun fromKey(key: String?): ThemePreference = entries.firstOrNull { it.key == key } ?: SYSTEM
    }
}
