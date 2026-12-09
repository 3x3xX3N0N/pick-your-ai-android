package ai.pickyour.android.app.library

import ai.pickyour.android.app.R
import ai.pickyour.android.app.navigation.Destination
import ai.pickyour.android.app.navigation.Screen
import ai.pickyour.android.app.navigation.ScreenArea
import ai.pickyour.android.app.navigation.ScreenAreaProvider
import ai.pickyour.android.app.navigation.ScreenHost
import ai.pickyour.android.app.ui.PlaceholderScreen

/** Seam for the LIBRARY area. The default is a [PlaceholderScreen]; replace [create] to ship the real screen. */
object LibraryArea : ScreenAreaProvider {
    override val area = ScreenArea.LIBRARY
    override val titleRes = R.string.area_library

    fun destination(): Destination = Destination(area)

    override fun create(host: ScreenHost, destination: Destination): Screen =
        PlaceholderScreen(host, destination, titleRes)
}
