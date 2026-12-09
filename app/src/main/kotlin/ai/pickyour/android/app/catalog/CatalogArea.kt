package ai.pickyour.android.app.catalog

import ai.pickyour.android.app.R
import ai.pickyour.android.app.navigation.Destination
import ai.pickyour.android.app.navigation.Screen
import ai.pickyour.android.app.navigation.ScreenArea
import ai.pickyour.android.app.navigation.ScreenAreaProvider
import ai.pickyour.android.app.navigation.ScreenHost
import ai.pickyour.android.app.detail.DetailArea
import ai.pickyour.android.app.ui.PlaceholderScreen

/** Seam for the CATALOG area. The default is a [PlaceholderScreen]; replace [create] to ship the real screen. */
object CatalogArea : ScreenAreaProvider {
    override val area = ScreenArea.CATALOG
    override val titleRes = R.string.area_catalog

    fun destination(): Destination = Destination(area)

    override fun create(host: ScreenHost, destination: Destination): Screen =
        PlaceholderScreen(host, destination, titleRes, listOf(
            R.string.placeholder_open_sample_detail to
                DetailArea.destination(host.activity.getString(R.string.placeholder_sample_item_id)),
        ))
}
