package ai.pickyour.android.app.navigation

import ai.pickyour.android.data.DataGraph
import android.app.Activity
import android.os.Build
import android.os.Bundle
import android.view.ViewGroup

/**
 * Single-activity navigation over platform Views. Only the current screen has a view; other
 * entries keep the Bundle their screen saved when it was covered, so the whole stack survives
 * configuration changes and process death.
 */
class NavigationHost(
    override val activity: Activity,
    private val container: ViewGroup,
    override val data: DataGraph,
    private val registry: ScreenRegistry = ScreenRegistry.DEFAULT,
    private val onBackStateChanged: () -> Unit = {},
    private val onScreenShown: (title: CharSequence, depth: Int) -> Unit = { _, _ -> },
) : ScreenHost {
    private var stack = BackStack(ROOT)
    private val states = mutableListOf<Bundle?>(null)
    private var screen: Screen? = null

    val current: Destination get() = stack.current
    fun snapshot(): List<Destination> = stack.snapshot()

    /** True when Back should stay in the app rather than leave it (drives predictive back). */
    val handlesBack: Boolean get() = stack.canGoBack || screen?.consumesBack == true

    fun start(savedInstanceState: Bundle?) {
        val restored = NavigationState.read(savedInstanceState)
        if (restored != null) {
            stack = BackStack.restore(restored.map { it.destination }, ROOT)
            states.clear()
            if (stack.depth == restored.size) states += restored.map { it.state }
            else repeat(stack.depth) { states += null }
        }
        show(states.last())
    }

    fun save(out: Bundle) {
        screen?.let { states[states.lastIndex] = Bundle().also(it::saveState) }
        NavigationState.write(out, stack.snapshot().zip(states) { d, s -> NavigationState.Entry(d, s) })
    }

    fun destroy() {
        screen?.destroy()
        screen = null
        container.removeAllViews()
    }

    override fun navigate(destination: Destination) {
        val coveredState = screen?.let { Bundle().also(it::saveState) }
        val depthBefore = stack.depth
        if (!stack.push(destination)) return
        states[states.lastIndex] = coveredState
        if (stack.depth == depthBefore) states.removeAt(1) // bounded stack dropped its oldest non-root entry
        states += null
        show(null)
    }

    override fun goBack(): Boolean {
        val current = screen
        if (current != null && current.consumesBack && current.onBack()) {
            onBackStateChanged()
            return true
        }
        if (!stack.pop()) return false
        states.removeAt(states.lastIndex)
        show(states.last())
        return true
    }

    override fun goHome() {
        if (stack.popToRoot() == 0) return
        while (states.size > 1) states.removeAt(states.lastIndex)
        show(states.last())
    }

    override fun backHandlingChanged() = onBackStateChanged()

    private fun show(state: Bundle?) {
        screen?.destroy()
        container.removeAllViews()
        val destination = stack.current
        val provider = registry.provider(destination.area)
        val next = provider.create(this, destination)
        screen = next
        val view = next.createView(container, state)
        val title = activity.getString(provider.titleRes)
        activity.title = title
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) view.accessibilityPaneTitle = title
        container.addView(view)
        onScreenShown(title, stack.depth)
        onBackStateChanged()
    }

    companion object {
        val ROOT = Destination(ScreenArea.HOME)
    }
}
