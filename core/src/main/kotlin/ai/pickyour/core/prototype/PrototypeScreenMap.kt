package ai.pickyour.core.prototype

import ai.pickyour.core.contracts.FrozenCostCoverage

/** Screens in the Android #29 information architecture. Keys are persisted; never rename them. */
enum class PrototypeScreen(val key: String) {
    SCREEN_MAP("map"),
    PART_LIST("parts"),
    CATALOG("catalog"),
    DETAIL("detail"),
    COMPARE("compare"),
    SUMMARY("summary"),
    REASON("reason"),
    SAVED_BUILDS("saved");

    companion object {
        fun fromKey(key: String?): PrototypeScreen? = entries.firstOrNull { it.key == key }
    }
}

/** Seeded builds that put the prototype into each state the issue asks reviewers to see. */
enum class PrototypeScenario(
    val key: String,
    val build: PrototypeBuild,
    val expectedState: PrototypeBuildState,
    val expectedCoverage: FrozenCostCoverage,
) {
    EMPTY("empty", PrototypeBuild.EMPTY, PrototypeBuildState.EMPTY, FrozenCostCoverage.UNKNOWN),
    INCOMPLETE("incomplete", PrototypeBuild.of("synthetic-workload-1", "synthetic-model-1"),
        PrototypeBuildState.INCOMPLETE, FrozenCostCoverage.PARTIAL),
    INCOMPATIBLE("incompatible", PrototypeBuild.of("synthetic-workload-1", "synthetic-deployment-1",
        "synthetic-model-2", "synthetic-accelerator-1", "synthetic-engine-1"),
        PrototypeBuildState.INCOMPATIBLE, FrozenCostCoverage.PARTIAL),
    UNKNOWN("unknown", PrototypeBuild.of("synthetic-workload-1", "synthetic-deployment-1",
        "synthetic-model-1", "synthetic-accelerator-1", "synthetic-engine-1"),
        PrototypeBuildState.UNKNOWN, FrozenCostCoverage.COMPLETE),
    PARTIAL_PRICE("partial-price", PrototypeBuild.of("synthetic-workload-2", "synthetic-deployment-2",
        "synthetic-model-1", "synthetic-accelerator-2", "synthetic-engine-1", "synthetic-storage-1"),
        PrototypeBuildState.UNKNOWN, FrozenCostCoverage.PARTIAL);

    companion object {
        fun fromKey(key: String?): PrototypeScenario? = entries.firstOrNull { it.key == key }
    }
}

/**
 * Primary journeys translated from the website's builder/catalog/compare/summary/builds routes
 * into an Android screen sequence. Each names the scenario a reviewer starts from.
 */
enum class PrototypeJourney(val key: String, val scenario: PrototypeScenario, val steps: List<PrototypeScreen>) {
    START_BUILD("start", PrototypeScenario.EMPTY,
        listOf(PrototypeScreen.PART_LIST, PrototypeScreen.CATALOG, PrototypeScreen.DETAIL, PrototypeScreen.PART_LIST)),
    COMPARE_AND_CHOOSE("compare", PrototypeScenario.INCOMPLETE,
        listOf(PrototypeScreen.PART_LIST, PrototypeScreen.CATALOG, PrototypeScreen.COMPARE, PrototypeScreen.PART_LIST)),
    RESOLVE_CONFLICT("conflict", PrototypeScenario.INCOMPATIBLE,
        listOf(PrototypeScreen.PART_LIST, PrototypeScreen.REASON, PrototypeScreen.CATALOG, PrototypeScreen.PART_LIST)),
    UNDERSTAND_UNKNOWN("unknown", PrototypeScenario.UNKNOWN,
        listOf(PrototypeScreen.SUMMARY, PrototypeScreen.REASON, PrototypeScreen.DETAIL)),
    REVIEW_COST("cost", PrototypeScenario.PARTIAL_PRICE,
        listOf(PrototypeScreen.SUMMARY, PrototypeScreen.REASON, PrototypeScreen.DETAIL)),
    SAVE_AND_REOPEN("saved", PrototypeScenario.INCOMPLETE,
        listOf(PrototypeScreen.SAVED_BUILDS, PrototypeScreen.PART_LIST, PrototypeScreen.SAVED_BUILDS, PrototypeScreen.PART_LIST));

    companion object {
        fun fromKey(key: String?): PrototypeJourney? = entries.firstOrNull { it.key == key }
    }
}
