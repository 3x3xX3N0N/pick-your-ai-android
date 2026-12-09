package ai.pickyour.android.app.prototype

import ai.pickyour.android.app.R
import ai.pickyour.core.contracts.FrozenFindingOutcome
import ai.pickyour.core.prototype.PrototypeCatalog
import ai.pickyour.core.prototype.PrototypeJourney
import ai.pickyour.core.prototype.PrototypeScenario
import ai.pickyour.core.prototype.PrototypeScreen as Step
import ai.pickyour.core.prototype.PrototypeSummary

/** Screen map, part list, summary and saved builds. Item-level pages are in [PrototypeItemPages]. */
internal object PrototypePages {
    fun render(page: Page, actions: PrototypeActions, summary: PrototypeSummary): Unit = when (actions.route.screen) {
        Step.SCREEN_MAP -> screenMap(page, actions)
        Step.PART_LIST -> partList(page, actions, summary)
        Step.CATALOG -> PrototypeItemPages.catalog(page, actions)
        Step.DETAIL -> PrototypeItemPages.detail(page, actions)
        Step.COMPARE -> PrototypeItemPages.compare(page, actions)
        Step.SUMMARY -> summary(page, actions, summary)
        Step.REASON -> PrototypeReasonPages.reason(page, actions, summary)
        Step.SAVED_BUILDS -> saved(page, actions)
    }

    private fun screenMap(page: Page, actions: PrototypeActions): Unit = with(page) {
        title(str(R.string.prototype_map_title))
        muted(str(R.string.prototype_synthetic_banner))
        heading(str(R.string.prototype_map_journeys))
        PrototypeJourney.entries.forEach { journey ->
            group {
                body(str(Words.journey(journey)))
                caption(str(R.string.prototype_map_steps, journey.steps.joinToString(" → ") { str(Words.screen(it)) }))
                caption(str(R.string.prototype_map_starts_from, str(Words.scenario(journey.scenario))))
                button(str(R.string.prototype_map_start, str(Words.journey(journey)))) { actions.startJourney(journey) }
            }
        }
        heading(str(R.string.prototype_map_states))
        PrototypeScenario.entries.forEach { scenario ->
            button(str(R.string.prototype_map_load, str(Words.scenario(scenario)))) { actions.loadScenario(scenario) }
        }
        heading(str(R.string.prototype_map_screens))
        button(str(R.string.prototype_open_parts)) { actions.open(PrototypeRoute(Step.PART_LIST)) }
        button(str(R.string.prototype_open_saved)) { actions.open(PrototypeRoute(Step.SAVED_BUILDS)) }
    }

    private fun partList(page: Page, actions: PrototypeActions, summary: PrototypeSummary): Unit = with(page) {
        title(str(R.string.prototype_screen_parts))
        if (actions.build.isEmpty) muted(str(R.string.prototype_parts_empty))
        else if (summary.missingRequired.isNotEmpty()) muted(str(R.string.prototype_parts_missing,
            summary.missingRequired.joinToString(", ") { Words.kind(context, it.kind) }))
        summary.rows.forEach { row ->
            val kind = Words.kind(context, row.slot.kind)
            group {
                heading(str(if (row.slot.required) R.string.prototype_slot_required else R.string.prototype_slot_optional, kind))
                val item = row.item
                if (item == null) {
                    muted(str(R.string.prototype_slot_not_chosen))
                    button(str(R.string.prototype_choose_kind, kind)) { actions.open(PrototypeRoute(Step.CATALOG, row.slot.kind.encoded)) }
                    return@group
                }
                body(item.name)
                caption(str(R.string.prototype_price_line, Words.price(context, item.price)))
                status(str(Words.outcome(row.outcome)), Words.outcomeColor(row.outcome))
                val worst = summary.findings.firstOrNull { row.slot.kind in it.kinds && it.outcome == row.outcome }
                if (worst != null && row.outcome != FrozenFindingOutcome.PASS) {
                    button(str(R.string.prototype_why_slot, kind)) {
                        actions.open(PrototypeRoute(Step.REASON, PrototypeRoute.FINDING_PREFIX + worst.rule.id))
                    }
                }
                button(str(R.string.prototype_details_of, item.name)) { actions.open(PrototypeRoute(Step.DETAIL, item.id)) }
                button(str(R.string.prototype_change_kind, kind)) { actions.open(PrototypeRoute(Step.CATALOG, row.slot.kind.encoded)) }
                button(str(R.string.prototype_remove_kind, kind)) { actions.remove(row.slot.kind) }
            }
        }
        heading(str(R.string.prototype_parts_actions))
        button(str(R.string.prototype_save_build), enabled = !actions.build.isEmpty) { actions.saveBuild() }
        button(str(R.string.prototype_open_saved)) { actions.open(PrototypeRoute(Step.SAVED_BUILDS)) }
    }

    private fun summary(page: Page, actions: PrototypeActions, summary: PrototypeSummary): Unit = with(page) {
        title(str(R.string.prototype_screen_summary))
        status(str(Words.state(summary.state)), Words.stateColor(summary.state))
        muted(str(Words.stateExplanation(summary.state)))
        if (summary.missingRequired.isNotEmpty()) {
            heading(str(R.string.prototype_summary_missing))
            summary.missingRequired.forEach { slot ->
                val kind = Words.kind(context, slot.kind)
                button(str(R.string.prototype_choose_kind, kind)) { actions.open(PrototypeRoute(Step.CATALOG, slot.kind.encoded)) }
            }
        }
        heading(str(R.string.prototype_summary_checks))
        caption(str(R.string.prototype_summary_counts, summary.count(FrozenFindingOutcome.FAIL),
            summary.count(FrozenFindingOutcome.UNKNOWN), summary.count(FrozenFindingOutcome.PASS),
            summary.count(FrozenFindingOutcome.SKIPPED)))
        summary.findings.forEach { finding ->
            group {
                status(str(Words.outcome(finding.outcome)), Words.outcomeColor(finding.outcome))
                body(finding.rule.title)
                muted(finding.reason)
                button(str(R.string.prototype_why_finding, finding.rule.title)) {
                    actions.open(PrototypeRoute(Step.REASON, PrototypeRoute.FINDING_PREFIX + finding.rule.id))
                }
            }
        }
        heading(str(R.string.prototype_summary_cost))
        PrototypeReasonPages.costLines(this, actions, summary)
        heading(str(R.string.prototype_assumptions))
        PrototypeCatalog.assumptions.forEach { caption("• $it") }
        heading(str(R.string.prototype_parts_actions))
        button(str(R.string.prototype_save_build), enabled = !actions.build.isEmpty) { actions.saveBuild() }
        button(str(R.string.prototype_open_parts)) { actions.open(PrototypeRoute(Step.PART_LIST)) }
    }

    private fun saved(page: Page, actions: PrototypeActions): Unit = with(page) {
        title(str(R.string.prototype_screen_saved))
        caption(str(R.string.prototype_saved_scope))
        if (actions.savedBuilds.isEmpty()) {
            muted(str(R.string.prototype_saved_empty))
        }
        actions.savedBuilds.forEachIndexed { index, saved ->
            val name = str(R.string.prototype_saved_name, index + 1)
            val savedSummary = PrototypeSummary.of(saved)
            group {
                body(name)
                status(str(Words.state(savedSummary.state)), Words.stateColor(savedSummary.state))
                caption(str(R.string.prototype_saved_detail, saved.selections.size, PrototypeCatalog.slots.size,
                    Words.money(savedSummary.cost.knownSubtotalUsd), str(Words.coverage(savedSummary.cost.coverage))))
                if (saved == actions.build) caption(str(R.string.prototype_saved_is_current))
                button(str(R.string.prototype_saved_open, name)) { actions.openSaved(index) }
                button(str(R.string.prototype_saved_delete, name)) { actions.deleteSaved(index) }
            }
        }
        heading(str(R.string.prototype_parts_actions))
        button(str(R.string.prototype_save_build), enabled = !actions.build.isEmpty) { actions.saveBuild() }
        button(str(R.string.prototype_open_parts)) { actions.open(PrototypeRoute(Step.PART_LIST)) }
    }
}
