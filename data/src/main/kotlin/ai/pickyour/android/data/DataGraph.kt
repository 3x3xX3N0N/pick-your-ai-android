package ai.pickyour.android.data

import ai.pickyour.android.data.drafts.DraftRepository
import ai.pickyour.android.data.drafts.StoreDraftRepository
import ai.pickyour.android.data.privacy.CollectionControls
import ai.pickyour.android.data.privacy.SharedPreferencesCollectionPreferenceStore
import ai.pickyour.android.data.settings.SettingsStore
import ai.pickyour.android.data.settings.SharedPreferencesSettingsStore
import ai.pickyour.android.data.storage.AndroidAppDirectories
import ai.pickyour.android.data.storage.AppDirectories
import ai.pickyour.core.contracts.ContractDocumentStore
import ai.pickyour.core.drafts.LocalDraftStore
import android.content.Context
import java.nio.file.Files

/**
 * The storage seam handed to :app. Screens depend on these interfaces only, so tests and
 * later adapters can substitute them without touching screen code.
 */
interface DataGraph {
    val directories: AppDirectories
    val settings: SettingsStore

    /** Optional-collection choices and the gate every analytics/crash sink must use (#43). */
    val collection: CollectionControls

    /**
     * The canonical :core revision store, rooted in app-private storage (#34: no second engine).
     * Touches disk: call off the main thread.
     */
    fun draftStore(): LocalDraftStore =
        LocalDraftStore(Files.createDirectories(directories.drafts))

    /**
     * Repository over [draftStore] with bounded retention (Android #67). Touches disk: call off
     * the main thread. Screens should prefer this to the raw store.
     */
    fun drafts(): DraftRepository = StoreDraftRepository(draftStore())

    /**
     * Frozen-v1 documents admitted at the storage boundary (#21): writes persist only admitted
     * bytes, reads re-validate. Touches disk: call off the main thread.
     */
    fun contractStore(): ContractDocumentStore =
        ContractDocumentStore(Files.createDirectories(directories.contracts))
}

/** Default Android wiring. Cheap to construct; nothing touches disk until first use. */
class AndroidDataGraph(context: Context) : DataGraph {
    private val appContext = context.applicationContext
    override val directories: AppDirectories by lazy { AndroidAppDirectories(appContext) }
    override val settings: SettingsStore by lazy { SharedPreferencesSettingsStore(appContext) }
    override val collection: CollectionControls by lazy {
        CollectionControls(SharedPreferencesCollectionPreferenceStore(appContext), CollectionControls.INCLUDED_IN_BUILD)
    }
}
