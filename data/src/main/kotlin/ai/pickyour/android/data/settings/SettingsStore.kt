package ai.pickyour.android.data.settings

/** Small user preferences. Not for drafts or catalog data (those use the :core stores). */
interface SettingsStore {
    val theme: ThemePreference

    /** Persists synchronously. Returns false when the write was not durably committed. */
    fun setTheme(value: ThemePreference): Boolean
}

/** Process-local store for tests and previews; never durable. */
class InMemorySettingsStore(initial: ThemePreference = ThemePreference.SYSTEM) : SettingsStore {
    override var theme: ThemePreference = initial
        private set

    override fun setTheme(value: ThemePreference): Boolean {
        theme = value
        return true
    }
}
