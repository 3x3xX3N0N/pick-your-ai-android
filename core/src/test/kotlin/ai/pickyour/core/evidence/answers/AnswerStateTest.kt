package ai.pickyour.core.evidence.answers

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class AnswerStateTest {
    @Test
    fun absentValueIsUnansweredNeverAKnownFact() {
        assertEquals(NormalizedAnswer(AnswerState.UNANSWERED, null), AnswerStateNormalization.normalize(null))
        assertFalse(AnswerState.UNANSWERED.canPass())
    }

    @Test
    fun literalUnknownStringIsUnknownNeverAKnownFact() {
        assertEquals(NormalizedAnswer(AnswerState.UNKNOWN, null), AnswerStateNormalization.normalize("unknown"))
        assertFalse(AnswerState.UNKNOWN.canPass())
    }

    @Test
    fun onlyTheExactLowercaseSentinelsFold() {
        // "Unknown", "UNKNOWN" and " unknown" are distinct supplied values, not the sentinel.
        assertEquals(NormalizedAnswer(AnswerState.ANSWERED, "Unknown"), AnswerStateNormalization.normalize("Unknown"))
        assertEquals(NormalizedAnswer(AnswerState.ANSWERED, "UNKNOWN"), AnswerStateNormalization.normalize("UNKNOWN"))
        assertEquals(NormalizedAnswer(AnswerState.ANSWERED, " unknown"), AnswerStateNormalization.normalize(" unknown"))
        assertEquals(NormalizedAnswer(AnswerState.ANSWERED, "unknown "), AnswerStateNormalization.normalize("unknown "))
        assertEquals(NormalizedAnswer(AnswerState.NOT_APPLICABLE, null), AnswerStateNormalization.normalize("not_applicable"))
        assertEquals(NormalizedAnswer(AnswerState.NOT_SELECTED, null), AnswerStateNormalization.normalize("not_selected"))
        assertFalse(AnswerState.NOT_APPLICABLE.canPass())
        assertFalse(AnswerState.NOT_SELECTED.canPass())
    }

    @Test
    fun suppliedValuesArePreservedVerbatim() {
        assertEquals(NormalizedAnswer(AnswerState.ANSWERED, ""), AnswerStateNormalization.normalize(""))
        assertEquals(NormalizedAnswer(AnswerState.ANSWERED, " "), AnswerStateNormalization.normalize(" "))
        assertEquals(NormalizedAnswer(AnswerState.ANSWERED, "caf\u00e9"), AnswerStateNormalization.normalize("caf\u00e9"))
        assertEquals(NormalizedAnswer(AnswerState.ANSWERED, "true"), AnswerStateNormalization.normalize("true"))
        assertEquals(NormalizedAnswer(AnswerState.ANSWERED, "supported"), AnswerStateNormalization.normalize("supported"))
        assertTrue(AnswerState.ANSWERED.canPass())
    }

    @Test
    fun onlyAnsweredCanPass() {
        for (state in AnswerState.entries) {
            assertEquals(state == AnswerState.ANSWERED, state.canPass())
        }
    }

    @Test
    fun answeredCarriesValueAndOtherStatesCarryNone() {
        assertEquals("v", NormalizedAnswer(AnswerState.ANSWERED, "v").value)
        assertThrows(IllegalArgumentException::class.java) { NormalizedAnswer(AnswerState.ANSWERED, null) }
        assertThrows(IllegalArgumentException::class.java) { NormalizedAnswer(AnswerState.UNKNOWN, "unknown") }
        assertThrows(IllegalArgumentException::class.java) { NormalizedAnswer(AnswerState.UNANSWERED, "") }
        assertThrows(IllegalArgumentException::class.java) { NormalizedAnswer(AnswerState.NOT_SELECTED, "x") }
    }

    @Test
    fun normalizationCarriesOnlyStateAndValue() {
        // Evidence grade, candidate verdict, rule outcome and severity are never derived here:
        // the output is exactly a state plus, for ANSWERED, the verbatim value.
        val first = AnswerStateNormalization.normalize("supported")
        val second = AnswerStateNormalization.normalize("supported")
        assertEquals(first, second)
        assertEquals(AnswerState.ANSWERED, first.state)
        assertEquals("supported", first.value)
        assertEquals(AnswerState.UNKNOWN, AnswerStateNormalization.normalize("unknown").state)
        assertNull(AnswerStateNormalization.normalize("unknown").value)
    }

    @Test
    fun unmarkedListOmissionStaysUnknown() {
        val result = AnswerStateNormalization.normalizeList(setOf("a", "b", "c"), listOf("a"), false)
        assertEquals(ListCompleteness.INCOMPLETE, result.completeness)
        assertEquals(NormalizedAnswer(AnswerState.ANSWERED, "a"), result.states["a"])
        assertEquals(NormalizedAnswer(AnswerState.UNKNOWN, null), result.states["b"])
        assertEquals(NormalizedAnswer(AnswerState.UNKNOWN, null), result.states["c"])
        assertFalse(result.states.getValue("b").state.canPass())
    }

    @Test
    fun unknownCompletenessKeepsOmissionUnknown() {
        val result = AnswerStateNormalization.normalizeList(setOf("a", "b"), listOf("a"), null)
        assertEquals(ListCompleteness.UNKNOWN, result.completeness)
        assertEquals(NormalizedAnswer(AnswerState.UNKNOWN, null), result.states["b"])
    }

    @Test
    fun exhaustiveListOmissionIsKnownNotSelected() {
        val result = AnswerStateNormalization.normalizeList(setOf("a", "b", "c"), listOf("a"), true)
        assertEquals(ListCompleteness.EXHAUSTIVE, result.completeness)
        assertEquals(NormalizedAnswer(AnswerState.ANSWERED, "a"), result.states["a"])
        assertEquals(NormalizedAnswer(AnswerState.NOT_SELECTED, null), result.states["b"])
        assertEquals(NormalizedAnswer(AnswerState.NOT_SELECTED, null), result.states["c"])
        assertFalse(result.states.getValue("b").state.canPass())
    }

    @Test
    fun optionalTierAbsenceIsNotSelectedWhenExhaustiveAndUnknownOtherwise() {
        // Optional-tier absence: an explicitly optional tier with no selection.
        val exhaustive = AnswerStateNormalization.normalizeList(setOf("tier-memory"), emptyList(), true)
        assertEquals(NormalizedAnswer(AnswerState.NOT_SELECTED, null), exhaustive.states["tier-memory"])
        val unknown = AnswerStateNormalization.normalizeList(setOf("tier-memory"), emptyList(), null)
        assertEquals(NormalizedAnswer(AnswerState.UNKNOWN, null), unknown.states["tier-memory"])
        assertEquals(ListCompleteness.UNKNOWN, unknown.completeness)
    }

    @Test
    fun absentListLeavesEveryDeclaredItemUnknown() {
        val result = AnswerStateNormalization.normalizeList(setOf("a", "b"), null, true)
        assertEquals(ListCompleteness.UNKNOWN, result.completeness)
        assertEquals(NormalizedAnswer(AnswerState.UNKNOWN, null), result.states["a"])
        assertEquals(NormalizedAnswer(AnswerState.UNKNOWN, null), result.states["b"])
    }

    @Test
    fun undeclaredListHasNoStatesAndUnknownCompleteness() {
        val result = AnswerStateNormalization.normalizeList(null, listOf("a"), true)
        assertEquals(emptyMap<String, NormalizedAnswer>(), result.states)
        assertEquals(ListCompleteness.UNKNOWN, result.completeness)
    }

    @Test
    fun observedValuesOutsideTheDeclaredSetAreKeptAsAnswered() {
        val result = AnswerStateNormalization.normalizeList(setOf("a"), listOf("a", "extra"), true)
        assertEquals(NormalizedAnswer(AnswerState.ANSWERED, "a"), result.states["a"])
        assertEquals(NormalizedAnswer(AnswerState.ANSWERED, "extra"), result.states["extra"])
        assertEquals(ListCompleteness.EXHAUSTIVE, result.completeness)
    }

    @Test
    fun blankDeclaredNamesReject() {
        assertThrows(IllegalArgumentException::class.java) {
            AnswerStateNormalization.normalizeList(setOf("a", ""), listOf("a"), true)
        }
        assertThrows(IllegalArgumentException::class.java) {
            AnswerStateNormalization.normalizeList(setOf(" "), listOf(), true)
        }
    }

    @Test
    fun encodedNamesAreTheFrozenWireLiterals() {
        assertEquals("answered", AnswerState.ANSWERED.encoded)
        assertEquals("unanswered", AnswerState.UNANSWERED.encoded)
        assertEquals("unknown", AnswerState.UNKNOWN.encoded)
        assertEquals("not_applicable", AnswerState.NOT_APPLICABLE.encoded)
        assertEquals("not_selected", AnswerState.NOT_SELECTED.encoded)
        assertEquals("exhaustive", ListCompleteness.EXHAUSTIVE.encoded)
        assertEquals("incomplete", ListCompleteness.INCOMPLETE.encoded)
        assertEquals("unknown", ListCompleteness.UNKNOWN.encoded)
    }
}
