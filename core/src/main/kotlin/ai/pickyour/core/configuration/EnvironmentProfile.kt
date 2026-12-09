package ai.pickyour.core.configuration

import ai.pickyour.core.importing.BoundedJsonReader
import ai.pickyour.core.importing.JsonInputLimits
import ai.pickyour.core.importing.JsonInputResult
import java.io.InputStream

/**
 * One accepted environment profile, compiled into :core. Only :core can construct one, so a
 * packaged file or Gradle property cannot self-approve an endpoint or identity (#57).
 * No remote endpoint/identity handoff is accepted yet (#35), so every profile is local:
 * [apiBaseUrl] and [apiVersion] are always null.
 *
 * [applicationVersion]/[applicationVersionCode] null means "the actual build's version":
 * the packaged configuration must name exactly that version, but a version bump does not
 * need a :core change.
 */
class EnvironmentProfile internal constructor(
    val environment: ClientEnvironment,
    val applicationId: String,
    val applicationVersion: String?,
    val applicationVersionCode: Int?,
    val contractVersion: String,
    val catalogSchemaVersion: String,
    val configuredCatalogId: String,
    val configuredCatalogRevision: Int,
    val capabilities: Set<String>,
) {
    val configurationVersion: String = CONFIGURATION_VERSION
    val apiBaseUrl: String? = null
    val apiVersion: String? = null

    override fun toString() = "EnvironmentProfile(${environment.name}, $applicationId)"

    companion object {
        const val CONFIGURATION_VERSION = "pyai.android.environment.v1"
        val LOCAL_SYNTHETIC_CAPABILITIES = setOf("local_drafts", "synthetic_catalog")
    }
}

/** The closed `pyai.android.environment.v1` check shared by the preview and product admissions. */
internal object EnvironmentConfigurationCheck {
    const val MAX_CONFIGURATION_BYTES = 4096
    private val fields = setOf(
        "configuration_version", "environment", "application_id", "application_version",
        "application_version_code", "api_base_url", "api_version", "contract_version",
        "catalog_schema_version", "catalog_id", "catalog_revision", "capabilities",
    )

    /** Null when [input] matches [profile] and the actual build identity; otherwise the first failure. */
    fun check(
        profile: EnvironmentProfile,
        applicationId: String,
        applicationVersion: String,
        applicationVersionCode: Int,
        input: InputStream?,
    ): ConfigurationFailure? {
        if (input == null) return ConfigurationFailure.MISSING_CONFIGURATION
        val parsed = BoundedJsonReader(JsonInputLimits(
            maxBytes = MAX_CONFIGURATION_BYTES, maxDepth = 2, maxTokens = 64,
            maxStringLength = 128, maxNameLength = 40, maxNumberLength = 10,
        )).read(input) as? JsonInputResult.Parsed ?: return ConfigurationFailure.INVALID_CONFIGURATION
        val root = parsed.value
        if (root.fieldNames().asSequence().toSet() != fields) return ConfigurationFailure.INVALID_CONFIGURATION
        fun text(name: String, expected: String) = root[name].isTextual && root[name].textValue() == expected
        fun integer(name: String, expected: Int) =
            root[name].isIntegralNumber && root[name].bigIntegerValue() == expected.toBigInteger()
        if (!text("configuration_version", profile.configurationVersion)) return ConfigurationFailure.UNSUPPORTED_FORMAT
        if (!text("environment", profile.environment.name.lowercase())) return ConfigurationFailure.ENVIRONMENT_MISMATCH
        val version = profile.applicationVersion ?: applicationVersion
        val code = profile.applicationVersionCode ?: applicationVersionCode
        if (applicationId != profile.applicationId || applicationVersion != version || applicationVersionCode != code ||
            applicationVersion.isBlank() || applicationVersionCode <= 0 ||
            !text("application_id", profile.applicationId) || !text("application_version", version) ||
            !integer("application_version_code", code))
            return ConfigurationFailure.APPLICATION_MISMATCH
        if (!text("contract_version", profile.contractVersion)) return ConfigurationFailure.CONTRACT_MISMATCH
        if (!text("catalog_schema_version", profile.catalogSchemaVersion) ||
            !text("catalog_id", profile.configuredCatalogId) || !integer("catalog_revision", profile.configuredCatalogRevision))
            return ConfigurationFailure.CATALOG_MISMATCH
        if (!root["api_base_url"].isNull || !root["api_version"].isNull)
            return ConfigurationFailure.PREVIEW_REMOTE_CONFIGURATION
        val capabilities = root["capabilities"]
        if (!capabilities.isArray || capabilities.size() != profile.capabilities.size || capabilities.any { !it.isTextual } ||
            capabilities.map { it.textValue() }.toSet() != profile.capabilities)
            return ConfigurationFailure.CAPABILITY_MISMATCH
        return null
    }
}
