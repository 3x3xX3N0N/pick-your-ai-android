package ai.pickyour.core.configuration

import java.io.InputStream
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class ProductEnvironmentAdmissionTest {
    private val valid = """{
      "configuration_version":"pyai.android.environment.v1", "environment":"preview",
      "application_id":"ai.pickyour.android", "application_version":"0.0.1-skeleton",
      "application_version_code":1, "api_base_url":null, "api_version":null,
      "contract_version":"1.0.0", "catalog_schema_version":"1.0.0",
      "catalog_id":"catalog.fixture.1", "catalog_revision":1,
      "capabilities":["local_drafts","synthetic_catalog"]
    }"""
    private fun read(text: String? = valid, mode: String? = "preview", id: String = "ai.pickyour.android",
                     version: String = "0.0.1-skeleton", code: Int = 1) =
        ProductEnvironmentAdmission.read(mode, id, version, code, text?.byteInputStream())
    private fun denied(result: ProductAdmission, reason: ConfigurationFailure) =
        assertEquals(ProductAdmission.Rejected(reason), result)
    private val untouched = object : InputStream() { override fun read(): Int = error("configuration must not be consumed") }

    @Test fun `preview resolves the product identity with local capabilities and no endpoint`() {
        val result = assertInstanceOf(ProductAdmission.Admitted::class.java, read())
        assertSame(ProductEnvironmentAdmission.PREVIEW, result.profile)
        assertEquals(ClientEnvironment.PREVIEW, result.profile.environment)
        assertEquals("ai.pickyour.android", result.profile.applicationId)
        assertEquals("0.0.1-skeleton", result.applicationVersion)
        assertEquals(1, result.applicationVersionCode)
        assertNull(result.profile.apiBaseUrl)
        assertNull(result.profile.apiVersion)
        assertEquals(setOf("local_drafts", "synthetic_catalog"), result.profile.capabilities)
    }

    @Test fun `profile version follows the actual build so a version bump needs matching configuration only`() {
        val bumped = valid.replace("0.0.1-skeleton", "0.0.2").replace("\"application_version_code\":1", "\"application_version_code\":7")
        val result = assertInstanceOf(ProductAdmission.Admitted::class.java, read(bumped, version = "0.0.2", code = 7))
        assertEquals("0.0.2", result.applicationVersion)
        assertEquals(7, result.applicationVersionCode)
        denied(read(bumped), ConfigurationFailure.APPLICATION_MISMATCH)
        denied(read(version = "0.0.2"), ConfigurationFailure.APPLICATION_MISMATCH)
        denied(read(code = 2), ConfigurationFailure.APPLICATION_MISMATCH)
    }

    @Test fun `preview module configuration and identity are not accepted by the product app`() {
        denied(read(id = "ai.pickyour.android.preview"), ConfigurationFailure.APPLICATION_MISMATCH)
        denied(read(valid.replace("\"ai.pickyour.android\"", "\"ai.pickyour.android.preview\"")), ConfigurationFailure.APPLICATION_MISMATCH)
        denied(read(id = ""), ConfigurationFailure.APPLICATION_MISMATCH)
        denied(read(valid.replace("0.0.1-skeleton", ""), version = ""), ConfigurationFailure.APPLICATION_MISMATCH)
        denied(read(valid.replace("\"application_version_code\":1", "\"application_version_code\":0"), code = 0),
            ConfigurationFailure.APPLICATION_MISMATCH)
    }

    @Test fun `staging and production never fall back to preview and do not read configuration`() {
        for (mode in listOf("staging", "production")) {
            denied(ProductEnvironmentAdmission.read(mode, "ai.pickyour.android", "0.0.1-skeleton", 1, untouched),
                ConfigurationFailure.REAL_ENVIRONMENT_UNCONFIGURED)
            assertNull(ProductEnvironmentAdmission.profile(ProductEnvironmentAdmission.parse(mode)!!))
            // A plausible self-declared real profile is still not an accepted handoff.
            val candidate = valid.replace("\"environment\":\"preview\"", "\"environment\":\"$mode\"")
                .replace("\"api_base_url\":null", "\"api_base_url\":\"https://unapproved.example.invalid/v1\"")
            denied(read(candidate, mode), ConfigurationFailure.REAL_ENVIRONMENT_UNCONFIGURED)
        }
    }

    @Test fun `unknown or missing selection is never defaulted`() {
        assertNull(ProductEnvironmentAdmission.selectionFailure("preview"))
        assertEquals(ConfigurationFailure.REAL_ENVIRONMENT_UNCONFIGURED, ProductEnvironmentAdmission.selectionFailure("staging"))
        for (mode in listOf(null, "", "Preview", " preview", "production\n", "prod", "PREVIEW"))
            assertEquals(ConfigurationFailure.UNKNOWN_ENVIRONMENT, ProductEnvironmentAdmission.selectionFailure(mode))
        for (mode in listOf(null, "", "Preview", " preview", "production\n", "prod", "PREVIEW"))
            denied(ProductEnvironmentAdmission.read(mode, "ai.pickyour.android", "0.0.1-skeleton", 1, untouched),
                ConfigurationFailure.UNKNOWN_ENVIRONMENT)
    }

    @Test fun `missing configuration and wrong environment in the file reject`() {
        denied(read(null), ConfigurationFailure.MISSING_CONFIGURATION)
        denied(read("{}"), ConfigurationFailure.INVALID_CONFIGURATION)
        denied(read(valid.replace("\"environment\":\"preview\"", "\"environment\":\"production\"")), ConfigurationFailure.ENVIRONMENT_MISMATCH)
    }

    @Test fun `wrong contract catalog endpoint and capabilities reject`() {
        denied(read(valid.replace("\"contract_version\":\"1.0.0\"", "\"contract_version\":\"2.0.0\"")), ConfigurationFailure.CONTRACT_MISMATCH)
        denied(read(valid.replace("\"catalog_schema_version\":\"1.0.0\"", "\"catalog_schema_version\":\"1.1.0\"")), ConfigurationFailure.CATALOG_MISMATCH)
        denied(read(valid.replace("\"catalog_revision\":1", "\"catalog_revision\":2")), ConfigurationFailure.CATALOG_MISMATCH)
        denied(read(valid.replace("\"api_base_url\":null", "\"api_base_url\":\"https://unapproved.example.invalid\"")),
            ConfigurationFailure.PREVIEW_REMOTE_CONFIGURATION)
        denied(read(valid.replace("[\"local_drafts\",\"synthetic_catalog\"]", "[\"local_drafts\",\"remote_write\"]")),
            ConfigurationFailure.CAPABILITY_MISMATCH)
    }

    @Test fun `credential fields are not part of the closed format and never echoed`() {
        for (field in listOf("api_key", "token", "signing_key", "store_password")) {
            val result = read(valid.replaceFirst("{", "{\"$field\":\"PRIVATE_CANARY\","))
            denied(result, ConfigurationFailure.INVALID_CONFIGURATION)
            assertFalse(result.toString().contains("PRIVATE_CANARY"))
        }
    }

    @Test fun `admitted diagnostics expose versions and environment but no endpoint or secret`() {
        val admitted = read() as ProductAdmission.Admitted
        val fields = admitted.diagnostics.toMap()
        assertEquals("preview", fields[DiagnosticField.ENVIRONMENT])
        assertEquals("ai.pickyour.android", fields[DiagnosticField.APPLICATION_ID])
        assertEquals("0.0.1-skeleton (1)", fields[DiagnosticField.APPLICATION_VERSION])
        assertEquals("pyai.android.environment.v1", fields[DiagnosticField.CONFIGURATION_VERSION])
        assertEquals(EnvironmentDiagnostics.NO_API, fields[DiagnosticField.API])
        assertEquals("1.0.0", fields[DiagnosticField.CONTRACT_VERSION])
        assertEquals("1.0.0", fields[DiagnosticField.CATALOG_SCHEMA_VERSION])
        assertEquals("catalog.fixture.1 rev 1", fields[DiagnosticField.CONFIGURED_CATALOG])
        assertEquals("local_drafts, synthetic_catalog", fields[DiagnosticField.CAPABILITIES])
        assertFalse(DiagnosticField.FAILURE in fields)
        val text = EnvironmentDiagnostics.text(admitted.diagnostics)
        assertTrue(text.startsWith("environment: preview\napplication_id: ai.pickyour.android\n"))
        assertFalse(Regex("(?i)https?:|token|secret|password|key:").containsMatchIn(text))
    }

    @Test fun `rejected diagnostics echo only known environment names and the failure code`() {
        val rejection = ProductAdmission.Rejected(ConfigurationFailure.REAL_ENVIRONMENT_UNCONFIGURED)
        assertEquals("environment: production\nfailure: real_environment_unconfigured",
            EnvironmentDiagnostics.text(EnvironmentDiagnostics.rejected("production", rejection)))
        val unknown = EnvironmentDiagnostics.text(EnvironmentDiagnostics.rejected("PRIVATE_CANARY",
            ProductAdmission.Rejected(ConfigurationFailure.UNKNOWN_ENVIRONMENT)))
        assertEquals("environment: unrecognized\nfailure: unknown_environment", unknown)
    }

    @Test fun `preview module admission keeps its own profile after the shared check refactor`() {
        val preview = valid.replace("\"ai.pickyour.android\"", "\"ai.pickyour.android.preview\"").replace("0.0.1-skeleton", "0.0.1-synthetic")
        assertSame(EnvironmentAdmission.SyntheticPreview, ClientEnvironmentAdmission.read("preview",
            "ai.pickyour.android.preview", "0.0.1-synthetic", 1, preview.byteInputStream()))
        assertEquals(EnvironmentAdmission.Rejected(ConfigurationFailure.APPLICATION_MISMATCH), ClientEnvironmentAdmission.read(
            "preview", "ai.pickyour.android", "0.0.1-skeleton", 1, valid.byteInputStream()))
    }
}
