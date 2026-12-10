package ai.pickyour.android.app.navigation

import ai.pickyour.android.app.MainActivity
import ai.pickyour.android.app.PickYourAiApplication
import ai.pickyour.android.app.R
import ai.pickyour.android.app.TestDataGraph
import android.view.View
import android.widget.Toolbar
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

/** Visible navigation: every non-Home screen shows a title, an Up arrow and a Home action; Home shows neither. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
@LooperMode(LooperMode.Mode.PAUSED)
class AppBarTest {
    private val controllers = mutableListOf<ActivityController<MainActivity>>()

    @After fun close() { controllers.forEach { runCatching { it.pause().stop().destroy() } } }

    private fun launch(): MainActivity {
        (RuntimeEnvironment.getApplication() as PickYourAiApplication).data = TestDataGraph()
        val c = Robolectric.buildActivity(MainActivity::class.java); controllers += c
        return c.setup().get()
    }

    private val MainActivity.toolbar get() = findViewById<Toolbar>(R.id.app_bar)

    @Test fun homeHidesTheBar() {
        val a = launch()
        assertFalse(a.appBar.barVisible)
        assertFalse(a.appBar.upVisible)
        assertFalse(a.appBar.homeVisible)
    }

    @Test fun everyAreaShowsTitleUpAndHomeAndUpReturnsHome() {
        val a = launch()
        ScreenArea.entries.filter { it != ScreenArea.HOME }.forEach { area ->
            a.navigation.navigate(Destination(area))
            assertTrue("$area bar", a.appBar.barVisible)
            assertTrue("$area up", a.appBar.upVisible)
            assertTrue("$area home", a.appBar.homeVisible)
            assertEquals(a.title, a.appBar.title)
            // Up arrow click == system Back
            val up = a.toolbar.let { tb -> (0 until tb.childCount).map(tb::getChildAt)
                .first { it.contentDescription == a.getString(R.string.nav_up) } }
            up.performClick()
            assertEquals(ScreenArea.HOME, a.navigation.current.area)
            assertEquals(View.GONE, a.toolbar.visibility)
        }
    }

    @Test fun homeActionClearsADeepStack() {
        val a = launch()
        a.navigation.navigate(Destination(ScreenArea.SETTINGS))
        a.navigation.navigate(Destination(ScreenArea.HELP))
        assertTrue(a.navigation.snapshot().size >= 3)
        assertTrue(a.toolbar.menu.performIdentifierAction(R.id.nav_action_home, 0))
        assertEquals(ScreenArea.HOME, a.navigation.current.area)
        assertEquals(1, a.navigation.snapshot().size)
        assertFalse(a.appBar.barVisible)
    }
}
