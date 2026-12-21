package com.alpdroid.app

import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.Base64
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.SynchronousQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.Semaphore
import java.util.concurrent.atomic.AtomicBoolean

/**
 * The "no login on this phone" half of the opencode web server. opencode (v2) has no switch to turn its password
 * off, so this small TCP front door listens where the browser goes (port 4096) and forwards to the real server on a
 * private loopback port, adding the server's login (`Authorization: Basic …`) to requests that come from this phone:
 * the browser on the phone opens `http://127.0.0.1:4096` straight into opencode, no password page.
 *
 * Who is let in without the password:
 *  - only connections that arrive from a loopback address (this phone). A connection from another device on the
 *    Wi-Fi (when [bindAll] is on) is piped through untouched, so the server asks it for the password as usual.
 *  - and only when the request is a same-origin one: its `Host` is 127.0.0.1/localhost:[listenPort] and its `Origin`,
 *    if it has one, is the same, and the browser did not mark it cross-site (Sec-Fetch-Site). A web page open in the
 *    phone's browser that tries to reach the server from another origin, or through a rebound DNS name, gets no login
 *    and therefore a 401.
 * Native apps on the phone that connect to 127.0.0.1 are not told apart from the browser — that is the price of "no
 * login", and why it is a setting.
 *
 * Each proxied request carries `Connection: close` upstream so the next request on a kept-alive browser connection
 * cannot slip past the header injection; a WebSocket upgrade keeps its own connection and is then piped as-is.
 */
class LocalAuthProxy(
    private val listenPort: Int,
    private val upstreamPort: Int,
    private val bindAll: Boolean,
    user: String,
    password: String,
) {
    private val authHeader = "Basic " + Base64.getEncoder().encodeToString("$user:$password".toByteArray())
    /** Two threads per connection at most, plus the accept loop: a runaway number of threads cannot pile up and starve the process. */
    private val pool = ThreadPoolExecutor(0, MAX_CONNECTIONS * 2 + 4, 30, TimeUnit.SECONDS, SynchronousQueue()) { r -> Thread(r, "oc-proxy").apply { isDaemon = true } }
    @Volatile private var server: ServerSocket? = null
    /** At most this many connections at once — a flood from the Wi-Fi (or a local app) cannot exhaust threads and fds. */
    private val slots = Semaphore(MAX_CONNECTIONS)
    /** Of those, at most this many may come from other devices: idle or slow-dripping Wi-Fi peers can never take every
     *  slot, so this phone's own browser (the whole point of the proxy) always has room. */
    private val lanSlots = Semaphore(MAX_LAN_CONNECTIONS)
    private val open = ConcurrentHashMap.newKeySet<Socket>()

    /** The port actually bound (differs from [listenPort] only when that was 0, as in tests). */
    val boundPort: Int get() = server?.localPort ?: -1

    @Synchronized
    fun start() {
        if (server != null) return
        val address = InetAddress.getByName(if (bindAll) "0.0.0.0" else "127.0.0.1")
        val s = ServerSocket()
        s.reuseAddress = true
        s.bind(InetSocketAddress(address, listenPort), 64)
        server = s
        pool.execute {
            while (!s.isClosed) {
                try {
                    val client = s.accept()
                    val fromPhone = (client.remoteSocketAddress as? InetSocketAddress)?.address?.isLoopbackAddress == true
                    if (!slots.tryAcquire()) { runCatching { client.close() }; continue }
                    if (!fromPhone && !lanSlots.tryAcquire()) { slots.release(); runCatching { client.close() }; continue }
                    open += client
                    try {
                        pool.execute {
                            try { handle(client, fromPhone) } finally { open -= client; slots.release(); if (!fromPhone) lanSlots.release() }
                        }
                    } catch (t: Throwable) {
                        // No thread to serve it: give the slot back instead of leaking it (leaked slots are how the front door
                        // ends up refusing everything after a while).
                        open -= client; slots.release(); if (!fromPhone) lanSlots.release(); runCatching { client.close() }
                        throw t
                    }
                } catch (_: Throwable) {
                    // Any failure, including "cannot create thread" (an Error, not an Exception) or out of file descriptors, must
                    // neither end this loop (the port would stay bound but nobody would answer) nor turn it into a busy spin.
                    if (!s.isClosed) try { Thread.sleep(50) } catch (_: InterruptedException) { }
                }
            }
        }
    }

    @Synchronized
    fun stop() {
        runCatching { server?.close() }
        server = null
        // Connections already open (a page's event stream, a WebSocket) end with the server they belong to.
        open.forEach { runCatching { it.close() } } // weakly-consistent iteration: handlers remove themselves while this runs
    }

    private fun handle(client: Socket, fromPhone: Boolean) {
        var upstream: Socket? = null
        try {
            var head: ByteArray? = null
            var firstByte = -1
            if (!fromPhone) {
                // Another device on the Wi-Fi is piped through untouched (the server asks it for the password), but it
                // must still say SOMETHING promptly: a peer that connects and sends nothing would otherwise hold a slot
                // and an upstream connection forever. Once it has sent a byte the timeout is lifted (a WebSocket or an
                // event stream legitimately goes quiet in this direction).
                client.soTimeout = LAN_FIRST_BYTE_TIMEOUT_MS
                firstByte = client.getInputStream().read()
                if (firstByte < 0) { runCatching { client.close() }; return }
                client.soTimeout = 0
            }
            if (fromPhone) {
                // A request head must arrive promptly; a client that connects and sends nothing is dropped. The
                // server is only contacted once there is a request to forward, so idle clients cost it nothing.
                client.soTimeout = HEAD_TIMEOUT_MS
                head = readHead(client.getInputStream()) ?: run { runCatching { client.close() }; return }
                client.soTimeout = 0
            }
            if (head != null && isResetRequest(head, bound())) {
                // The browser-side reset page, served by the front door itself (see resetPage).
                runCatching {
                    client.getOutputStream().write(resetPage())
                    client.getOutputStream().flush()
                    client.close()
                }
                return
            }
            runCatching { client.keepAlive = true; client.tcpNoDelay = true } // a peer that vanished without saying goodbye is eventually noticed
            upstream = Socket().apply { connect(InetSocketAddress("127.0.0.1", upstreamPort), 3000); keepAlive = true; tcpNoDelay = true }
            if (head != null) upstream.getOutputStream().write(rewriteHead(head, bound()))
            else if (firstByte >= 0) upstream.getOutputStream().write(firstByte)
            val up = upstream
            val responded = AtomicBoolean(false)
            val finished = CountDownLatch(1)
            // When the server's answer ends (it closes after each request), close both sides so the loop below,
            // blocked reading the browser, ends too instead of waiting for the browser to hang up.
            pool.execute {
                try { pipe(up.getInputStream(), client) { responded.set(true) } }
                finally {
                    runCatching { client.close() }
                    runCatching { up.close() }
                    finished.countDown()
                }
            }
            pipe(client.getInputStream(), up)
            // The browser is done sending (or gone). If the server is already answering — an event stream, a WebSocket, a download
            // — nobody is listening any more: end it now, instead of leaving a thread and a socket parked on a quiet stream. If it
            // has not answered yet (a client that half-closes after its request), give it time to.
            if (responded.get()) { runCatching { client.close() }; runCatching { up.close() } }
            else finished.await(RESPONSE_GRACE_SECONDS, TimeUnit.SECONDS)
            runCatching { client.close() }
            runCatching { up.close() }
            finished.await(2, TimeUnit.SECONDS)
        } catch (_: Exception) {
            runCatching { client.close() }
            runCatching { upstream?.close() }
        }
    }

    private fun bound(): Int = if (listenPort == 0) boundPort else listenPort

    /**
     * True for `GET /__alpdroid/reset` from this phone's browser (same same-origin checks as the login
     * injection). After an opencode update replaces its web UI wholesale (2.6 did: SolidJS -> a WASM
     * app), a browser can be left with the old UI's service worker, caches and stored sign-in mixed
     * with the new assets, and the page sits on Loading forever. The reset page unregisters the
     * service worker, drops the caches and stored sign-in for this origin, then reopens opencode
     * already signed in — sessions themselves live on the server and are untouched.
     */
    internal fun isResetRequest(head: ByteArray, port: Int): Boolean {
        val end = indexOfBlankLine(head)
        if (end < 0) return false
        val lines = String(head, 0, end, Charsets.ISO_8859_1).split("\r\n")
        val requestLine = lines.firstOrNull() ?: return false
        if (!requestLine.startsWith("GET /__alpdroid/reset ") && !requestLine.startsWith("GET /__alpdroid/reset?")) return false
        val headers = lines.drop(1).filter { ':' in it }.associate { it.substringBefore(':').trim().lowercase() to it.substringAfter(':').trim() }
        val hostOk = headers["host"] in setOf("127.0.0.1:$port", "localhost:$port")
        val origin = headers["origin"]
        val originOk = origin == null || origin in setOf("http://127.0.0.1:$port", "http://localhost:$port")
        val fetchSite = headers["sec-fetch-site"]
        val siteOk = fetchSite == null || fetchSite == "same-origin" || fetchSite == "none"
        return hostOk && originOk && siteOk
    }

    /** The reset page itself: clears this origin's service worker, caches and storage, then reopens opencode signed in. */
    internal fun resetPage(): ByteArray {
        val token = java.net.URLEncoder.encode(authHeader.removePrefix("Basic "), "UTF-8")
        val html = """<!doctype html><html><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
<title>Resetting opencode web…</title></head><body style="font-family:system-ui;padding:2rem">
<p>Clearing the old opencode web page data and reopening…</p>
<script>
(async () => {
  try {
    if (navigator.serviceWorker) {
      const regs = await navigator.serviceWorker.getRegistrations();
      await Promise.all(regs.map(r => r.unregister().catch(() => false)));
    }
  } catch (e) {}
  try {
    if (window.caches) {
      const keys = await caches.keys();
      await Promise.all(keys.map(k => caches.delete(k).catch(() => false)));
    }
  } catch (e) {}
  try { sessionStorage.clear(); } catch (e) {}
  try { localStorage.clear(); } catch (e) {}
  location.replace('/?auth_token=$token');
})();
</script></body></html>"""
        val body = html.toByteArray(Charsets.UTF_8)
        val head = "HTTP/1.1 200 OK\r\nContent-Type: text/html; charset=utf-8\r\nContent-Length: ${body.size}\r\nCache-Control: no-store\r\nConnection: close\r\n\r\n"
        return head.toByteArray(Charsets.ISO_8859_1) + body
    }

    /** Copies [from] to [to] until either side ends, then shuts the destination's output so the peer sees the end. */
    private fun pipe(from: InputStream, to: Socket, onData: (() -> Unit)? = null) {
        val buf = ByteArray(64 * 1024) // the 2.6 web UI streams a ~35 MB WASM bundle through here
        try {
            while (true) {
                val n = from.read(buf)
                if (n < 0) break
                onData?.invoke()
                to.getOutputStream().write(buf, 0, n)
                to.getOutputStream().flush()
            }
        } catch (_: Exception) {
        }
        runCatching { to.shutdownOutput() }
    }

    /** Rewrites a request head (everything up to and including the blank line, plus any body bytes read with it). */
    internal fun rewriteHead(head: ByteArray, port: Int): ByteArray {
        val end = indexOfBlankLine(head)
        val text = String(head, 0, end, Charsets.ISO_8859_1)
        val rest = head.copyOfRange(end + 4, head.size)
        val lines = text.split("\r\n")
        val headers = lines.drop(1).filter { ':' in it }.associate { it.substringBefore(':').trim().lowercase() to it.substringAfter(':').trim() }
        val hostOk = headers["host"] in setOf("127.0.0.1:$port", "localhost:$port")
        val origin = headers["origin"]
        val originOk = origin == null || origin in setOf("http://127.0.0.1:$port", "http://localhost:$port")
        // Browsers say where a request comes from. "cross-site"/"same-site" is another website's page reaching for
        // this server (an <img>, a navigation, a no-cors fetch carry no Origin header but do carry this one).
        val fetchSite = headers["sec-fetch-site"]
        val siteOk = fetchSite == null || fetchSite == "same-origin" || fetchSite == "none"
        val upgrade = headers.containsKey("upgrade")
        // The map above keeps the LAST of any repeated header, while the real server may route on the first. A request
        // that repeats a header the same-origin decision rests on is ambiguous, so it gets no login.
        val names = lines.drop(1).filter { ':' in it }.map { it.substringBefore(':').trim().lowercase() }
        val ambiguous = listOf("host", "origin", "sec-fetch-site").any { n -> names.count { it == n } > 1 }
        val out = ArrayList<String>()
        out += lines[0]
        for (line in lines.drop(1)) {
            val name = line.substringBefore(':').trim().lowercase()
            if (name == "authorization" || name == "connection") continue
            out += line
        }
        if (hostOk && originOk && siteOk && !ambiguous) out += "Authorization: $authHeader"
        out += if (upgrade) "Connection: Upgrade" else "Connection: close"
        return (out.joinToString("\r\n") + "\r\n\r\n").toByteArray(Charsets.ISO_8859_1) + rest
    }

    private companion object {
        const val MAX_CONNECTIONS = 128
        const val MAX_LAN_CONNECTIONS = 64
        const val HEAD_TIMEOUT_MS = 10_000
        const val LAN_FIRST_BYTE_TIMEOUT_MS = 30_000
        const val RESPONSE_GRACE_SECONDS = 30L
    }

    private fun indexOfBlankLine(b: ByteArray): Int {
        for (i in 0..b.size - 4) if (b[i] == 13.toByte() && b[i + 1] == 10.toByte() && b[i + 2] == 13.toByte() && b[i + 3] == 10.toByte()) return i
        return -1
    }

    /** Reads until the end of the request head; null on EOF or an absurdly large head. Keeps any bytes past it. */
    private fun readHead(input: InputStream): ByteArray? {
        val acc = ByteArrayOutputStream()
        val buf = ByteArray(8 * 1024)
        while (acc.size() < 64 * 1024) {
            val n = input.read(buf)
            if (n < 0) return null
            acc.write(buf, 0, n)
            val bytes = acc.toByteArray()
            if (indexOfBlankLine(bytes) >= 0) return bytes
        }
        return null
    }
}
