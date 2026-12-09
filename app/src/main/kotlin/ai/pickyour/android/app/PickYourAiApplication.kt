package ai.pickyour.android.app

import ai.pickyour.android.data.AndroidDataGraph
import ai.pickyour.android.data.DataGraph
import android.app.Application

/** Owns the process-wide [DataGraph]. Tests may assign [data] before launching an activity. */
class PickYourAiApplication : Application() {
    private var graph: DataGraph? = null

    var data: DataGraph
        get() = graph ?: AndroidDataGraph(this).also { graph = it }
        set(value) { graph = value }
}
