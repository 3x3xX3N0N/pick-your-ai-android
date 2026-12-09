package ai.pickyour.android.app.navigation

import ai.pickyour.android.app.builder.BuilderArea
import ai.pickyour.android.app.compare.CompareArea
import ai.pickyour.android.app.detail.DetailArea
import ai.pickyour.android.app.help.HelpArea
import ai.pickyour.android.app.summary.SummaryArea
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class DestinationTest {
    @Test fun argumentsAreBounded() {
        assertThrows(IllegalArgumentException::class.java) {
            Destination(ScreenArea.DETAIL, mapOf("item_id" to "x".repeat(Destination.MAX_TEXT + 1)))
        }
        assertThrows(IllegalArgumentException::class.java) {
            Destination(ScreenArea.COMPARE, (0..Destination.MAX_ARGS).associate { "k$it" to "v" })
        }
    }

    @Test fun areaKeysAreStableAndUnique() {
        assertEquals(ScreenArea.entries.size, ScreenArea.entries.map { it.key }.toSet().size)
        ScreenArea.entries.forEach { assertEquals(it, ScreenArea.fromKey(it.key)) }
        assertNull(ScreenArea.fromKey("removed-area"))
    }

    @Test fun areaDestinationBuildersRoundTrip() {
        assertEquals("synthetic-a", DetailArea.itemId(DetailArea.destination("synthetic-a")))
        val ids = listOf("synthetic-b", "synthetic-a", "synthetic-c")
        assertEquals(ids, CompareArea.itemIds(CompareArea.destination(ids)))
        assertEquals(emptyList<String>(), CompareArea.itemIds(CompareArea.destination()))
        assertEquals("d1", BuilderArea.destination("d1").arg(BuilderArea.ARG_DRAFT_ID))
        assertEquals(emptyMap<String, String>(), SummaryArea.destination().args)
        assertEquals("privacy", HelpArea.destination("privacy").arg(HelpArea.ARG_TOPIC))
    }
}
