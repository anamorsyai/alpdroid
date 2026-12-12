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
 * "Open local access" is a convenience for programs the user runs on the phone, not a security
 * boundary: 127.0.0.1 is shared by every app on the device, and LocalAccess.allowed() can only look
 * at the Host header, which any HTTP client sets for itself. So it must not cover the endpoints that
 * hand out the user's captured traffic, their cookies, or a way to run JavaScript in their
 * logged-in page.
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
    private fun call(path: String, token: String? = null): Int = Socket("127.0.0.1", bridge.boundPort).use { s ->
        s.soTimeout = 5000
        val head = StringBuilder("GET $path HTTP/1.1\r\nHost: 127.0.0.1:${bridge.boundPort}\r\n")
        if (token != null) head.append("Authorization: Bearer $token\r\n")
        head.append("\r\n")
        s.getOutputStream().apply { write(head.toString().toByteArray()); flush() }
        val statusLine = BufferedReader(InputStreamReader(s.getInputStream())).readLine() ?: return -1
        statusLine.split(" ")[1].toInt()
    }

    @Test fun openAccessStillAnswersLivenessAndTheCa() {
        assertEquals(200, call("/v1/ping"))
        assertEquals(200, call("/v1/ca"))
    }

    @Test fun openAccessDoesNotHandOutCapturedTraffic() {
        assertEquals(401, call("/v1/history"))
        assertEquals(401, call("/v1/har"))
        assertEquals(401, call("/v1/history/abc"))
        assertEquals(401, call("/v1/history/abc/body/response"))
        assertEquals(401, call("/v1/frames/abc"))
    }

    @Test fun openAccessDoesNotHandOutTheSessionOrRunScriptInIt() {
        assertEquals(401, call("/v1/cookies"))
        assertEquals(401, call("/v1/eval"))
        assertEquals(401, call("/v1/tabs"))
        assertEquals(401, call("/v1/clear?what=all"))
        assertEquals(401, call("/v1/cdp"))
    }

    @Test fun theRealTokenStillWorksForThoseEndpoints() {
        assertEquals(200, call("/v1/history", token = TOKEN))
        assertEquals(200, call("/v1/har", token = TOKEN))
        assertEquals(200, call("/v1/cookies", token = TOKEN))
    }

    private companion object {
        const val TOKEN = "secret-token"
    }
}
