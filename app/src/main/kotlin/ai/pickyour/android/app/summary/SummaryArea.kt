package ai.pickyour.android.app.summary

import ai.pickyour.android.app.R
import ai.pickyour.android.app.navigation.Destination
import ai.pickyour.android.app.navigation.Screen
import ai.pickyour.android.app.navigation.ScreenArea
import ai.pickyour.android.app.navigation.ScreenAreaProvider
import ai.pickyour.android.app.navigation.ScreenHost
import ai.pickyour.android.app.ui.PlaceholderScreen

/** Seam for the SUMMARY area. The default is a [PlaceholderScreen]; replace [create] to ship the real screen. */
object SummaryArea : ScreenAreaProvider {
    override val area = ScreenArea.SUMMARY
    override val titleRes = R.string.area_summary

    const val ARG_DRAFT_ID = "draft_id"

    /** Summary of a draft or saved build; without [draftId] it summarizes the active draft. */
    fun destination(draftId: String? = null): Destination =
        Destination(area, draftId?.let { mapOf(ARG_DRAFT_ID to it) } ?: emptyMap())

    override fun create(host: ScreenHost, destination: Destination): Screen =
        PlaceholderScreen(host, destination, titleRes)
}
