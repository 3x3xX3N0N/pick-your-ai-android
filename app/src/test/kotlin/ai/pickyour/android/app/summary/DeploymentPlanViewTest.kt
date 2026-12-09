package ai.pickyour.android.app.summary

import ai.pickyour.android.app.R
import ai.pickyour.core.contracts.FrozenCostCoverage
import ai.pickyour.core.drafts.DraftContent
import ai.pickyour.core.drafts.DraftSelections
import ai.pickyour.core.drafts.LocalSelection
import ai.pickyour.core.invalidation.DeploymentMode
import ai.pickyour.core.planning.DeploymentPlan
import ai.pickyour.core.planning.DeploymentPlanExport
import ai.pickyour.core.planning.DeploymentPlanGuidance
import ai.pickyour.core.planning.DeploymentPlanInput
import ai.pickyour.core.planning.DeploymentPlanner
import ai.pickyour.core.planning.PlanFinding
import android.view.ContextThemeWrapper
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.TextView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
@LooperMode(LooperMode.Mode.PAUSED)
class DeploymentPlanViewTest {
    private val context = ContextThemeWrapper(RuntimeEnvironment.getApplication(), R.style.Theme_PickYourAI)
    private val shared = mutableListOf<String>()
    private val privateText = listOf("PRIVATE-OBJECTIVE", "PRIVATE-CONTEXT", "PRIVATE-NOTE", "CHG-SYNTHETIC-42", "secret://")

    private fun selection(kind: String, settings: String, extra: String = "") = LocalSelection.fromJson(
        ("""{"id":"sel_$kind","kind":"$kind","catalog_item_id":"synthetic.$kind.1","catalog_item_version":"1",""" +
            """"role":"primary","enabled":true,"settings":$settings$extra}""").toByteArray())

    private fun plan(mode: DeploymentMode?, coverage: FrozenCostCoverage? = FrozenCostCoverage.PARTIAL): DeploymentPlan {
        val content = DraftContent("PRIVATE-OBJECTIVE", "PRIVATE-CONTEXT", components = DraftSelections(listOf(
            selection("deployment_target", """{"environment":"staging","region":"synthetic-region-1",""" +
                """"approval_ticket":"CHG-SYNTHETIC-42"}""", ""","notes":"PRIVATE-NOTE""""),
            selection("monitoring_stack", """{"sample_rate":0.5,"credential_ref":"secret://synthetic/ref-1"}"""),
        )))
        return DeploymentPlanner.plan(DeploymentPlanInput(content, mode,
            listOf(PlanFinding("rule.synthetic.unknown", "unknown", "warning", "Synthetic unmeasured check")),
            coverage, listOf("Synthetic catalog only.")))
    }

    private fun view() = DeploymentPlanView(context).apply { onShare = { shared += it } }
    private fun View.descendants(): List<View> =
        if (this is ViewGroup) listOf(this) + (0 until childCount).flatMap { getChildAt(it).descendants() } else listOf(this)
    private fun DeploymentPlanView.texts() = descendants().filterIsInstance<TextView>().filter { it !is Button }
    private fun DeploymentPlanView.strings() = texts().map { it.text.toString() }

    @Test fun everyModeShowsPrerequisitesMonitoringLimitsAndPlanningOnlyStatement() {
        for (mode in DeploymentMode.entries + listOf(null)) {
            val plan = plan(mode)
            val view = view().apply { show(plan) }
            val text = view.strings()
            assertTrue(text.contains(DeploymentPlan.STATEMENT))
            assertTrue(text.contains(context.getString(R.string.summary_plan_mode,
                DeploymentPlanGuidance.label(mode), plan.guidance.meaning)))
            listOf(R.string.summary_plan_prerequisites, R.string.summary_plan_monitoring_limits,
                R.string.summary_plan_unresolved, R.string.summary_plan_credentials, R.string.summary_plan_operations,
                R.string.summary_plan_findings, R.string.summary_plan_cost, R.string.summary_plan_limitations)
                .forEach { assertTrue(text.contains(context.getString(it))) }
            (plan.prerequisites + plan.monitoringLimitations).forEach { assertTrue(text.contains("• $it")) }
            plan.operations.forEach {
                assertTrue(text.contains("• " + context.getString(R.string.summary_plan_operation, it.label)))
            }
            privateText.forEach { secret -> assertFalse(text.any { it.contains(secret) }) }
        }
    }

    @Test fun readinessCostCoverageAndWithheldFieldsAreVisible() {
        val view = view().apply { show(plan(DeploymentMode.API, coverage = null)) }
        val text = view.strings()
        assertTrue(text.contains("• rule.synthetic.unknown · unknown · warning: Synthetic unmeasured check"))
        assertTrue(text.contains("• " + context.getString(R.string.unknown_not_measured)))
        assertTrue(text.contains("• region = \"synthetic-region-1\""))
        assertTrue(text.any { it.startsWith("• approval_ticket: Private approval reference - withheld") })
        assertTrue(text.any { it.startsWith("• credential_ref: Credential reference recorded - withheld") })
        assertTrue(text.contains("• Synthetic catalog only."))
    }

    @Test fun headingsAreAccessibilityHeadingsAndShareIsALabelledTouchTarget() {
        val view = view().apply { show(plan(DeploymentMode.SELF_HOSTED)) }
        val headings = view.texts().filter { it.isAccessibilityHeading }.map { it.text.toString() }
        assertEquals(context.getString(R.string.summary_plan_heading), headings.first())
        assertTrue(headings.contains(context.getString(R.string.summary_plan_monitoring_limits)))
        val share = view.findViewById<Button>(R.id.summary_plan_share)
        assertEquals(context.getString(R.string.summary_plan_share), share.text.toString())
        assertTrue(share.minHeight >= context.resources.getDimensionPixelSize(R.dimen.pya_touch_min))
    }

    @Test fun shareHandsOverOnlyTheRedactedTextExport() {
        val view = view()
        assertNull(view.plan)
        assertNull(view.findViewById<Button>(R.id.summary_plan_share))
        val plan = plan(DeploymentMode.HYBRID)
        view.show(plan)
        view.findViewById<Button>(R.id.summary_plan_share).performClick()
        assertEquals(listOf(DeploymentPlanExport.text(plan)), shared)
        privateText.forEach { assertFalse(shared.single().contains(it)) }
        assertTrue(shared.single().contains("Cost coverage: Partial"))
        assertTrue(shared.single().contains("rule.synthetic.unknown [unknown, warning]"))
        view.onShare = null
        view.findViewById<Button>(R.id.summary_plan_share).performClick()
        assertEquals(1, shared.size)
    }

    @Test fun showingANewPlanReplacesThePreviousOneWithoutDuplicates() {
        val view = view()
        view.show(plan(DeploymentMode.API))
        view.show(plan(DeploymentMode.MANAGED))
        val text = view.strings()
        assertEquals(1, text.count { it == context.getString(R.string.summary_plan_heading) })
        assertTrue(text.contains(context.getString(R.string.summary_plan_mode, "managed",
            DeploymentPlanGuidance.forMode(DeploymentMode.MANAGED).meaning)))
        assertEquals(1, view.descendants().count { it.id == R.id.summary_plan_share })
    }
}
