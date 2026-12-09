package ai.pickyour.core.configuration

import java.io.InputStream

sealed interface ProductAdmission {
    /** Values come from the compiled-in [profile] and the actual build, never from the input. */
    data class Admitted(
        val profile: EnvironmentProfile,
        val applicationVersion: String,
        val applicationVersionCode: Int,
    ) : ProductAdmission {
        val diagnostics: List<Pair<DiagnosticField, String>> get() = EnvironmentDiagnostics.admitted(this)
    }

    data class Rejected(val reason: ConfigurationFailure) : ProductAdmission
}

/**
 * Environment admission for the product application `:app` (Android #57). The selected
 * environment comes from the build; the packaged configuration must match the compiled-in
 * profile for it and the actual application identity before any storage is opened.
 *
 * Only `preview` has a profile: local drafts and synthetic catalog, no API endpoint.
 * `staging` and `production` have no accepted endpoint, identity or capability handoff
 * (#35/#48), so they reject and never fall back to the preview profile or fixtures.
 */
object ProductEnvironmentAdmission {
    const val APPLICATION_ID = "ai.pickyour.android"

    val PREVIEW = EnvironmentProfile(
        environment = ClientEnvironment.PREVIEW,
        applicationId = APPLICATION_ID,
        applicationVersion = null,
        applicationVersionCode = null,
        contractVersion = "1.0.0",
        catalogSchemaVersion = "1.0.0",
        configuredCatalogId = "catalog.fixture.1",
        configuredCatalogRevision = 1,
        capabilities = EnvironmentProfile.LOCAL_SYNTHETIC_CAPABILITIES,
    )

    /** The accepted profile for an environment, or null while its handoff is missing. */
    fun profile(environment: ClientEnvironment): EnvironmentProfile? = when (environment) {
        ClientEnvironment.PREVIEW -> PREVIEW
        ClientEnvironment.STAGING, ClientEnvironment.PRODUCTION -> null
    }

    /** Exact lowercase names only; anything else is unknown, never a default. */
    fun parse(selectedEnvironment: String?): ClientEnvironment? =
        ClientEnvironment.entries.firstOrNull { it.name.lowercase() == selectedEnvironment }

    /** Why [selectedEnvironment] cannot be admitted whatever is packaged, or null if it has a profile. */
    fun selectionFailure(selectedEnvironment: String?): ConfigurationFailure? {
        val environment = parse(selectedEnvironment) ?: return ConfigurationFailure.UNKNOWN_ENVIRONMENT
        return if (profile(environment) == null) ConfigurationFailure.REAL_ENVIRONMENT_UNCONFIGURED else null
    }

    /** Does not read [input] unless the selected environment has a profile. The caller closes it. */
    fun read(
        selectedEnvironment: String?,
        applicationId: String,
        applicationVersion: String,
        applicationVersionCode: Int,
        input: InputStream?,
    ): ProductAdmission {
        selectionFailure(selectedEnvironment)?.let { return ProductAdmission.Rejected(it) }
        val profile = profile(parse(selectedEnvironment)!!)!!
        val failure = EnvironmentConfigurationCheck.check(profile, applicationId, applicationVersion,
            applicationVersionCode, input)
        return if (failure != null) ProductAdmission.Rejected(failure)
        else ProductAdmission.Admitted(profile, applicationVersion, applicationVersionCode)
    }
}

/** Fields shown in diagnostics. Every value is finite or from a compiled-in profile; none is a secret. */
enum class DiagnosticField(val key: String) {
    ENVIRONMENT("environment"),
    APPLICATION_ID("application_id"),
    APPLICATION_VERSION("application_version"),
    CONFIGURATION_VERSION("configuration_version"),
    API("api"),
    CONTRACT_VERSION("contract_version"),
    CATALOG_SCHEMA_VERSION("catalog_schema_version"),
    CONFIGURED_CATALOG("configured_catalog"),
    CAPABILITIES("capabilities"),
    FAILURE("failure"),
}

object EnvironmentDiagnostics {
    /** Shown instead of an API version/URL while the profile is local-only. */
    const val NO_API = "none (local only)"

    fun admitted(admission: ProductAdmission.Admitted): List<Pair<DiagnosticField, String>> {
        val p = admission.profile
        return listOf(
            DiagnosticField.ENVIRONMENT to p.environment.name.lowercase(),
            DiagnosticField.APPLICATION_ID to p.applicationId,
            DiagnosticField.APPLICATION_VERSION to "${admission.applicationVersion} (${admission.applicationVersionCode})",
            DiagnosticField.CONFIGURATION_VERSION to p.configurationVersion,
            DiagnosticField.API to (p.apiVersion?.let { "$it ${p.apiBaseUrl}" } ?: NO_API),
            DiagnosticField.CONTRACT_VERSION to p.contractVersion,
            DiagnosticField.CATALOG_SCHEMA_VERSION to p.catalogSchemaVersion,
            // Configured, not proof the catalog loaded or is current.
            DiagnosticField.CONFIGURED_CATALOG to "${p.configuredCatalogId} rev ${p.configuredCatalogRevision}",
            DiagnosticField.CAPABILITIES to p.capabilities.sorted().joinToString(", "),
        )
    }

    /** The selected environment is echoed only when it is one of the three known names. */
    fun rejected(selectedEnvironment: String?, rejection: ProductAdmission.Rejected): List<Pair<DiagnosticField, String>> =
        listOf(
            DiagnosticField.ENVIRONMENT to
                (ProductEnvironmentAdmission.parse(selectedEnvironment)?.name?.lowercase() ?: "unrecognized"),
            DiagnosticField.FAILURE to rejection.reason.name.lowercase(),
        )

    /** Plain `key: value` lines for a support copy; same finite values as the screen. */
    fun text(fields: List<Pair<DiagnosticField, String>>): String =
        fields.joinToString("\n") { (field, value) -> "${field.key}: $value" }
}
