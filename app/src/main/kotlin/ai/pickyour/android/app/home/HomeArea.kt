package ai.pickyour.android.app.home

import ai.pickyour.android.app.R
import ai.pickyour.android.app.builder.BuilderArea
import ai.pickyour.android.app.catalog.CatalogArea
import ai.pickyour.android.app.compare.CompareArea
import ai.pickyour.android.app.help.HelpArea
import ai.pickyour.android.app.library.LibraryArea
import ai.pickyour.android.app.navigation.Destination
import ai.pickyour.android.app.navigation.Screen
import ai.pickyour.android.app.navigation.ScreenArea
import ai.pickyour.android.app.navigation.ScreenAreaProvider
import ai.pickyour.android.app.navigation.ScreenHost
import ai.pickyour.android.app.prototype.PrototypeArea
import ai.pickyour.android.app.settings.SettingsArea
import ai.pickyour.android.app.ui.addNavRow
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout

/** The root of the back stack: currently an empty home with one entry per top-level area. */
object HomeArea : ScreenAreaProvider {
    override val area = ScreenArea.HOME
    override val titleRes = R.string.app_name

    override fun create(host: ScreenHost, destination: Destination): Screen = HomeScreen(host)
}

private class HomeScreen(private val host: ScreenHost) : Screen {
    override fun createView(parent: ViewGroup, savedState: Bundle?): View {
        val view = LayoutInflater.from(parent.context).inflate(R.layout.screen_home, parent, false)
        val links = view.findViewById<LinearLayout>(R.id.home_area_links)
        listOf(
            CatalogArea.titleRes to CatalogArea.destination(),
            BuilderArea.titleRes to BuilderArea.destination(),
            CompareArea.titleRes to CompareArea.destination(),
            LibraryArea.titleRes to LibraryArea.destination(),
            SettingsArea.titleRes to SettingsArea.destination(),
            HelpArea.titleRes to HelpArea.destination(),
            PrototypeArea.titleRes to PrototypeArea.destination(),
        ).forEach { (label, target) -> links.addNavRow(parent.context.getString(label)) { host.navigate(target) } }
        return view
    }
}
