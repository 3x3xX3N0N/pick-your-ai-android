package ai.pickyour.android.app

import ai.pickyour.android.data.DataGraph
import ai.pickyour.android.data.privacy.CollectionControls
import ai.pickyour.android.data.privacy.InMemoryCollectionPreferenceStore
import ai.pickyour.android.data.settings.InMemorySettingsStore
import ai.pickyour.android.data.settings.ThemePreference
import ai.pickyour.android.data.storage.AppDirectories
import ai.pickyour.core.privacy.CollectionPurpose
import java.nio.file.Files
import java.nio.file.Path

/**
 * Shared test stand-in for :data: in-memory settings, throwaway directories. [includedPurposes]
 * simulates a build with optional collection sinks (the product build has none).
 */
class TestDataGraph(
    theme: ThemePreference = ThemePreference.SYSTEM,
    includedPurposes: Set<CollectionPurpose> = CollectionControls.INCLUDED_IN_BUILD,
) : DataGraph {
    private val root: Path = Files.createTempDirectory("pya-app-test")
    override val settings = InMemorySettingsStore(theme)
    override val collection = CollectionControls(InMemoryCollectionPreferenceStore(), includedPurposes)
    override val directories = object : AppDirectories {
        override val drafts: Path = root.resolve("drafts")
        override val cache: Path = root.resolve("cache")
    }
}
