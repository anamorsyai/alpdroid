package com.alpdroid.browser

import android.graphics.Bitmap
import android.graphics.Canvas
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebView
import com.alpdroid.browser.ui.browser.ensureTabWebView
import com.alpdroid.browser.ui.browser.normalizeUrl
import java.security.SecureRandom
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume
import org.json.JSONObject

/**
 * Drives the front tab for the control API: element commands, waiting for navigation, screenshots and cookies — so an
 * agent needs no Playwright. Page-side work is JavaScript run through [callAsync]: `evaluateJavascript` cannot await a
 * promise, so each script reports back through [JsBridge] when it settles. Every result is JSON with `"ok"` first;
 * failures are `{"ok":false,"error":...}` so a caller can fail loudly.
 */
class PageAutomation(private val app: AlpBrowserApp) : PageControl {
    private val pending = ConcurrentHashMap<String, CompletableDeferred<String>>()
    private val random = SecureRandom()

    /** Exposed to pages as `__alpbridge`. Only completes a call whose (random, unguessable) id this process issued. */
    inner class JsBridge {
        @JavascriptInterface fun done(id: String, json: String) { pending[id]?.complete(json) }
    }
    val jsBridge = JsBridge()

    private fun fail(message: String) = JSONObject().put("ok", false).put("error", message)

    /** The tab the current control-API request is aimed at (set per request thread by [withTab]); null = the front tab. */
    private val targetTab = ThreadLocal<Int?>()
    private val targetGroup = ThreadLocal<String?>()

    override fun <T> withGroup(group: String?, block: () -> T): T {
        val previous = targetGroup.get()
        targetGroup.set(group)
        try { return block() } finally { targetGroup.set(previous) }
    }

    /** Which tab a command runs in: an explicit `tab` (inside the group, if one is given), else the group's own front tab, else the front tab. */
    private fun pick(wanted: Int?, group: String?): BrowserTab? {
        val holder = app.browserWebViewHolder
        return when {
            wanted != null -> holder.tabs.firstOrNull { it.id == wanted && (group == null || it.group == group) }
            group != null -> holder.groupFront(group)
            else -> holder.active
        }
    }

    override fun <T> withTab(tab: Int?, block: () -> T): T {
        val previous = targetTab.get()
        targetTab.set(tab)
        try { return block() } finally { targetTab.set(previous) }
    }

    private fun noPage(): String {
        val t = targetTab.get(); val g = targetGroup.get()
        return when {
            t != null && g != null -> "tab $t is not open in group '$g'"
            t != null -> "there is no tab $t"
            g != null -> "group '$g' has no open tab: open one with `browserctl --group $g tab new <url>`"
            else -> "no page is open"
        }
    }

    private fun targetOrFront(): BrowserTab? = pick(targetTab.get(), targetGroup.get())

    private suspend fun front(): Pair<BrowserTab, WebView>? {
        val wanted = targetTab.get(); val group = targetGroup.get() // read here, on the request's own thread, before hopping to the main thread
        return withContext(Dispatchers.Main) {
            val tab = pick(wanted, group) ?: return@withContext null
            tab to ensureTabWebView(app, app, tab)
        }
    }

    /** Runs [body] (an async function body) in the page and waits for it to settle. */
    private suspend fun callAsync(wv: WebView, body: String, timeoutMs: Long, tab: BrowserTab? = null, wrap: Boolean = false): JSONObject {
        val seq0 = tab?.navSeq
        val id = ByteArray(12).also { random.nextBytes(it) }.joinToString("") { "%02x".format(it) }
        val done = CompletableDeferred<String>()
        pending[id] = done
        try {
            withContext(Dispatchers.Main) { wv.evaluateJavascript(AutomationJs.asyncWrapper(id, body), null) }
            val raw = withTimeoutOrNull(timeoutMs) { done.await() }
                ?: return fail(
                    if (tab != null && tab.navSeq != seq0) "the page navigated while the command was running (no answer within ${timeoutMs}ms): wait for the navigation, then retry"
                    else "no answer from the page within ${timeoutMs}ms: it may still be loading, or it has no script access")
            val j = JSONObject(raw)
            if (!j.optBoolean("ok")) return fail(j.optString("error", "script failed"))
            val out = JSONObject().put("ok", true)
            val v = j.opt("v")
            if (v is JSONObject && !wrap) v.keys().forEach { out.put(it, v.get(it)) } else out.put("result", v ?: JSONObject.NULL)
            return out
        } finally { pending.remove(id) }
    }

    // ------------------------------------------------------------------------------------------------- commands

    override fun command(args: JSONObject): JSONObject = runBlocking {
        val (tab, wv) = front() ?: return@runBlocking fail(noPage())
        val timeout = args.optLong("timeout", AutomationJs.DEFAULT_TIMEOUT_MS)
        if (args.optString("cmd") in setOf("click", "fill", "type", "text", "attr", "exists", "waitfor", "html") && args.optString("selector").isBlank() && args.optString("cmd") != "html") {
            return@runBlocking fail("selector required")
        }
        callAsync(wv, AutomationJs.commandBody(args), timeout + 4_000, tab)
    }

    override fun eval(js: String, await: Boolean, timeoutMs: Long): JSONObject = runBlocking {
        val (tab, wv) = front() ?: return@runBlocking fail(noPage())
        val seq0 = tab.navSeq
        val host = object : EvalHost {
            override suspend fun send(script: String) {
                withContext(Dispatchers.Main) { wv.evaluateJavascript(script, null) }
            }
            override suspend fun raw(script: String, timeoutMs: Long): Pair<Boolean, String?> {
                var value: String? = null
                val answered = withTimeoutOrNull(timeoutMs) {
                    withContext(Dispatchers.Main) {
                        suspendCancellableCoroutine<Unit> { c -> wv.evaluateJavascript(script) { r -> value = r; if (c.isActive) c.resume(Unit) } }
                    }
                } != null
                return answered to value
            }
            override fun newId(): String {
                val id = ByteArray(12).also { random.nextBytes(it) }.joinToString("") { "%02x".format(it) }
                pending[id] = CompletableDeferred()
                return id
            }
            override suspend fun report(id: String, timeoutMs: Long): String? =
                try { pending[id]?.let { d -> withTimeoutOrNull(timeoutMs) { d.await() } } } finally { pending.remove(id) }
            override suspend fun asyncBody(body: String, timeoutMs: Long): JSONObject {
                return callAsync(wv, body, timeoutMs, tab, wrap = true)
            }
            override fun navigated() = tab.navSeq != seq0
        }
        EvalPlanner(host).run(js, timeoutMs)
    }

    // ------------------------------------------------------------------------------------------------- navigation

    private fun report(tab: BrowserTab, requested: String?, state: String, startedAt: Long, navigated: Boolean = true): JSONObject {
        val status = if (tab.httpStatus > 0) tab.httpStatus else if (tab.lastError == null) 200 else 0
        return JSONObject().put("ok", tab.lastError == null || navigated.not()).put("state", state).put("navigated", navigated)
            .put("url", tab.url).put("title", tab.title).put("status", status)
            .put("redirected", requested != null && stripSlash(requested) != stripSlash(tab.url))
            .put("elapsedMs", System.currentTimeMillis() - startedAt)
            .also { if (tab.lastError != null) it.put("error", tab.lastError) }
    }

    private fun stripSlash(u: String) = u.trimEnd('/')

    /** Waits until [tab] has finished a navigation that started after [afterSeq] (null: any navigation in progress). */
    private suspend fun settle(tab: BrowserTab, wv: WebView, state: String, timeoutMs: Long, afterSeq: Int?, requested: String?, startedAt: Long): JSONObject {
        val deadline = System.currentTimeMillis() + timeoutMs
        var stableSince = 0L
        while (System.currentTimeMillis() < deadline) {
            val navigated = afterSeq == null || tab.navSeq > afterSeq
            var ready = navigated && !tab.loading
            if (!ready && navigated && state == "domcontentloaded") {
                ready = callAsync(wv, "return document.readyState", 2_000).optString("result") != "loading"
            }
            if (ready && state == "networkidle") ready = System.currentTimeMillis() - app.lastRequestAt > 500
            val now = System.currentTimeMillis()
            if (ready) { if (stableSince == 0L) stableSince = now else if (now - stableSince >= 120) return report(tab, requested, state, startedAt) } else stableSince = 0L
            delay(40)
        }
        return fail("timed out after ${timeoutMs}ms waiting for the page ($state): ${tab.url}")
    }

    override fun navigate(url: String, wait: Boolean, state: String, timeoutMs: Long): JSONObject = runBlocking {
        val (tab, wv) = front() ?: return@runBlocking fail(noPage())
        val before = tab.navSeq
        val target = normalizeUrl(url)
        val started = System.currentTimeMillis()
        withContext(Dispatchers.Main) { tab.lastError = null; tab.httpStatus = 0; wv.loadUrl(target) }
        if (!wait) JSONObject().put("ok", true) else settle(tab, wv, state, timeoutMs, before, target, started)
    }

    override fun waitNav(state: String, timeoutMs: Long): JSONObject = runBlocking {
        val (tab, wv) = front() ?: return@runBlocking fail(noPage())
        val started = System.currentTimeMillis()
        if (tab.loading) return@runBlocking settle(tab, wv, state, timeoutMs, null, null, started)
        // Nothing loading right now: give a navigation the caller has just triggered (a click) a moment to begin.
        val seq = tab.navSeq
        val grace = System.currentTimeMillis() + 1_000
        while (System.currentTimeMillis() < grace && tab.navSeq == seq && !tab.loading) delay(40)
        if (tab.navSeq == seq && !tab.loading) report(tab, null, state, started, navigated = false)
        else settle(tab, wv, state, timeoutMs, seq, null, started)
    }

    /** Used when a tab is opened by the API and the caller asked to wait for it. */
    fun awaitLoad(tab: BrowserTab, wv: WebView, timeoutMs: Long) {
        runBlocking { settle(tab, wv, "load", timeoutMs, 0, null, System.currentTimeMillis()) }
    }

    // ------------------------------------------------------------------------------------------------- screenshots

    private class ShotError(message: String) : Exception(message)

    private companion object {
        /** How many screenfuls a whole-page capture may take: each one is a scroll plus a 160ms settle. */
        const val MAX_FULL_PAGE_STEPS = 40
    }

    /** WebView.getScale is a WebView method, so like every other one it may only run on the main thread. */
    @Suppress("DEPRECATION")
    private suspend fun scaleOf(wv: WebView): Float = withContext(Dispatchers.Main) { wv.scale.takeIf { it > 0f } ?: wv.resources.displayMetrics.density }

    private suspend fun drawViewport(wv: WebView): Bitmap = withContext(Dispatchers.Main) {
        Bitmap.createBitmap(wv.width, wv.height, Bitmap.Config.ARGB_8888).also { wv.draw(Canvas(it)) }
    }

    override fun screenshot(selector: String?, fullPage: Boolean, jpeg: Boolean): Pair<ByteArray?, JSONObject?> = runBlocking {
        val (_, wv) = front() ?: return@runBlocking null to fail(noPage())
        val onScreen = withContext(Dispatchers.Main) { wv.width > 0 && wv.height > 0 && wv.isAttachedToWindow && wv.isShown }
        if (!onScreen) return@runBlocking null to fail("the page is not on screen: open AlpBrowser's Browser screen and try again")
        try {
            val bmp = when {
                selector != null -> shotElement(wv, selector)
                fullPage -> shotFull(wv)
                else -> drawViewport(wv)
            }
            val out = java.io.ByteArrayOutputStream()
            if (jpeg) bmp.compress(Bitmap.CompressFormat.JPEG, 85, out) else bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
            out.toByteArray() to null
        } catch (e: ShotError) {
            null to fail(e.message ?: "screenshot failed")
        } catch (e: OutOfMemoryError) {
            null to fail("not enough memory for this screenshot; try without --full-page")
        }
    }

    private suspend fun shotElement(wv: WebView, selector: String): Bitmap {
        val r = callAsync(
            wv,
            "const el=document.querySelector(" + JSONObject.quote(selector) + ");if(!el)throw new Error('no element matches '+" + JSONObject.quote(selector) + ");" +
                "el.scrollIntoView({block:'center',inline:'center'});await new Promise(r=>setTimeout(r,150));const b=el.getBoundingClientRect();return{x:b.left,y:b.top,w:b.width,h:b.height};",
            10_000,
        )
        if (!r.optBoolean("ok")) throw ShotError(r.optString("error"))
        delay(120)
        val full = drawViewport(wv)
        val s = scaleOf(wv)
        val x = (r.getDouble("x") * s).toInt().coerceIn(0, full.width - 1)
        val y = (r.getDouble("y") * s).toInt().coerceIn(0, full.height - 1)
        val w = (r.getDouble("w") * s).toInt().coerceAtMost(full.width - x)
        val h = (r.getDouble("h") * s).toInt().coerceAtMost(full.height - y)
        if (w <= 0 || h <= 0) throw ShotError("the element has no visible size: $selector")
        return Bitmap.createBitmap(full, x, y, w, h)
    }

    private suspend fun shotFull(wv: WebView): Bitmap {
        val m = callAsync(wv, "return{h:Math.max(document.documentElement.scrollHeight,document.body?document.body.scrollHeight:0),vh:window.innerHeight,y:window.scrollY};", 10_000)
        if (!m.optBoolean("ok")) throw ShotError(m.optString("error"))
        val s = scaleOf(wv)
        val docCss = m.getDouble("h")
        val docPx = (docCss * s).toInt().coerceAtLeast(wv.height)
        if (docPx > 30_000 || wv.width.toLong() * docPx > 60_000_000L) throw ShotError("the page is too tall to capture whole (${docCss.toInt()} px); use --selector")
        val out = Bitmap.createBitmap(wv.width, docPx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val step = (m.getDouble("vh") * 0.9).coerceAtLeast(100.0)
        // The loop used to stop at 40 screenfuls whatever the page height, so on a short viewport a tall page was
        // captured with its bottom silently missing — a screenshot that looks like the whole page and is not. The
        // work is still bounded, but a page that needs more than the budget now fails with a message that says so.
        val steps = requiredSteps(docCss, step)
        if (steps > MAX_FULL_PAGE_STEPS) {
            throw ShotError(
                "the page is ${docCss.toInt()} px tall, which needs $steps screenfuls to capture whole (limit $MAX_FULL_PAGE_STEPS); " +
                    "capture a region with --selector instead of getting a picture with the bottom cut off",
            )
        }
        var y = 0.0
        for (i in 0 until steps) {
            val at = callAsync(wv, "window.scrollTo(0,$y);await new Promise(r=>setTimeout(r,160));return window.scrollY;", 10_000)
            val actual = at.optDouble("result", y)
            val part = drawViewport(wv)
            canvas.drawBitmap(part, 0f, (actual * s).toFloat(), null)
            part.recycle()
            y += step
        }
        callAsync(wv, "window.scrollTo(0," + m.getDouble("y") + ");return 0;", 5_000)
        return out
    }

    // ------------------------------------------------------------------------------------------------- cookies

    /** The profile of the front tab ("" for the shared one): cookie commands act on the jar that tab uses. */
    private fun frontProfile(): String = targetOrFront()?.profile.orEmpty()

    private fun cookieManagerFor(profile: String): CookieManager? =
        if (profile.isEmpty()) CookieManager.getInstance() else runBlocking { withContext(Dispatchers.Main) { Profiles.cookieManager(profile) } }

    override fun cookies(domain: String?): JSONObject {
        val profile = frontProfile()
        val cm = cookieManagerFor(profile) ?: return fail("the front tab's profile '$profile' no longer exists")
        val hosts = if (domain != null) listOf(domain.removePrefix(".")) else {
            val fromTraffic = app.transactionStore.transactions.value.map { it.host }
            val fromTabs = app.browserWebViewHolder.tabs.mapNotNull { runCatching { java.net.URI(it.url).host }.getOrNull() }
            cookieHosts(fromTraffic, fromTabs)
        }
        val arr = org.json.JSONArray()
        val seen = HashSet<String>()
        for (h in hosts) {
            val raw = cm.getCookie("https://$h") ?: continue
            raw.split(';').map { it.trim() }.filter { it.contains('=') }.forEach { c ->
                val name = c.substringBefore('='); val value = c.substringAfter('=')
                if (seen.add("$name=$value@$h")) arr.put(JSONObject().put("domain", h).put("name", name).put("value", value))
            }
        }
        val plain = JSONObject().put("ok", true).put("cookies", arr).also { if (profile.isNotEmpty()) it.put("profile", profile) }
        if (profile.isNotEmpty()) return plain.put("note", "These are the cookies of the front tab's profile '$profile' (name and value only; every attribute is available for the shared profile with Remote DevTools on).")
        // With Remote DevTools on, the browser itself can list every attribute (path, expiry, HttpOnly, Secure, SameSite).
        if (app.devtoolsEnabled()) {
            try {
                val full = app.cdpClient.cookies(domain)
                return JSONObject().put("ok", true).put("attributes", true).put("cookies", full)
            } catch (e: Exception) {
                return plain.put("note", "DevTools did not list the attributes (${e.message}); only name and value are shown. Open a page and retry, or run `browserctl cdp` again.")
            }
        }
        return plain.put("note", "Name and value only: turn on Remote DevTools (`browserctl cdp`) to also see path, expiry, HttpOnly, Secure and SameSite. Without --domain, the hosts seen in History and open tabs are checked.")
    }

    override fun setCookie(cookie: CookieSpec): JSONObject {
        val host = cookie.domain?.removePrefix(".") ?: targetOrFront()?.url?.let { runCatching { java.net.URI(it).host }.getOrNull() }
            ?: return fail("no domain given and no page is open")
        val attrs = CookieHeader.build(cookie).getOrElse { return fail(it.message ?: "invalid cookie") }
        val profile = frontProfile()
        val cm = cookieManagerFor(profile) ?: return fail("the front tab's profile '$profile' no longer exists")
        // A Secure cookie needs an https URL to be accepted; the rest go to the scheme of the open page, https by default.
        cm.setCookie("https://$host", attrs)
        cm.flush()
        return JSONObject().put("ok", true).put("domain", host).put("name", cookie.name)
    }
}

/**
 * The hosts `browserctl cookies` asks for when no domain is given: the open tabs first, then the hosts in History
 * newest entry back, de-duplicated and capped at [cap].
 *
 * History holds transactions in the order they were recorded, so the old `(fromTraffic + fromTabs).distinct().take(200)`
 * kept the OLDEST hosts. On a long capture session the page being looked at fell outside that window and its cookies
 * were left out of the answer with nothing saying so; the list is now taken from the newest end.
 */
internal fun cookieHosts(historyHosts: List<String>, tabHosts: List<String>, cap: Int = 200): List<String> =
    (tabHosts + historyHosts.asReversed()).filter { it.isNotBlank() }.distinct().take(cap)

/**
 * Screenfuls needed to cover a page [docCss] tall when each step scrolls [stepCss]: rounded up, and never 0.
 *
 * Kept as a plain function so the arithmetic that decides whether a whole-page capture is possible can be tested
 * without a device: getting it wrong is what produced screenshots with the bottom of the page missing.
 */
internal fun requiredSteps(docCss: Double, stepCss: Double): Int {
    if (stepCss <= 0.0) return Int.MAX_VALUE
    return kotlin.math.ceil(docCss / stepCss).toInt().coerceAtLeast(1)
}
