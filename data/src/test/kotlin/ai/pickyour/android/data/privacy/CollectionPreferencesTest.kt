package ai.pickyour.android.data.privacy

import ai.pickyour.android.data.AndroidDataGraph
import ai.pickyour.core.privacy.CollectionConsent
import ai.pickyour.core.privacy.CollectionEvent
import ai.pickyour.core.privacy.CollectionPurpose
import android.content.Context
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class CollectionPreferencesTest {
    private val context: Context get() = RuntimeEnvironment.getApplication()
    private val analytics = CollectionPurpose.USAGE_ANALYTICS
    private fun event() = CollectionEvent(analytics, mapOf("synthetic" to "screen-opened"))

    @Test fun productGraphIncludesNoOptionalSinkAndRefusesChoicesAheadOfAFeature() {
        val controls = AndroidDataGraph(context).collection
        assertEquals(emptySet<CollectionPurpose>(), controls.gate.included)
        CollectionPurpose.entries.forEach { purpose ->
            assertFalse(controls.setConsent(purpose, CollectionConsent.ALLOWED))
            assertEquals(CollectionConsent.NOT_ASKED, controls.preferences.consent(purpose))
            assertFalse(controls.outbox.record(CollectionEvent(purpose, emptyMap())))
        }
        assertTrue(context.getSharedPreferences(SharedPreferencesCollectionPreferenceStore.FILE,
            Context.MODE_PRIVATE).all.isEmpty())
    }

    @Test fun choicesPersistAcrossInstancesAndUnknownValuesReadAsNotAsked() {
        val store = SharedPreferencesCollectionPreferenceStore(context)
        assertEquals(CollectionConsent.NOT_ASKED, store.consent(analytics))
        assertTrue(store.setConsent(analytics, CollectionConsent.ALLOWED))
        assertEquals(CollectionConsent.ALLOWED, SharedPreferencesCollectionPreferenceStore(context).consent(analytics))
        context.getSharedPreferences(SharedPreferencesCollectionPreferenceStore.FILE, Context.MODE_PRIVATE).edit()
            .putString(analytics.key, "maybe").commit()
        assertEquals(CollectionConsent.NOT_ASKED, SharedPreferencesCollectionPreferenceStore(context).consent(analytics))
    }

    @Test fun decliningAnIncludedPurposeDiscardsQueuedEventsAndStopsRecording() {
        val controls = CollectionControls(SharedPreferencesCollectionPreferenceStore(context), setOf(analytics))
        assertFalse(controls.outbox.record(event()))
        assertTrue(controls.setConsent(analytics, CollectionConsent.ALLOWED))
        assertTrue(controls.outbox.record(event()))
        assertEquals(1, controls.outbox.pending(analytics))

        assertTrue(controls.setConsent(analytics, CollectionConsent.DECLINED))
        assertEquals(0, controls.outbox.pending(analytics))
        assertFalse(controls.outbox.record(event()))
        // A fresh process reads the stored choice: still declined.
        val reopened = CollectionControls(SharedPreferencesCollectionPreferenceStore(context), setOf(analytics))
        assertFalse(reopened.gate.permits(analytics))
    }

    @Test fun aFailedWriteChangesNothing() {
        val failing = object : CollectionPreferenceStore {
            override fun consent(purpose: CollectionPurpose) = CollectionConsent.ALLOWED
            override fun setConsent(purpose: CollectionPurpose, consent: CollectionConsent) = false
        }
        val controls = CollectionControls(failing, setOf(analytics))
        assertTrue(controls.outbox.record(event()))
        assertFalse(controls.setConsent(analytics, CollectionConsent.DECLINED))
        assertEquals(1, controls.outbox.pending(analytics))
    }
}
