package ai.pickyour.android.data.environment

import ai.pickyour.core.configuration.ConfigurationFailure
import ai.pickyour.core.configuration.ProductAdmission
import ai.pickyour.core.configuration.ProductEnvironmentAdmission
import android.content.Context
import android.content.ContextWrapper
import java.io.ByteArrayInputStream
import java.io.IOException
import java.io.InputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class PackagedEnvironmentTest {
    private val valid = """{"configuration_version":"pyai.android.environment.v1","environment":"preview",
      "application_id":"ai.pickyour.android","application_version":"0.0.1-skeleton","application_version_code":1,
      "api_base_url":null,"api_version":null,"contract_version":"1.0.0","catalog_schema_version":"1.0.0",
      "catalog_id":"catalog.fixture.1","catalog_revision":1,"capabilities":["local_drafts","synthetic_catalog"]}"""
    private val preview = BuildIdentity("preview", "0.0.1-skeleton", 1)

    private fun context(packageName: String = ProductEnvironmentAdmission.APPLICATION_ID): Context =
        object : ContextWrapper(RuntimeEnvironment.getApplication()) {
            override fun getPackageName() = packageName
        }

    private class TrackedStream(bytes: ByteArray) : ByteArrayInputStream(bytes) {
        var closed = false
        override fun close() { closed = true; super.close() }
    }

    @Test fun admitsTheMatchingPackagedProfileAndClosesTheAsset() {
        val stream = TrackedStream(valid.toByteArray())
        val result = PackagedEnvironment.read(context(), preview) { stream }
        assertSame(ProductEnvironmentAdmission.PREVIEW, (result as ProductAdmission.Admitted).profile)
        assertTrue(stream.closed)
    }

    @Test fun usesTheActualPackageNameSoACopiedProfileIsRejected() {
        val result = PackagedEnvironment.read(context("ai.pickyour.android.preview"), preview) { valid.byteInputStream() }
        assertEquals(ProductAdmission.Rejected(ConfigurationFailure.APPLICATION_MISMATCH), result)
    }

    @Test fun realAndUnknownSelectionsRejectWithoutOpeningTheAsset() {
        var opened = 0
        for ((mode, reason) in listOf("staging" to ConfigurationFailure.REAL_ENVIRONMENT_UNCONFIGURED,
            "production" to ConfigurationFailure.REAL_ENVIRONMENT_UNCONFIGURED, null to ConfigurationFailure.UNKNOWN_ENVIRONMENT)) {
            val result = PackagedEnvironment.read(context(), preview.copy(selectedEnvironment = mode)) {
                opened++; valid.byteInputStream()
            }
            assertEquals(ProductAdmission.Rejected(reason), result)
        }
        assertEquals(0, opened)
    }

    @Test fun missingOrUnreadableAssetIsAnActionableMissingConfiguration() {
        // The :data module packages no asset, so the default opener exercises the real missing path.
        assertEquals(ProductAdmission.Rejected(ConfigurationFailure.MISSING_CONFIGURATION),
            PackagedEnvironment.read(context(), preview))
        assertEquals(ProductAdmission.Rejected(ConfigurationFailure.MISSING_CONFIGURATION),
            PackagedEnvironment.read(context(), preview) { null })
        val failing = PackagedEnvironment.read(context(), preview) { throw IOException("PRIVATE_CANARY /secret/path") }
        assertEquals(ProductAdmission.Rejected(ConfigurationFailure.MISSING_CONFIGURATION), failing)
        assertFalse(failing.toString().contains("PRIVATE_CANARY"))
    }

    @Test fun wrongContractInThePackagedFileRejects() {
        val result = PackagedEnvironment.read(context(), preview) {
            valid.replace("\"contract_version\":\"1.0.0\"", "\"contract_version\":\"2.0.0\"").byteInputStream() as InputStream
        }
        assertEquals(ProductAdmission.Rejected(ConfigurationFailure.CONTRACT_MISMATCH), result)
    }
}
