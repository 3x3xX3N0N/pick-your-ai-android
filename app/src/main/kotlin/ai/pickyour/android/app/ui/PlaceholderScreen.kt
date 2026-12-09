package ai.pickyour.android.app.ui

import ai.pickyour.android.app.R
import ai.pickyour.android.app.navigation.Destination
import ai.pickyour.android.app.navigation.Screen
import ai.pickyour.android.app.navigation.ScreenHost
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView

/**
 * The simple working default for an area that is not built yet: title, a "not built" note,
 * the destination's arguments, and optional links so navigation can be exercised end to end.
 */
class PlaceholderScreen(
    private val host: ScreenHost,
    private val destination: Destination,
    private val titleRes: Int,
    private val links: List<Pair<Int, Destination>> = emptyList(),
) : Screen {
    override fun createView(parent: ViewGroup, savedState: Bundle?): View {
        val view = LayoutInflater.from(parent.context).inflate(R.layout.screen_placeholder, parent, false)
        view.findViewById<TextView>(R.id.placeholder_title).setText(titleRes)
        val details = view.findViewById<LinearLayout>(R.id.placeholder_details)
        destination.args.toSortedMap().forEach { (key, value) ->
            details.addView(TextView(parent.context).apply {
                setTextAppearance(R.style.TextAppearance_PickYourAI_Mono)
                text = parent.context.getString(R.string.placeholder_argument, key, value)
            })
        }
        val linkGroup = view.findViewById<LinearLayout>(R.id.placeholder_links)
        links.forEach { (label, target) -> linkGroup.addNavRow(parent.context.getString(label)) { host.navigate(target) } }
        return view
    }
}
