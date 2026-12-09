package ai.pickyour.android.app

import ai.pickyour.android.data.AndroidDataGraph
import ai.pickyour.android.data.DataGraph
import ai.pickyour.android.data.environment.BuildIdentity
import ai.pickyour.android.data.environment.PackagedEnvironment
import ai.pickyour.core.configuration.ProductAdmission
import android.app.Application

/**
 * Owns the process-wide environment admission and [DataGraph]. Tests may assign [buildIdentity],
 * [environment] and [data] before launching an activity. The admission is read once per process
 * from the packaged profile; a corrected build is re-evaluated on its next launch.
 */
class PickYourAiApplication : Application() {
    private var graph: DataGraph? = null
    private var admission: ProductAdmission? = null

    /** Build facts admitted against the packaged profile. Nothing here is a secret. */
    var buildIdentity = BuildIdentity(BuildConfig.PYAI_ENVIRONMENT, BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE)

    var environment: ProductAdmission
        get() = admission ?: PackagedEnvironment.read(this, buildIdentity).also { admission = it }
        set(value) { admission = value }

    /** Only reached after [environment] admitted the build: MainActivity checks first. */
    var data: DataGraph
        get() = graph ?: AndroidDataGraph(this).also { graph = it }
        set(value) { graph = value }
}
