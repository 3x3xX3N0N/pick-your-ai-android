package ai.pickyour.android.data.privacy

import ai.pickyour.core.privacy.CollectionConsent
import ai.pickyour.core.privacy.CollectionGate
import ai.pickyour.core.privacy.CollectionOutbox
import ai.pickyour.core.privacy.CollectionPurpose
import android.content.Context
import android.content.SharedPreferences

/** The user's optional-collection choices (Android #43). Missing choices read as NOT_ASKED. */
interface CollectionPreferenceStore {
    fun consent(purpose: CollectionPurpose): CollectionConsent

    /** Persists synchronously. Returns false when the write was not durably committed. */
    fun setConsent(purpose: CollectionPurpose, consent: CollectionConsent): Boolean
}

/** Process-local store for tests; never durable. */
class InMemoryCollectionPreferenceStore : CollectionPreferenceStore {
    private val choices = mutableMapOf<CollectionPurpose, CollectionConsent>()
    override fun consent(purpose: CollectionPurpose) = choices[purpose] ?: CollectionConsent.NOT_ASKED
    override fun setConsent(purpose: CollectionPurpose, consent: CollectionConsent): Boolean {
        choices[purpose] = consent
        return true
    }
}

/** Over app-private SharedPreferences, which the app's backup rules exclude from backup and transfer. */
class SharedPreferencesCollectionPreferenceStore(private val preferences: SharedPreferences) :
    CollectionPreferenceStore {
    constructor(context: Context) : this(context.getSharedPreferences(FILE, Context.MODE_PRIVATE))

    override fun consent(purpose: CollectionPurpose) =
        CollectionConsent.fromKey(preferences.getString(purpose.key, null))

    override fun setConsent(purpose: CollectionPurpose, consent: CollectionConsent): Boolean =
        preferences.edit().putString(purpose.key, consent.key).commit()

    companion object {
        const val FILE = "pya_privacy"
    }
}

/**
 * The app's single optional-collection seam: which purposes this build includes a sink for,
 * the stored choices, and the outbox every future sink must drain. A purpose that is not
 * included cannot be given a choice, so nothing is consented to ahead of a feature.
 */
class CollectionControls(
    val preferences: CollectionPreferenceStore,
    included: Set<CollectionPurpose>,
) {
    val gate = CollectionGate(included) { preferences.consent(it) }
    val outbox = CollectionOutbox(gate)

    /**
     * Stores [consent] and applies it at once: declining discards queued events for the purpose.
     * Returns false, changing nothing, when the purpose is not included or the write failed.
     */
    fun setConsent(purpose: CollectionPurpose, consent: CollectionConsent): Boolean {
        if (!gate.isIncluded(purpose)) return false
        if (!preferences.setConsent(purpose, consent)) return false
        outbox.reconcile()
        return true
    }

    companion object {
        /** This build ships no analytics or crash-reporting sink (#25 decision D8). */
        val INCLUDED_IN_BUILD: Set<CollectionPurpose> = emptySet()
    }
}
