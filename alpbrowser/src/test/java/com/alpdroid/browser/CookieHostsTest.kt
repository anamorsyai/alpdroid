package com.alpdroid.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * `browserctl cookies` with no `--domain` asks the cookie store about the hosts it has seen. History is ordered
 * oldest-first, so the host list has to be taken from the newest end: taking the first [cookieHosts] of it used to
 * silently drop the page the user was actually looking at once more than the cap had been seen.
 */
class CookieHostsTest {
    @Test fun `the newest hosts are kept, not the oldest`() {
        val history = (1..300).map { "h$it.test" }
        val hosts = cookieHosts(history, emptyList())
        assertEquals(200, hosts.size)
        assertEquals("h300.test", hosts.first())
        assertTrue(hosts.contains("h101.test"))
        assertTrue(hosts.none { it == "h100.test" })
    }

    @Test fun `open tabs come first and duplicates are dropped`() {
        val hosts = cookieHosts(listOf("a.test", "b.test", "a.test"), listOf("b.test", "c.test"))
        assertEquals(listOf("b.test", "c.test", "a.test"), hosts)
    }

    @Test fun `blank hosts are ignored`() {
        assertEquals(listOf("a.test"), cookieHosts(listOf(""), listOf("a.test", " ")))
    }
}
