package ai.pickyour.android.app.ui

import android.os.Build
import android.view.View
import android.view.Window
import android.view.WindowInsets

/**
 * Draws behind the system bars on every supported API (target 36 enforces this on API 35+)
 * and pads [root] by the system-bar, display-cutout and IME insets so content stays reachable.
 */
object EdgeToEdge {
    fun apply(window: Window, root: View) {
        when {
            // API 35+: the platform enforces edge-to-edge for targetSdk 35+.
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM -> Unit
            // Deprecated from API 35, where this branch is not reached.
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.R ->
                @Suppress("DEPRECATION") window.setDecorFitsSystemWindows(false)
            else -> layoutBehindBars(root)
        }
        root.setOnApplyWindowInsetsListener { view, insets ->
            val safe = safeInsets(insets)
            view.setPadding(safe[0], safe[1], safe[2], safe[3])
            insets
        }
        root.requestApplyInsets()
    }

    private fun safeInsets(insets: WindowInsets): IntArray =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val types = WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout() or
                WindowInsets.Type.ime()
            insets.getInsets(types).let { intArrayOf(it.left, it.top, it.right, it.bottom) }
        } else {
            @Suppress("DEPRECATION")
            intArrayOf(insets.systemWindowInsetLeft, insets.systemWindowInsetTop,
                insets.systemWindowInsetRight, insets.systemWindowInsetBottom)
        }

    @Suppress("DEPRECATION") // the only edge-to-edge API before API 30
    private fun layoutBehindBars(root: View) {
        root.systemUiVisibility = root.systemUiVisibility or View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
            View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
    }
}
