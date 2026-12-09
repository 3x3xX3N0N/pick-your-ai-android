package ai.pickyour.android.app.help

import ai.pickyour.android.app.R
import ai.pickyour.android.app.navigation.Destination
import ai.pickyour.android.app.navigation.Screen
import ai.pickyour.android.app.navigation.ScreenArea
import ai.pickyour.android.app.navigation.ScreenAreaProvider
import ai.pickyour.android.app.navigation.ScreenHost
import ai.pickyour.android.app.notices.NoticesArea
import ai.pickyour.android.app.ui.PlaceholderScreen

/**
 * Seam for the HELP area. The default is a [PlaceholderScreen] that links the open-source notices
 * (#69); replace [create] to ship the real screen and keep that link.
 */
object HelpArea : ScreenAreaProvider {
    override val area = ScreenArea.HELP
    override val titleRes = R.string.area_help

    const val ARG_TOPIC = "topic"

    fun destination(topic: String? = null): Destination =
        Destination(area, topic?.let { mapOf(ARG_TOPIC to it) } ?: emptyMap())

    override fun create(host: ScreenHost, destination: Destination): Screen =
        PlaceholderScreen(host, destination, titleRes, links = listOf(R.string.notices_open to NoticesArea.destination()))
}
