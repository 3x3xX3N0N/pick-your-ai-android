package ai.pickyour.android.app.navigation

import ai.pickyour.android.app.catalog.CatalogArea
import ai.pickyour.android.app.home.HomeArea
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class ScreenRegistryTest {
    @Test fun defaultRegistryHasOneProviderPerArea() {
        ScreenArea.entries.forEach { assertEquals(it, ScreenRegistry.DEFAULT.provider(it).area) }
    }

    @Test fun missingOrDuplicateProvidersAreRejected() {
        assertThrows(IllegalArgumentException::class.java) { ScreenRegistry(listOf(HomeArea)) }
        assertThrows(IllegalArgumentException::class.java) {
            ScreenRegistry(ScreenArea.entries.map { ScreenRegistry.DEFAULT.provider(it) } + CatalogArea)
        }
    }
}
