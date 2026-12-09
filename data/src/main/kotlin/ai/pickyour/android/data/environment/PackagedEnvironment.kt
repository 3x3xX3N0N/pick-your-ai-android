package ai.pickyour.android.data.environment

import ai.pickyour.core.configuration.ConfigurationFailure
import ai.pickyour.core.configuration.ProductAdmission
import ai.pickyour.core.configuration.ProductEnvironmentAdmission
import android.content.Context
import java.io.InputStream

/** The build facts :app passes in from its BuildConfig. None of them is a secret. */
data class BuildIdentity(
    val selectedEnvironment: String?,
    val versionName: String,
    val versionCode: Int,
)

/**
 * Reads the packaged, non-secret environment profile (`assets/client-environment.json`) and
 * admits it through :core before any storage is opened (#57). Uses the actual installed
 * package name, so a configuration copied into another application is rejected.
 * Reads nothing else: no preferences, files, fixtures or network.
 */
object PackagedEnvironment {
    const val ASSET = "client-environment.json"

    fun read(
        context: Context,
        build: BuildIdentity,
        open: () -> InputStream? = { context.assets.open(ASSET) },
    ): ProductAdmission {
        // Selection is decided before any input is opened, so real modes never touch assets.
        ProductEnvironmentAdmission.selectionFailure(build.selectedEnvironment)
            ?.let { return ProductAdmission.Rejected(it) }
        return try {
            (open() ?: return ProductAdmission.Rejected(ConfigurationFailure.MISSING_CONFIGURATION)).use { input ->
                ProductEnvironmentAdmission.read(build.selectedEnvironment, context.packageName,
                    build.versionName, build.versionCode, input)
            }
        } catch (_: Exception) {
            // Never retain the provider message, asset path or configuration values.
            ProductAdmission.Rejected(ConfigurationFailure.MISSING_CONFIGURATION)
        }
    }
}
