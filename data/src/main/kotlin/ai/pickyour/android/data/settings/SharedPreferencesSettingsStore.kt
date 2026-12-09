package ai.pickyour.android.data.settings

import android.content.Context
import android.content.SharedPreferences

/** [SettingsStore] over app-private SharedPreferences, excluded from backup by the app's rules. */
class SharedPreferencesSettingsStore(private val preferences: SharedPreferences) : SettingsStore {
    constructor(context: Context) : this(context.getSharedPreferences(FILE, Context.MODE_PRIVATE))

    override val theme: ThemePreference
        get() = ThemePreference.fromKey(preferences.getString(KEY_THEME, null))

    // commit(), not apply(): callers must only acknowledge a choice that reached storage.
    override fun setTheme(value: ThemePreference): Boolean =
        preferences.edit().putString(KEY_THEME, value.key).commit()

    companion object {
        const val FILE = "pya_settings"
        const val KEY_THEME = "theme"
    }
}
