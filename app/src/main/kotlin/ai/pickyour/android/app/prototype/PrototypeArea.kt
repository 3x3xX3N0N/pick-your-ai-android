package ai.pickyour.android.app.prototype

import ai.pickyour.android.app.R
import ai.pickyour.android.app.navigation.Destination
import ai.pickyour.android.app.navigation.Screen
import ai.pickyour.android.app.navigation.ScreenArea
import ai.pickyour.android.app.navigation.ScreenAreaProvider
import ai.pickyour.android.app.navigation.ScreenHost
import ai.pickyour.core.prototype.PrototypeJourney

/**
 * Seam for the PROTOTYPE area: the Android #29 information-architecture walkthrough on
 * synthetic data. It is review material beside the product areas, not a replacement for them.
 */
object PrototypeArea : ScreenAreaProvider {
    override val area = ScreenArea.PROTOTYPE
    override val titleRes = R.string.area_prototype

    const val ARG_JOURNEY = "journey"

    /** Opens the screen map, or starts [journey] directly (e.g. from a review link or test). */
    fun destination(journey: PrototypeJourney? = null): Destination =
        Destination(area, journey?.let { mapOf(ARG_JOURNEY to it.key) } ?: emptyMap())

    fun journey(destination: Destination): PrototypeJourney? = PrototypeJourney.fromKey(destination.arg(ARG_JOURNEY))

    override fun create(host: ScreenHost, destination: Destination): Screen =
        PrototypeShellScreen(host, journey(destination))
}
