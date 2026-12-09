package ai.pickyour.android.app

import ai.pickyour.android.app.detail.DetailArea
import ai.pickyour.android.app.navigation.Destination
import ai.pickyour.android.app.navigation.NavigationHost
import ai.pickyour.android.app.navigation.ScreenArea
import ai.pickyour.android.data.settings.ThemePreference
import android.os.Bundle
import android.util.TypedValue
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.RadioButton
import android.widget.TextView
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
@LooperMode(LooperMode.Mode.PAUSED)
class MainActivityTest {
    private val controllers = mutableListOf<ActivityController<MainActivity>>()
    private val app get() = RuntimeEnvironment.getApplication() as PickYourAiApplication

    @After fun close() { controllers.forEach { runCatching { it.pause().stop().destroy() } } }

    private fun launch(data: TestDataGraph = TestDataGraph(), state: Bundle? = null): MainActivity {
        app.data = data
        val controller = Robolectric.buildActivity(MainActivity::class.java)
        controllers += controller
        return (if (state == null) controller.setup() else controller.setup(state)).get()
    }

    private fun MainActivity.buttons(): List<Button> =
        findViewById<ViewGroup>(R.id.nav_host).descendants().filterIsInstance<Button>()
            .filter { it !is RadioButton }

    private fun View.descendants(): List<View> =
        if (this is ViewGroup) listOf(this) + (0 until childCount).flatMap { getChildAt(it).descendants() }
        else listOf(this)

    private fun MainActivity.tap(label: String) =
        buttons().single { it.text == label }.performClick()

    private fun MainActivity.texts(): List<String> =
        findViewById<ViewGroup>(R.id.nav_host).descendants().filterIsInstance<TextView>().map { it.text.toString() }

    @Test fun launchesToAnEmptyHomeWithOneEntryPerTopLevelArea() {
        val activity = launch()
        assertEquals(ScreenArea.HOME, activity.navigation.current.area)
        assertEquals(activity.getString(R.string.app_name), activity.title)
        assertEquals(listOf("Catalog", "Builder", "Compare", "Library", "Settings", "Help", "Prototype walkthrough"),
            activity.buttons().map { it.text.toString() })
        assertFalse(activity.navigation.handlesBack)
    }

    @Test fun everyAreaRendersAndBackReturnsHome() {
        val activity = launch()
        ScreenArea.entries.filter { it != ScreenArea.HOME }.forEach { area ->
            activity.navigation.navigate(Destination(area))
            assertEquals(area, activity.navigation.current.area)
            assertTrue(activity.findViewById<ViewGroup>(R.id.nav_host).childCount == 1)
            assertTrue(activity.navigation.handlesBack)
            @Suppress("DEPRECATION") activity.onBackPressed()
            assertEquals(ScreenArea.HOME, activity.navigation.current.area)
        }
        assertFalse(activity.isFinishing)
    }

    @Test fun placeholderLinksNavigateAndShowArguments() {
        val activity = launch()
        activity.tap("Catalog")
        activity.tap(activity.getString(R.string.placeholder_open_sample_detail))
        assertEquals(DetailArea.destination("synthetic-item-1"), activity.navigation.current)
        assertTrue(activity.texts().contains("item_id: synthetic-item-1"))
        assertEquals(activity.getString(R.string.area_detail), activity.title)
    }

    @Test fun backAtTheRootLeavesTheApp() {
        val activity = launch()
        @Suppress("DEPRECATION") activity.onBackPressed()
        assertTrue(activity.isFinishing)
    }

    @Test fun stackSurvivesProcessDeathThroughSavedState() {
        val first = launch()
        first.tap("Catalog")
        first.navigation.navigate(DetailArea.destination("synthetic-item-2"))
        val saved = Bundle().also { first.navigation.save(it) }

        val restored = launch(state = saved)
        assertEquals(first.navigation.snapshot(), restored.navigation.snapshot())
        assertTrue(restored.texts().contains("item_id: synthetic-item-2"))
        @Suppress("DEPRECATION") restored.onBackPressed()
        assertEquals(ScreenArea.CATALOG, restored.navigation.current.area)
    }

    @Test fun unreadableSavedStateFallsBackToHome() {
        val saved = Bundle().apply {
            putInt("pya.nav.count", 2)
            putBundle("pya.nav.entry.0", Bundle().apply { putString("area", "home") })
            putBundle("pya.nav.entry.1", Bundle().apply { putString("area", "removed-area") })
        }
        assertEquals(listOf(NavigationHost.ROOT), launch(state = saved).navigation.snapshot())
    }

    @Test fun storedThemeSelectsThePalette() {
        fun background(theme: ThemePreference): Int {
            val value = TypedValue()
            launch(TestDataGraph(theme)).theme.resolveAttribute(R.attr.pyaBg, value, true)
            return value.data
        }
        val dark = background(ThemePreference.DARK)
        val light = background(ThemePreference.LIGHT)
        assertEquals(app.getColor(R.color.pya_dark_bg), dark)
        assertEquals(app.getColor(R.color.pya_light_bg), light)
        assertNotEquals(dark, light)
    }

    @Test fun settingsStoresTheThemeChoiceThroughData() {
        val data = TestDataGraph()
        val activity = launch(data)
        activity.tap("Settings")
        val dark = activity.findViewById<RadioButton>(R.id.settings_theme_dark)
        assertTrue(activity.findViewById<RadioButton>(R.id.settings_theme_system).isChecked)
        dark.performClick()
        assertEquals(ThemePreference.DARK, data.settings.theme)
    }

    @Test fun contentIsLaidOutEdgeToEdge() {
        val root = launch().findViewById<View>(R.id.nav_host)
        @Suppress("DEPRECATION")
        val flags = View.SYSTEM_UI_FLAG_LAYOUT_STABLE or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
            View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
        @Suppress("DEPRECATION")
        assertEquals(flags, root.systemUiVisibility and flags)
    }
}
