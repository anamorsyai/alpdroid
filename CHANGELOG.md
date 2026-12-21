# Changelog

## 1.8.3 — OpenCode 2.6 web, quieter defaults, open local access restored

- **opencode web with opencode 2.6**: the new web UI pairs by token (cookies are gone) and is a ~35 MB WASM app. "Open in browser" now always opens the signed-in `?auth_token=` link, even through the no-login front door, so the page's own auth state matches the proxy's. If the page sits on Loading after an opencode update replaced its UI, Settings → Network & SSH now has **"opencode page stuck on Loading? Reset it"** — it clears the old UI's service worker, caches and stored sign-in for 127.0.0.1:4096 and reopens opencode signed in (sessions live on the server and are untouched). The restart watchdog now probes the authenticated API, not just the page shell, and the front door streams the big WASM bundle with larger buffers.
- **Agents no longer hear about AlpBrowser by default.** "Let agents use AlpBrowser (browserctl)" is off on a fresh install: no browser section in the AGENTS.md note, no `browserctl` in the terminal, until you switch it on. A saved choice is kept. (The opencode web auto-start switch was already off by default; it only auto-starts after you turn it on.)
- **Browser: open local access is open again** (AlpBrowser 0.6.16). 1.8.2 narrowed "no token needed on this phone" to the liveness check and the CA certificate, which contradicted the setting, its label, and the agent note. With the setting on, programs on the phone — terminal, agent, Playwright, DevTools — use AlpBrowser with no token, while web pages are still refused; turn it off to require the token everywhere. Intercept holds now live long enough to be resolved (the proxy gave up at 30 s, before the 60 s auto-forward).
- **Backups no longer carry AlpBrowser's control token** (`etc/alpdroid/alpbrowser.env` joins the never-backed-up list). The Backup & Storage screen no longer duplicates itself after taking/deleting a snapshot, and deleting a snapshot asks first.
- **File manager**: copying, moving or zipping a folder it cannot read now fails loudly naming the folder, instead of silently leaving its contents out (a move could then delete the original).
- **`alpctl devices` works**, and `alpctl github` / the git credential helper keep working when no screen is open.
- Dependencies: BouncyCastle 1.78.1 → 1.87 and org.json 20240303 → 20261213, and Dependabot now watches Gradle as well as GitHub Actions.

## 1.8.2 — Backups you can trust, and a browser that keeps captures to itself

- Backups no longer lose data quietly. A path or symlink target longer than the old 100-byte limit used to be cut short, which restored a file under a shorter name or a link pointing somewhere else; long paths now come back intact. Each file also keeps its own modification time instead of every file in the archive carrying the backup's timestamp, so tools that compare times (`make`, `git`, `apk`, `find -newer`) see the right thing after a restore.
- A backup now fails loudly when it cannot read a directory: it names the path, says the archive was not written, and shows that on screen instead of only in a log. Previously it finished "successfully" with everything under that directory missing from it. If a backup refuses to run after this update, the message tells you which directory to fix.
- Snapshots: two taken in the same second used to land on one file, with the second replacing the first. Both are kept now.
- A restore that fails part way, such as on a damaged archive, no longer leaves a half-extracted copy of Alpine sitting in app storage.
- Installing or updating Alpine now handles archives with paths longer than 100 bytes. The old extractor either placed such a file in the wrong directory or refused the archive.
- Browser: with "no token needed on this phone" turned on, any other app on the phone could read captured traffic, cookies and the logged-in session through the control API, and attach to the DevTools port. Open access now covers only the liveness check and the CA certificate; everything else needs the token, which `browserctl` already carries. Captured evidence (saved pages, HAR files, screenshots) is no longer written world-readable: it is readable by you alone.
- Browser: `cookies` without a domain now answers for the sites you have actually been using rather than the oldest ones it happened to see, and a full-page screenshot of a very tall page now says it cannot capture the whole thing instead of quietly returning a picture with the bottom cut off.

## 1.8.1 — Settings split, Arabic, snapshots, session recording

- Settings is no longer one 5,000-line activity: each category builds its own screen from its own file, so a change to one screen can't break another. `MainActivity` is down to about 4,100 lines. No behaviour change.
- The settings list text now comes from string resources, with an Arabic translation, so a phone set to Arabic shows the settings front door in Arabic. (The app-wide RTL layout flip is still to come; labels render right-to-left inside each row already.)
- Snapshots: Backup & Storage can take a point-in-time copy of Alpine and restore it, which is the cheap way back from an `apk upgrade` that goes wrong. The newest five are kept, restoring replaces the Alpine filesystem and leaves `/sdcard` alone, and a damaged snapshot never touches the live install.
- Session recording: Settings -> Sessions & Background can record the active terminal session to an asciicast v2 `.cast` file, replayable with `asciinema play`. Files land in the app's `AlpDroidRecordings` folder, visible over USB.

## 1.8.0 — Android 15/16 readiness

- Targets Android 16 (API 36): `compileSdk`/`targetSdk` go from 34 to 36 in both apps, with AGP 8.11.0 (the release that supports API 36). Play has required API 36 for updates since August 2026, and apps below 35 stop being visible to new users on newer devices.
- Back button keeps working on Android 15+: with predictive back on by default for apps targeting 35+, the system no longer calls `onBackPressed()`, so Back would have left the app instead of closing a sheet or stepping up a directory. The same logic now runs through the framework's `OnBackInvokedCallback` (API 33+), with the old path kept for older releases.
- System bars: the status/navigation bar colors are guarded to API 34 and below (Android 15 ignores them and draws edge-to-edge, which this app already did), and the bar icon appearance is set explicitly so the chrome looks the same on every version.
- The native `pty_bridge` helper is linked 16 KB page-aligned, ahead of Play's February 2027 requirement for 16 KB support.
- CI now also runs `lint` and builds the release variant (R8/shrinking) on every pull request, instead of only inside the release workflow.
- Fixed a lint error in AlpBrowser's userscript installer: the byte-order mark it strips is written as an escape instead of a literal BOM character in the source.

## 1.7.103 — Bottom inset

- Bottom sheets (Files/Sessions/Settings) now respect the system navigation-bar inset, so the last row is fully visible and reachable instead of hiding behind the nav buttons.

## 1.7.102 — Sheet dismiss

- Tapping the terminal while a bottom sheet (Files/Settings) is open now dismisses the sheet instead of opening the keyboard.

## 1.7.101 — Aurora polish

- Aurora Phase 2 polish: the file browser and settings sheets rest at half height instead of full height, and the now-unused drawerlayout dependency is removed.
- Screenshot fixes from device testing: the sheets are no longer clipped under the status bar (they now use the real status-bar inset), the four bottom-nav pills are equal width with one line each, the extra-keys row fits with CTRL visible, and there is no dead gap between the extra-keys row and the keyboard when it opens.
- Extra keys: SHIFT added (xterm semantics — letters go uppercase, Tab goes back-tab, arrows/Home/End/Delete send the Shift modifier — same tap-to-arm toggle as CTRL/ALT) and DEL added (forward-delete, ESC[3~); the settings label now lists ESC / TAB / CTRL / ALT / SHIFT / DEL.

## 1.7.100 — Aurora Glass Phase 2: bottom navigation

- The two side drawers are gone: navigation is now a one-handed glass bottom bar (Terminal / Files / Sessions / Settings), and the file browser and settings open as bottom sheets. All existing functions are still reachable, and the extra-keys row and terminal behaviour are unchanged.

## 1.7.99 — Real-bug fixes + Aurora Glass design

- Terminal: fixed the statusPoller leak, the ready-gate counter leak that could block closing the last tab, PtySession destroy races, the search executor race, guest-file write races, wake-lock fallback, and several smaller leaks and correctness bugs.
- Proxy and AlpBrowser: WebSocket memory is now inside the history budget, stale-connection retries are idempotent-only, interceptors have a timeout, hop-by-hop headers are stripped, request targets are validated, TLS handshakes time out, SSL checks now verify hostname and dates, rules match on dot boundaries with precompiled regex, intercept holds expire, and the CDP pool is bounded.
- Design: Aurora Glass — new teal-to-violet palette tokens, floating glass tab bar and extra-keys row, rounder dialogs and buttons, and a new Aurora terminal theme (optional; Alpine stays the default).
- CI now also runs the core-proxy and AlpBrowser unit tests and builds the AlpBrowser debug APK.

## 1.7.98 — A browser toggle for agents (AlpDroid only)

- New switch in Settings → Agent access & GitHub: "Let agents use AlpBrowser (browserctl)". On (the default, today's behavior) coding assistants are told AlpBrowser exists and every tab gets the `browserctl` command, already signed in. Off, nothing in the environment mentions the browser at all: the AGENTS.md/CLAUDE.md note loses its browser section (also from `alpctl about`), and `browserctl` with its token file is removed from the terminal — an assistant only learns of AlpBrowser if you tell it yourself. Switching back on restores everything.
- The Guide has a short "The browser toggle" section explaining both sides.

## 1.7.97 — Intercept over the Browser (AlpBrowser 0.6.15)

- The whole Intercept screen opens over the Browser: a round floating button over the page (drag it anywhere) opens Held, History, Rules, Scope and Options as a full-screen panel, and "Back to the page" returns to the same, still-loaded page, so switching between browsing and intercepting is one tap each way. The button is orange with a count while Intercept is on and messages are paused; a long press turns Intercept on or off without opening the panel. Nothing is added to the toolbar.

## 1.7.96 — Long bodies shown in Intercept, Repeater and History (AlpBrowser 0.6.14)

- Intercept: a held request or response with a long body (over 60,000 characters) used to show no body at all, only a note. It is now shown read-only, a screenful at a time with "Show more" and "Copy body", and is still forwarded unchanged. The Repeater keeps such a body as well (shown read-only, sent as it is unless you type a replacement) instead of dropping it when a request is sent there from the Intercept. `browserctl pending` also returns each body as readable text (`bodyText`).
- Proxy and Repeater: a long text response is shown as text again. A single stray control byte, or one byte that is not valid UTF-8 (a page in Latin-1 or windows-1252), anywhere in a long body used to turn the whole body into "[binary body]". The body is now decoded with its declared charset, a stray control byte is shown as a dot, and only real binary (images, fonts, archives, or a body full of control bytes) stays "[binary body]".

## 1.7.95 — opencode web stays up

- opencode web no longer stops after a while: the login-free front door used to leave a parked thread and two sockets behind every page or tab that was closed (and had no limit on them), until it could no longer accept anything while the server itself kept running. Abandoned connections are now closed at once, threads are capped, and a failure to start a thread can no longer end the accept loop.
- opencode web is also restarted when the server process stays alive but stops answering (about a minute without an HTTP reply), and the restart messages now say how long it had been running.

## 1.7.94 — Tab groups for parallel agents (AlpBrowser 0.6.13)

- Tab groups: `browserctl --group <name> ...` gives each agent its own isolated set of tabs. A group has its own cookies and storage, its own front tab that never moves the tab on screen, and its own console; `clear` inside a group touches only that group; `group list` and `group close <name>` manage them. A group's tabs are refused to other groups, and if the WebView cannot provide separate profiles no group tab is opened.
- Several agents can now use AlpBrowser at the same time: `browserctl --tab <id> <command>` aims any page command (navigate, eval, click, fill, text, html, waitfor, waitnav, shot, cookies, setcookie, console) at one tab instead of the tab in front, and `cookies` follows that tab's profile. `console --tab` shows only that tab's messages, and clearing it clears only that tab's.

## 1.7.93 — AlpBrowser icon (AlpBrowser 0.6.12)

- The AlpBrowser icon: the globe now sits exactly in the middle, with the AlpDroid badge as a small mark on its lower-right edge.

## 1.7.92 — Proxy and browser reliability fixes (AlpBrowser 0.6.11)

- Proxy: a response that the server cuts short is now reported as an error instead of being passed on as a complete download; response trailers no longer corrupt the next response on a reused connection; `ws://` upgrades keep their `Connection: Upgrade` header; non-ASCII bytes in headers are forwarded unchanged; a HEAD request to an event-stream URL no longer hangs.
- AlpBrowser: turning intercept off (for example by switching to web-dev mode) releases the requests it was holding; a pop-up opened from a profile tab stays in that profile; the first-launch certificate can no longer be generated twice at once; the page status resets on every navigation; the Remote DevTools listener survives a transient accept error; a malformed request no longer drops the connection without an answer; and an SSL error is accepted only when the certificate is proven to be signed by AlpBrowser's own CA while Capture is on.
- Updates: a damaged delta patch can no longer overrun its bounds; a failed or cancelled backup removes its partial file; deltas that are not meaningfully smaller than the APK are no longer published.
- `browserctl`: `cdp off` and `exists` report an unreachable AlpBrowser with exit code 2, and `waitnav --state` is validated.

## 1.7.91 — AlpBrowser updates are always found

- The AlpBrowser update check no longer misses a new version: GitHub lists releases out of version order (0.6.10 appeared below 0.6.2), so the check now looks at every release and offers the highest version.

## 1.7.90 — Profile deletion that works (AlpBrowser 0.6.10)

- `browserctl profile delete` works right after the tab is closed. When the browser engine still holds the profile, it is emptied and hidden at once (its name can be reused immediately) and removed from disk at the next start.

## 1.7.89 — Icon centring and profile deletion fix (AlpBrowser 0.6.9)

- The AlpBrowser icon is centred: the globe and its badge now sit on the middle of the icon.
- `browserctl profile delete` no longer reports "a tab is still using it" after the tab was closed: it waits a few seconds for the engine to release the profile before giving up.

## 1.7.88 — Per-tab profiles, cookie attributes, WebSocket and event-stream capture (AlpBrowser 0.6.8)

- `browserctl tab new --profile <name>` opens a tab with its own cookies and storage, so two logins can be tested side by side; `profile list` and `profile delete` manage them, and `cookies` / `setcookie` follow the front tab's profile. If the WebView cannot provide a separate profile, no tab is opened.
- `browserctl cookies` lists every attribute of a cookie (domain, path, expiry, HttpOnly, Secure, SameSite) while Remote DevTools is on.
- WebSocket messages and Server-Sent Events are now captured: each connection is one History entry, and `browserctl frames <id>` lists its messages in both directions (text or base64), with timestamps. Event streams are passed on as they arrive instead of being held back until they end, so pages that use them work with Capture on.

## 1.7.87 — Screenshots of one element or the whole page (AlpBrowser 0.6.7)

- `browserctl shot --selector` and `shot --full-page` work: they no longer stop with a "WebView method called on the wrong thread" error. A screenshot that fails now says why.

## 1.7.86 — Coloured requests and responses (AlpBrowser 0.6.6)

- In History and the Repeater, requests and responses are now coloured in the app's palette: the method in yellow, status codes in green, blue or red, header names in the accent colour, and JSON and HTML in code colours (keys and tags blue, strings green, numbers yellow, true / false / null in the accent). Very large messages are coloured only in their first part so the screen stays smooth.

## 1.7.85 — Readable pages on the dark app, cookie attributes, background reliability (AlpBrowser 0.6.5)

- Pages that don't set their own background, and the page shown when a load fails, are readable again on the dark app. A failed load now shows a clear error page with the address, the reason and a Reload button.
- `browserctl setcookie` accepts `--secure`, `--httponly`, `--samesite Lax|Strict|None`, `--expires` and `--max-age`.
- AlpBrowser's settings have a new "Keep running in the background" switch that asks Android not to stop the browser while you work in another app, and `browserctl ping` reports whether it is allowed.
- Faster releases: tests and the signed build now run side by side.

## 1.7.84 — eval answers again (AlpBrowser 0.6.4)

- Fixes `browserctl eval` answering nothing at all: the reply used a helper that exists in the library the tests run on but not on Android. Any unexpected internal error in the control API now produces an error message instead of a silent drop, and a check keeps such calls out of the code.

## 1.7.83 — A sturdier eval and clearer errors (AlpBrowser 0.6.3)

- `browserctl eval` is more robust: it no longer depends on the page returning a value to the browser, only on the same confirmation channel the element commands use, and it names the stage that failed (syntax error, page not answering, page navigated).
- `browserctl ping` now reports AlpBrowser's version, and a failed request includes the server's own error message.

## 1.7.82 — Smaller updates, and eval that works on strict sites (AlpBrowser 0.6.2)

- Updates download only what changed. Each release now carries small patch files for the last few earlier versions; AlpDroid applies the one that matches what you have installed, checks the result against the release's checksum, and installs it. A typical AlpDroid update drops from about 2.4 MB to about 0.7 MB, and an AlpBrowser update from about 14 MB to about 3.7 MB. If no patch fits (you skipped several versions) or anything doesn't check out, it downloads the full file exactly as before. The first update after this one still downloads in full.
- `browserctl eval` now works on sites with a strict Content-Security-Policy or Trusted Types (GitHub, YouTube and similar). It accepts an expression (promises and `await` included), a list of statements (the value of the last expression comes back) or statements with `return`.
- Remote DevTools (`browserctl cdp`) answers reliably: its address responds right away instead of waiting on the browser's DevTools connection.
- Clearer errors from `browserctl`: when AlpBrowser is running but a request fails, it says the request was rejected or took too long instead of suggesting AlpBrowser is closed, and page commands that fail always print the reason.

## 1.7.81 — Tokenless local control (AlpBrowser 0.6.1)

- No more tokens between AlpDroid and AlpBrowser: programs on the phone (the agent, `browserctl`, Playwright/Puppeteer over `cdp`) control AlpBrowser directly. Web pages are still refused, and Settings → Open local access turns the token requirement back on.
- `history --compact` now honours `--limit` and `--page`.
- `attr <selector> value` (also `checked`, `selected`, `disabled`) returns the live value of the field.
- `eval` always runs through the page, so a page that is still loading is reported instead of answering `null`.
- Timeouts say whether the page navigated mid-command or simply gave no answer.

## 1.7.80 — Drive AlpBrowser without Playwright (AlpBrowser 0.6.0)

- The agent can now drive pages from `browserctl` alone: `click`, `fill`, `type`, `press`, `text`, `attr`,
  `html`, `exists`, `waitfor` and `waitnav`, each waiting for its element and failing with a clear message
  (and a non-zero exit) if it never shows up.
- `navigate --wait` blocks until the page has loaded and reports where it ended up; `tab new` now waits for
  the page too.
- `shot` takes screenshots (the visible page, one element, or the whole page).
- `cdp` exposes the browser's DevTools on a loopback port, protected by the control token, so tools such as
  Puppeteer or Playwright can attach to the very page AlpBrowser is capturing.
- `eval` takes a script from a file or from stdin, handles very large scripts and non-English text, and can
  wait for a promise (`--await`).
- Captured traffic can be saved to disk (`save`), exported as HAR (`har`), filtered and paged
  (`history --method/--status/--since/--limit/--page/--compact`), and cookies can be listed and set.

## 1.7.79 — A new look for AlpBrowser, and real traffic numbers (AlpBrowser 0.5.0)

- AlpBrowser has a new look across the whole app: a warm dark theme with an orange accent, compact type and
  controls sized for one-handed use, a new bottom bar, and a redesigned browser toolbar and tab list.
- Proxy is rebuilt around sheets: tap a paused request to edit it in a sheet with big Drop / Repeater /
  Forward buttons. History is grouped by site with compact rows, and Filter opens from a button. Options
  (response interception, skipping static files, Capture, host filter) have their own tab.
- The Repeater has Request / Response / History views and a Send bar that stays in place.
- AlpBrowser now shows how much traffic it has really carried through the proxy this session (Proxy →
  Options), and a dot beside the address bar shows when pages are going through the proxy. While Capture is
  on, a speed meter that also reads the phone's loopback interface counts the browser-to-proxy leg too, so it
  can read roughly double; with Capture off, browsing is direct and that does not happen.

## 1.7.78 — AlpBrowser scope you can see, a tidier Proxy and Repeater (AlpBrowser 0.4.2)

- New Scope tab in the Proxy screen. A scope limits History to the hosts you list, and until now it
  could only be set by the agent and was invisible — so History could look empty for every other
  site. A banner now shows whenever a scope is on, with a one-tap Clear, and the Scope tab lets you
  edit it.
- Sending a paused request to the Repeater keeps it paused; a new "Repeater + drop" button sends it
  and also stops the browser's own copy. Both say what they do.
- A more consistent look across Proxy, History, Rules, Repeater and Extensions: shared margins, rounded
  cards for lists, coloured status pills, and a cleaner Repeater layout (method and Send on one row,
  response info and Pretty/Copy on their own lines).

## 1.7.77 — Much faster requests through the AlpBrowser proxy (AlpBrowser 0.4.1)

- Requests through the intercepting proxy are far quicker: each response used to be sent as many tiny
  network writes that stalled waiting on each other, adding tens of milliseconds to every request.
  Messages now go out in one piece, so a page's many small requests no longer pile up delay. In a local
  test, 100 requests over one connection went from about 9 seconds to about a quarter of a second.

## 1.7.76 — A much faster AlpBrowser, with tabs (AlpBrowser 0.4.0)

- AlpBrowser now browses directly by default, at normal WebView speed. Pages only go through the
  intercepting proxy when you turn on Capture or Intercept (Proxy tab, or `browserctl capture on`).
- When the proxy is on it is much lighter too: connections are reused instead of re-negotiating TLS
  for every request, certificates no longer need a slow key generation per site, and compressed pages
  stay compressed on the wire.
- New tabs: open several pages, switch between them from the tab button, close them, and open links
  that ask for a new window as a tab. Your open tabs are remembered. `browserctl tabs` / `tab` let the
  agent use them.
- Proxy: separate switches for intercepting requests and responses, images/CSS/JS skipped by default,
  and a Rules tab for match-and-replace (rules are saved and can be switched on and off).
- Large responses open smoothly in History and the Repeater instead of freezing the app.
- Request and response bodies are shown prettified — JSON indented, HTML/XML laid out, form posts one
  field per line — with a Pretty/Raw switch in History and the Repeater, and a Prettify button when
  editing a paused message. `browserctl get <id>` also returns the prettified text.
- History now says clearly when browsing is direct (URLs only) and offers a one-tap Capture button; Capture
  is also in the browser menu. Captured bodies are kept up to 512 KB each, within a memory budget.

## 1.7.75 — Faster, steadier updates, terminals and browser proxy (AlpBrowser 0.3.0)

- Opening a terminal tab is faster and no longer waits behind cleanup work: old temporary files are
  cleared in the background and the cleanup adapts to how much space is in use.
- Update checks and downloads run on their own, so they never hold up the terminal or backups; when
  GitHub is rate-limiting you get a clear message and a short pause before retrying.
- `browserctl` is more robust: values with quotes, tabs, newlines or non-English text are sent
  correctly, `trust` is safe to run repeatedly, and every command reports a clear exit status.
- AlpDroid links to AlpBrowser without ever blocking a shell, and refreshes the link after
  AlpBrowser is updated.
- The built-in proxy handles more kinds of traffic correctly: HEAD and 204/304 replies, `Expect:
  100-continue` uploads, interim 1xx replies and WebSocket upgrades through HTTPS. Responses or
  uploads too large to inspect now return a clear error instead of a truncated file, and a
  misbehaving server can no longer stall or stop the proxy.
- AlpBrowser remembers the capture scope you set across restarts.
- Captured responses are now shown and rewritten as readable text (compressed replies are decoded), so
  match-and-replace rules work on real traffic.
- `browserctl` gained `resend` (Repeater), `resolve <id> edit` (change a parked request or response before
  releasing it) and `rule header` (set a header on matching traffic).
- AlpBrowser now has a Proxy screen: turn Intercept on and each request or response pauses so you can
  edit its method, path, status, headers or body, then forward or drop it — plus a searchable History of
  everything captured.
- New Repeater: send any captured request (or one you write) again, edit it, and compare responses.
- New Extensions: install userscripts (`.user.js`, the Tampermonkey format) by pasting, from a URL or from
  a file. They stay installed and enabled across restarts until you remove them, and you can update them
  from their source URL. Chrome and Firefox extension packages can't run in Android's WebView.

## 1.7.74 — AlpBrowser stays reachable in the background, and other fixes (AlpBrowser 0.2.2)

- AlpBrowser now keeps running when you switch away to drive the agent from AlpDroid — you no longer
  have to leave the browser screen open for the agent to control it.
- Fixed: `browserctl trust` could report success even when it hadn't actually added anything — it now
  only reports success once the certificate is genuinely in place, and fails clearly otherwise (as do
  other `browserctl` commands when AlpBrowser isn't reachable).
- Fixed: pinch-to-zoom now works in AlpBrowser, and Desktop site mode renders correctly.
- Fixed: pages no longer flash white while loading.
- Fixed: AlpBrowser could fail to show up in the app drawer after installing.

## 1.7.73 — browserctl is wired up automatically (AlpBrowser 0.2.1)

- The agent's `browserctl` tool is now installed automatically — no setup needed.
- AlpDroid links to AlpBrowser and reads its connection token directly from the app, so you never
  have to open AlpBrowser and copy a token by hand. Just install AlpBrowser, open it once, and the
  agent can reach it on the next shell.
- The link is read-only and only works between AlpDroid and AlpBrowser themselves (they are signed
  with the same key) — no other app on the phone can obtain the token this way.

## 1.7.72 — AlpBrowser redesign, a strong ad blocker, and in-app settings (AlpBrowser 0.2.0)

- AlpBrowser has a cleaner, phone-sized interface: a compact toolbar with a secure/not-secure
  indicator, a slimmer address bar and a thin load bar.
- Added a **strong default ad & tracker blocker** — it blocks the major ad networks, trackers and
  analytics out of the box; the session's blocked count shows in settings.
- Added an **in-app settings menu** (the ⋮ button): toggle the ad blocker, JavaScript, desktop
  site and remote DevTools; switch between bug-bounty and web-dev mode; clear cookies/cache/all; and
  jump to the agent-control token.
- Remote DevTools is now **off by default** and an explicit opt-in, so the debugging port isn't open
  unless you turn it on.
- More reliable install/update of AlpBrowser from AlpDroid: the right release is found even as
  versions pile up, each download has its own Cancel, and the correct app is re-offered after you
  grant the install permission.
- Under the hood, the interception proxy now relays chunked and streamed responses correctly,
  verifies the real server's TLS hostname, and is bounded against oversized responses and leaks.

## 1.7.71 — AlpBrowser icon and a clearer Update button

- AlpBrowser now has its own icon — a browser globe in AlpDroid's teal with a small AlpDroid mountain
  badge, so it reads as the AlpDroid companion rather than a stock app.
- Settings → About → AlpBrowser: once it is installed the button reads **Update AlpBrowser** (it
  checks and offers a newer version, or says you're up to date) instead of implying a fresh install;
  **Install AlpBrowser** shows only when it is not installed yet.

## 1.7.70 — install, open and update AlpBrowser from Settings

AlpBrowser (the standalone, agent-controlled browser) is now a first-class citizen inside AlpDroid.

- Added (Settings → About → AlpBrowser): **Install AlpBrowser** when it is not present — it downloads
  the latest signed release behind the same filling-logo animation as the app updater and hands it to
  the installer. Once installed, the buttons become **Open AlpBrowser** and **Check for browser
  updates**.
- Added (remote update check): AlpDroid checks GitHub for new AlpBrowser releases (tagged
  `alpbrowser-v*`) on the same cadence as its own self-update, and offers the update with release
  notes — exactly like an app update. Auto-checks run only once AlpBrowser is installed, so it never
  nags to install it.
- The current AlpBrowser version (or "not installed") shows under About.

## 1.7.69 — stop the guest /tmp from filling the phone

A user hit 65 GB of app "cache" with the phone out of space. The cause: the guest `/tmp` (where
opencode, bun, npm, pip and compilers drop download and build scratch) was never cleared. On a real
Linux box `/tmp` is wiped on every boot; AlpDroid's process can run for days, so it only ever grew.

- Fixed (runaway cache): the shared guest `/tmp` is now wiped on every app start — nothing can be
  using it yet, and `/tmp` is never meant to persist — so the junk that had built up is reclaimed on
  the next launch.
- Added (stays bounded while you work): the resource manager now trims `/tmp` during a long session.
  Once it passes ~3 GB it removes the oldest scratch back down to ~1 GB, but never touches anything
  modified in the last 15 minutes, so an in-progress download or build is left completely alone.
- Settings now shows the current guest `/tmp` size under Sessions & Background.
- Fixed (opencode web kept dying): when Android's phantom-process / low-memory killer reaped the
  background server (exit 137), the restart loop counted it as a failure and, after a few quick
  kills, gave up for good — so it "kept getting killed every little while" and eventually stayed
  down. A kill by Android is now always restarted and never counts towards giving up; only a server
  that genuinely crashes or cannot start still backs off and stops. (The full cure for the repeated
  kills is still the one-time adb command under Settings → "Copy adb fix".)

## 1.7.68 — deeper review: fewer syscalls, a memory-leak fix, background-service and reflow bugs

Found by a full review of threads, CPU, memory and the native bridge.

- Faster + less battery: the native bridge now coalesces a burst of terminal output into a single write to the app
  instead of one write per ~4 KB chunk. Heavy output (opencode streaming, `cat` of a big file) wakes the reader
  thread and repaints up to ~8x less often, for the same result. Idle cost is unchanged.
- Fixed (memory leak): when Android destroyed the app's screen while it kept running in the background (a build or
  agent still going under the keep-alive service), one callback still pointed at the gone screen and pinned it — and
  its whole view/buffer memory — for the rest of the background session. It is released now.
- Fixed (emoji/wide chars on resize): rotating or toggling the keyboard could split a wide character or emoji across
  the wrap, leaving its right half orphaned at the start of the next line. A wide character now moves whole to the
  next line, and is never cut in two by a resize.
- Hardened: a single on-screen character can no longer be grown without bound by a flood of combining marks or joined
  emoji (a hostile `cat` could otherwise balloon one cell's memory).
- Fixed: pressing Stop on a background server in the exact moment it was still starting could be lost (the server then
  ran anyway); it is now always honoured.
- Fixed: stopping opencode web / the SSH server by hand while the "starting…" dialog was still waiting could show a
  stray "… stopped" message; a deliberate stop is now silent.
- Fixed: a per-tab bell timestamp was kept for every tab ever opened; it is dropped when the tab closes.

## 1.7.67 — emoji and wide characters, a faster terminal, more audit fixes

- Fixed: **emoji and other characters outside the basic plane (🚀 📁 🔧 …) showed up broken** — only half of the
  character was stored. They now display whole, take two columns like in other terminals (so boxes drawn around
  them by opencode or Claude Code line up), and copy correctly. Chinese/Japanese/Korean characters also take two
  columns now instead of one. Combining accents (é written as e + ´), skin-tone emoji (👍🏽) and joined emoji
  (👨‍👩‍👧) are kept as one character. Overwriting or erasing half of a wide character no longer leaves a stray half.
- Faster: the terminal's text parser is about 50% faster on full-screen program output (measured on a synthetic
  opencode-like workload: 28.7 → 43 MB/s on a PC): no allocation per non-ASCII character or per colour sequence,
  and scrolling / inserting / deleting lines reuse rows.
- Security: the self-updater checks the download against the SHA-256 GitHub publishes for the release file, when
  it is there.
- Fixed: the plugin job pool was 4 threads, and each "keep running" plugin job holds one for as long as it runs, so
  four of them starved every scheduled job; it is 16 now.
- Changed: the background resource check (it lists /proc) runs every 45 seconds instead of 15 while the app is in the
  background and nothing is busy — one less phone wake-up all night; a busy session brings the 15-second rhythm back.
- Fixed: after a failed or cancelled restore the message claimed a fresh Alpine would be set up; your current Alpine
  is in fact unchanged, and now it says so.
- Fixed: a restore, reinstall or first-run setup finishing after the screen was closed no longer tries to open a tab
  on the dead screen.
- Cleaned up: the code and settings left over from when servers ran in tabs (double-Ctrl+C force stop, "server tab"
  flags, the unused direct-command path) are gone.

## 1.7.66 — audit fixes: background servers, the login-free front door, secrets

Found by a full review of the app (security, bugs, performance). Most of the bugs came with 1.7.65's move of the servers
to the background.

- Fixed: **Reinstall Alpine and both Restore paths now stop the background servers first.** Before, opencode web / sshd
  kept running from a rootfs that was being deleted or swapped, kept their ports, and stayed in the list.
- Fixed: typing `exit` in the last tab removed the foreground notification and wake lock while a server was still
  running. The notification also read "0 sessions running"; it now says "Running in the background • 1 server".
- Fixed: when a server could not start (opencode not installed, `apk add openssh` failing) the Start button did
  nothing visible. You now get a message with the last thing it printed, and "did not answer in time" after 3 minutes.
- Fixed: Stop pressed while a server was still starting was ignored and the server then ran anyway.
- Fixed: stopping and starting opencode web quickly could leave the new server without its front door (the old
  server's exit stopped the new proxy).
- Fixed: "Start opencode web when AlpDroid opens" ran again whenever the screen was recreated (rotating, returning
  to the app), restarting a server you had stopped; it is now once per app run, and does not close the Settings drawer.
- Fixed: a real reason is shown when a service cannot start, instead of always "Alpine is not ready".
- Security: the login-free front door no longer signs in requests that the browser marks cross-site
  (`Sec-Fetch-Site`) — a web page could previously send authenticated GETs without an Origin header. It also drops
  clients that connect and send nothing (10 s), allows at most 128 connections, closes its connections when stopped,
  and only contacts the server once a request has arrived.
- Security: the SSH password, the opencode password and the sign-in link are copied as sensitive (hidden from the
  clipboard preview and history on Android 13+).
- Changed: the periodic update check only runs while the app is on screen (it ran every 15 minutes in the background,
  waking the phone and the network for nothing). It still checks as soon as you come back.
- Cleaned up: wording that still described the servers as tabs.

## 1.7.65 — servers run in the background, not in tabs

- Changed: the opencode web server and the SSH server no longer open a tab. They run as background services — no tab
  to look at or to keep in the tab bar. **Settings → Network & SSH → Running in the background** lists each one with
  how long it has run, its CPU and memory, and **Open / Log / Stop** buttons (Stop ends the server and everything it
  started). Closing the app's last tab no longer matters to them; they keep the foreground notification up while they
  run and let it go when they end.
- Changed: background services use proot's faster tracing and the low-power cores when those settings are on, like
  interactive tabs (before, scripts and servers started outside a tab always used the slow single-step mode).
- Changed: Settings → Usage lists the background services too (CPU, memory, busiest process), they count towards the
  child-process total, and the "killed" message can name a service as the busiest process.
- Measured: opencode v2 idle is about 0% of a core and ~170 MB (with a browser page open ~4% and ~310 MB); the
  login-free front door adds no measurable delay per request and no threads while idle.

## 1.7.64 — opencode web: no login page on this phone, and the browser opens by itself again

- Fixed: the browser did not open and the "server running" dialog never appeared in 1.7.63. Android refuses plain
  HTTP from an app that has not allowed it — even to 127.0.0.1 — so the app could never check that the server was up;
  it now checks with a plain socket. The server's page is also open without a login (only its API is protected), which
  the old check did not know. The browser opens as soon as the server answers.
- New: **No login on this phone** (on by default). opencode v2 cannot run without a password, so a small front door
  on port 4096 signs this phone's own browser in: `http://127.0.0.1:4096` opens straight into opencode, nothing to
  type or paste, and it stays that way after a reload. Other devices on the Wi-Fi still need the password. A web page
  open in the phone's browser cannot use it (requests from another site or a rebound name are not signed in), but
  other apps on this phone that connect to 127.0.0.1 can — turn the setting off if that matters to you.
- New: "Copy link for another device" in the running dialog: a link that signs the other device in too (v2 pages
  accept `?auth_token=`). With the setting off, "Open in browser" uses that link, so the password is not typed then
  either.

## 1.7.63 — a sturdier opencode web server

- Changed: the opencode web server keeps the same login after every start. Its password is now passed to it
  (`OPENCODE_SERVER_PASSWORD`, user `opencode`) instead of being a new generated one each time that the app had to read
  back off the screen. If an older opencode ignores it and prints its own, that printed one is still found and shown.
- New: it restarts by itself if it crashes or Android kills it (pauses of 2, 4, 8 … 30 s; it gives up after five quick
  failures in a row). Ctrl+C in its tab, or the new **Stop opencode web server** button, ends it for good.
- New: "Allow other devices on the Wi-Fi" in Settings → Network. Off keeps the server on this phone only (127.0.0.1);
  on (the default, as before) also listens for other devices (0.0.0.0).
- New: "Start opencode web when AlpDroid opens" (off by default).
- Changed: the start button waits until the server really answers (it checks the port and the login) before opening
  the browser, instead of waiting for a printed line; while it runs the button becomes "open in browser".

## 1.7.62 — Android's "excessive CPU" kill: see the busy process, faster tracing on by default

- Found: the "AlpDroid was stopped by Android" dialog reported `[EXCESSIVE CPU USAGE] Caused by child process …
  limit=25` — a process inside a session (a coding agent with sub-agents) kept 3 cores busy, far above the ~25%
  average Android tolerates from a background app's child processes, and Android closed the app.
- New: Settings → Usage now lists the busiest processes of each session ("busiest: opencode 180%, rg 60%"), and the
  "Session ended: killed" message includes them, so the process that burns the CPU is no longer a guess.
- Changed: "Faster process tracing" (proot's seccomp acceleration, much less CPU for opencode/node/python) is now on by
  default. If `apk` fails with "Permission denied" in a new tab, switch it off in Settings. Anyone who already chose a
  value keeps it.
- Changed: the dialog for an excessive-CPU kill now says what happened and what to do, instead of the generic
  battery-manager advice.

## 1.7.61 — a killed session now tells you who killed it

- Changed: when Android kills a session (SIGKILL, "Session ended: killed …"), the message now shows how many
  processes the sessions had (now and the highest since they started), how much memory was free, and the most likely
  cause with what to do about it: over ~28 processes means Android's 32-process limit for an app's child processes
  (Android 14+: Developer options → "Disable child process restrictions", no computer needed), very little free memory
  means low memory, anything else means the phone's battery manager.
- This release only explains the kill; it does not change what Android does. If sessions keep dying, the message now
  says which of the three it is.

## 1.7.60 — fixes a crash when every session had ended in the background

- Fixed (crash, introduced in 1.7.57): if every session had ended while no screen was open (a server killed by Android
  in the background, for instance) and you then reopened the app, removing the dead tabs left an empty list and
  `coerceIn(0, -1)` threw — the app crashed on screen. Dead tabs are now dropped quietly and the app simply starts a
  fresh session.
- New: the app now saves the stack trace of any crash it suffers; the "AlpDroid was stopped by Android" dialog shows it
  (with a Copy button), so a crash is no longer a mystery.
- A session killed by AlpDroid's own cleanup (the terminal link ended while the program was still running) now says so
  (exit code 125) instead of looking like an Android SIGKILL, and the SIGKILL message shows how many processes the
  sessions had (Android kills an app's child processes above 32; the usage view shows the current number too).

## 1.7.59 — the real cause of Claude Code's garbled screen

- Fixed: Claude Code (and other modern TUIs) send `CSI ? u` — a query for the kitty keyboard protocol — right at
  startup. It was handled as the plain `CSI u` ("restore cursor"), which threw the cursor back to the saved position
  (the top-left corner), so everything drawn with relative cursor moves afterwards landed on the wrong rows:
  duplicated dialog lines, a cursor away from the prompt, typing that seemed to do nothing. Every `CSI ? …` sequence the
  terminal doesn't implement is now ignored instead of falling through to its plain counterpart.
- Verified by replaying a real Claude Code 2.1.289 session (startup, trust dialog, arrow keys, main prompt, typing,
  backspace) through the emulator.

## 1.7.58 — Claude Code's screen no longer garbles

- Fixed: full-screen terminal apps that redraw in place with the cursor-next-line / cursor-previous-line sequences
  (`CSI n E` / `CSI n F`) — Claude Code's trust prompt and input box among them — were drawn on top of each other:
  pressing a key left a duplicate of the dialog above, the cursor ended up on the wrong row and typing seemed to do
  nothing. Those sequences, plus horizontal/vertical relative positioning (`` CSI ` ``, `CSI a`, `CSI e`) and back-tab
  (`CSI Z`), are now implemented.

## 1.7.57 — shortcuts instead of built-in launcher keys

- The key row no longer has built-in "alphacode" and "claude" buttons: they are ordinary custom shortcuts now
  (Settings → Display → Custom shortcuts), so you can edit or delete them. Existing installs keep both buttons
  once, as shortcuts. The `claude` shortcut no longer restarts the old local proxy first (that shim is gone).
- Removed the "Claude hunting rig" Quick-install button (it built and started the local shim proxy, which is no longer needed).
- Full review of the app; fixes:
  - Plugins: approval now covers every file at any depth (a `state.json*` file in a subfolder used to be run but
    never hashed or shown); symbolic links inside a plugin are never followed and make it unapprovable; deleting or
    replacing a plugin no longer follows planted links; the approval dialog approves exactly what it showed (and
    plugins too large to review in full cannot be approved); `.ad` import is atomic, clears old job switches and
    validates field/job id collisions, path conflicts, text lengths and types; delete revokes the approval.
  - The notification-permission request no longer loops after it is denied; the agent API's `tab close` no longer
    recurses; `alpctl shortcut add` adds the Enter and refreshes the key row; "Open terminal here" actually types its
    `cd`; commands are not typed into server tabs; widget launches no longer re-add a tab or pop the keyboard on
    every resume; a tab whose shell ended while no screen was open is removed; Retry after a failed Alpine setup keeps
    the server command; the two core-placement switches show what is really in effect.
  - Bridge: the final output drain after the shell exits is capped, and the shell's leftover process group is killed;
    a dropped CPU-affinity message is retried instead of assumed delivered; the agent API enforces an 8 s limit on
    request headers (slow-client attack).
  - The SSH server's password is no longer included in backups; `ssh` connect commands end options with `--`; the update
    token is sent only to the real api.github.com host; files the app writes into Alpine refuse planted symlinks;
    `alpctl` JSON escaping handles control characters.
  - The Android 11+ "stopped by Android" dialog no longer stacks with the older guess or fires after a deliberate exit.
  - Release workflow: publishing fails early when the tag doesn't match versionName / the CHANGELOG section / the
    fastlane changelog.

## 1.7.56 — say why a session ended

- New: when Android killed the previous AlpDroid process (you come back to the splash screen and an empty tab, and
  every session is gone), a dialog now explains why — low memory, a kill signal from the phone maker's battery
  manager, excessive background usage, a crash — whether the keep-alive service was holding the app at the time,
  how much memory it used, and what to change. (Android 11+ only: it reads the system's process-exit history.)
- When a tab's session ends by itself with a non-zero status, a message now says why (for example "killed
  (SIGKILL — Android stopped it, often the phantom-process limit or low memory)"), so a server that disappears
  while the app is in the background no longer leaves no trace.

## 1.7.55 — a server tab can always be stopped and closed

- Fixed: an `opencode serve` (or any server) tab could refuse to stop after the web page disconnected: Ctrl+C,
  the double-Ctrl+C force stop and even closing the tab all appeared to do nothing. Three hardening changes:
  the bridge's force kill and tab-close now SIGKILL the guest's whole process tree (found through /proc), not only
  its process group, so a daemon that detached from the group can no longer keep the session alive; the bridge no
  longer waits forever for the shell after the terminal closes (bounded wait, then kill); and closing a tab, or a
  force stop, now removes the tab from the app a couple of seconds later even if the session never reports its end;
  closing a tab also kills detached descendants found before the shell dies, so a closed server tab no longer
  leaves the server running and its port taken. The notification's "Exit" action now also removes any session
  that did not end by itself after a short grace period.

## 1.7.54 — opencode server button: browser + password again

- Fixed: the one-tap "opencode serve" button sometimes no longer opened the browser and copied the password.
  The app only looked for the server's `server password …` line for 40 s; on a slow start (low-power cores,
  a busy phone, first run) the line came later and the dialog never appeared. It now watches for up to
  3 minutes (every 2 s), stops when the server exits, tolerates a differently punctuated line, and reads
  the line even if the terminal soft-wrapped it.

## 1.7.53 — smart load balancing, `.ad` plugin files

- New: **Balance load across cores** (Settings → Sessions & Background, on by default). Every 15 s the resource
  manager looks at each session's CPU use; a busy session in a background tab — or any busy session while the
  app is hidden, or while the phone is hot — is parked on the low-power cores (the bridge re-pins the whole
  process tree per thread), and moves back immediately when you return to its tab or after it calms down. It
  only touches AlpDroid's own processes, never other apps, and does not change priorities, so nothing can be
  starved or hung. The usage view shows "parked on efficiency cores".
- New: **plugin files (`.ad`)**. A plugin can be one self-contained JSON file (manifest + scripts) with a
  published schema (`docs/alpdroid-plugin.schema.json`). Settings → Plugins → *Import plugin file (.ad)* validates
  strictly and installs it (replacing an existing id while keeping its saved values); *Export as .ad* bundles an
  installed plugin. Importing never runs anything: you still review the scripts and tap Allow.
- "Balance load across cores" and "Run sessions on efficiency cores" now exclude each other: turning one on turns
  the other off (the switch updates itself), and tabs opened under the fixed pin get every core back when
  balancing is switched on.

## 1.7.52 — efficiency cores on more phones

- "Run sessions on efficiency cores" now also works on phones that hide per-core frequencies from apps: it
  falls back to the kernel's core capacity values and then to the core types listed in `/proc/cpuinfo`
  (Cortex-A55/A53/A510 and similar are recognised as low-power cores).

## 1.7.51 — terminal fixes, cooler idle, efficiency-cores option

- Fixed: pressing Home used to cut every tab's history to 500/100 lines (the memory trimmer treated
  "UI hidden" as memory pressure). History is now only trimmed when Android is really short on memory.
- Fixed: after a line filled the screen width exactly, `ESC[1K` / `ESC[1J` (ncurses) threw an exception that
  dropped the rest of the output and left the parser stuck, swallowing the next character.
- Fixed: lines scrolled inside vim/less/htop or a partial scroll region no longer fill the shell's scrollback.
- Fixed: colon-style SGR (`4:3` curly underline, `38:2::r:g:b`) no longer resets all attributes; underline colour
  (`58;…`) is parsed instead of being misread as bold/reverse.
- Added: DCS/APC/PM strings are swallowed instead of printed; REP (`CSI b`) and primary device attributes
  (`CSI c`) are implemented; setting a scroll region homes the cursor.
- Fixed: copying a selection across soft-wrapped rows no longer inserts newlines and padding spaces.
- Cooler: the cursor stops blinking after 10 s of inactivity (each blink repainted the whole view); output
  produced while the app is in the background no longer wakes the UI thread; the bell is rate-limited
  (a `yes $'\a'` flood no longer vibrates, plays tones and raises notifications hundreds of times a second);
  fewer allocations when scrolling (the evicted history row is reused); the pty bridge reads up to 32 KB
  per wakeup; the resource manager's settings check is cached and its bookkeeping skipped in the background.
- Fixed: a rare lost "child exited" notification in the pty bridge could keep a tab open after its shell ended.
- Arabic and Hebrew text is now displayed in the right direction with joined letter shapes (rows containing
  right-to-left text are laid out with the bidirectional algorithm; other rows are unchanged). The cursor and
  selection still follow logical (typing-order) columns.
- New (Settings → Sessions & Background): **Run sessions on efficiency cores** pins new tabs to the phone's
  low-power cores, so a program that keeps a core busy while idle runs much cooler. Off by default.

## 1.7.50 — prompt says alpdroid

- The shell prompt now reads `root@alpdroid` instead of `root@alpineterm`. It is rewritten at every session
  start, so existing installs pick it up in new tabs without reinstalling Alpine.

## 1.7.49 — no more ALSA error floods, no stale server tab names

- Programs that try to play a sound (opencode's notification beeps, media players) used to fill the
  terminal with pages of `ALSA lib ... cannot find card '0'` errors, because there is no sound hardware
  under proot. The noise scrolled the screen, garbled full-screen programs, and cost CPU and battery to
  render. Alpine now gets a `/etc/asound.conf` with a null default device (written at session start;
  an `asound.conf` you wrote yourself is left alone), so those calls succeed silently.
- One-tap server tabs (SSH server, opencode serve) are no longer remembered across restarts, so a name like
  "opencode serve" no longer comes back on an ordinary shell tab.

## 1.7.48 — snappier typing, fewer repaints

- Typing latency: the 1.7.47 repaint cap could delay the echo of a keystroke inside a busy full-screen
  program by up to one frame interval. Now, for 400 ms after any keystroke, output repaints are not
  capped at all (the cap only applies to sustained output with nobody typing).
- Repaints that would draw exactly the frame already on screen are skipped. Programs such as opencode
  rewrite identical content constantly; detection is by a 64-bit digest of the visible grid, cursor and
  size (taken under the same lock as the render snapshot, so a missed update is impossible), ~14 us on
  a desktop JVM for a 50x100 grid. Settings shows how many repaints were skipped.
- Settings -> Sessions & Background -> Smart resource manager now also shows the terminal's frames
  per second and draw time, so heat can be tied to a number on the real device.
- New experimental "Faster process tracing" switch (off by default): new interactive tabs let proot use
  its seccomp filter instead of single-stepping every syscall of every guest process. Much less CPU
  for syscall-heavy programs (node/bun CLIs such as opencode); can make some `apk` operations fail with
  EPERM, which is why the old behaviour stays the default. Plugin scripts and package search are
  unaffected.
- 4 more unit tests (content digest); 53 in total.

## 1.7.47 — runs cooler: smart resource manager

- Terminal repaint is capped under sustained output (~30/s; ~20/s in battery saver or low battery;
  ~10/s when Android reports the phone hot). Full-screen programs such as opencode used to repaint the
  whole grid on every screen refresh — most of the heat of running them here. The first update after a
  pause is still immediate and a trailing frame is always drawn. Nothing is painted while the terminal
  is off screen.
- Smart resource manager (Settings -> Sessions & Background, on by default): watches thermal state,
  battery saver, battery level and memory pressure; trims scrollback of background tabs when Android
  is short on memory; closes a session whose native bridge keeps a core busy while the whole session is
  idle (the frozen-session signature) with a notification; shows each session's CPU and RAM.
- `ResourcePolicy` holds the decisions (mode, /proc parsing, runaway detection) with 18 unit tests;
  `TerminalEmulator.trimScrollback` is tested too (49 unit tests in total).

## 1.7.46 — frozen sessions and Ctrl+C that did nothing

- Fixed a freeze in the native pty bridge (introduced with the paste fix in 1.7.35): if the program in
  a tab exited or hung up the terminal while input was still waiting to be delivered, the bridge
  spun at 100% CPU forever and never looked at anything else again — no output, no Ctrl+C, no tab
  close. It now stops delivering to a closed terminal and follows the program's exit.
- Ctrl+C no longer depends on the terminal accepting input: if the byte could not be written within
  0.6 s (a wedged server, a program that stopped reading its input), the bridge sends SIGINT directly
  to the foreground process group over its control channel. New `KILL` control message too.
- Server tabs (SSH server, opencode web): pressing Ctrl+C twice within 2.5 s force-stops the server
  and closes the tab, for a server that hung or ignores the first one.
- The terminal output reader now survives a failure on a single chunk (and `Error`s such as
  out-of-memory) instead of dying — a dead reader fills the bridge's pipe and freezes the session.
- `scripts/test_pty_bridge.py`: integration tests for the bridge (stuck input, guest killed
  mid-input, INT/KILL, resize, large paste), run in CI.

## 1.7.45 — claude key: private socket directory

- The extra-keys `claude` key now makes `/root/.claude/run` private (mode 0700) before launching
  `claude --messaging-socket-path ...`; Claude Code refuses a directory that is group/world accessible
  ("socket directory must be mode 0700"), which is what a plain `mkdir -p` produced.

## 1.7.44 — long pastes can't hang the terminal

- Pasting long text is now written to the session in 8KB chunks on its own writer thread (never the UI
  thread) instead of one giant write, and the paste limit rose from 1M to 5M characters.
- Ctrl+C cancels a paste in progress and drops anything queued behind it; a cancelled bracketed paste
  still sends its closing marker so the program doesn't stay stuck in paste mode.
- Large pastes show a "Pasting N KB — Ctrl+C cancels" hint.
- 7 more unit tests cover the chunked writer (30 total).

## 1.7.43 — lighter, smoother, tested

- Release files are now named `AlpDroid-vX.Y.Z.apk` (the in-app updater accepts any `.apk` asset, so
  updates from older versions keep working). Docs now say AlpDroid throughout and state the real sizes:
  ~2.4 MB app, ~3-4 MB first-run download (Alpine minirootfs), under 15 MB installed.
- Smoother UI: extra keys and the add-tab button scale on press, switching tabs cross-fades.
- Lighter on memory: terminal scrollback is configurable (500 / 1000 / 2000 / 5000 lines; default
  1000, was 2000) under Settings -> Sessions & Background -> Terminal memory. Applies to new tabs.
- Settings -> Sessions & Background: "Copy adb fix for killed processes" for Android 12+ devices that
  cap child processes; the wake-lock switch now says it also covers Wi-Fi.
- SSH public key validation moved to a small tested helper (`SshKeys`).
- 23 unit tests (terminal emulator, snapshot logic, SSH key validation) run in CI; CI and release workflow
  moved to `checkout@v5` / `setup-java@v5`; Dependabot keeps actions and Gradle dependencies current.

## 1.7.42 — claude key restarts a stopped local proxy

- The extra-keys `claude` key now checks whether a locally configured Anthropic-compatible proxy
  (e.g. a background shim on 127.0.0.1:9086 that `claude` is pointed at) is actually responding,
  and restarts it (`oc -r`) first if not — that proxy is a plain background process and doesn't
  survive the guest restarting or the app being killed, which otherwise looked like claude itself
  failing to connect. No-op when no such setup exists.

## 1.7.41 — claude key without the messaging warning

- The extra-keys `claude` key now runs `claude --messaging-socket-path /root/.claude/run/msg-$$.sock`
  (after creating that directory), which avoids Claude Code's "Cross-session messaging is off:
  ... without a uid mapping" warning under proot's fake root. Typing plain `claude` still works;
  it just shows the warning.

## 1.7.40 — smoother output, SSH keys

- Terminal output is fed to the emulator in 4KB slices instead of holding its lock for a whole
  32KB read, so drawing no longer stalls behind heavy output (cat of a big file, builds).
- Settings → Network & SSH → "Add SSH public key": paste a laptop's public key to log in to the
  SSH server without the password (written to /root/.ssh/authorized_keys, validated, de-duplicated).
  sshd now also runs with StrictModes off, since proot's fake ownership can trip that check.

## 1.7.39 — remove the "AlphaCode monitor" shortcut

- The one-time cleanup of the old monitor shortcut now also matches it by label and by a command
  that runs `monitor_alpine.sh` (1.7.38 only matched the exact command `alphacode monitor`).
- Plugins: state.json saves are synchronized and atomic; approval-hash cache guarded; job logs use one buffered writer, decode UTF-8 across reads, and a stopped-then-relaunched job no longer launches a duplicate. Removed unused ic_edit drawable.

## 1.7.38 — alphacode and claude keys

- Extra-keys row: built-in `alphacode` (runs plain `alphacode`) and `claude` keys. A user-made
  shortcut whose command is exactly `alphacode monitor` is removed once, since the new key
  replaces it.

## 1.7.37 — one-tap SSH server

- Settings → Network & SSH → "Start SSH server (port 8022)": installs openssh on first use,
  generates host keys and a random root password (kept in /etc/alpdroid/ssh_password), starts
  sshd in a new tab and shows/copies the `ssh -p 8022 root@<phone>` command and password.
  Port 8022 because Android apps cannot bind ports below 1024.
- Quick install (opencode v1/v2, Claude Code CLI) and the SSH setup no longer chain `apk add && …`:
  apk retries once, then the next step is gated on the tool actually existing (`command -v`),
  so a mirror error after a successful install no longer skips the rest. Agent notes say the same.

## 1.7.36 — background reliability + perf/bug fixes

- Servers and long operations no longer die once the app is backgrounded, even with the
  battery exemption on: the foreground service now holds a partial wake lock (now on by
  default; toggle in Settings) **and** a Wi-Fi lock, so the CPU and Wi-Fi don't sleep with the
  screen off. A foreground start refused while backgrounded (Android 12+) is retried on the
  next resume instead of leaving the process killable. A one-time prompt asks for the battery
  exemption the first time a session exists.
- pty_bridge: master is non-blocking and large pastes keep draining output while writing —
  fixes a deadlock where a big paste into a program that echoes could wedge the tab.
- PtySession: resize thread no longer polls every 5ms forever when the control FIFO fails.
- Renderer: per-frame snapshot copies only the scrollback rows actually visible (was the whole
  2000-row scrollback every frame). PTY reader buffer 8KB -> 32KB.
- Updater: a cached APK of the right size must also parse as an APK to be reused.
- README version badge corrected.

## 1.7.33 — AlpDroid everywhere + agent token that survives restarts

- All user-facing "AlpineTerm" wording is now AlpDroid: guide, notifications, toasts,
  agent notes, alpctl messages, browser login label. The APK filename, the app's
  internal class names, and the managed AGENTS.md markers keep the historic
  AlpineTerm prefix (identifiers + compatibility).
- GitHub token for agents no longer rides the UI host lifecycle: after an update or
  process kill, `alpctl github token` (and git push/pull with it) keeps working while
  "Let agents use my GitHub token" is on. Previously agents lost the token until you
  toggled the option or reopened the app.

## 1.7.32 — alphacode button installs even when apk index fetches fail

- The alphacode (musl) button no longer chains through `apk add --no-cache curl`: busybox wget fetches the installer directly. On networks where Alpine's index mirrors time out, the old `apk add && curl …` chain skipped the install entirely ("4 errors" then nothing). wget needs no packages, so the button now installs in one tap anywhere.
- Same signing key; installs over v1.7.31 as a normal update.

## 1.7.31 — alphacode installs from the API (no stale raw CDN)

- The alphacode (musl) button now fetches its installer from the GitHub contents API instead of raw.githubusercontent — the raw CDN served stale blobs for up to hours, which broke the button with phantom "bad address 'token'" errors from an old script version.

## 1.7.30 — alphacode in Quick install

- Settings → Packages → AI coding agents now offers **alphacode (musl)** with ★: one tap installs the free MIT coding agent built from your fork — a fully static musl binary (no libstdc++/gcompat needed), sha256-verified, symlinked onto PATH.
- Release workflow covers the new build automatically (same signing key).

## 1.7.29 — Serve auto-opens the browser

- Server ready now opens this phone's browser on 127.0.0.1:4096 with the password
  already copied — paste to sign in. LAN URLs still shown in the dialog.

## 1.7.28 — opencode serve that just works

- One-tap server preloads gcompat (fixes the bun FFI crash on musl) and pops a
  dialog with the generated password + Copy button instead of scrollback hunting.

## 1.7.27 — Kill notice stops crying wolf

- Swipe-away/Back/rotation run onDestroy, which now marks a clean exit; only a death
  with no lifecycle at all raises the system-kill dialog.

## 1.7.26 — One-tap server really one tap

- The opencode Start button spawns a tab already running the server (argv from boot)
  instead of typing into a half-started shell.

## 1.7.25 — Battery button actually opens settings

- The exemption prompt silently died without its manifest permission; added it, and
  both entries now share one helper with a fallback + toast.

## 1.7.24 — System-kill notice

- Restarting into a stale heartbeat now plainly says the system stopped the app
  (not a crash), with a shortcut to the battery exemption that prevents it.

## 1.7.23 — One-click commands actually land

- New tabs type their auto-command on first shell output instead of into the void
  while proot is still starting (opencode Start button, file-browser terminal-here).

## 1.7.22 — Hardening round 3 + filling-logo update screen

- Update download now shows the filling Alpine logo with live progress.
- Symlink-safe scratch cleanup, kill-safe token/session writes, capped plugin JSON.
- GitHub socket/refresh/poll fixes, dead-activity callback cleanup, bridge hardening.

## 1.7.21 — Update-install resume fix

- Granting the install permission in Settings then returning re-offers the waiting
  install instead of stranding the user with no way to continue.

## 1.7.20 — Bug-fix & hardening pass

- Updater no longer leaks connections on redirects; partial downloads swept.
- Terminal: reader-thread crash guards, tear-free selection, search thread cleanup.
- Sessions: EXIT-trap reaper for script runs, scratch dirs cleaned, stale bridge file fail-closed.
- Native bridge: fifo/signal/fd fixes, winsize clamps; backup restore + file browser symlink hardening.
- Scheduler idle skip, GitHub sign-in rotation-safe, SSH profiles synchronized.

## 1.7.19 — Security & stability pass

- Full audit fixes: terminal cell-aliasing, CSI overflow guards, feed bounds checks.
- Rootfs install now serialized, staged + checksum-gated before swap; HTTPS-only redirects.
- Tab close kills the whole guest tree (bridge SIGTERM handler + forced reaper).
- Agent bridge: ephemeral-port fallback against loopback squatting, request caps.
- Backup/restore to a user-chosen file (survives uninstall); extractor hardened.
- Restore no longer discards a good install marker on failure; own backup thread.
- Package search injection fix; plugin manifest/hash caps; DNS TTL + fallback fix.

## 1.7.7

- Async terminal search with match counter.
- IME composing-text support for CJK/complex input.
- Backup/restore made cancellable with restore preflight checks.
- Devices view moved off the UI thread; browser snapshot reload.
- Session resume-all now survives individual tab failures.

## 1.7.6

- Fixed mouse clicks and scroll being ignored in full-screen TUIs.
- Click reporting now uses screen rows instead of scrollback-offset rows.
- Scroll gesture translation to arrow keys restored.
- Clickable TUI elements (menus, pickers) work correctly again.

## 1.7.5 — Performance Round

- Cursor rendering switched to rect-blink (no full redraw).
- Screen-only `tailText` instead of full scrollback scans.
- Terminal fingerprint cache for faster re-layout.
- SSH command quoting fixes and USB-drive deduplication.
- Tar extraction caps against archive bombs.

## 1.7.4 — Thread/Memory Fixes

- Watchdog lifecycle tied to session lifetime (no leaked threads).
- Daemon executors so background pools can't block process exit.
- Tar-bomb caps and bounded reads on PTY/bridge streams.
- Preference saves moved off the UI thread.
- Integer-overflow guards in buffer arithmetic.

## 1.7.3 — Audit Fixes

- Terminal race and out-of-bounds guards in the emulator core.
- PTY file-descriptor and stderr-stream leak fixes.
- Atomic backup writes (no half-written archives on failure).
- Rename/zip path hardening against traversal.
- Plugin approval now enforced on every execution path.

## 1.7.2

- Audible notification sound when an agent run finishes.
- GitHub silent refresh: device-flow refresh token persisted with expiry.
- Access token auto-renewed in `validToken` before calls.
- Stop-button initialization self-reference fix.

## 1.7.1

- Split AlpDroid into a standalone terminal app (ex claude-workspace).
- `alpctl` bridge, GitHub OAuth device flow, and plugins ported over.
- Devices view redesign and terminal correctness fixes.
- Release workflow and Gradle build set up for this repo.

## 1.6.3

- Session persistence and resume across process kills.
- SSH quick-connect profiles with one-tap reconnect.
- File browser copy/move/zip/share across Android and rootfs.
- Theme, font, and shortcut customization refinements.
- Stability fixes from the 1.6 test cycle.

## 1.3.1

- Custom one-tap command shortcuts (Settings → Custom shortcuts).
- Home-screen widget for jumping straight into a session.
- Pinch-to-zoom font sizing with content reflow.
- Fira Code with ligatures as default font.
- Bug fixes for keyboard resize and scrollback.

## 1.1.0

- Initial public release: Alpine Linux via proot, no root required.
- From-scratch VT100/ANSI terminal emulator with multi-tab sessions.
- Shared storage bind-mounted into the guest (`/sdcard`).
- Quick installers for Node.js, Python, git/curl, and agent CLIs.
- Rootfs backup and restore to a single `.tar.gz`.
