package io.github.bropines.tailscaled.core

import io.github.bropines.tailscaled.core.JoinLink.Parsed
import io.github.bropines.tailscaled.core.JoinLink.Problem
import org.junit.Assert.assertEquals
import org.junit.Test

class JoinLinkTest {
    private fun ok(link: String): JoinLink.Request = (JoinLink.parse(link) as Parsed.Ok).request
    private fun problem(link: String): Problem = (JoinLink.parse(link) as Parsed.Invalid).problem

    @Test
    fun readsTheServerAndKeyAsHeadplaneWritesThem() {
        val r = ok("tailsocks://join?server=https%3A%2F%2Fts.example.com&key=hskey-auth-abc_DEF-123")
        assertEquals("https://ts.example.com", r.server)
        assertEquals("hskey-auth-abc_DEF-123", r.key)
        assertEquals("ts.example.com", r.serverHost)
    }

    @Test
    fun keepsAPathAndPortAndDropsATrailingSlash() {
        assertEquals("https://example.com:8443/headscale", ok("tailsocks://join?server=https://example.com:8443/headscale/&key=hskey-auth-x").server)
    }

    @Test
    fun aServerWithoutSchemeIsHttps() {
        assertEquals("https://ts.example.com", ok("tailsocks://join?server=ts.example.com&key=hskey-auth-x").server)
    }

    @Test
    fun plainHttpOnlyToAPrivateHost() {
        assertEquals("http://192.168.1.10:8080", ok("tailsocks://join?server=http://192.168.1.10:8080&key=hskey-auth-x").server)
        assertEquals(Problem.BAD_SERVER, problem("tailsocks://join?server=http://ts.example.com&key=hskey-auth-x"))
    }

    @Test
    fun anOlderHeadscaleKeyWithoutPrefixIsAccepted() {
        assertEquals("0123456789abcdef0123456789abcdef", ok("tailsocks://join?server=https://h.example&key=0123456789abcdef0123456789abcdef").key)
    }

    @Test
    fun refusesWhatCannotSignIn() {
        assertEquals(Problem.MISSING_SERVER, problem("tailsocks://join?key=hskey-auth-x"))
        assertEquals(Problem.MISSING_KEY, problem("tailsocks://join?server=https://h.example"))
        assertEquals(Problem.BAD_KEY, problem("tailsocks://join?server=https://h.example&key=tskey-api-abc"))
        assertEquals(Problem.BAD_KEY, problem("tailsocks://join?server=https://h.example&key=a%20b"))
        assertEquals(Problem.BAD_SERVER, problem("tailsocks://join?server=https://user:pw@h.example&key=hskey-auth-x"))
        assertEquals(Problem.BAD_SERVER, problem("tailsocks://join?server=ftp://h.example&key=hskey-auth-x"))
    }

    @Test
    fun otherLinksAreNotJoinLinks() {
        assertEquals(Problem.NOT_A_JOIN_LINK, problem("tailsocks://peers"))
        assertEquals(Problem.NOT_A_JOIN_LINK, problem("https://join?server=https://h.example&key=hskey-auth-x"))
        assertEquals(Problem.NOT_A_JOIN_LINK, problem("not a link at all ::"))
    }
}
