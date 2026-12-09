package ai.pickyour.android.app.prototype

import ai.pickyour.android.app.R
import ai.pickyour.core.contracts.FrozenFindingOutcome
import ai.pickyour.core.prototype.PrototypeCatalog
import ai.pickyour.core.prototype.PrototypeScreen as Step
import ai.pickyour.core.prototype.PrototypeSummary

/**
 * Reason drilldowns: why the build has its status, why a check has its outcome, and why a
 * price or total is what it is. Each offers the next useful action without leaving the build.
 */
internal object PrototypeReasonPages {
    fun reason(page: Page, actions: PrototypeActions, summary: PrototypeSummary) {
        val subject = actions.route.arg
        when {
            subject == PrototypeRoute.REASON_STATE -> state(page, actions, summary)
            subject == PrototypeRoute.REASON_COST -> cost(page, actions, summary)
            subject.startsWith(PrototypeRoute.FINDING_PREFIX) ->
                finding(page, actions, summary, subject.removePrefix(PrototypeRoute.FINDING_PREFIX))
            subject.startsWith(PrototypeRoute.PRICE_PREFIX) -> price(page, actions, subject.removePrefix(PrototypeRoute.PRICE_PREFIX))
            else -> PrototypeItemPages.missing(page)
        }
    }

    private fun state(page: Page, actions: PrototypeActions, summary: PrototypeSummary): Unit = with(page) {
        title(str(R.string.prototype_reason_state_title))
        status(str(Words.state(summary.state)), Words.stateColor(summary.state))
        body(str(Words.stateExplanation(summary.state)))
        val open = summary.findings.filter { it.outcome == FrozenFindingOutcome.FAIL || it.outcome == FrozenFindingOutcome.UNKNOWN }
        if (open.isNotEmpty()) {
            heading(str(R.string.prototype_reason_contributing))
            open.forEach { finding ->
                group {
                    status(str(Words.outcome(finding.outcome)), Words.outcomeColor(finding.outcome))
                    body(finding.rule.title)
                    button(str(R.string.prototype_why_finding, finding.rule.title)) {
                        actions.open(PrototypeRoute(Step.REASON, PrototypeRoute.FINDING_PREFIX + finding.rule.id))
                    }
                }
            }
        }
        if (summary.missingRequired.isNotEmpty()) {
            heading(str(R.string.prototype_summary_missing))
            summary.missingRequired.forEach { slot ->
                button(str(R.string.prototype_choose_kind, Words.kind(context, slot.kind))) {
                    actions.open(PrototypeRoute(Step.CATALOG, slot.kind.encoded))
                }
            }
        }
        heading(str(R.string.prototype_assumptions))
        PrototypeCatalog.assumptions.forEach { caption("• $it") }
    }

    private fun finding(page: Page, actions: PrototypeActions, summary: PrototypeSummary, ruleId: String): Unit = with(page) {
        val finding = summary.finding(ruleId) ?: return PrototypeItemPages.missing(page)
        title(finding.rule.title)
        status(str(Words.outcome(finding.outcome)), Words.outcomeColor(finding.outcome))
        caption(str(R.string.prototype_reason_severity, str(Words.severity(finding.severity))))
        heading(str(R.string.prototype_reason_why))
        body(finding.reason)
        finding.remediation?.let {
            heading(str(R.string.prototype_reason_fix))
            body(it)
        }
        heading(str(R.string.prototype_reason_involved))
        finding.kinds.forEach { kind ->
            val label = Words.kind(context, kind)
            group {
                val item = actions.build.itemFor(kind)
                body(str(R.string.prototype_compare_value, label,
                    item?.name ?: str(R.string.prototype_slot_not_chosen)))
                if (item != null) button(str(R.string.prototype_details_of, item.name)) {
                    actions.open(PrototypeRoute(Step.DETAIL, item.id))
                }
                button(str(if (item == null) R.string.prototype_choose_kind else R.string.prototype_change_kind, label)) {
                    actions.open(PrototypeRoute(Step.CATALOG, kind.encoded))
                }
            }
        }
        caption(str(R.string.prototype_reason_scripted))
    }

    private fun cost(page: Page, actions: PrototypeActions, summary: PrototypeSummary): Unit = with(page) {
        title(str(R.string.prototype_reason_cost_title))
        costLines(this, actions, summary)
        heading(str(R.string.prototype_assumptions))
        PrototypeCatalog.assumptions.forEach { caption("• $it") }
    }

    /** Known subtotal, coverage and every chosen item's price, shared with the summary page. */
    fun costLines(page: Page, actions: PrototypeActions, summary: PrototypeSummary): Unit = with(page) {
        if (actions.build.isEmpty) {
            muted(str(R.string.prototype_cost_empty))
            return
        }
        body(str(R.string.prototype_cost_subtotal, Words.money(summary.cost.knownSubtotalUsd)))
        body(str(R.string.prototype_cost_coverage, str(Words.coverage(summary.cost.coverage))))
        if (summary.cost.unpricedItems.isNotEmpty()) muted(str(R.string.prototype_cost_unpriced_note))
        if (summary.missingRequired.isNotEmpty()) muted(str(R.string.prototype_cost_missing_note))
        (summary.cost.unpricedItems + summary.cost.pricedItems).forEach { item ->
            group {
                body(str(R.string.prototype_compare_value, item.name, Words.price(context, item.price)))
                button(str(R.string.prototype_why_price, item.name)) {
                    actions.open(PrototypeRoute(Step.REASON, PrototypeRoute.PRICE_PREFIX + item.id))
                }
            }
        }
    }

    private fun price(page: Page, actions: PrototypeActions, itemId: String): Unit = with(page) {
        val item = PrototypeCatalog.item(itemId) ?: return PrototypeItemPages.missing(page)
        title(str(R.string.prototype_reason_price_title, item.name))
        body(Words.price(context, item.price))
        heading(str(R.string.prototype_reason_why))
        body(str(Words.priceReason(item.price)))
        heading(str(R.string.prototype_reason_effect))
        val chosen = actions.build.itemFor(item.kind)?.id == item.id
        body(str(when {
            !chosen -> R.string.prototype_price_effect_not_chosen
            item.price.isKnown -> R.string.prototype_price_effect_counted
            else -> R.string.prototype_price_effect_not_counted
        }))
        heading(str(R.string.prototype_detail_evidence))
        PrototypeItemPages.evidence(this, item)
        button(str(R.string.prototype_details_of, item.name)) { actions.open(PrototypeRoute(Step.DETAIL, item.id)) }
    }
}
