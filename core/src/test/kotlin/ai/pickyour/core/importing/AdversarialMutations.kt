package ai.pickyour.core.importing

import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.databind.node.ArrayNode
import com.fasterxml.jackson.databind.node.BooleanNode
import com.fasterxml.jackson.databind.node.DecimalNode
import com.fasterxml.jackson.databind.node.LongNode
import com.fasterxml.jackson.databind.node.NullNode
import com.fasterxml.jackson.databind.node.ObjectNode
import com.fasterxml.jackson.databind.node.TextNode
import java.math.BigDecimal
import java.util.Random

/**
 * Deterministic hostile-input generator for the Android #31 adversarial suite
 * (docs/security/ADVERSARIAL_REVIEW.md). Fixed seeds make every failing case reproducible:
 * a failure message names the seed and iteration, and rerunning the test replays it exactly.
 */
internal object AdversarialMutations {
    val mapper = ObjectMapper()

    /** Planted in hostile inputs; must never appear in any rejection or diagnostic string. */
    const val SECRET_SENTINEL = "secret://synthetic/ADV31-SENTINEL-do-not-echo"

    /** Inert injection payloads: imported data must keep them as plain text, never interpret them. */
    val INJECTION_STRINGS = listOf(
        "<script>alert('adv31')</script>",
        "javascript:alert(document.domain)",
        "'; DROP TABLE drafts; --",
        "\${jndi:ldap://127.0.0.1:1/adv31}",
        "{{7*7}}\${7*7}#{7*7}",
        "../../../../data/data/ai.pickyour.android/shared_prefs/x.xml",
        "%2e%2e%2f%2e%2e%2fetc%2fpasswd",
        "intent://adv31#Intent;scheme=https;end",
        "‮gnp.exe",
        SECRET_SENTINEL,
    )

    private fun replacement(random: Random): JsonNode = when (random.nextInt(10)) {
        0 -> NullNode.instance
        1 -> TextNode("x".repeat(random.nextInt(3) * 9_000))
        2 -> LongNode(-1)
        3 -> LongNode(Long.MAX_VALUE)
        4 -> DecimalNode(BigDecimal("1E+400"))
        5 -> mapper.createArrayNode()
        6 -> mapper.createObjectNode()
        7 -> TextNode(INJECTION_STRINGS[random.nextInt(INJECTION_STRINGS.size)])
        8 -> mapper.createObjectNode().put("unexpected_field", SECRET_SENTINEL)
        else -> BooleanNode.TRUE
    }

    private fun containers(node: JsonNode, out: MutableList<JsonNode> = mutableListOf()): List<JsonNode> {
        if (node.isContainerNode && node.size() > 0) out.add(node)
        node.forEach { containers(it, out) }
        return out
    }

    /** Replaces, removes or adds one value somewhere in [tree]; returns a short case label. */
    fun mutate(tree: ObjectNode, random: Random): String {
        val all = containers(tree)
        val target = all[random.nextInt(all.size)]
        val action = random.nextInt(5)
        if (target is ObjectNode) {
            val names = target.fieldNames().asSequence().toList()
            val name = names[random.nextInt(names.size)]
            when (action) {
                0 -> target.remove(name)
                1 -> target.set<JsonNode>("unexpected_$name", replacement(random))
                else -> target.set<JsonNode>(name, replacement(random))
            }
            return "object:$name:$action"
        }
        target as ArrayNode
        val index = random.nextInt(target.size())
        when (action) {
            0 -> target.remove(index)
            1 -> target.add(replacement(random))
            else -> target.set(index, replacement(random))
        }
        return "array:$index:$action"
    }

    /** One byte-level corruption: overwrite, bit flip, JSON-significant character, or truncation. */
    fun corrupt(bytes: ByteArray, random: Random, protectedPrefix: Int = 0): ByteArray {
        val position = protectedPrefix + random.nextInt(bytes.size - protectedPrefix)
        val changed = when (random.nextInt(4)) {
            0 -> bytes.copyOf().also { it[position] = random.nextInt(256).toByte() }
            1 -> bytes.copyOf().also { it[position] = (it[position].toInt() xor (1 shl random.nextInt(8))).toByte() }
            2 -> bytes.copyOf().also { it[position] = "{}[]\",:\\0-e.\u0000".let { s -> s[random.nextInt(s.length)].code.toByte() } }
            else -> return bytes.copyOf(position)
        }
        // An overwrite that happens to repeat the original byte is not a corruption case.
        if (changed[position] == bytes[position]) changed[position] = (bytes[position].toInt() xor 1).toByte()
        return changed
    }

    /** A JSON object nested [depth] levels deep, built without recursion. */
    fun nested(depth: Int): ByteArray = ("{\"a\":".repeat(depth) + "1" + "}".repeat(depth)).toByteArray()
}
