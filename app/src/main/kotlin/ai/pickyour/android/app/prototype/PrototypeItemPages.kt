package ai.pickyour.android.app.prototype

import ai.pickyour.android.app.R
import ai.pickyour.core.contracts.FrozenCatalogKind
import ai.pickyour.core.prototype.PrototypeCandidate
import ai.pickyour.core.prototype.PrototypeCatalog
import ai.pickyour.core.prototype.PrototypeComparison
import ai.pickyour.core.prototype.PrototypeItem
import ai.pickyour.core.prototype.PrototypeScreen as Step
import ai.pickyour.core.prototype.PrototypeSummary

/** Catalog rows, item detail with evidence, and side-by-side comparison for one kind. */
internal object PrototypeItemPages {
    private fun kindOf(arg: String): FrozenCatalogKind? =
        FrozenCatalogKind.entries.firstOrNull { it.encoded == arg }?.takeIf { PrototypeCatalog.slot(it) != null }

    fun catalog(page: Page, actions: PrototypeActions): Unit = with(page) {
        val kind = kindOf(actions.route.arg) ?: return missing(page)
        val label = Words.kind(context, kind)
        title(str(R.string.prototype_catalog_title, label))
        caption(str(R.string.prototype_catalog_hint))
        val items = PrototypeCatalog.itemsFor(kind)
        val candidates = PrototypeComparison.of(actions.build, kind, items.map { it.id }).associateBy { it.item.id }
        val marks = actions.route.marks.filter { id -> items.any { it.id == id } }
        items.forEach { item ->
            group {
                body(item.name)
                muted(item.blurb)
                facts(this, item)
                candidates[item.id]?.let { ifChosen(this, it) }
                if (candidates[item.id]?.chosen == true) caption(str(R.string.prototype_chosen_marker))
                else button(str(R.string.prototype_choose_item, item.name)) { actions.choose(item.id) }
                button(str(R.string.prototype_details_of, item.name)) { actions.open(PrototypeRoute(Step.DETAIL, item.id)) }
                val marked = item.id in marks
                check(str(R.string.prototype_compare_mark, item.name), marked,
                    enabled = marked || marks.size < PrototypeComparison.MAX_ITEMS) { actions.toggleMark(item.id) }
            }
        }
        heading(str(R.string.prototype_compare_heading))
        if (marks.size < 2) caption(str(R.string.prototype_compare_need_two))
        button(str(R.string.prototype_compare_marked, marks.size), enabled = marks.size >= 2) {
            actions.open(PrototypeRoute(Step.COMPARE, kind.encoded, marks))
        }
    }

    fun detail(page: Page, actions: PrototypeActions): Unit = with(page) {
        val item = PrototypeCatalog.item(actions.route.arg) ?: return missing(page)
        val kind = Words.kind(context, item.kind)
        title(item.name)
        caption(kind)
        body(item.blurb)
        heading(str(R.string.prototype_detail_price))
        body(Words.price(context, item.price))
        button(str(R.string.prototype_why_price, item.name)) {
            actions.open(PrototypeRoute(Step.REASON, PrototypeRoute.PRICE_PREFIX + item.id))
        }
        heading(str(R.string.prototype_detail_capacity))
        body(str(R.string.unknown_not_measured))
        caption(str(R.string.prototype_capacity_reason))
        heading(str(R.string.prototype_detail_evidence))
        evidence(this, item)
        heading(str(R.string.prototype_detail_if_chosen))
        val candidate = PrototypeComparison.of(actions.build, item.kind, listOf(item.id)).single()
        ifChosen(this, candidate)
        PrototypeSummary.of(actions.build.choose(item.id)).findings.filter { item.kind in it.kinds }.forEach { finding ->
            group {
                status(str(Words.outcome(finding.outcome)), Words.outcomeColor(finding.outcome))
                body(finding.rule.title)
                muted(finding.reason)
            }
        }
        if (candidate.chosen) caption(str(R.string.prototype_chosen_marker))
        else button(str(R.string.prototype_choose_item, item.name)) { actions.choose(item.id) }
    }

    fun compare(page: Page, actions: PrototypeActions): Unit = with(page) {
        val kind = kindOf(actions.route.arg) ?: return missing(page)
        val candidates = PrototypeComparison.of(actions.build, kind, actions.route.marks)
        title(str(R.string.prototype_compare_title, Words.kind(context, kind)))
        if (candidates.size < 2) {
            muted(str(R.string.prototype_compare_need_two))
            return
        }
        heading(str(R.string.prototype_detail_price))
        candidates.forEach { body(str(R.string.prototype_compare_value, it.item.name, Words.price(context, it.item.price))) }
        heading(str(R.string.prototype_detail_capacity))
        candidates.forEach { body(str(R.string.prototype_compare_value, it.item.name, str(R.string.unknown_not_measured))) }
        heading(str(R.string.prototype_detail_evidence))
        candidates.forEach {
            body(str(R.string.prototype_compare_value, it.item.name, str(Words.verification(it.item.evidence.verification))))
        }
        heading(str(R.string.prototype_detail_if_chosen))
        candidates.forEach { candidate ->
            group {
                body(candidate.item.name)
                ifChosen(this, candidate)
                if (candidate.chosen) caption(str(R.string.prototype_chosen_marker))
                else button(str(R.string.prototype_choose_item, candidate.item.name)) { actions.choose(candidate.item.id) }
                button(str(R.string.prototype_details_of, candidate.item.name)) {
                    actions.open(PrototypeRoute(Step.DETAIL, candidate.item.id))
                }
            }
        }
    }

    fun evidence(page: Page, item: PrototypeItem): Unit = with(page) {
        body(str(R.string.prototype_evidence_source, item.evidence.source))
        body(str(R.string.prototype_evidence_verification, str(Words.verification(item.evidence.verification))))
        body(str(R.string.prototype_evidence_checked, item.evidence.checkedAt))
        caption(item.evidence.note)
    }

    private fun facts(page: Page, item: PrototypeItem): Unit = with(page) {
        caption(str(R.string.prototype_price_line, Words.price(context, item.price)))
        caption(str(R.string.prototype_capacity_line, str(R.string.unknown_not_measured)))
    }

    private fun ifChosen(page: Page, candidate: PrototypeCandidate): Unit = with(page) {
        status(str(R.string.prototype_if_chosen, str(Words.outcome(candidate.outcomeIfChosen)),
            str(Words.state(candidate.stateIfChosen))), Words.outcomeColor(candidate.outcomeIfChosen))
    }

    fun missing(page: Page) {
        page.title(page.str(R.string.prototype_item_missing))
        page.muted(page.str(R.string.prototype_item_missing_body))
    }
}
