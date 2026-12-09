package ai.pickyour.core.configuration

import java.io.InputStream

/** Local application configuration, not a shared API or an authorization credential. */
enum class ClientEnvironment { PREVIEW, STAGING, PRODUCTION }

enum class ConfigurationFailure {
    UNKNOWN_ENVIRONMENT, REAL_ENVIRONMENT_UNCONFIGURED, MISSING_CONFIGURATION,
    INVALID_CONFIGURATION, UNSUPPORTED_FORMAT, ENVIRONMENT_MISMATCH,
    APPLICATION_MISMATCH, CONTRACT_MISMATCH, CATALOG_MISMATCH,
    CAPABILITY_MISMATCH, PREVIEW_REMOTE_CONFIGURATION,
}

sealed interface EnvironmentAdmission {
    /** Every field is from the finite accepted profile, never copied from rejected input. */
    data object SyntheticPreview : EnvironmentAdmission {
        val environment = ClientEnvironment.PREVIEW
        val applicationId = "ai.pickyour.android.preview"
        val applicationVersion = "0.0.1-synthetic"
        val applicationVersionCode = 1
        val configurationVersion = "pyai.android.environment.v1"
        val contractVersion = "1.0.0"
        val catalogSchemaVersion = "1.0.0"
        // These describe the configured example, not a claim that it loaded or is current.
        val configuredCatalogId = "catalog.fixture.1"
        val configuredCatalogRevision = 1
        val apiVersion: String? = null
        val apiBaseUrl: String? = null
        override fun toString() = "EnvironmentAdmission.SyntheticPreview"
    }
    data class Rejected(val reason: ConfigurationFailure) : EnvironmentAdmission
}

/**
 * Admits only the current #34/#35/#48 profile. Staging/production have no accepted
 * deployed endpoint, application identity or capability handoff, so fail closed.
 * A caller cannot self-approve one by putting plausible strings in this file.
 * The caller owns and closes the input; no storage, fixture or network is opened here.
 */
object ClientEnvironmentAdmission {
    const val MAX_CONFIGURATION_BYTES = EnvironmentConfigurationCheck.MAX_CONFIGURATION_BYTES

    fun read(
        selectedEnvironment: String?,
        applicationId: String,
        applicationVersion: String,
        applicationVersionCode: Int,
        input: InputStream?,
    ): EnvironmentAdmission {
        when (selectedEnvironment) {
            "preview" -> Unit
            "staging", "production" -> return EnvironmentAdmission.Rejected(ConfigurationFailure.REAL_ENVIRONMENT_UNCONFIGURED)
            else -> return EnvironmentAdmission.Rejected(ConfigurationFailure.UNKNOWN_ENVIRONMENT)
        }
        val failure = EnvironmentConfigurationCheck.check(PREVIEW_PROFILE, applicationId, applicationVersion,
            applicationVersionCode, input)
        return if (failure == null) EnvironmentAdmission.SyntheticPreview else EnvironmentAdmission.Rejected(failure)
    }

    private val PREVIEW_PROFILE = EnvironmentAdmission.SyntheticPreview.let {
        EnvironmentProfile(it.environment, it.applicationId, it.applicationVersion, it.applicationVersionCode,
            it.contractVersion, it.catalogSchemaVersion, it.configuredCatalogId, it.configuredCatalogRevision,
            EnvironmentProfile.LOCAL_SYNTHETIC_CAPABILITIES)
    }
}
