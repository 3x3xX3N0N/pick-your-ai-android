package ai.pickyour.android.app.settings

import ai.pickyour.android.app.R
import ai.pickyour.android.app.environment.EnvironmentDiagnosticsView
import ai.pickyour.android.app.navigation.Destination
import ai.pickyour.android.app.navigation.Screen
import ai.pickyour.android.app.navigation.ScreenArea
import ai.pickyour.android.app.navigation.ScreenAreaProvider
import ai.pickyour.android.app.navigation.ScreenHost
import ai.pickyour.android.app.notices.NoticesArea
import ai.pickyour.android.app.privacy.PrivacyArea
import ai.pickyour.android.app.ui.addNavRow
import ai.pickyour.android.data.settings.ThemePreference
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.RadioGroup
import android.widget.TextView

/** Seam for the SETTINGS area. The default offers the theme choice, stored through :data,
 * and the build's environment diagnostics (#57). */
object SettingsArea : ScreenAreaProvider {
    override val area = ScreenArea.SETTINGS
    override val titleRes = R.string.area_settings

    fun destination(): Destination = Destination(area)

    override fun create(host: ScreenHost, destination: Destination): Screen = ThemeSettingsScreen(host)
}

private class ThemeSettingsScreen(private val host: ScreenHost) : Screen {
    private val buttons = mapOf(
        ThemePreference.SYSTEM to R.id.settings_theme_system,
        ThemePreference.DARK to R.id.settings_theme_dark,
        ThemePreference.LIGHT to R.id.settings_theme_light,
    )

    override fun createView(parent: ViewGroup, savedState: Bundle?): View {
        val view = LayoutInflater.from(parent.context).inflate(R.layout.screen_settings, parent, false)
        val group = view.findViewById<RadioGroup>(R.id.settings_theme)
        val status = view.findViewById<TextView>(R.id.settings_status)
        val stored = host.data.settings.theme
        group.check(buttons.getValue(stored))
        EnvironmentDiagnosticsView.bindCurrent(view, host.activity)
        group.setOnCheckedChangeListener { _, checkedId ->
            val choice = buttons.entries.firstOrNull { it.value == checkedId }?.key ?: return@setOnCheckedChangeListener
            if (choice == host.data.settings.theme) return@setOnCheckedChangeListener
            if (host.data.settings.setTheme(choice)) {
                host.activity.recreate() // the navigation stack is restored from saved state
            } else {
                status.setText(R.string.settings_theme_not_saved)
                status.visibility = View.VISIBLE
                group.check(buttons.getValue(host.data.settings.theme))
            }
        }
        val links = view.findViewById<LinearLayout>(R.id.settings_links)
        links.addNavRow(parent.context.getString(R.string.settings_open_privacy)) { host.navigate(PrivacyArea.destination()) }
        links.addNavRow(parent.context.getString(R.string.notices_open)) { host.navigate(NoticesArea.destination()) }
        return view
    }
}
