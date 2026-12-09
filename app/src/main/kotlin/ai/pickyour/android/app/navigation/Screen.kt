package ai.pickyour.android.app.navigation

import ai.pickyour.android.data.DataGraph
import android.app.Activity
import android.os.Bundle
import android.view.View
import android.view.ViewGroup

/**
 * One visible screen. The host creates it when its destination becomes current (also after
 * recreation or process death) and destroys it when it leaves the top of the stack.
 */
interface Screen {
    /** Builds the root view. [savedState] is what [saveState] wrote earlier for this entry. */
    fun createView(parent: ViewGroup, savedState: Bundle?): View

    /** Saves small transient UI state (scroll, field text). Durable data belongs in :data/:core. */
    fun saveState(out: Bundle) {}

    /** True while the screen wants Back for itself (e.g. to close an inline panel). */
    val consumesBack: Boolean get() = false

    /** Called on Back while [consumesBack] is true. Return true if handled. */
    fun onBack(): Boolean = false

    /** Releases listeners/work. The view is detached after this call. */
    fun destroy() {}
}

/** What a screen may ask of the navigation host. */
interface ScreenHost {
    val activity: Activity
    val data: DataGraph

    /** Pushes [destination]; a no-op if it is already current. */
    fun navigate(destination: Destination)

    /** Behaves like the system Back action. Returns false at the root. */
    fun goBack(): Boolean

    /** Clears the stack to Home. */
    fun goHome()

    /** Call when [Screen.consumesBack] changes so predictive back stays correct. */
    fun backHandlingChanged()
}

/**
 * The seam for one [ScreenArea]. Each area package owns exactly one object implementing this
 * (e.g. `catalog/CatalogArea.kt`); replace its [create] body to ship the real screen.
 */
interface ScreenAreaProvider {
    val area: ScreenArea

    /** String resource for the window/pane title announced on navigation. */
    val titleRes: Int

    fun create(host: ScreenHost, destination: Destination): Screen
}
