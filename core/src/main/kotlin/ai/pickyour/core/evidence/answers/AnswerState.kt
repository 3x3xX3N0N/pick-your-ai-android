package ai.pickyour.core.evidence.answers

/**
 * Typed answer-state normalization for Android #27 (evidence and rule semantics).
 *
 * This is the boundary layer the module registry says `core.evidence` owns
 * ("Typed normalization of answer states: answered / unknown / not-applicable /
 * not-selected"): raw string values crossing an API or storage boundary are
 * classified into exactly one state, and nothing else is decided here.
 *
 * Layering, read before using:
 * - A supplied value is preserved verbatim — no case folding, no trimming, no
 *   defaulting. `ANSWERED` means a value was supplied, not that it is valid,
 *   sufficient, or true. Value validity stays with the field schema and the
 *   rule that consumes the answer (`KnownAnswerSchema`, `Cd1RulePolicy`).
 * - The literal string "unknown" is never a known fact: it normalizes to
 *   `UNKNOWN`, never to `ANSWERED`. The same holds for the other sentinels.
 *   Only the exact lowercase sentinels fold; "Unknown", "UNKNOWN" and
 *   " unknown" are distinct supplied values, not the sentinel.
 * - This is intentionally NOT a mapping onto `Cd1State`. CD-1 is a versioned
 *   research profile (cd1-0.2) whose wire states are provided / unknown /
 *   missing / withheld / not_applicable, and its API does not add
 *   `not_selected` as a sixth wire state (see docs/ANSWER_PROFILE.md).
 *   The #27 boundary vocabulary (answered / unanswered / not-selected) is
 *   separate; conflating the two layers would misread both.
 * - Evidence grade, candidate verdict, rule outcome and severity are never
 *   derived here. Normalization outputs a state and, for `ANSWERED`, the
 *   verbatim value — nothing else. Callers assign grade, verdict, outcome
 *   and severity separately, exactly as `Cd1Finding` keeps candidate verdict
 *   and evidence grade out of rule evaluation.
 * - Frozen v1 is untouched: this normalizes local reads of boundary values,
 *   never the imported contracts, schemas, or their bytes.
 */
enum class AnswerState(val encoded: String) {
    ANSWERED("answered"),
    UNANSWERED("unanswered"),
    UNKNOWN("unknown"),
    NOT_APPLICABLE("not_applicable"),
    NOT_SELECTED("not_selected");

    /**
     * Only a known value can pass a rule. An unknown string or unanswered
     * field cannot pass simply because it exists; not-applicable and
     * not-selected cannot pass either. Passing still requires the consuming
     * rule to accept the actual value — this gate is necessary, not sufficient.
     */
    fun canPass(): Boolean = this == ANSWERED
}

/**
 * A normalized boundary value: a state, and the verbatim known value only
 * when `ANSWERED`. Every other state carries no value — there is nothing
 * known to carry, and inventing one would certify an unknown as a fact.
 */
data class NormalizedAnswer(val state: AnswerState, val value: String?) {
    init {
        require((state == AnswerState.ANSWERED) == (value != null)) {
            "ANSWERED carries the verbatim value; every other state carries no value"
        }
    }
}

/** Completeness of the list a set of answers was read from. Never inferred. */
enum class ListCompleteness(val encoded: String) {
    EXHAUSTIVE("exhaustive"),
    INCOMPLETE("incomplete"),
    UNKNOWN("unknown"),
}

/**
 * One normalized list read: a state per item, and the completeness the caller
 * declared for the list. Items observed but not declared are kept as
 * `ANSWERED` with their verbatim value — the normalizer never silently drops
 * supplied data; unexpected values are the caller's to reconcile.
 */
data class NormalizedList(val states: Map<String, NormalizedAnswer>, val completeness: ListCompleteness)

object AnswerStateNormalization {
    /**
     * Classify one raw boundary value.
     * - absent / JSON null -> UNANSWERED (never asked, never supplied)
     * - the exact literal "unknown" -> UNKNOWN (a stated unknown, not a fact)
     * - the exact literal "not_applicable" -> NOT_APPLICABLE
     * - the exact literal "not_selected" -> NOT_SELECTED
     * - anything else, including "" and whitespace -> ANSWERED with the
     *   verbatim value (supplied; the schema and rule judge its validity)
     */
    fun normalize(raw: String?): NormalizedAnswer = when (raw) {
        null -> NormalizedAnswer(AnswerState.UNANSWERED, null)
        "unknown" -> NormalizedAnswer(AnswerState.UNKNOWN, null)
        "not_applicable" -> NormalizedAnswer(AnswerState.NOT_APPLICABLE, null)
        "not_selected" -> NormalizedAnswer(AnswerState.NOT_SELECTED, null)
        else -> NormalizedAnswer(AnswerState.ANSWERED, raw)
    }

    /**
     * Classify every declared item against what was observed.
     * - declared null -> no states; completeness UNKNOWN (nothing declared).
     * - observed null -> every declared item UNKNOWN; completeness UNKNOWN
     *   (no list was supplied at all, so nothing about it is known).
     * - observed present: present items are ANSWERED; an omitted item is
     *   NOT_SELECTED only when the caller declares the list exhaustive,
     *   otherwise UNKNOWN — unmarked-list omission stays unknown.
     * - observed items outside the declared set are kept as ANSWERED.
     * Declared item names must be non-blank; a blank name can never be observed.
     */
    fun normalizeList(
        declared: Set<String>?,
        observed: List<String>?,
        exhaustive: Boolean?,
    ): NormalizedList {
        if (declared == null) return NormalizedList(emptyMap(), ListCompleteness.UNKNOWN)
        require(declared.none { it.isBlank() }) { "Declared item names must be non-blank" }
        if (observed == null) {
            return NormalizedList(
                declared.associateWith { NormalizedAnswer(AnswerState.UNKNOWN, null) },
                ListCompleteness.UNKNOWN,
            )
        }
        val present = observed.toSet()
        val states = LinkedHashMap<String, NormalizedAnswer>()
        for (item in declared) {
            states[item] = if (item in present) NormalizedAnswer(AnswerState.ANSWERED, item)
            else if (exhaustive == true) NormalizedAnswer(AnswerState.NOT_SELECTED, null)
            else NormalizedAnswer(AnswerState.UNKNOWN, null)
        }
        for (extra in observed) {
            if (extra !in states) states[extra] = NormalizedAnswer(AnswerState.ANSWERED, extra)
        }
        val completeness = when (exhaustive) {
            true -> ListCompleteness.EXHAUSTIVE
            false -> ListCompleteness.INCOMPLETE
            null -> ListCompleteness.UNKNOWN
        }
        return NormalizedList(states, completeness)
    }
}
