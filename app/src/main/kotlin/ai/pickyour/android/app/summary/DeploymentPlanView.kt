package ai.pickyour.android.app.summary

import ai.pickyour.android.app.R
import ai.pickyour.core.planning.DeploymentPlan
import ai.pickyour.core.planning.DeploymentPlanExport
import ai.pickyour.core.planning.DeploymentPlanGuidance
import ai.pickyour.core.planning.PlanEdition
import ai.pickyour.core.planning.PlanRedaction
import ai.pickyour.core.planning.PlanValue
import android.content.Context
import android.os.Build
import android.util.AttributeSet
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView

/**
 * Native rendering of a core [DeploymentPlan] (Android #52) for the build summary (#113) to embed.
 * It shows planning only: it performs no deployment, monitoring or credential action. Sharing hands
 * the redacted text export to [onShare]; the host decides how (for example a user-chosen share sheet).
 */
class DeploymentPlanView @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) :
    LinearLayout(context, attrs) {
    /** Receives the redacted text export when the user taps share. Without it, share does nothing. */
    var onShare: ((String) -> Unit)? = null
    var plan: DeploymentPlan? = null
        private set
    private val share: Button

    init {
        id = R.id.summary_plan
        orientation = VERTICAL
        share = Button(context, null, 0, R.style.Widget_PickYourAI_NavRow).apply {
            id = R.id.summary_plan_share
            setText(R.string.summary_plan_share)
            isEnabled = false
            setOnClickListener { plan?.let { value -> onShare?.invoke(DeploymentPlanExport.text(value)) } }
        }
    }

    fun show(value: DeploymentPlan) {
        plan = value
        removeAllViews()
        heading(R.string.summary_plan_heading, R.style.TextAppearance_PickYourAI_Title)
        body(value.statement, R.style.TextAppearance_PickYourAI_Muted)
        body(context.getString(R.string.summary_plan_edition, PlanEdition.GUIDE, PlanEdition.CONTRACT),
            R.style.TextAppearance_PickYourAI_Caption)
        body(context.getString(R.string.summary_plan_mode, DeploymentPlanGuidance.label(value.mode), value.guidance.meaning))

        section(R.string.summary_plan_findings, value.findings.map {
            context.getString(R.string.summary_plan_finding, it.ruleId, it.outcome, it.severity, it.message)
        }, context.getString(R.string.summary_plan_no_findings))
        section(R.string.summary_plan_cost, listOf(value.costCoverageText), "")
        section(R.string.summary_plan_prerequisites, value.prerequisites)
        section(R.string.summary_plan_monitoring, value.monitoring)
        section(R.string.summary_plan_monitoring_limits, value.monitoringLimitations)
        section(R.string.summary_plan_unresolved, value.unresolvedDecisions)
        section(R.string.summary_plan_credentials, value.credentialsToObtain)
        section(R.string.summary_plan_operations, value.operations.map {
            context.getString(R.string.summary_plan_operation, it.label)
        })
        section(R.string.summary_plan_configuration, value.configuration.flatMap { selection ->
            listOf(context.getString(R.string.summary_plan_selection, selection.kind, selection.catalogItemId,
                selection.catalogItemVersion, selection.role, context.getString(
                    if (selection.enabled) R.string.summary_plan_enabled else R.string.summary_plan_disabled))) +
                selection.settings.map { (key, setting) -> when (setting) {
                    is PlanValue.Exported -> context.getString(R.string.summary_plan_setting, key, setting.json)
                    is PlanValue.Withheld -> context.getString(R.string.summary_plan_withheld, key, setting.reason)
                } }
        }, context.getString(R.string.summary_plan_no_configuration))
        section(R.string.summary_plan_limitations, value.limitations)
        share.isEnabled = true
        addView(share, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
    }

    private fun section(title: Int, lines: List<String>, empty: String = context.getString(R.string.summary_plan_none)) {
        heading(title, R.style.TextAppearance_PickYourAI_TitleSmall)
        (lines.ifEmpty { listOf(empty) }).forEach { body(context.getString(R.string.summary_plan_bullet, PlanRedaction.text(it))) }
    }

    private fun heading(text: Int, style: Int) = addView(TextView(context).apply {
        setText(text)
        setTextAppearance(style)
        if (Build.VERSION.SDK_INT >= 28) isAccessibilityHeading = true
        setPadding(0, resources.getDimensionPixelSize(R.dimen.pya_space_m), 0, 0)
    }, LayoutParams(LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

    private fun body(text: String, style: Int = R.style.TextAppearance_PickYourAI_Body) = addView(TextView(context).apply {
        this.text = text
        setTextAppearance(style)
    }, LayoutParams(LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
}
