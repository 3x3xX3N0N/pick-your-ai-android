package ai.pickyour.android.app.notices

import ai.pickyour.android.app.MainActivity
import ai.pickyour.android.app.PickYourAiApplication
import ai.pickyour.android.app.R
import ai.pickyour.android.app.TestDataGraph
import ai.pickyour.android.app.help.HelpArea
import ai.pickyour.android.app.navigation.ScreenArea
import ai.pickyour.android.app.settings.SettingsArea
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.TextView
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileNotFoundException
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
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
class NoticesScreenTest {
    private val controllers = mutableListOf<ActivityController<MainActivity>>()
    private val app get() = RuntimeEnvironment.getApplication() as PickYourAiApplication

    @After fun close() { controllers.forEach { runCatching { it.pause().stop().destroy() } } }

    private fun launch(): MainActivity {
        app.data = TestDataGraph()
        return Robolectric.buildActivity(MainActivity::class.java).also { controllers += it }.setup().get()
    }

    private fun View.descendants(): List<View> =
        if (this is ViewGroup) listOf(this) + (0 until childCount).flatMap { getChildAt(it).descendants() }
        else listOf(this)

    private fun MainActivity.tap(label: String) = findViewById<ViewGroup>(R.id.nav_host).descendants()
        .filterIsInstance<Button>().single { it.text.toString() == label }.performClick()

    @Test fun settingsOpensThePackagedNoticesAndBackReturnsToSettings() {
        val activity = launch()
        activity.navigation.navigate(SettingsArea.destination())
        activity.tap(activity.getString(R.string.notices_open))
        assertEquals(ScreenArea.NOTICES, activity.navigation.current.area)
        assertEquals(activity.getString(R.string.area_notices), activity.title)
        val shown = activity.findViewById<TextView>(R.id.notices_text).text.toString()
        assertEquals(File("src/main/assets/${NoticesArea.ASSET}").readText(), shown)
        assertTrue(shown.startsWith("Pick Your AI for Android - open-source notices"))
        @Suppress("DEPRECATION") activity.onBackPressed()
        assertEquals(ScreenArea.SETTINGS, activity.navigation.current.area)
    }

    @Test fun helpLinksToTheNotices() {
        val activity = launch()
        activity.navigation.navigate(HelpArea.destination())
        activity.tap(activity.getString(R.string.notices_open))
        assertEquals(ScreenArea.NOTICES, activity.navigation.current.area)
    }

    @Test fun everyPackagedRuntimeComponentIsNamedInTheNotices() {
        val shown = NoticesArea.read(app.assets)!!
        val lockfile = File("gradle.lockfile").readLines()
            .filter { "debugRuntimeClasspath" in it }
            .map { it.substringBefore("=").substringBeforeLast(":") }
        assertTrue(lockfile.isNotEmpty())
        lockfile.forEach { coordinate -> assertTrue("$coordinate missing from notices", shown.contains("- $coordinate ")) }
    }

    @Test fun aMissingOrOversizedAssetReadsAsUnavailableRatherThanFailing() {
        assertNull(NoticesArea.read { throw FileNotFoundException(NoticesArea.ASSET) })
        assertNull(NoticesArea.read { ByteArrayInputStream(ByteArray(NoticesArea.MAX_BYTES + 1) { 'a'.code.toByte() }) })
        assertEquals("a".repeat(NoticesArea.MAX_BYTES),
            NoticesArea.read { ByteArrayInputStream(ByteArray(NoticesArea.MAX_BYTES) { 'a'.code.toByte() }) })
    }
}
