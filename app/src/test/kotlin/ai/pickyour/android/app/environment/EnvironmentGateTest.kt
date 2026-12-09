package ai.pickyour.android.app.environment

import ai.pickyour.android.app.BuildConfig
import ai.pickyour.android.app.MainActivity
import ai.pickyour.android.app.PickYourAiApplication
import ai.pickyour.android.app.R
import ai.pickyour.android.app.TestDataGraph
import ai.pickyour.android.data.DataGraph
import ai.pickyour.android.data.environment.BuildIdentity
import ai.pickyour.android.data.environment.PackagedEnvironment
import ai.pickyour.android.data.privacy.CollectionControls
import ai.pickyour.android.data.settings.SettingsStore
import ai.pickyour.android.data.storage.AppDirectories
import ai.pickyour.core.configuration.ConfigurationFailure
import ai.pickyour.core.configuration.ProductAdmission
import ai.pickyour.core.configuration.ProductEnvironmentAdmission
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.Button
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
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
@LooperMode(LooperMode.Mode.PAUSED)
class EnvironmentGateTest {
    private val controllers = mutableListOf<ActivityController<MainActivity>>()
    private val app get() = RuntimeEnvironment.getApplication() as PickYourAiApplication
    private val packagedBuild = BuildIdentity(BuildConfig.PYAI_ENVIRONMENT, BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE)

    @After fun close() { controllers.forEach { runCatching { it.pause().stop().destroy() } } }

    /** Any storage access fails the test: a rejected environment must open nothing. */
    private class UntouchableDataGraph : DataGraph {
        override val directories: AppDirectories get() = error("directories opened before admission")
        override val settings: SettingsStore get() = error("settings opened before admission")
        override val collection: CollectionControls get() = error("collection opened before admission")
    }

    private fun launch(state: Bundle? = null): Pair<ActivityController<MainActivity>, MainActivity> {
        val controller = Robolectric.buildActivity(MainActivity::class.java)
        controllers += controller
        return controller to (if (state == null) controller.setup() else controller.setup(state)).get()
    }

    private fun View.descendants(): List<View> =
        if (this is ViewGroup) listOf(this) + (0 until childCount).flatMap { getChildAt(it).descendants() }
        else listOf(this)

    private fun MainActivity.rows(): Map<String, String> =
        findViewById<ViewGroup>(R.id.environment_diagnostics_rows).descendants().filterIsInstance<TextView>()
            .associate { it.tag as String to it.text.toString() }

    private fun privateState(): List<String> =
        listOf(app.filesDir, app.noBackupFilesDir, File(app.applicationInfo.dataDir, "shared_prefs"))
            .flatMap { dir -> dir.walkTopDown().filter { it.isFile }.map { it.path }.toList() }.sorted()

    @Test fun thisBuildSelectsPreviewAndThePackagedProfileAdmitsTheProductIdentity() {
        assertEquals("preview", BuildConfig.PYAI_ENVIRONMENT)
        assertEquals(ProductEnvironmentAdmission.APPLICATION_ID, app.packageName)
        val admitted = app.environment as ProductAdmission.Admitted
        assertEquals(ProductEnvironmentAdmission.PREVIEW, admitted.profile)
        assertEquals(BuildConfig.VERSION_NAME, admitted.applicationVersion)
        assertEquals(BuildConfig.VERSION_CODE, admitted.applicationVersionCode)
        assertNull(admitted.profile.apiBaseUrl)
    }

    @Test fun packagedConfigurationIsTheClosedNonSecretFormat() {
        val text = app.assets.open(PackagedEnvironment.ASSET).use { it.readBytes().toString(Charsets.UTF_8) }
        val keys = Regex("\"([a-z_]+)\"\\s*:").findAll(text).map { it.groupValues[1] }.toList()
        assertEquals(keys.size, keys.toSet().size)
        assertEquals(setOf("configuration_version", "environment", "application_id", "application_version",
            "application_version_code", "api_base_url", "api_version", "contract_version", "catalog_schema_version",
            "catalog_id", "catalog_revision", "capabilities"), keys.toSet())
        assertTrue(Regex("\"api_base_url\":\\s*null").containsMatchIn(text))
        assertTrue(Regex("\"api_version\":\\s*null").containsMatchIn(text))
        assertFalse(Regex("(?i)https?://|token|secret|password|passwd|keystore|bearer|private").containsMatchIn(text))
    }

    @Test fun settingsShowsEnvironmentAppContractAndCatalogVersions() {
        app.data = TestDataGraph()
        val (_, activity) = launch()
        activity.navigation.navigate(ai.pickyour.android.app.settings.SettingsArea.destination())
        val rows = activity.rows()
        assertEquals("Environment: preview", rows["environment"])
        assertEquals("Application ID: ai.pickyour.android", rows["application_id"])
        assertEquals("App version: ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})", rows["application_version"])
        assertEquals("Configuration format: pyai.android.environment.v1", rows["configuration_version"])
        assertEquals("API: none (local only)", rows["api"])
        assertEquals("Contract version: 1.0.0", rows["contract_version"])
        assertEquals("Catalog schema version: 1.0.0", rows["catalog_schema_version"])
        assertEquals("Configured catalog: catalog.fixture.1 rev 1", rows["configured_catalog"])
        assertNull(rows["failure"])
    }

    @Test fun productionSelectionIsBlockedBeforeAnyStorageAndNeverShowsPreviewScreens() {
        app.buildIdentity = packagedBuild.copy(selectedEnvironment = "production")
        app.data = UntouchableDataGraph()
        val before = privateState()
        val (controller, activity) = launch()
        assertEquals(ProductAdmission.Rejected(ConfigurationFailure.REAL_ENVIRONMENT_UNCONFIGURED), app.environment)
        val texts = activity.findViewById<View>(R.id.nav_host).descendants().filterIsInstance<TextView>().map { it.text.toString() }
        assertTrue(texts.contains(activity.getString(R.string.environment_real_unconfigured)))
        assertFalse(texts.contains(activity.getString(R.string.home_tagline)))
        assertEquals(mapOf("environment" to "Environment: production", "failure" to "Failure: real_environment_unconfigured"),
            activity.rows())
        assertEquals(activity.getString(R.string.environment_blocked_title), activity.title)

        // Lifecycle stays safe without a navigation host, and nothing was written.
        val saved = Bundle()
        controller.saveInstanceState(saved).pause().stop()
        @Suppress("DEPRECATION") activity.onBackPressed()
        assertTrue(activity.isFinishing)
        controller.destroy()
        assertEquals(before, privateState())

        // Saved state cannot unlock the blocked build.
        val (_, restored) = launch(saved)
        assertNotNull(restored.findViewById<View>(R.id.environment_blocked_close))
    }

    @Test fun missingPackagedConfigurationShowsActionableFailureAndClose() {
        app.environment = PackagedEnvironment.read(app, packagedBuild) { null }
        app.data = UntouchableDataGraph()
        val (_, activity) = launch()
        assertEquals(activity.getString(R.string.environment_invalid_configuration),
            activity.findViewById<TextView>(R.id.environment_blocked_reason).text.toString())
        assertTrue(activity.findViewById<TextView>(R.id.environment_blocked_recovery).text.contains("-PandroidEnvironment=preview"))
        assertEquals("Failure: missing_configuration", activity.rows()["failure"])
        val close = activity.findViewById<Button>(R.id.environment_blocked_close)
        assertTrue(close.minHeight >= activity.resources.getDimensionPixelSize(R.dimen.pya_touch_min))
        close.performClick()
        assertTrue(activity.isFinishing)
    }

    @Test fun unknownSelectionIsNotEchoed() {
        app.buildIdentity = packagedBuild.copy(selectedEnvironment = "PRIVATE_CANARY")
        app.data = UntouchableDataGraph()
        val (_, activity) = launch()
        val texts = activity.findViewById<View>(R.id.nav_host).descendants().filterIsInstance<TextView>()
            .joinToString("\n") { it.text.toString() }
        assertFalse(texts.contains("PRIVATE_CANARY"))
        assertEquals("Environment: unrecognized", activity.rows()["environment"])
    }

    @Test fun everyFailureHasItsOwnFiniteExplanation() {
        for (reason in ConfigurationFailure.entries) {
            val text = app.getString(EnvironmentGate.explanation(reason))
            assertTrue(reason.name, text.isNotBlank())
        }
        assertEquals(R.string.environment_wrong_contract, EnvironmentGate.explanation(ConfigurationFailure.CONTRACT_MISMATCH))
        assertEquals(R.string.environment_wrong_application, EnvironmentGate.explanation(ConfigurationFailure.APPLICATION_MISMATCH))
    }
}
