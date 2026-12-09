package ai.pickyour.android.data

import ai.pickyour.android.data.settings.SharedPreferencesSettingsStore
import ai.pickyour.android.data.settings.ThemePreference
import ai.pickyour.core.drafts.DraftLoad
import android.content.Context
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.nio.file.Files

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class AndroidDataGraphTest {
    private val context: Context get() = RuntimeEnvironment.getApplication()

    @Test fun themeDefaultsToSystemAndPersistsAcrossInstances() {
        val graph = AndroidDataGraph(context)
        assertEquals(ThemePreference.SYSTEM, graph.settings.theme)
        assertTrue(graph.settings.setTheme(ThemePreference.LIGHT))
        assertEquals(ThemePreference.LIGHT, AndroidDataGraph(context).settings.theme)
    }

    @Test fun unknownStoredThemeReadsAsSystem() {
        context.getSharedPreferences(SharedPreferencesSettingsStore.FILE, Context.MODE_PRIVATE).edit()
            .putString(SharedPreferencesSettingsStore.KEY_THEME, "neon").commit()
        assertEquals(ThemePreference.SYSTEM, AndroidDataGraph(context).settings.theme)
    }

    @Test fun directoriesAreAppPrivate() {
        val directories = AndroidDataGraph(context).directories
        assertTrue(directories.drafts.startsWith(context.noBackupFilesDir.toPath()))
        assertTrue(directories.cache.startsWith(context.cacheDir.toPath()))
    }

    @Test fun draftStoreOpensTheCoreStoreInAppPrivateStorage() {
        val graph = AndroidDataGraph(context)
        val store = graph.draftStore()
        assertTrue(Files.isDirectory(graph.directories.drafts))
        assertEquals(DraftLoad.Missing, store.load())
    }
}
