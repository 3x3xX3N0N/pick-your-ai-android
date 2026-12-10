package ai.pickyour.android.app.navigation

import ai.pickyour.android.app.R
import android.view.MenuItem
import android.widget.Toolbar

/**
 * Visible navigation: the app bar shows the current screen title, an Up arrow (same as system Back) and a
 * Home action whenever the stack is deeper than Home. At Home both controls are hidden.
 */
class AppBar(private val toolbar: Toolbar, private val host: ScreenHost) {
    private val home: MenuItem = toolbar.menu.add(0, R.id.nav_action_home, 0, R.string.nav_home).apply {
        setIcon(R.drawable.ic_nav_home)
        setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS)
    }

    init {
        toolbar.setNavigationContentDescription(R.string.nav_up)
        toolbar.setNavigationOnClickListener { host.goBack() }
        toolbar.setOnMenuItemClickListener { item ->
            if (item.itemId == R.id.nav_action_home) { host.goHome(); true } else false
        }
    }

    /** Called by the host every time a screen is shown. Home has its own large title, so the bar hides there. */
    fun update(title: CharSequence, depth: Int) {
        toolbar.title = title
        val nested = depth > 1
        toolbar.navigationIcon = if (nested) toolbar.context.getDrawable(R.drawable.ic_nav_up) else null
        home.isVisible = nested
        val shown = if (nested) android.view.View.VISIBLE else android.view.View.GONE
        toolbar.visibility = shown
        (toolbar.parent as? android.view.View)?.findViewById<android.view.View>(R.id.app_bar_divider)?.visibility = shown
    }

    val barVisible: Boolean get() = toolbar.visibility == android.view.View.VISIBLE

    val upVisible: Boolean get() = toolbar.navigationIcon != null
    val homeVisible: Boolean get() = home.isVisible
    val title: CharSequence? get() = toolbar.title
}
