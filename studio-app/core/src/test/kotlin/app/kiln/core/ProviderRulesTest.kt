package app.kiln.core

import app.kiln.core.chat.ProcessingLocation.Cloud
import app.kiln.core.chat.ProcessingLocation.Lan
import app.kiln.core.chat.ProviderRules
import app.kiln.core.chat.ProviderRules.UrlCheck
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull

class ProviderRulesTest {
    @Test fun `lan accepts private addresses over http`() {
        for (u in listOf("http://192.168.1.20:11434/v1", "http://10.0.0.5:8080/v1/", "http://desktop.local:1234/v1", "http://nas:8000/v1", "http://172.20.1.1/v1"))
            assertIs<UrlCheck.Ok>(ProviderRules.checkBaseUrl(u, Lan), u)
        assertEquals(UrlCheck.Ok("http://10.0.0.5:8080/v1"), ProviderRules.checkBaseUrl("http://10.0.0.5:8080/v1/", Lan))
    }

    @Test fun `lan rejects public hosts`() {
        assertIs<UrlCheck.Invalid>(ProviderRules.checkBaseUrl("http://8.8.8.8/v1", Lan))
        assertIs<UrlCheck.Invalid>(ProviderRules.checkBaseUrl("https://api.example.com/v1", Lan))
        assertIs<UrlCheck.Invalid>(ProviderRules.checkBaseUrl("http://172.32.0.1/v1", Lan))
    }

    @Test fun `cloud requires https and no embedded credentials`() {
        assertIs<UrlCheck.Ok>(ProviderRules.checkBaseUrl("https://api.example.com/v1", Cloud))
        assertIs<UrlCheck.Invalid>(ProviderRules.checkBaseUrl("http://api.example.com/v1", Cloud))
        assertIs<UrlCheck.Invalid>(ProviderRules.checkBaseUrl("https://user:pw@api.example.com/v1", Cloud))
        assertIs<UrlCheck.Invalid>(ProviderRules.checkBaseUrl("ftp://x/v1", Cloud))
        assertIs<UrlCheck.Invalid>(ProviderRules.checkBaseUrl("not a url", Cloud))
    }

    @Test fun `limits`() {
        val l = ProviderRules.Limits(10, 1000)
        assertNull(ProviderRules.limitReason(l, ProviderRules.Used(9, 999)))
        assertEquals("Daily request limit (10) reached.", ProviderRules.limitReason(l, ProviderRules.Used(10, 0)))
        assertNull(ProviderRules.limitReason(ProviderRules.Limits(0, 0), ProviderRules.Used(999, 999_999)))
        assertEquals(3, ProviderRules.estimateTokens("hello world"))
    }
}

class MessageTreeTest {
    data class M(val id: String, val parent: String?, val t: Long)
    private fun tree(vararg m: M) = app.kiln.core.chat.MessageTree(m.toList(), { it.id }, { it.parent }, { it.t })

    @Test fun `thread follows the active leaf and branches are siblings`() {
        // u1 -> a1 ; u1 -> a1b (regenerated) -> u2
        val t = tree(M("u1", null, 1), M("a1", "u1", 2), M("a1b", "u1", 3), M("u2", "a1b", 4))
        assertEquals(listOf("u1", "a1"), t.thread("a1").map { it.id })
        assertEquals(listOf("u1", "a1b", "u2"), t.thread("u2").map { it.id })
        assertEquals(listOf("a1", "a1b"), t.siblings("a1").map { it.id })
        assertEquals("u2", t.latestLeafUnder("a1b"))
        assertEquals("a1", t.latestLeafUnder("a1"))
        assertEquals(listOf("u1", "a1b", "u2"), t.thread(null).map { it.id })
        assertEquals(listOf("u1", "a1b", "u2"), t.thread("missing").map { it.id })
    }

    @Test fun `cycles cannot loop forever`() {
        val t = tree(M("a", "b", 1), M("b", "a", 2))
        assertEquals(2, t.thread("a").size)
    }
}
