package ai.pickyour.android.app.privacy

import ai.pickyour.android.app.MainActivity
import ai.pickyour.android.app.PickYourAiApplication
import ai.pickyour.android.app.R
import ai.pickyour.android.app.TestDataGraph
import ai.pickyour.android.app.navigation.ScreenArea
import ai.pickyour.android.data.DataGraph
import ai.pickyour.android.data.privacy.CollectionControls
import ai.pickyour.android.data.privacy.CollectionPreferenceStore
import ai.pickyour.core.privacy.CollectionConsent
import ai.pickyour.core.privacy.CollectionEvent
import ai.pickyour.core.privacy.CollectionPurpose
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.Switch
import android.widget.TextView
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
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
class PrivacyScreenTest {
    private val controllers = mutableListOf<ActivityController<MainActivity>>()
    private val app get() = RuntimeEnvironment.getApplication() as PickYourAiApplication
    private val analytics = CollectionPurpose.USAGE_ANALYTICS
    private val crash = CollectionPurpose.CRASH_REPORTS

    @After fun close() { controllers.forEach { runCatching { it.pause().stop().destroy() } } }

    private fun launch(data: DataGraph = TestDataGraph(), state: Bundle? = null): MainActivity {
        app.data = data
        val controller = Robolectric.buildActivity(MainActivity::class.java)
        controllers += controller
        return (if (state == null) controller.setup() else controller.setup(state)).get()
    }

    private fun openPrivacy(data: DataGraph = TestDataGraph()): MainActivity = launch(data).apply {
        navigation.navigate(PrivacyArea.destination())
    }

    private fun View.descendants(): List<View> =
        if (this is ViewGroup) listOf(this) + (0 until childCount).flatMap { getChildAt(it).descendants() }
        else listOf(this)

    private fun MainActivity.texts(): List<String> = findViewById<ViewGroup>(R.id.nav_host).descendants()
        .filterIsInstance<TextView>().map { it.text.toString() }

    private fun MainActivity.status(): String = findViewById<TextView>(R.id.privacy_status).text.toString()

    @Test fun settingsLinksToPrivacyAndBackReturnsToSettings() {
        val activity = launch()
        activity.navigation.navigate(ai.pickyour.android.app.settings.SettingsArea.destination())
        activity.findViewById<ViewGroup>(R.id.nav_host).descendants().filterIsInstance<Button>()
            .single { it.text == activity.getString(R.string.settings_open_privacy) }.performClick()
        assertEquals(ScreenArea.PRIVACY, activity.navigation.current.area)
        assertEquals(activity.getString(R.string.area_privacy), activity.title)
        @Suppress("DEPRECATION") activity.onBackPressed()
        assertEquals(ScreenArea.SETTINGS, activity.navigation.current.area)
    }

    @Test fun productBuildDisclosesLocalOnlyStorageLibrariesAndUnpublishedAddresses() {
        val activity = openPrivacy()
        val texts = activity.texts()
        assertEquals(activity.getString(R.string.privacy_summary_local_only),
            activity.findViewById<TextView>(R.id.privacy_summary).text.toString())
        PrivacyArea.FLOW_TEXT.values.forEach { (title, body) ->
            assertTrue(texts.contains(activity.getString(title)))
            assertTrue(texts.contains(activity.getString(body)))
        }
        AppDataInventory.SDKS.forEach { sdk -> assertTrue(sdk.coordinate, texts.any { it.startsWith(sdk.coordinate + ":") }) }
        assertTrue(texts.contains("com.networknt:json-schema-validator: " + activity.getString(R.string.privacy_network_disabled)))
        val unpublished = activity.getString(R.string.privacy_address_not_published)
        assertTrue(texts.contains(activity.getString(R.string.privacy_address_row,
            activity.getString(R.string.privacy_address_privacy_policy), unpublished)))
        assertTrue(texts.contains(activity.getString(R.string.privacy_address_row,
            activity.getString(R.string.privacy_address_support), unpublished)))
        assertFalse(texts.any { it.startsWith(activity.getString(R.string.privacy_address_account_deletion)) })
        assertEquals(activity.getString(R.string.privacy_removal_no_accounts),
            activity.findViewById<TextView>(R.id.privacy_removal).text.toString())
    }

    @Test fun purposesNotInTheBuildShowOffWithNoSwitchAndRecordNothing() {
        val data = TestDataGraph()
        val activity = openPrivacy(data)
        CollectionPurpose.entries.forEach { purpose ->
            assertNull(activity.findViewById<Switch>(PrivacyScreen.switchId(purpose)))
            assertEquals(activity.getString(R.string.privacy_purpose_not_included),
                activity.findViewById<TextView>(PrivacyScreen.notIncludedId(purpose)).text.toString())
            assertFalse(data.collection.outbox.record(CollectionEvent(purpose, emptyMap())))
        }
        assertTrue(activity.findViewById<ViewGroup>(R.id.nav_host).descendants().none { it is Switch })
    }

    @Test fun turningAnIncludedPurposeOnAndOffStoresTheChoiceAndAppliesItAtOnce() {
        val data = TestDataGraph(includedPurposes = setOf(analytics))
        val activity = openPrivacy(data)
        val switch = activity.findViewById<Switch>(PrivacyScreen.switchId(analytics))
        assertFalse("off until the user turns it on", switch.isChecked)
        assertTrue(switch.minHeight >= activity.resources.getDimensionPixelSize(R.dimen.pya_touch_min))
        assertEquals(activity.getString(R.string.privacy_purpose_usage_analytics), switch.text.toString())
        assertFalse(data.collection.outbox.record(CollectionEvent(analytics, mapOf("synthetic" to "before"))))
        assertNotNull(activity.findViewById<TextView>(PrivacyScreen.notIncludedId(crash)))

        val statusView = activity.findViewById<TextView>(R.id.privacy_status)
        assertEquals("an empty status takes no space", View.GONE, statusView.visibility)

        switch.performClick()
        assertEquals(CollectionConsent.ALLOWED, data.collection.preferences.consent(analytics))
        assertEquals(activity.getString(R.string.privacy_purpose_allowed, switch.text), activity.status())
        assertEquals(View.VISIBLE, statusView.visibility)
        assertTrue(data.collection.outbox.record(CollectionEvent(analytics, mapOf("synthetic" to "after-on"))))
        assertEquals(1, data.collection.outbox.pending(analytics))

        switch.performClick()
        assertEquals(CollectionConsent.DECLINED, data.collection.preferences.consent(analytics))
        assertEquals(activity.getString(R.string.privacy_purpose_declined, switch.text), activity.status())
        assertEquals("queued events are discarded", 0, data.collection.outbox.pending(analytics))
        assertFalse(data.collection.outbox.record(CollectionEvent(analytics, mapOf("synthetic" to "after-off"))))
        assertTrue(data.collection.outbox.drain().isEmpty())
    }

    @Test fun aChoiceThatCannotBeSavedPutsTheSwitchBackAndSaysSo() {
        val failing = object : CollectionPreferenceStore {
            override fun consent(purpose: CollectionPurpose) = CollectionConsent.NOT_ASKED
            override fun setConsent(purpose: CollectionPurpose, consent: CollectionConsent) = false
        }
        val data = object : DataGraph by TestDataGraph() {
            override val collection = CollectionControls(failing, setOf(analytics))
        }
        val activity = openPrivacy(data)
        val switch = activity.findViewById<Switch>(PrivacyScreen.switchId(analytics))
        switch.performClick()
        assertFalse(switch.isChecked)
        assertEquals(activity.getString(R.string.privacy_purpose_not_saved), activity.status())
        assertFalse(data.collection.gate.permits(analytics))
    }

    @Test fun storedChoiceAndStatusSurviveRecreation() {
        val data = TestDataGraph(includedPurposes = setOf(analytics))
        val first = openPrivacy(data)
        first.findViewById<Switch>(PrivacyScreen.switchId(analytics)).performClick()
        val saved = Bundle().also { first.navigation.save(it) }

        val restored = launch(data, saved)
        assertEquals(ScreenArea.PRIVACY, restored.navigation.current.area)
        assertTrue(restored.findViewById<Switch>(PrivacyScreen.switchId(analytics)).isChecked)
        assertEquals(first.status(), restored.status())
    }

    @Test fun sectionHeadingsAreAccessibilityHeadings() {
        val activity = openPrivacy()
        listOf(R.id.privacy_title, R.id.privacy_on_device_heading, R.id.privacy_optional_heading,
            R.id.privacy_libraries_heading, R.id.privacy_addresses_heading, R.id.privacy_removal_heading)
            .forEach { assertTrue(activity.findViewById<TextView>(it).isAccessibilityHeading) }
    }
}
