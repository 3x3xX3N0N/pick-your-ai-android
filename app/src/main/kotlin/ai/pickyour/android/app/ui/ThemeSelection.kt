package ai.pickyour.android.app.ui

import ai.pickyour.android.app.R
import ai.pickyour.android.data.settings.ThemePreference
import android.content.res.Configuration

/** Picks the concrete theme for a stored preference and the current configuration. */
object ThemeSelection {
    fun themeRes(preference: ThemePreference, configuration: Configuration): Int {
        val systemNight = configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK ==
            Configuration.UI_MODE_NIGHT_YES
        return if (preference.isDark(systemNight)) R.style.Theme_PickYourAI_Dark else R.style.Theme_PickYourAI_Light
    }
}
