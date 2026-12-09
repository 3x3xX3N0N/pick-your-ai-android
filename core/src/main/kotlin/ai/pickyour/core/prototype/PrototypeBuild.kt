package ai.pickyour.core.prototype

import ai.pickyour.core.contracts.FrozenCatalogKind

/**
 * An immutable prototype build: at most one synthetic item per slot. It encodes to a short
 * string so a screen can keep it in saved instance state across process death.
 */
class PrototypeBuild private constructor(private val chosen: Map<FrozenCatalogKind, String>) {
    val selections: Map<FrozenCatalogKind, String> get() = chosen
    val isEmpty: Boolean get() = chosen.isEmpty()

    fun itemFor(kind: FrozenCatalogKind): PrototypeItem? = chosen[kind]?.let(PrototypeCatalog::item)

    /** Chooses [itemId] for its own slot, replacing what was there. Unknown ids are rejected. */
    fun choose(itemId: String): PrototypeBuild {
        val item = requireNotNull(PrototypeCatalog.item(itemId)) { "Unknown prototype item" }
        return PrototypeBuild(chosen + (item.kind to item.id))
    }

    fun clear(kind: FrozenCatalogKind): PrototypeBuild = PrototypeBuild(chosen - kind)

    /** Slot order, `kind=id` pairs joined by `;`. */
    fun encode(): String = PrototypeCatalog.slots.mapNotNull { slot ->
        chosen[slot.kind]?.let { "${slot.kind.encoded}=$it" }
    }.joinToString(";")

    override fun equals(other: Any?): Boolean = other is PrototypeBuild && other.chosen == chosen
    override fun hashCode(): Int = chosen.hashCode()
    override fun toString(): String = "PrototypeBuild(${encode()})"

    companion object {
        val EMPTY = PrototypeBuild(emptyMap())
        private const val MAX_ENCODED = 1024

        fun of(vararg itemIds: String): PrototypeBuild = itemIds.fold(EMPTY) { build, id -> build.choose(id) }

        /**
         * Decodes [encode] output. Returns null for anything malformed, including ids that are
         * not in the prototype catalog or that sit under the wrong kind, so a damaged saved
         * state never invents a selection.
         */
        fun decode(text: String?): PrototypeBuild? {
            if (text == null || text.length > MAX_ENCODED) return null
            if (text.isEmpty()) return EMPTY
            val chosen = linkedMapOf<FrozenCatalogKind, String>()
            for (pair in text.split(';')) {
                val parts = pair.split('=')
                if (parts.size != 2) return null
                val kind = FrozenCatalogKind.entries.firstOrNull { it.encoded == parts[0] } ?: return null
                val item = PrototypeCatalog.item(parts[1]) ?: return null
                if (item.kind != kind || kind in chosen) return null
                chosen[kind] = item.id
            }
            return PrototypeBuild(chosen)
        }
    }
}
