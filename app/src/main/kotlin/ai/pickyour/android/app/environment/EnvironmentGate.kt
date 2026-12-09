package ai.pickyour.android.app.environment

import ai.pickyour.android.app.PickYourAiApplication
import ai.pickyour.android.app.R
import ai.pickyour.core.configuration.ConfigurationFailure
import ai.pickyour.core.configuration.DiagnosticField
import ai.pickyour.core.configuration.EnvironmentDiagnostics
import ai.pickyour.core.configuration.ProductAdmission
import android.app.Activity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView

/**
 * The launch-time rejection screen (#57). MainActivity shows it instead of the navigation host
 * when the environment admission fails, before any settings, draft store or fixture is opened.
 * Every string is finite: no configuration value, path or exception text is shown.
 */
object EnvironmentGate {
    fun explanation(reason: ConfigurationFailure): Int = when (reason) {
        ConfigurationFailure.REAL_ENVIRONMENT_UNCONFIGURED -> R.string.environment_real_unconfigured
        ConfigurationFailure.UNKNOWN_ENVIRONMENT, ConfigurationFailure.ENVIRONMENT_MISMATCH -> R.string.environment_wrong_mode
        ConfigurationFailure.APPLICATION_MISMATCH -> R.string.environment_wrong_application
        ConfigurationFailure.CONTRACT_MISMATCH, ConfigurationFailure.CATALOG_MISMATCH -> R.string.environment_wrong_contract
        ConfigurationFailure.PREVIEW_REMOTE_CONFIGURATION, ConfigurationFailure.CAPABILITY_MISMATCH ->
            R.string.environment_wrong_capabilities
        ConfigurationFailure.MISSING_CONFIGURATION, ConfigurationFailure.INVALID_CONFIGURATION,
        ConfigurationFailure.UNSUPPORTED_FORMAT -> R.string.environment_invalid_configuration
    }

    fun createView(activity: Activity, parent: ViewGroup, selectedEnvironment: String?,
                   rejection: ProductAdmission.Rejected): View {
        val view = LayoutInflater.from(activity).inflate(R.layout.screen_environment_blocked, parent, false)
        view.findViewById<TextView>(R.id.environment_blocked_reason).setText(explanation(rejection.reason))
        EnvironmentDiagnosticsView.bind(view, EnvironmentDiagnostics.rejected(selectedEnvironment, rejection))
        view.findViewById<Button>(R.id.environment_blocked_close).setOnClickListener { activity.finish() }
        return view
    }
}

/** Fills `view_environment_diagnostics` with one selectable "Label: value" row per field. */
object EnvironmentDiagnosticsView {
    fun label(field: DiagnosticField): Int = when (field) {
        DiagnosticField.ENVIRONMENT -> R.string.environment_field_environment
        DiagnosticField.APPLICATION_ID -> R.string.environment_field_application_id
        DiagnosticField.APPLICATION_VERSION -> R.string.environment_field_application_version
        DiagnosticField.CONFIGURATION_VERSION -> R.string.environment_field_configuration_version
        DiagnosticField.API -> R.string.environment_field_api
        DiagnosticField.CONTRACT_VERSION -> R.string.environment_field_contract_version
        DiagnosticField.CATALOG_SCHEMA_VERSION -> R.string.environment_field_catalog_schema_version
        DiagnosticField.CONFIGURED_CATALOG -> R.string.environment_field_configured_catalog
        DiagnosticField.CAPABILITIES -> R.string.environment_field_capabilities
        DiagnosticField.FAILURE -> R.string.environment_field_failure
    }

    /** Binds the running app's admitted environment, or hides the section if there is none. */
    fun bindCurrent(root: View, activity: Activity) {
        val admitted = (activity.application as? PickYourAiApplication)?.environment as? ProductAdmission.Admitted
        root.findViewById<View>(R.id.environment_diagnostics).visibility = if (admitted == null) View.GONE else View.VISIBLE
        if (admitted != null) bind(root, admitted.diagnostics)
    }

    fun bind(root: View, fields: List<Pair<DiagnosticField, String>>) {
        val rows = root.findViewById<LinearLayout>(R.id.environment_diagnostics_rows)
        rows.removeAllViews()
        val context = root.context
        for ((field, value) in fields) {
            rows.addView(TextView(context).apply {
                setTextAppearance(R.style.TextAppearance_PickYourAI_Body)
                text = context.getString(R.string.environment_diagnostic_row, context.getString(label(field)), value)
                setTextIsSelectable(true)
                tag = field.key
            })
        }
    }
}
