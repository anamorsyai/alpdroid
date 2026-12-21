package com.alpdroid.browser

import com.alpdroid.proxy.TransactionStore
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.Socket
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

/**
 * "Open local access" is the owner's design: programs on this phone use the browser with no token
 * at all (tokens are only for other devices, and this port never leaves 127.0.0.1). The one thing
 * it must still refuse is a web page: pages always send Origin/Sec-Fetch-* headers, and a
 * DNS-rebinding page carries the attacker's name in Host.
 */
class BrowserBridgeOpenAccessTest {
    private lateinit var bridge: BrowserBridge

    @Before fun setUp() {
        bridge = BrowserBridge(
            token = TOKEN,
            store = TransactionStore(),
            intercept = InterceptController(),
            proxyPort = { 8890 },
            caPem = { "PEMDATA" },
            onNavigate = {},
            onEvalJs = { "\"x\"" },
            onResend = { BrowserBridge.ResendResponse(200, emptyList(), null) },
            scopeGet = { emptyList() },
            scopeSet = {},
            console = ConsoleBuffer(),
            modeGet = { "bugbounty" },
            modeSet = {},
            onClear = {},
            preferredPort = 0,
            appVersion = "9.9",
            openAccess = { true },
        )
        bridge.start()
    }

    @After fun tearDown() = bridge.stop()

    /**
     * Exactly what another app on the phone can send: no token, and a Host header naming loopback
     * (the one thing [LocalAccess] checks).
     */
    private fun call(path: String, token: String? = null, extraHeaders: String = ""): Int = Socket("127.0.0.1", bridge.boundPort).use { s ->
        s.soTimeout = 5000
        val head = StringBuilder("GET $path HTTP/1.1\r\nHost: 127.0.0.1:${bridge.boundPort}\r\n")
        if (token != null) head.append("Authorization: Bearer $token\r\n")
        head.append(extraHeaders)
        head.append("\r\n")
        s.getOutputStream().apply { write(head.toString().toByteArray()); flush() }
        val statusLine = BufferedReader(InputStreamReader(s.getInputStream())).readLine() ?: return -1
        statusLine.split(" ")[1].toInt()
    }

    @Test fun openAccessStillAnswersLivenessAndTheCa() {
        assertEquals(200, call("/v1/ping"))
        assertEquals(200, call("/v1/ca"))
    }

    @Test fun openAccessNeedsNoTokenForLocalPrograms() {
        // The whole point of the setting: a terminal/agent program on the phone just works.
        assertEquals(200, call("/v1/history"))
        assertEquals(200, call("/v1/har"))
        assertEquals(200, call("/v1/mode"))
        // /v1/tabs has no tabs host in this test (404), but it must not be an auth refusal.
        assertEquals(404, call("/v1/tabs"))
    }

    @Test fun openAccessStillRefusesWebPages() {
        // What a page (or a DNS-rebinding site) sends: Origin / Sec-Fetch-* headers.
        assertEquals(401, call("/v1/history", extraHeaders = "Origin: https://evil.test\r\n"))
        assertEquals(401, call("/v1/eval", extraHeaders = "Sec-Fetch-Site: cross-site\r\n"))
        assertEquals(401, call("/v1/cookies", extraHeaders = "Sec-Fetch-Mode: cors\r\n"))
    }

    @Test fun theRealTokenStillWorksForThoseEndpoints() {
        assertEquals(200, call("/v1/history", token = TOKEN))
        assertEquals(200, call("/v1/har", token = TOKEN))
        assertEquals(200, call("/v1/mode", token = TOKEN))
    }

    private companion object {
        const val TOKEN = "secret-token"
    }
}
