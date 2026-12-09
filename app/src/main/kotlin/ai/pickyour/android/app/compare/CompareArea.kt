package ai.pickyour.android.app.compare

import ai.pickyour.android.app.R
import ai.pickyour.android.app.navigation.Destination
import ai.pickyour.android.app.navigation.Screen
import ai.pickyour.android.app.navigation.ScreenArea
import ai.pickyour.android.app.navigation.ScreenAreaProvider
import ai.pickyour.android.app.navigation.ScreenHost
import ai.pickyour.android.app.ui.PlaceholderScreen

/** Seam for the COMPARE area. The default is a [PlaceholderScreen]; replace [create] to ship the real screen. */
object CompareArea : ScreenAreaProvider {
    override val area = ScreenArea.COMPARE
    override val titleRes = R.string.area_compare

    private const val ARG_ITEM_PREFIX = "item."

    /** Side-by-side comparison of catalog items, in display order. */
    fun destination(itemIds: List<String> = emptyList()): Destination =
        Destination(area, itemIds.withIndex().associate { (i, id) -> ARG_ITEM_PREFIX + i to id })

    fun itemIds(destination: Destination): List<String> =
        generateSequence(0) { it + 1 }.map { destination.arg(ARG_ITEM_PREFIX + it) }
            .takeWhile { it != null }.filterNotNull().toList()

    override fun create(host: ScreenHost, destination: Destination): Screen =
        PlaceholderScreen(host, destination, titleRes)
}
