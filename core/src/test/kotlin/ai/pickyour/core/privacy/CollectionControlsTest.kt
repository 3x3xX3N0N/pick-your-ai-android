package ai.pickyour.core.privacy

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class CollectionControlsTest {
    private val choices = mutableMapOf<CollectionPurpose, CollectionConsent>()
    private fun gate(vararg included: CollectionPurpose) =
        CollectionGate(included.toSet()) { choices[it] ?: CollectionConsent.NOT_ASKED }
    private fun event(purpose: CollectionPurpose = CollectionPurpose.USAGE_ANALYTICS, n: Int = 0) =
        CollectionEvent(purpose, mapOf("synthetic" to "event-$n"))

    @Test fun `not asked, declined and unknown stored values never permit collection`() {
        val gate = gate(CollectionPurpose.USAGE_ANALYTICS)
        assertFalse(gate.permits(CollectionPurpose.USAGE_ANALYTICS))
        choices[CollectionPurpose.USAGE_ANALYTICS] = CollectionConsent.DECLINED
        assertFalse(gate.permits(CollectionPurpose.USAGE_ANALYTICS))
        assertEquals(CollectionConsent.NOT_ASKED, CollectionConsent.fromKey("yes-please"))
        assertEquals(CollectionConsent.NOT_ASKED, CollectionConsent.fromKey(null))
        choices[CollectionPurpose.USAGE_ANALYTICS] = CollectionConsent.ALLOWED
        assertTrue(gate.permits(CollectionPurpose.USAGE_ANALYTICS))
    }

    @Test fun `a purpose the build does not include is never permitted even if allowed`() {
        choices[CollectionPurpose.CRASH_REPORTS] = CollectionConsent.ALLOWED
        val gate = gate(CollectionPurpose.USAGE_ANALYTICS)
        assertFalse(gate.isIncluded(CollectionPurpose.CRASH_REPORTS))
        assertFalse(gate.permits(CollectionPurpose.CRASH_REPORTS))
        assertFalse(CollectionOutbox(gate).record(event(CollectionPurpose.CRASH_REPORTS)))
    }

    @Test fun `allowing records events and declining discards queued events and stops new ones and retries`() {
        val outbox = CollectionOutbox(gate(CollectionPurpose.USAGE_ANALYTICS, CollectionPurpose.CRASH_REPORTS))
        assertFalse(outbox.record(event()))
        choices[CollectionPurpose.USAGE_ANALYTICS] = CollectionConsent.ALLOWED
        choices[CollectionPurpose.CRASH_REPORTS] = CollectionConsent.ALLOWED
        assertTrue(outbox.record(event(n = 1)))
        assertTrue(outbox.record(event(n = 2)))
        assertTrue(outbox.record(event(CollectionPurpose.CRASH_REPORTS)))

        choices[CollectionPurpose.USAGE_ANALYTICS] = CollectionConsent.DECLINED
        assertEquals(2, outbox.reconcile())
        assertEquals(0, outbox.pending(CollectionPurpose.USAGE_ANALYTICS))
        assertEquals(1, outbox.pending(CollectionPurpose.CRASH_REPORTS))
        assertFalse(outbox.record(event(n = 3)))

        choices[CollectionPurpose.CRASH_REPORTS] = CollectionConsent.DECLINED
        assertEquals(emptyList<CollectionEvent>(), outbox.drain(), "withdrawn before reconcile: nothing is handed out")
        assertEquals(0, outbox.pending(CollectionPurpose.CRASH_REPORTS))
    }

    @Test fun `drain hands out permitted events once and the queue is bounded`() {
        choices[CollectionPurpose.USAGE_ANALYTICS] = CollectionConsent.ALLOWED
        val outbox = CollectionOutbox(gate(CollectionPurpose.USAGE_ANALYTICS), capacity = 2)
        (1..3).forEach { outbox.record(event(n = it)) }
        assertEquals(listOf(event(n = 2), event(n = 3)), outbox.drain())
        assertEquals(emptyList<CollectionEvent>(), outbox.drain())
    }

    @Test fun `purpose keys are stable`() {
        assertEquals(listOf("usage_analytics", "crash_reports"), CollectionPurpose.entries.map { it.key })
        assertEquals(CollectionPurpose.CRASH_REPORTS, CollectionPurpose.fromKey("crash_reports"))
        assertNull(CollectionPurpose.fromKey("ads"))
    }
}
