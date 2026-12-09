package ai.pickyour.android.app.settings

import ai.pickyour.android.app.MainActivity
import ai.pickyour.android.app.PickYourAiApplication
import ai.pickyour.android.app.R
import ai.pickyour.android.app.TestDataGraph
import ai.pickyour.android.data.DataGraph
import ai.pickyour.android.data.settings.SettingsStore
import ai.pickyour.android.data.settings.ThemePreference
import android.view.View
import android.widget.RadioButton
import android.widget.TextView
import org.junit.After
import org.junit.Assert.assertEquals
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
class SettingsScreenTest {
    private val controllers = mutableListOf<ActivityController<MainActivity>>()
    private val app get() = RuntimeEnvironment.getApplication() as PickYourAiApplication

    @After fun close() { controllers.forEach { runCatching { it.pause().stop().destroy() } } }

    private fun open(data: DataGraph): MainActivity {
        app.data = data
        return Robolectric.buildActivity(MainActivity::class.java).also { controllers += it }.setup().get()
            .apply { navigation.navigate(SettingsArea.destination()) }
    }

    @Test fun statusLineTakesNoSpaceUntilAThemeChoiceFailsToSave() {
        val failing = object : SettingsStore {
            override val theme = ThemePreference.SYSTEM
            override fun setTheme(value: ThemePreference) = false
        }
        val activity = open(object : DataGraph by TestDataGraph() { override val settings = failing })
        val status = activity.findViewById<TextView>(R.id.settings_status)
        assertEquals(View.GONE, status.visibility)

        activity.findViewById<RadioButton>(R.id.settings_theme_dark).performClick()
        assertEquals(View.VISIBLE, status.visibility)
        assertEquals(activity.getString(R.string.settings_theme_not_saved), status.text.toString())
        assertTrue("the stored choice stays selected",
            activity.findViewById<RadioButton>(R.id.settings_theme_system).isChecked)
    }
}
