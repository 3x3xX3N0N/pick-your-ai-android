package ai.pickyour.android.app.builder

import ai.pickyour.android.app.R
import ai.pickyour.android.app.navigation.Destination
import ai.pickyour.android.app.navigation.Screen
import ai.pickyour.android.app.navigation.ScreenArea
import ai.pickyour.android.app.navigation.ScreenAreaProvider
import ai.pickyour.android.app.navigation.ScreenHost
import ai.pickyour.android.app.summary.SummaryArea
import ai.pickyour.android.app.ui.PlaceholderScreen

/** Seam for the BUILDER area. The default is a [PlaceholderScreen]; replace [create] to ship the real screen. */
object BuilderArea : ScreenAreaProvider {
    override val area = ScreenArea.BUILDER
    override val titleRes = R.string.area_builder

    const val ARG_DRAFT_ID = "draft_id"

    /** The builder/selection editor; without [draftId] it opens the active draft. */
    fun destination(draftId: String? = null): Destination =
        Destination(area, draftId?.let { mapOf(ARG_DRAFT_ID to it) } ?: emptyMap())

    override fun create(host: ScreenHost, destination: Destination): Screen =
        PlaceholderScreen(host, destination, titleRes, listOf(
            R.string.placeholder_open_summary to SummaryArea.destination(),
        ))
}
