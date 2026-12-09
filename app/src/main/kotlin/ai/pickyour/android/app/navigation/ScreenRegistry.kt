package ai.pickyour.android.app.navigation

import ai.pickyour.android.app.builder.BuilderArea
import ai.pickyour.android.app.catalog.CatalogArea
import ai.pickyour.android.app.compare.CompareArea
import ai.pickyour.android.app.detail.DetailArea
import ai.pickyour.android.app.help.HelpArea
import ai.pickyour.android.app.home.HomeArea
import ai.pickyour.android.app.library.LibraryArea
import ai.pickyour.android.app.notices.NoticesArea
import ai.pickyour.android.app.privacy.PrivacyArea
import ai.pickyour.android.app.prototype.PrototypeArea
import ai.pickyour.android.app.settings.SettingsArea
import ai.pickyour.android.app.summary.SummaryArea

/** Maps every [ScreenArea] to its provider. Construction fails if an area is missing or doubled. */
class ScreenRegistry(providers: List<ScreenAreaProvider>) {
    private val byArea: Map<ScreenArea, ScreenAreaProvider> = providers.associateBy { it.area }

    init {
        require(byArea.size == providers.size) { "Duplicate screen area provider" }
        val missing = ScreenArea.entries - byArea.keys
        require(missing.isEmpty()) { "Missing screen area providers: $missing" }
    }

    fun provider(area: ScreenArea): ScreenAreaProvider = byArea.getValue(area)

    companion object {
        /** The product wiring. Area packages change their own provider, not this list. */
        val DEFAULT = ScreenRegistry(listOf(
            HomeArea, CatalogArea, DetailArea, CompareArea, BuilderArea,
            SummaryArea, LibraryArea, SettingsArea, HelpArea, PrivacyArea,
            PrototypeArea, NoticesArea,
        ))
    }
}
