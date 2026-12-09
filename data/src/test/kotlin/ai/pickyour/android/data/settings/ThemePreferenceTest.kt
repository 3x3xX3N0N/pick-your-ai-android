package ai.pickyour.android.data.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ThemePreferenceTest {
    @Test fun keysRoundTrip() {
        ThemePreference.entries.forEach { assertEquals(it, ThemePreference.fromKey(it.key)) }
    }

    @Test fun missingOrUnknownKeyFollowsSystem() {
        assertEquals(ThemePreference.SYSTEM, ThemePreference.fromKey(null))
        assertEquals(ThemePreference.SYSTEM, ThemePreference.fromKey("sepia"))
    }

    @Test fun darknessResolution() {
        assertTrue(ThemePreference.SYSTEM.isDark(systemNight = true))
        assertFalse(ThemePreference.SYSTEM.isDark(systemNight = false))
        assertTrue(ThemePreference.DARK.isDark(systemNight = false))
        assertFalse(ThemePreference.LIGHT.isDark(systemNight = true))
    }

    @Test fun inMemoryStoreIsATestDouble() {
        val store = InMemorySettingsStore()
        assertEquals(ThemePreference.SYSTEM, store.theme)
        assertTrue(store.setTheme(ThemePreference.DARK))
        assertEquals(ThemePreference.DARK, store.theme)
    }
}
