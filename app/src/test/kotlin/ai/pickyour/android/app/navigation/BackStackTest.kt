package ai.pickyour.android.app.navigation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BackStackTest {
    private val root = Destination(ScreenArea.HOME)
    private val catalog = Destination(ScreenArea.CATALOG)
    private fun detail(id: String) = Destination(ScreenArea.DETAIL, mapOf("item_id" to id))

    @Test fun rootIsNeverPopped() {
        val stack = BackStack(root)
        assertFalse(stack.canGoBack)
        assertFalse(stack.pop())
        assertEquals(root, stack.current)
    }

    @Test fun pushAndPopFollowLastInFirstOut() {
        val stack = BackStack(root)
        assertTrue(stack.push(catalog))
        assertTrue(stack.push(detail("a")))
        assertEquals(listOf(root, catalog, detail("a")), stack.snapshot())
        assertTrue(stack.pop())
        assertEquals(catalog, stack.current)
    }

    @Test fun pushingTheCurrentDestinationIsANoOp() {
        val stack = BackStack(root)
        stack.push(catalog)
        assertFalse(stack.push(catalog))
        assertEquals(2, stack.depth)
        assertTrue(stack.push(detail("a")))
        assertTrue(stack.push(detail("b"))) // different arguments are a different destination
    }

    @Test fun depthIsBoundedByDroppingTheOldestNonRootEntry() {
        val stack = BackStack(root)
        repeat(BackStack.MAX_DEPTH + 5) { stack.push(detail("$it")) }
        assertEquals(BackStack.MAX_DEPTH, stack.depth)
        assertEquals(root, stack.snapshot().first())
        assertEquals(detail("${BackStack.MAX_DEPTH + 4}"), stack.current)
        assertEquals(detail("6"), stack.snapshot()[1])
    }

    @Test fun popToRootClearsEverythingElse() {
        val stack = BackStack(root)
        stack.push(catalog)
        stack.push(detail("a"))
        assertEquals(2, stack.popToRoot())
        assertEquals(listOf(root), stack.snapshot())
        assertEquals(0, stack.popToRoot())
    }

    @Test fun restoreRejectsStacksThatDoNotStartAtTheRoot() {
        assertEquals(listOf(root, catalog), BackStack.restore(listOf(root, catalog), root).snapshot())
        assertEquals(listOf(root), BackStack.restore(emptyList(), root).snapshot())
        assertEquals(listOf(root), BackStack.restore(listOf(catalog), root).snapshot())
        val tooDeep = listOf(root) + List(BackStack.MAX_DEPTH) { detail("$it") }
        assertEquals(listOf(root), BackStack.restore(tooDeep, root).snapshot())
    }
}
