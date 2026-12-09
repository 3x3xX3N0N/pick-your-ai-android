package ai.pickyour.core.navigation

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.net.URI

/**
 * Android #31 cases ADV-NAV-01..03: untrusted external navigation (threat model T07).
 * Generates every combination of hostile scheme, authority and tail fragments, so a new
 * parser-confusion idea is one list entry, and checks accepted links with a second parser.
 */
class ExternalLinkAdversarialTest {
    private val host = "synthetic.example"
    private val policy = ExternalLinkPolicy(setOf(host))

    private val schemes = listOf("https://", "HTTPS://", "http://", "https:/", "https:", "https:///", "//", "javascript://",
        "file://", "content://", "intent://", "android-app://", "ftp://", "wss://", "data://", "https%3A//", "\thttps://")
    private val authorities = listOf(host, "SYNTHETIC.EXAMPLE", "$host:443", "$host:80", "$host:", "$host.", "$host..",
        "evil.test", "$host.evil.test", "evil-$host", "evil.test@$host", "$host@evil.test", "user:pw@$host",
        "$host%40evil.test", "$host%2f@evil.test", "$host;@evil.test", "[::1]", "127.0.0.1", "0x7f.1", "2130706433",
        "xn--synthtic-b1a.example", "synthetic.example\u0000", "synthetic.examplе", "$host\\@evil.test", "")
    private val tails = listOf("", "/", "/source?id=1#top", "?next=https://evil.test", "#@evil.test", "/..%2f..%2f",
        "/%0d%0aSet-Cookie:x", "/‮", "/a b", "?q=${"x".repeat(5_000)}")

    @Test fun `ADV-NAV-01 every generated hostile combination is rejected and every candidate is unambiguous`() {
        var candidates = 0
        for (scheme in schemes) for (authority in authorities) for (tail in tails) {
            val raw = scheme + authority + tail
            val decision = policy.inspect(raw)
            if (decision !is LinkDecision.Candidate) {
                assertFalse(decision.toString().contains("evil"), raw)
                continue
            }
            candidates++
            val uri = decision.link.uri
            assertEquals("https", uri.scheme.lowercase(), raw)
            assertEquals(host, uri.host.lowercase(), raw)
            assertNull(uri.rawUserInfo, raw)
            assertTrue(uri.port == -1 || uri.port == 443, raw)
            // Second parser: java.net.URL must agree on the destination authority.
            val url = URI(uri.toString()).toURL()
            assertEquals(host, url.host.lowercase(), raw)
            assertNull(url.userInfo, raw)
            assertEquals("ExternalLink", decision.link.toString())
        }
        // Only the two https spellings x three exact host spellings x the seven printable-ASCII
        // tails survive (42). Percent-encoded tails and foreign query values belong to the destination.
        assertEquals(2 * 3 * 7, candidates)
        listOf("https://$host/", "HTTPS://SYNTHETIC.EXAMPLE/source?id=1#top", "https://$host:443/").forEach {
            assertTrue(policy.inspect(it) is LinkDecision.Candidate, it)
        }
    }

    @Test fun `ADV-NAV-02 private query values and fragments never appear in decisions`() {
        val secret = "secret-token-ADV31"
        val candidate = policy.inspect("https://$host/share?token=$secret#$secret") as LinkDecision.Candidate
        assertFalse(candidate.toString().contains(secret))
        assertFalse(candidate.link.toString().contains(secret))
        listOf("https://$secret@$host/", "http://$host/?t=$secret", "javascript:$secret", "https://$host/${"a".repeat(5000)}$secret")
            .forEach { assertFalse(policy.inspect(it).toString().contains(secret), it) }
    }

    @Test fun `ADV-NAV-03 the default policy admits no destination at all`() {
        val closed = ExternalLinkPolicy(emptySet())
        for (scheme in schemes) for (authority in authorities) {
            assertTrue(closed.inspect("$scheme$authority/") is LinkDecision.Rejected, "$scheme$authority/")
        }
    }
}
