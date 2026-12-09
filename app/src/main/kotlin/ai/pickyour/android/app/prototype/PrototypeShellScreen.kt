package ai.pickyour.android.app.prototype

import ai.pickyour.android.app.R
import ai.pickyour.android.app.navigation.Screen
import ai.pickyour.android.app.navigation.ScreenHost
import ai.pickyour.android.app.ui.themeColor
import ai.pickyour.core.contracts.FrozenCatalogKind
import ai.pickyour.core.contracts.FrozenFindingOutcome
import ai.pickyour.core.prototype.PrototypeBuild
import ai.pickyour.core.prototype.PrototypeBuildState
import ai.pickyour.core.prototype.PrototypeCatalog
import ai.pickyour.core.prototype.PrototypeComparison
import ai.pickyour.core.prototype.PrototypeJourney
import ai.pickyour.core.prototype.PrototypeScenario
import ai.pickyour.core.prototype.PrototypeScreen as Step
import ai.pickyour.core.prototype.PrototypeSummary
import android.os.Build
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/** What the page renderers may do to the prototype session. */
internal interface PrototypeActions {
    val build: PrototypeBuild
    val savedBuilds: List<PrototypeBuild>
    val route: PrototypeRoute
    fun open(route: PrototypeRoute)
    fun choose(itemId: String)
    fun remove(kind: FrozenCatalogKind)
    fun startJourney(journey: PrototypeJourney)
    fun loadScenario(scenario: PrototypeScenario)
    fun saveBuild()
    fun openSaved(index: Int)
    fun deleteSaved(index: Int)
    fun toggleMark(itemId: String)
}

/**
 * The Android #29 information-architecture prototype: one app destination holding an inner
 * stack (screen map, part list, catalog, detail, compare, summary, reasons, saved builds)
 * above a persistent build summary. The summary stays visible on every page, so status and
 * price reasons are one tap away and Back returns to exactly where the user was. All data is
 * the synthetic [PrototypeCatalog]; saved builds live in instance state for this session only.
 */
class PrototypeShellScreen(private val host: ScreenHost, private val journey: PrototypeJourney? = null) : Screen, PrototypeActions {
    private var routes = PrototypeRoutes()
    override var build: PrototypeBuild = PrototypeBuild.EMPTY
        private set
    private val saved = mutableListOf<PrototypeBuild>()
    override val savedBuilds: List<PrototypeBuild> get() = saved
    override val route: PrototypeRoute get() = routes.current
    private var notice: String? = null

    private lateinit var content: LinearLayout
    private lateinit var scroll: ScrollView
    private lateinit var status: TextView
    private lateinit var cost: TextView

    override fun createView(parent: ViewGroup, savedState: Bundle?): View {
        val view = LayoutInflater.from(parent.context).inflate(R.layout.screen_prototype, parent, false)
        content = view.findViewById(R.id.prototype_content)
        scroll = view.findViewById(R.id.prototype_scroll)
        status = view.findViewById(R.id.prototype_status)
        cost = view.findViewById(R.id.prototype_cost)
        view.findViewById<View>(R.id.prototype_why).setOnClickListener { open(PrototypeRoute(Step.REASON, PrototypeRoute.REASON_STATE)) }
        view.findViewById<View>(R.id.prototype_prices).setOnClickListener { open(PrototypeRoute(Step.REASON, PrototypeRoute.REASON_COST)) }
        view.findViewById<View>(R.id.prototype_open_summary).setOnClickListener { open(PrototypeRoute(Step.SUMMARY)) }
        if (savedState != null && savedState.containsKey(KEY_ROUTES)) restore(savedState)
        else journey?.let { applyJourney(it) }
        render()
        return view
    }

    override fun saveState(out: Bundle) {
        out.putStringArrayList(KEY_ROUTES, routes.encode())
        out.putString(KEY_BUILD, build.encode())
        out.putStringArrayList(KEY_SAVED, ArrayList(saved.map { it.encode() }))
    }

    override val consumesBack: Boolean get() = routes.canPop

    override fun onBack(): Boolean {
        if (!routes.pop()) return false
        notice = null
        render()
        return true
    }

    private fun restore(state: Bundle) {
        routes = PrototypeRoutes.decode(state.getStringArrayList(KEY_ROUTES))
        build = PrototypeBuild.decode(state.getString(KEY_BUILD)) ?: PrototypeBuild.EMPTY
        saved.clear()
        state.getStringArrayList(KEY_SAVED).orEmpty().take(MAX_SAVED)
            .mapNotNullTo(saved) { PrototypeBuild.decode(it)?.takeUnless(PrototypeBuild::isEmpty) }
    }

    override fun open(route: PrototypeRoute) {
        if (!routes.push(route)) return
        changed()
    }

    override fun choose(itemId: String) {
        val item = PrototypeCatalog.item(itemId) ?: return
        build = build.choose(itemId)
        // Leave the choice flow (catalog, detail, compare) and land where it was opened from.
        while (routes.canPop && routes.current.screen in CHOICE_FLOW) routes.pop()
        if (routes.current.screen == Step.SCREEN_MAP) routes.push(PrototypeRoute(Step.PART_LIST))
        changed(host.activity.getString(R.string.prototype_notice_chosen, item.name))
    }

    override fun remove(kind: FrozenCatalogKind) {
        build = build.clear(kind)
        changed(host.activity.getString(R.string.prototype_notice_removed, Words.kind(host.activity, kind)))
    }

    override fun startJourney(journey: PrototypeJourney) {
        applyJourney(journey)
        changed()
    }

    private fun applyJourney(journey: PrototypeJourney) {
        build = journey.scenario.build
        routes = PrototypeRoutes()
        routes.push(PrototypeRoute(journey.steps.first()))
    }

    override fun loadScenario(scenario: PrototypeScenario) {
        build = scenario.build
        routes = PrototypeRoutes()
        routes.push(PrototypeRoute(Step.PART_LIST))
        changed(host.activity.getString(R.string.prototype_notice_loaded, host.activity.getString(Words.scenario(scenario))))
    }

    override fun saveBuild() {
        if (build.isEmpty) return
        if (build !in saved) {
            if (saved.size == MAX_SAVED) saved.removeAt(0)
            saved += build
        }
        val name = host.activity.getString(R.string.prototype_saved_name, saved.indexOf(build) + 1)
        changed(host.activity.getString(R.string.prototype_notice_saved, name))
    }

    override fun openSaved(index: Int) {
        build = saved.getOrNull(index) ?: return
        routes.returnTo(Step.PART_LIST)
        changed(host.activity.getString(R.string.prototype_notice_opened,
            host.activity.getString(R.string.prototype_saved_name, index + 1)))
    }

    override fun deleteSaved(index: Int) {
        if (index !in saved.indices) return
        saved.removeAt(index)
        changed(host.activity.getString(R.string.prototype_notice_deleted, host.activity.getString(R.string.prototype_saved_name, index + 1)))
    }

    override fun toggleMark(itemId: String) {
        val current = routes.current
        val marks = if (itemId in current.marks) current.marks - itemId
        else (current.marks + itemId).takeLast(PrototypeComparison.MAX_ITEMS)
        routes.replaceCurrent(current.copy(marks = marks))
        render(keepScroll = true)
    }

    private fun changed(message: String? = null) {
        notice = message
        render()
        host.backHandlingChanged()
    }

    private fun render(keepScroll: Boolean = false) {
        val context = host.activity
        val summary = PrototypeSummary.of(build)
        renderSummary(summary)
        content.removeAllViews()
        val page = Page(context, content)
        val trail = routes.snapshot().takeLast(3).joinToString(" › ") { title(it) }
        page.caption(context.getString(R.string.prototype_trail, trail))
        notice?.let { message ->
            page.status(message, R.attr.pyaAccent).accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        }
        PrototypePages.render(page, this, summary)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) content.accessibilityPaneTitle = title(routes.current)
        if (!keepScroll) scroll.scrollTo(0, 0)
    }

    private fun renderSummary(summary: PrototypeSummary) {
        val context = host.activity
        val stateWord = context.getString(Words.state(summary.state))
        val detail = when (summary.state) {
            PrototypeBuildState.EMPTY -> context.getString(R.string.prototype_bar_empty)
            PrototypeBuildState.INCOMPATIBLE -> context.resources.getQuantityString(R.plurals.prototype_bar_failing,
                summary.count(FrozenFindingOutcome.FAIL), summary.count(FrozenFindingOutcome.FAIL))
            PrototypeBuildState.INCOMPLETE -> context.resources.getQuantityString(R.plurals.prototype_bar_missing,
                summary.missingRequired.size, summary.missingRequired.size)
            PrototypeBuildState.UNKNOWN -> context.resources.getQuantityString(R.plurals.prototype_bar_unknown,
                summary.count(FrozenFindingOutcome.UNKNOWN), summary.count(FrozenFindingOutcome.UNKNOWN))
            PrototypeBuildState.CHECKS_PASSED -> context.getString(R.string.prototype_bar_passed)
        }
        status.text = context.getString(R.string.prototype_bar_status, stateWord, detail)
        status.setTextColor(context.themeColor(Words.stateColor(summary.state)))
        val money = Words.money(summary.cost.knownSubtotalUsd)
        val coverage = context.getString(Words.coverage(summary.cost.coverage))
        val missing = summary.missingRequired.size
        cost.text = when {
            build.isEmpty -> context.getString(R.string.prototype_bar_cost_empty)
            // Partial only because parts are missing: say so rather than "unpriced: 0".
            summary.cost.unpricedItems.isEmpty() && missing > 0 -> context.resources.getQuantityString(
                R.plurals.prototype_bar_cost_until_chosen, missing, money, coverage, missing)
            else -> context.getString(R.string.prototype_bar_cost, money, coverage, summary.cost.unpricedItems.size)
        }
    }

    private fun title(route: PrototypeRoute): String {
        val context = host.activity
        val base = context.getString(Words.screen(route.screen))
        val kind = FrozenCatalogKind.entries.firstOrNull { it.encoded == route.arg }
        return when {
            route.screen in setOf(Step.CATALOG, Step.COMPARE) && kind != null -> "$base: ${Words.kind(context, kind)}"
            route.screen == Step.DETAIL -> "$base: ${Words.itemName(PrototypeCatalog.item(route.arg), context)}"
            else -> base
        }
    }

    companion object {
        const val MAX_SAVED = 10
        private const val KEY_ROUTES = "prototype.routes"
        private const val KEY_BUILD = "prototype.build"
        private const val KEY_SAVED = "prototype.saved"
        private val CHOICE_FLOW = setOf(Step.CATALOG, Step.DETAIL, Step.COMPARE)
    }
}
