package ai.pickyour.core.prototype

import ai.pickyour.core.contracts.FrozenCatalogBillingClass
import ai.pickyour.core.contracts.FrozenCatalogKind
import ai.pickyour.core.contracts.FrozenCostCoverage
import ai.pickyour.core.contracts.FrozenFindingOutcome
import ai.pickyour.core.evidence.FrozenVerificationStatus
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import java.math.BigDecimal

class PrototypeModelTest {
    @Test fun `fixture is synthetic unverified and never claims measured capacity`() {
        PrototypeCatalog.items.forEach { item ->
            assertTrue(item.id.startsWith("synthetic-"), item.id)
            assertTrue(item.name.startsWith("Synthetic "), item.name)
            assertEquals(FrozenVerificationStatus.UNVERIFIED, item.evidence.verification)
            assertFalse(item.capacityMeasured)
        }
        PrototypeCatalog.slots.forEach { assertTrue(PrototypeCatalog.itemsFor(it.kind).isNotEmpty(), it.kind.encoded) }
    }

    @Test fun `unknown and unmeasured metered prices are not counted as zero`() {
        assertNull(PrototypePrice(FrozenCatalogBillingClass.UNKNOWN, null).knownMonthlyUsd)
        assertNull(PrototypePrice(FrozenCatalogBillingClass.METERED, null).knownMonthlyUsd)
        assertEquals(BigDecimal.ZERO, PrototypePrice(FrozenCatalogBillingClass.FREE, null).knownMonthlyUsd)
        assertThrows<IllegalArgumentException> { PrototypePrice(FrozenCatalogBillingClass.FREE, BigDecimal.ONE) }
    }

    @Test fun `every scenario reaches its declared state and cost coverage`() {
        PrototypeScenario.entries.forEach { scenario ->
            val summary = PrototypeSummary.of(scenario.build)
            assertEquals(scenario.expectedState, summary.state, scenario.key)
            assertEquals(scenario.expectedCoverage, summary.cost.coverage, scenario.key)
            assertEquals(scenario, PrototypeScenario.fromKey(scenario.key))
        }
    }

    @Test fun `empty build skips every rule and has no known total`() {
        val summary = PrototypeSummary.of(PrototypeBuild.EMPTY)
        assertTrue(summary.findings.all { it.outcome == FrozenFindingOutcome.SKIPPED })
        assertEquals(PrototypeCatalog.slots.filter { it.required }, summary.missingRequired)
        assertEquals(BigDecimal.ZERO, summary.cost.knownSubtotalUsd)
        assertTrue(summary.rows.all { it.item == null && it.outcome == null })
    }

    @Test fun `incompatible build ranks the failing finding first with a remediation and marks both slots`() {
        val summary = PrototypeSummary.of(PrototypeScenario.INCOMPATIBLE.build)
        val first = summary.findings.first()
        assertEquals("prototype-memory-fit", first.rule.id)
        assertEquals(FrozenFindingOutcome.FAIL, first.outcome)
        assertNotNull(first.remediation)
        val failing = summary.rows.filter { it.outcome == FrozenFindingOutcome.FAIL }.map { it.slot.kind }
        assertEquals(listOf(FrozenCatalogKind.MODEL, FrozenCatalogKind.ACCELERATOR), failing)
        assertEquals(listOf("synthetic-model-2"), summary.cost.unpricedItems.map { it.id })
    }

    @Test fun `unmeasured memory fit stays unknown rather than passing`() {
        val summary = PrototypeSummary.of(PrototypeScenario.UNKNOWN.build)
        assertEquals(FrozenFindingOutcome.UNKNOWN, summary.finding("prototype-memory-fit")!!.outcome)
        assertEquals(1, summary.count(FrozenFindingOutcome.UNKNOWN))
        assertEquals(0, summary.count(FrozenFindingOutcome.FAIL))
        assertNotEquals(PrototypeBuildState.CHECKS_PASSED, summary.state)
    }

    @Test fun `partial price keeps the known subtotal and lists the unpriced item`() {
        val cost = PrototypeSummary.of(PrototypeScenario.PARTIAL_PRICE.build).cost
        assertEquals(BigDecimal("8.50"), cost.knownSubtotalUsd)
        assertEquals(listOf("synthetic-accelerator-2"), cost.unpricedItems.map { it.id })
        assertEquals(FrozenCostCoverage.PARTIAL, cost.coverage)
    }

    @Test fun `choosing replaces the slot and clearing empties it`() {
        val build = PrototypeBuild.of("synthetic-model-1").choose("synthetic-model-2")
        assertEquals("synthetic-model-2", build.itemFor(FrozenCatalogKind.MODEL)!!.id)
        assertTrue(build.clear(FrozenCatalogKind.MODEL).isEmpty)
        assertThrows<IllegalArgumentException> { build.choose("synthetic-missing") }
    }

    @Test fun `build codec round trips and rejects damaged text`() {
        PrototypeScenario.entries.forEach { assertEquals(it.build, PrototypeBuild.decode(it.build.encode())) }
        assertEquals(PrototypeBuild.EMPTY, PrototypeBuild.decode(""))
        listOf(null, "model", "model=synthetic-missing", "model=synthetic-accelerator-1", "nope=synthetic-model-1",
            "model=synthetic-model-1;model=synthetic-model-2", "x".repeat(2000))
            .forEach { assertNull(PrototypeBuild.decode(it), it.toString().take(40)) }
    }

    @Test fun `comparison shows the state each candidate would produce and drops foreign ids`() {
        val build = PrototypeScenario.INCOMPATIBLE.build
        val candidates = PrototypeComparison.of(build, FrozenCatalogKind.ACCELERATOR,
            listOf("synthetic-accelerator-1", "synthetic-accelerator-2", "synthetic-model-1", "synthetic-accelerator-1"))
        assertEquals(listOf("synthetic-accelerator-1", "synthetic-accelerator-2"), candidates.map { it.item.id })
        assertTrue(candidates[0].chosen)
        assertEquals(PrototypeBuildState.INCOMPATIBLE, candidates[0].stateIfChosen)
        assertEquals(FrozenFindingOutcome.FAIL, candidates[0].outcomeIfChosen)
        assertEquals(PrototypeBuildState.UNKNOWN, candidates[1].stateIfChosen)
        assertEquals(FrozenFindingOutcome.UNKNOWN, candidates[1].outcomeIfChosen)
    }

    @Test fun `journeys cover every screen and every scenario`() {
        val visited = PrototypeJourney.entries.flatMap { it.steps }.toSet()
        assertEquals(PrototypeScreen.entries.toSet() - PrototypeScreen.SCREEN_MAP, visited)
        assertEquals(PrototypeScenario.entries.toSet(), PrototypeJourney.entries.map { it.scenario }.toSet())
        PrototypeJourney.entries.forEach { assertEquals(it, PrototypeJourney.fromKey(it.key)) }
        PrototypeScreen.entries.forEach { assertEquals(it, PrototypeScreen.fromKey(it.key)) }
    }
}
