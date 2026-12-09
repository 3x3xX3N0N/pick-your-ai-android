package ai.pickyour.android.app.prototype

import ai.pickyour.android.app.R
import ai.pickyour.core.contracts.FrozenCatalogBillingClass
import ai.pickyour.core.contracts.FrozenCatalogKind
import ai.pickyour.core.contracts.FrozenCostCoverage
import ai.pickyour.core.contracts.FrozenFindingOutcome
import ai.pickyour.core.contracts.FrozenFindingSeverity
import ai.pickyour.core.evidence.FrozenVerificationStatus
import ai.pickyour.core.prototype.PrototypeBuildState
import ai.pickyour.core.prototype.PrototypeItem
import ai.pickyour.core.prototype.PrototypeJourney
import ai.pickyour.core.prototype.PrototypePrice
import ai.pickyour.core.prototype.PrototypeScenario
import ai.pickyour.core.prototype.PrototypeScreen
import android.content.Context
import android.os.Build
import android.util.TypedValue
import android.view.ViewGroup
import android.widget.Button
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.TextView
import java.math.BigDecimal
import java.math.RoundingMode

/** Builds one prototype page into [parent] with the shared type scale and theme tokens. */
internal class Page(val context: Context, private val parent: LinearLayout) {
    fun str(id: Int, vararg args: Any): String = context.getString(id, *args)

    fun title(text: CharSequence) = add(text, R.style.TextAppearance_PickYourAI_TitleSmall, heading = true)
    fun heading(text: CharSequence) = add(text, R.style.TextAppearance_PickYourAI_Label, heading = true, top = R.dimen.pya_space_l)
    fun body(text: CharSequence) = add(text, R.style.TextAppearance_PickYourAI_Body)
    fun muted(text: CharSequence) = add(text, R.style.TextAppearance_PickYourAI_Muted)
    fun caption(text: CharSequence) = add(text, R.style.TextAppearance_PickYourAI_Caption)

    /** Status is a symbol and a word plus color, never color alone. */
    fun status(text: CharSequence, colorAttr: Int): TextView =
        add(text, R.style.TextAppearance_PickYourAI_Label).apply { setTextColor(context.themeColor(colorAttr)) }

    fun button(label: CharSequence, enabled: Boolean = true, onClick: () -> Unit): Button =
        Button(context, null, 0, R.style.Widget_PickYourAI_NavRow).apply {
            text = label
            isEnabled = enabled
            setOnClickListener { onClick() }
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }.also(parent::addView)

    fun check(label: CharSequence, checked: Boolean, enabled: Boolean, onChange: () -> Unit): CheckBox =
        CheckBox(context).apply {
            text = label
            isChecked = checked
            isEnabled = enabled
            minHeight = context.resources.getDimensionPixelSize(R.dimen.pya_touch_min)
            setTextAppearance(R.style.TextAppearance_PickYourAI_Body)
            setOnClickListener { onChange() }
        }.also(parent::addView)

    /** A labelled group (a catalog row, a finding); its first line separates it from the last. */
    fun group(build: Page.() -> Unit) {
        val box = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            val pad = resources.getDimensionPixelSize(R.dimen.pya_space_m)
            setPadding(pad, pad, pad, pad)
            setBackgroundColor(context.themeColor(R.attr.pyaSurface))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                .apply { topMargin = resources.getDimensionPixelSize(R.dimen.pya_space_s) }
        }
        parent.addView(box)
        Page(context, box).build()
    }

    private fun add(text: CharSequence, style: Int, heading: Boolean = false, top: Int = 0): TextView =
        TextView(context).apply {
            this.text = text
            setTextAppearance(style)
            if (heading && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) isAccessibilityHeading = true
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                .apply { if (top != 0) topMargin = resources.getDimensionPixelSize(top) }
        }.also(parent::addView)
}

internal fun Context.themeColor(attr: Int): Int =
    TypedValue().also { theme.resolveAttribute(attr, it, true) }.data

/** Copy for the frozen vocabulary and prototype enums. Labels are original Android copy. */
internal object Words {
    fun kind(context: Context, kind: FrozenCatalogKind): String = when (kind) {
        FrozenCatalogKind.WORKLOAD -> context.getString(R.string.prototype_kind_workload)
        FrozenCatalogKind.DEPLOYMENT_MODE -> context.getString(R.string.prototype_kind_deployment_mode)
        FrozenCatalogKind.MODEL -> context.getString(R.string.prototype_kind_model)
        FrozenCatalogKind.ACCELERATOR -> context.getString(R.string.prototype_kind_accelerator)
        FrozenCatalogKind.INFERENCE_ENGINE -> context.getString(R.string.prototype_kind_inference_engine)
        FrozenCatalogKind.STORAGE -> context.getString(R.string.prototype_kind_storage)
        else -> kind.encoded
    }

    fun outcome(outcome: FrozenFindingOutcome?): Int = when (outcome) {
        FrozenFindingOutcome.PASS -> R.string.prototype_outcome_pass
        FrozenFindingOutcome.FAIL -> R.string.prototype_outcome_fail
        FrozenFindingOutcome.UNKNOWN -> R.string.prototype_outcome_unknown
        FrozenFindingOutcome.SKIPPED -> R.string.prototype_outcome_skipped
        null -> R.string.prototype_outcome_not_checked
    }

    fun outcomeColor(outcome: FrozenFindingOutcome?): Int = when (outcome) {
        FrozenFindingOutcome.PASS -> R.attr.pyaPassText
        FrozenFindingOutcome.FAIL -> R.attr.pyaFailText
        FrozenFindingOutcome.UNKNOWN -> R.attr.pyaUnknownText
        else -> R.attr.pyaMuted
    }

    fun severity(severity: FrozenFindingSeverity): Int = when (severity) {
        FrozenFindingSeverity.ERROR -> R.string.prototype_severity_error
        FrozenFindingSeverity.WARNING -> R.string.prototype_severity_warning
        FrozenFindingSeverity.INFO -> R.string.prototype_severity_info
    }

    fun state(state: PrototypeBuildState): Int = when (state) {
        PrototypeBuildState.EMPTY -> R.string.prototype_state_empty
        PrototypeBuildState.INCOMPATIBLE -> R.string.prototype_state_incompatible
        PrototypeBuildState.INCOMPLETE -> R.string.prototype_state_incomplete
        PrototypeBuildState.UNKNOWN -> R.string.prototype_state_unknown
        PrototypeBuildState.CHECKS_PASSED -> R.string.prototype_state_passed
    }

    fun stateExplanation(state: PrototypeBuildState): Int = when (state) {
        PrototypeBuildState.EMPTY -> R.string.prototype_state_empty_why
        PrototypeBuildState.INCOMPATIBLE -> R.string.prototype_state_incompatible_why
        PrototypeBuildState.INCOMPLETE -> R.string.prototype_state_incomplete_why
        PrototypeBuildState.UNKNOWN -> R.string.prototype_state_unknown_why
        PrototypeBuildState.CHECKS_PASSED -> R.string.prototype_state_passed_why
    }

    fun stateColor(state: PrototypeBuildState): Int = when (state) {
        PrototypeBuildState.INCOMPATIBLE -> R.attr.pyaFailText
        PrototypeBuildState.INCOMPLETE, PrototypeBuildState.UNKNOWN -> R.attr.pyaUnknownText
        PrototypeBuildState.CHECKS_PASSED -> R.attr.pyaPassText
        PrototypeBuildState.EMPTY -> R.attr.pyaMuted
    }

    fun coverage(coverage: FrozenCostCoverage): Int = when (coverage) {
        FrozenCostCoverage.COMPLETE -> R.string.prototype_coverage_complete
        FrozenCostCoverage.PARTIAL -> R.string.prototype_coverage_partial
        FrozenCostCoverage.UNKNOWN -> R.string.prototype_coverage_unknown
    }

    fun money(amount: BigDecimal): String = "$" + amount.setScale(2, RoundingMode.HALF_UP).toPlainString()

    /** Unknown prices always read "Unknown - not measured yet", never a number. */
    fun price(context: Context, price: PrototypePrice): String = when {
        price.billing == FrozenCatalogBillingClass.FREE -> context.getString(R.string.prototype_price_free)
        price.billing == FrozenCatalogBillingClass.INCLUDED -> context.getString(R.string.prototype_price_included)
        price.monthlyUsd != null -> context.getString(R.string.prototype_price_monthly, money(price.monthlyUsd!!))
        else -> context.getString(R.string.unknown_not_measured)
    }

    fun priceReason(price: PrototypePrice): Int = when {
        price.billing == FrozenCatalogBillingClass.FREE -> R.string.prototype_price_reason_free
        price.billing == FrozenCatalogBillingClass.INCLUDED -> R.string.prototype_price_reason_included
        price.monthlyUsd != null -> R.string.prototype_price_reason_metered
        price.billing == FrozenCatalogBillingClass.METERED -> R.string.prototype_price_reason_metered_unmeasured
        else -> R.string.prototype_price_reason_unknown
    }

    fun journey(journey: PrototypeJourney): Int = when (journey) {
        PrototypeJourney.START_BUILD -> R.string.prototype_journey_start
        PrototypeJourney.COMPARE_AND_CHOOSE -> R.string.prototype_journey_compare
        PrototypeJourney.RESOLVE_CONFLICT -> R.string.prototype_journey_conflict
        PrototypeJourney.UNDERSTAND_UNKNOWN -> R.string.prototype_journey_unknown
        PrototypeJourney.REVIEW_COST -> R.string.prototype_journey_cost
        PrototypeJourney.SAVE_AND_REOPEN -> R.string.prototype_journey_saved
    }

    fun scenario(scenario: PrototypeScenario): Int = when (scenario) {
        PrototypeScenario.EMPTY -> R.string.prototype_scenario_empty
        PrototypeScenario.INCOMPLETE -> R.string.prototype_scenario_incomplete
        PrototypeScenario.INCOMPATIBLE -> R.string.prototype_scenario_incompatible
        PrototypeScenario.UNKNOWN -> R.string.prototype_scenario_unknown
        PrototypeScenario.PARTIAL_PRICE -> R.string.prototype_scenario_partial_price
    }

    fun screen(screen: PrototypeScreen): Int = when (screen) {
        PrototypeScreen.SCREEN_MAP -> R.string.prototype_screen_map
        PrototypeScreen.PART_LIST -> R.string.prototype_screen_parts
        PrototypeScreen.CATALOG -> R.string.prototype_screen_catalog
        PrototypeScreen.DETAIL -> R.string.prototype_screen_detail
        PrototypeScreen.COMPARE -> R.string.prototype_screen_compare
        PrototypeScreen.SUMMARY -> R.string.prototype_screen_summary
        PrototypeScreen.REASON -> R.string.prototype_screen_reason
        PrototypeScreen.SAVED_BUILDS -> R.string.prototype_screen_saved
    }

    fun verification(status: FrozenVerificationStatus): Int = when (status) {
        FrozenVerificationStatus.VERIFIED -> R.string.prototype_verification_verified
        FrozenVerificationStatus.USER_SUPPLIED -> R.string.prototype_verification_user_supplied
        FrozenVerificationStatus.ESTIMATED -> R.string.prototype_verification_estimated
        FrozenVerificationStatus.UNVERIFIED -> R.string.prototype_verification_unverified
    }

    fun itemName(item: PrototypeItem?, context: Context): String =
        item?.name ?: context.getString(R.string.prototype_item_missing)
}
