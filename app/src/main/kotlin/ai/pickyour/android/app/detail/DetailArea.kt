package ai.pickyour.android.app.detail

import ai.pickyour.android.app.R
import ai.pickyour.android.app.navigation.Destination
import ai.pickyour.android.app.navigation.Screen
import ai.pickyour.android.app.navigation.ScreenArea
import ai.pickyour.android.app.navigation.ScreenAreaProvider
import ai.pickyour.android.app.navigation.ScreenHost
import ai.pickyour.android.app.ui.PlaceholderScreen

/** Seam for the DETAIL area. The default is a [PlaceholderScreen]; replace [create] to ship the real screen. */
object DetailArea : ScreenAreaProvider {
    override val area = ScreenArea.DETAIL
    override val titleRes = R.string.area_detail

    const val ARG_ITEM_ID = "item_id"

    /** Detail of one catalog item, addressed by its catalog id. */
    fun destination(itemId: String): Destination = Destination(area, mapOf(ARG_ITEM_ID to itemId))

    fun itemId(destination: Destination): String? = destination.arg(ARG_ITEM_ID)

    override fun create(host: ScreenHost, destination: Destination): Screen =
        PlaceholderScreen(host, destination, titleRes)
}
