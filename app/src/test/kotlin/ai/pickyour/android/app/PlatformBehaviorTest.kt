package ai.pickyour.android.app

import ai.pickyour.android.app.detail.DetailArea
import ai.pickyour.android.app.navigation.Destination
import ai.pickyour.android.app.navigation.ScreenArea
import android.content.ComponentName
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.content.res.Configuration
import android.view.View
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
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
 * Android #54: behavior that API 36 makes mandatory on large screens (S2 in
 * docs/release-policy/android-release-policy-v1.json). Robolectric SDK 28 simulates Views and
 * configuration changes; it is not Android 16 emulator or device evidence.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
@LooperMode(LooperMode.Mode.PAUSED)
class PlatformBehaviorTest {
    private val app get() = RuntimeEnvironment.getApplication() as PickYourAiApplication
    private var controller: ActivityController<MainActivity>? = null

    @After fun close() { controller?.let { runCatching { it.pause().stop().destroy() } } }

    private fun launch(): ActivityController<MainActivity> {
        app.data = TestDataGraph()
        return Robolectric.buildActivity(MainActivity::class.java).setup().also { controller = it }
    }

    @Test fun manifestDoesNotRestrictOrientationOrAspectRatio() {
        val activity = launch().get()
        val info = activity.packageManager.getActivityInfo(ComponentName(activity, MainActivity::class.java), 0)
        assertEquals(ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED, info.screenOrientation)
        // No android:configChanges: every resize recreates through saved state, the path
        // that Android 16 large-screen resizing exercises.
        val resize = ActivityInfo.CONFIG_SCREEN_SIZE or ActivityInfo.CONFIG_SMALLEST_SCREEN_SIZE or
            ActivityInfo.CONFIG_SCREEN_LAYOUT or ActivityInfo.CONFIG_ORIENTATION
        assertEquals(0, info.configChanges and resize)
    }

    @Test fun backupIsDisabledForLocalRecords() {
        assertEquals(0, app.applicationInfo.flags and ApplicationInfo.FLAG_ALLOW_BACKUP)
    }

    @Test fun resizingToALargeLandscapeWindowKeepsTheStackAndBack() {
        val controller = launch()
        val before = controller.get()
        before.navigation.navigate(Destination(ScreenArea.CATALOG))
        before.navigation.navigate(DetailArea.destination("synthetic-item-1"))
        val stack = before.navigation.snapshot()

        RuntimeEnvironment.setQualifiers("w960dp-h600dp-land")
        controller.configurationChange()
        val after = controller.get()

        assertNotSame(before, after)
        assertTrue(after.resources.configuration.smallestScreenWidthDp >= 600)
        assertEquals(Configuration.ORIENTATION_LANDSCAPE, after.resources.configuration.orientation)
        assertEquals(stack, after.navigation.snapshot())
        assertTrue(after.navigation.handlesBack)
        @Suppress("DEPRECATION") after.onBackPressed()
        assertEquals(ScreenArea.CATALOG, after.navigation.current.area)
        assertFalse(after.isFinishing)
    }

    @Test fun resizedWindowStaysEdgeToEdge() {
        val controller = launch()
        RuntimeEnvironment.setQualifiers("w600dp-h960dp-port")
        controller.configurationChange()
        val root = controller.get().findViewById<View>(R.id.app_root)
        @Suppress("DEPRECATION")
        val flags = View.SYSTEM_UI_FLAG_LAYOUT_STABLE or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
            View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
        @Suppress("DEPRECATION")
        assertEquals(flags, root.systemUiVisibility and flags)
    }

    @Test fun stopAndRestartKeepTheCurrentScreen() {
        val controller = launch()
        controller.get().navigation.navigate(DetailArea.destination("synthetic-item-2"))
        controller.pause().stop().restart().start().resume()
        assertEquals(DetailArea.destination("synthetic-item-2"), controller.get().navigation.current)
    }
}
