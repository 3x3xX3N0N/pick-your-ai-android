package ai.pickyour.android.app.prototype

import ai.pickyour.android.app.MainActivity
import ai.pickyour.android.app.PickYourAiApplication
import ai.pickyour.android.app.R
import ai.pickyour.android.app.TestDataGraph
import ai.pickyour.android.app.navigation.ScreenArea
import ai.pickyour.core.prototype.PrototypeJourney
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.TextView
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode

/**
 * Walks the #29 primary journeys through the real activity and navigation host (Robolectric,
 * SDK 28). This is simulated View evidence, not emulator or device evidence.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
@LooperMode(LooperMode.Mode.PAUSED)
class PrototypeShellScreenTest {
    private val controllers = mutableListOf<ActivityController<MainActivity>>()
    private val app get() = RuntimeEnvironment.getApplication() as PickYourAiApplication

    @After fun close() { controllers.forEach { runCatching { it.pause().stop().destroy() } } }

    private fun launch(state: Bundle? = null): MainActivity {
        app.data = TestDataGraph()
        val controller = Robolectric.buildActivity(MainActivity::class.java)
        controllers += controller
        return (if (state == null) controller.setup() else controller.setup(state)).get()
    }

    private fun MainActivity.start(journey: PrototypeJourney): MainActivity = apply {
        navigation.navigate(PrototypeArea.destination(journey))
    }

    private fun View.descendants(): List<View> =
        if (this is ViewGroup) listOf(this) + (0 until childCount).flatMap { getChildAt(it).descendants() } else listOf(this)

    private fun MainActivity.views() = findViewById<ViewGroup>(R.id.nav_host).descendants()
    private fun MainActivity.texts() = views().filterIsInstance<TextView>().map { it.text.toString() }
    private fun MainActivity.button(label: String) = views().filterIsInstance<Button>()
        .filter { it !is CheckBox }.single { it.text.toString() == label }
    private fun MainActivity.tap(label: String) = assertTrue(label, button(label).performClick())
    private fun MainActivity.tick(label: String) =
        views().filterIsInstance<CheckBox>().single { it.text.toString() == label }.performClick()
    private fun MainActivity.trail() = findViewById<LinearLayout>(R.id.prototype_content).let { (it.getChildAt(0) as TextView).text.toString() }
    private fun MainActivity.bar() = findViewById<TextView>(R.id.prototype_status).text.toString()
    private fun MainActivity.cost() = findViewById<TextView>(R.id.prototype_cost).text.toString()
    private fun MainActivity.back() { @Suppress("DEPRECATION") onBackPressed() }
    private fun MainActivity.has(text: String) = assertTrue("missing: $text in ${texts()}", texts().any { it == text })

    @Test fun homeOpensTheScreenMapWithEveryJourneyAndState() {
        val activity = launch()
        activity.tap("Prototype walkthrough")
        assertEquals(ScreenArea.PROTOTYPE, activity.navigation.current.area)
        activity.has(activity.getString(R.string.prototype_synthetic_banner))
        PrototypeJourney.entries.forEach { activity.button("Start: " + activity.getString(Words.journey(it))) }
        listOf("Empty build", "Incomplete build", "Build with a failing check", "Build with an unconfirmed check",
            "Build with missing prices").forEach { activity.button("Load: $it") }
        assertEquals("○ Empty · nothing chosen yet", activity.bar())
        assertEquals("No costs yet", activity.cost())
    }

    @Test fun startBuildChoosesFromDetailAndReturnsToThePartList() {
        val activity = launch().start(PrototypeJourney.START_BUILD)
        activity.has("Nothing is chosen yet. Choose a part to start.")
        activity.tap("Choose: Model")
        assertEquals("Prototype › Screen map › Part list › Catalog: Model", activity.trail())
        activity.tap("Details: Synthetic compact model")
        activity.has("Unknown - not measured yet")
        activity.has("Verification: Unverified")
        activity.has("Source: Synthetic prototype fixture (Android #29)")
        activity.tap("Choose Synthetic compact model")
        assertEquals("Prototype › Screen map › Part list", activity.trail())
        activity.has("Chosen: Synthetic compact model")
        assertEquals("! Incomplete · 4 required parts missing", activity.bar())
        assertTrue(activity.cost(), activity.cost().startsWith("Known subtotal $0.00 / month · partly priced"))
    }

    @Test fun failingCheckShowsItsReasonAndFixWithoutLosingTheBuild() {
        val activity = launch().start(PrototypeJourney.RESOLVE_CONFLICT)
        assertEquals("✕ Incompatible · 1 failing check", activity.bar())
        assertEquals(2, activity.texts().count { it == "✕ Fail" })
        activity.tap("Why this status: Model")
        activity.has("Model fits accelerator memory")
        activity.has("Choose the synthetic large accelerator, or the synthetic compact model.")
        activity.has("Severity: Error")
        activity.tap("Change: Accelerator")
        activity.has("If chosen: ? Unknown · build ? Unconfirmed")
        activity.tap("Choose Synthetic large accelerator")
        // Back on the same reason page, now re-evaluated against the edited build.
        assertEquals("Prototype › Screen map › Part list › Reason", activity.trail())
        activity.has("? Unknown")
        assertEquals("? Unconfirmed · 1 check unconfirmed", activity.bar())
        activity.back()
        assertEquals("Prototype › Screen map › Part list", activity.trail())
        activity.has("Synthetic large accelerator")
    }

    @Test fun statusAndPriceReasonsOpenFromAnyScreenAndBackRestoresIt() {
        val activity = launch().start(PrototypeJourney.COMPARE_AND_CHOOSE)
        activity.tap("Choose: Accelerator")
        activity.tick("Compare Synthetic small accelerator")
        val catalogTrail = activity.trail()
        activity.tap("Why this status")
        assertTrue(activity.trail(), activity.trail().endsWith("› Reason"))
        activity.tap("Choose: Deployment mode")
        activity.back()
        activity.back()
        assertEquals(catalogTrail, activity.trail())
        assertTrue(activity.views().filterIsInstance<CheckBox>().single { it.text == "Compare Synthetic small accelerator" }.isChecked)
        activity.tap("Price details")
        activity.has("Known subtotal: $0.00 / month")
        activity.back()
        assertEquals(catalogTrail, activity.trail())
    }

    @Test fun comparingTwoItemsShowsTheirEffectAndChoosingReturnsToTheList() {
        val activity = launch().start(PrototypeJourney.COMPARE_AND_CHOOSE)
        activity.tap("Choose: Accelerator")
        assertFalse(activity.button("Compare marked (0)").isEnabled)
        activity.tick("Compare Synthetic small accelerator")
        activity.tick("Compare Synthetic large accelerator")
        activity.tap("Compare marked (2)")
        assertEquals("Prototype › Part list › Catalog: Accelerator › Compare: Accelerator", activity.trail())
        activity.has("Synthetic small accelerator: $120.00 / month (synthetic)")
        activity.has("Synthetic large accelerator: Unknown - not measured yet")
        activity.has("Synthetic small accelerator: Unknown - not measured yet")
        activity.tap("Choose Synthetic small accelerator")
        assertEquals("Prototype › Screen map › Part list", activity.trail())
        assertTrue(activity.cost(), activity.cost().startsWith("Known subtotal $120.00 / month"))
    }

    @Test fun partialPriceFromMissingPartsSaysSoInsteadOfZeroUnpriced() {
        val activity = launch().start(PrototypeJourney.START_BUILD)
        activity.tap("Choose: Model")
        activity.tap("Choose Synthetic compact model")
        assertEquals("Known subtotal $0.00 / month · partly priced · 4 parts not chosen", activity.cost())
    }

    @Test fun partialPriceKeepsUnpricedItemsVisibleAndExplained() {
        val activity = launch().start(PrototypeJourney.REVIEW_COST)
        assertEquals("Known subtotal $8.50 / month · partly priced · unpriced: 1", activity.cost())
        activity.has("Known subtotal: $8.50 / month")
        activity.has("Coverage: partly priced")
        activity.has("Synthetic large accelerator: Unknown - not measured yet")
        activity.tap("Why this price: Synthetic large accelerator")
        activity.has(activity.getString(R.string.prototype_price_reason_metered_unmeasured))
        activity.has(activity.getString(R.string.prototype_price_effect_not_counted))
        activity.tap("Details: Synthetic large accelerator")
        activity.has("Capacity")
    }

    @Test fun unknownJourneyNeverReportsTheBuildAsCompatible() {
        val activity = launch().start(PrototypeJourney.UNDERSTAND_UNKNOWN)
        activity.has("? Unconfirmed")
        activity.has(activity.getString(R.string.prototype_state_unknown_why))
        activity.tap("Why: Model fits accelerator memory")
        activity.has("Memory use has not been measured for this pairing, so the fit cannot be confirmed.")
        assertFalse(activity.texts().any { it.contains("✓ No open checks") })
    }

    @Test fun savedBuildsStartEmptyThenSaveAndReopen() {
        val activity = launch().start(PrototypeJourney.SAVE_AND_REOPEN)
        activity.has(activity.getString(R.string.prototype_saved_empty))
        activity.tap("Save this build")
        activity.has("Saved as Saved build 1")
        activity.has("Same as the current build")
        activity.tap("Open the part list")
        activity.tap("Remove: Model")
        assertEquals("! Incomplete · 4 required parts missing", activity.bar())
        activity.tap("Open saved builds")
        activity.tap("Open Saved build 1")
        assertEquals("! Incomplete · 3 required parts missing", activity.bar())
        activity.has("Synthetic compact model")
        activity.tap("Open saved builds")
        activity.tap("Delete Saved build 1")
        activity.has(activity.getString(R.string.prototype_saved_empty))
    }

    @Test fun innerStackBuildAndSavedBuildsSurviveProcessDeath() {
        val first = launch().start(PrototypeJourney.SAVE_AND_REOPEN)
        first.tap("Save this build")
        first.tap("Open the part list")
        first.tap("Choose: Accelerator")
        first.tick("Compare Synthetic large accelerator")
        val trail = first.trail()
        val saved = Bundle().also { first.navigation.save(it) }

        val restored = launch(saved)
        assertEquals(trail, restored.trail())
        assertEquals(first.bar(), restored.bar())
        assertTrue(restored.views().filterIsInstance<CheckBox>().single { it.text == "Compare Synthetic large accelerator" }.isChecked)
        restored.back()
        restored.back()
        restored.has("Saved build 1")
        assertTrue(restored.navigation.handlesBack)
    }

    @Test fun backPopsInsideThePrototypeBeforeLeavingIt() {
        val activity = launch()
        activity.tap("Prototype walkthrough")
        activity.tap("Open the part list")
        assertTrue(activity.navigation.handlesBack)
        activity.back()
        assertEquals(ScreenArea.PROTOTYPE, activity.navigation.current.area)
        activity.back()
        assertEquals(ScreenArea.HOME, activity.navigation.current.area)
    }

    @Test fun phoneLayoutStacksTheSummaryBelowAndControlsMeetTheTouchMinimum() {
        val activity = launch().start(PrototypeJourney.RESOLVE_CONFLICT)
        assertEquals(LinearLayout.VERTICAL, activity.findViewById<LinearLayout>(R.id.prototype_root).orientation)
        val min = activity.resources.getDimensionPixelSize(R.dimen.pya_touch_min)
        activity.views().filterIsInstance<Button>().forEach { assertTrue(it.text.toString(), it.minHeight >= min) }
    }

    @Test @Config(qualifiers = "w840dp-h600dp-land")
    fun expandedLayoutPlacesTheSummaryBesideTheContent() {
        val activity = launch().start(PrototypeJourney.REVIEW_COST)
        assertEquals(LinearLayout.HORIZONTAL, activity.findViewById<LinearLayout>(R.id.prototype_root).orientation)
        assertEquals(LinearLayout.VERTICAL, (activity.findViewById<View>(R.id.prototype_why).parent as LinearLayout).orientation)
        activity.tap("Why this status")
        activity.back()
        activity.has("Known subtotal: $8.50 / month")
    }
}
