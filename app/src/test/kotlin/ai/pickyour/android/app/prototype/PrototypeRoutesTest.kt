package ai.pickyour.android.app.prototype

import ai.pickyour.core.prototype.PrototypeScreen
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PrototypeRoutesTest {
    private val parts = PrototypeRoute(PrototypeScreen.PART_LIST)
    private val catalog = PrototypeRoute(PrototypeScreen.CATALOG, "model", listOf("synthetic-model-1", "synthetic-model-2"))

    @Test fun routesRoundTripThroughTheirEncoding() {
        listOf(PrototypeRoutes.ROOT, parts, catalog, PrototypeRoute(PrototypeScreen.REASON, "finding:prototype-memory-fit"))
            .forEach { assertEquals(it, PrototypeRoute.decode(it.encode())) }
    }

    @Test fun damagedRoutesAreRejected() {
        listOf("", "parts", "nowhere||", "parts|x", "parts|" + "x".repeat(300) + "|").forEach { assertNull(it, PrototypeRoute.decode(it)) }
    }

    @Test fun stackKeepsTheScreenMapAsRootAndIgnoresRepeatedPushes() {
        val routes = PrototypeRoutes()
        assertFalse(routes.canPop)
        assertTrue(routes.push(parts))
        assertFalse(routes.push(parts))
        assertTrue(routes.pop())
        assertFalse(routes.pop())
        assertEquals(PrototypeRoutes.ROOT, routes.current)
    }

    @Test fun returnToPopsToTheNearestMatchOrPushesIt() {
        val routes = PrototypeRoutes()
        routes.push(parts); routes.push(catalog); routes.push(PrototypeRoute(PrototypeScreen.DETAIL, "synthetic-model-1"))
        routes.returnTo(PrototypeScreen.PART_LIST)
        assertEquals(listOf(PrototypeRoutes.ROOT, parts), routes.snapshot())
        routes.returnTo(PrototypeScreen.SAVED_BUILDS)
        assertEquals(PrototypeScreen.SAVED_BUILDS, routes.current.screen)
    }

    @Test fun depthIsBoundedAndTheRootSurvives() {
        val routes = PrototypeRoutes()
        repeat(PrototypeRoutes.MAX_DEPTH * 2) { routes.push(PrototypeRoute(PrototypeScreen.DETAIL, "synthetic-item-$it")) }
        assertEquals(PrototypeRoutes.MAX_DEPTH, routes.snapshot().size)
        assertEquals(PrototypeRoutes.ROOT, routes.snapshot().first())
    }

    @Test fun savedStacksRestoreOrFallBackToTheScreenMap() {
        val routes = PrototypeRoutes().apply { push(parts); push(catalog) }
        assertEquals(routes.snapshot(), PrototypeRoutes.decode(routes.encode()).snapshot())
        listOf(null, emptyList(), listOf(parts.encode()), listOf(PrototypeRoutes.ROOT.encode(), "broken"))
            .forEach { assertEquals(listOf(PrototypeRoutes.ROOT), PrototypeRoutes.decode(it).snapshot()) }
    }
}
