# GeckoView as an optional web engine for the web connectors

A feasibility analysis (December 2026). Nothing in the code changes with it.

## Verdict

**Feasible, with workarounds.** Everything the web connectors ask of the system WebView can be done
with GeckoView, and nothing blocks it. Three things are not one-to-one:

- Running a script in a page: GeckoView has no `evaluateJavascript`. A small WebExtension bundled
  in the APK carries the scripts and their results.
- Cookies: GeckoView has one cookie jar for the whole app, where the connectors keep one per
  service and account today.
- Identity: the sites see Firefox, not Chrome. Bot protections notice, so each service is checked.

The price is size, about 55-75 MB more per ABI. So the engine belongs in a separate APK for GitHub
Releases, used only when the system WebView is missing, too old or failing, or when the user picks
it. It should stay out of the F-Droid build.

## 1. What the connectors need from the engine today

Paths are shortened: `app/` is `android/app/src/main/java/com/xlollx/songport/`, `full/` is
`android/app/src/full/java/com/xlollx/songport/`, `bridge/` is
`android/bridge/src/main/java/com/xlollx/songport/ytmbridge/`.

1. **A sign-in page shown in an Activity** (`WebView(this)`, JavaScript and DOM storage on):
   `bridge/WebLoginActivity.kt:137` (Spotify, Apple, Deezer, SoundCloud, LiveOne, Anghami, Qobuz,
   Gaana, Audiomack, Tunefind), `bridge/LoginActivity.kt:49` (YouTube Music), the official OAuth
   sign-ins in `app/auth/WebAuthActivity.kt:74`, last.fm in `full/ui/LastFmWebLoginActivity.kt:92`,
   Amazon in `bridge/AmazonLoginActivity.kt:62` and `bridge/AmazonCaptureActivity.kt:80`.
2. **A page out of sight** (no Activity; a `WebView(app)` measured to the screen's size): last.fm's
   reads and writes in `full/ui/LastFmHiddenPage.kt:202`, the engine that sends the connectors'
   requests from the service's own page in `bridge/WebEngine.kt:137`, and the renewal and
   token-capture pages in `bridge/SessionRenewal.kt:159`, `YtmRenewal.kt:211`,
   `SoundCloudRenewal.kt:275`, `SpotifyBridge.kt:167`, `AppleBridge.kt:118`, `AmazonBridge.kt:320`,
   `YtmWeb.kt:143` and `TicketOnePage.kt:78`.
3. **A script run in the page, and its result read** (`evaluateJavascript(script) { raw -> }`, the
   result a JSON literal): the page's HTML (`full/ui/LastFmHiddenPage.kt:241`,
   `full/ui/SetlistSiteActivity.kt:102`, `bridge/SetlistBrowseActivity.kt:105`), a `fetch()` sent
   from the page (`LastFmHiddenPage.kt:94`), "is the account signed in" (`bridge/YtmRenewal.kt:248`,
   `full/ui/LastFmWebLoginActivity.kt:138`).
4. **The page calling the app** (`addJavascriptInterface(sink, "SpBridge")`): the token-capture
   hooks in `bridge/SpotifyBridge.kt:173` and `bridge/AmazonCaptureActivity.kt:101`, the bridge's
   engine in `bridge/WebEngine.kt:142`, Apple Music's sign-in page in
   `app/auth/AppleAuthActivity.kt:65`.
5. **Cookies**: read as a `Cookie` header, written back, a site cleared
   (`full/ui/LastFmWebJar.kt:40-79`); a jar per service and account (`bridge/Slots.kt:57`,
   `bridge/WebSession.kt:69`); third-party cookies allowed on sign-in pages
   (`app/auth/WebAuthActivity.kt:83`); the official sign-ins and last.fm in profiles of their own
   where the WebView has them (`app/auth/WebAuthActivity.kt:122`, `full/ui/LastFmWebJar.kt:26`,
   `app/providers/WebAccounts.kt:39`).
6. **A browser identity**: a desktop Chrome User-Agent at the system WebView's version, with
   matching client hints (`app/auth/WebAuthActivity.kt:144-158`, `bridge/BridgeUa.kt:41`); the
   `X-Requested-With` header an app's WebView adds, removed (`bridge/BridgeUa.kt:160`); the page's
   User-Agent kept for the app's own requests (`bridge/SoundCloudBridge.kt:257`).
7. **What the page does**: a load that ended, failed or got an HTTP error (`onPageFinished`,
   `onReceivedError`, `onReceivedHttpError`: `full/ui/LastFmHiddenPage.kt:220-226`); a redirect to
   catch or a link to keep on the page (`shouldOverrideUrlLoading`:
   `app/auth/WebAuthActivity.kt:161`); a popup to show above the page (`onCreateWindow`:
   `app/auth/WebAuthActivity.kt:86`); the requests a page makes, to read a token off one
   (`shouldInterceptRequest`: `bridge/SessionRenewal.kt:174`, `bridge/Slots.kt:90`).
8. **Staying alive**: a renderer that crashed or was stopped by the system (`onRenderProcessGone`:
   `app/auth/SafeWebViewClient.kt:20`); the engine's version, for the "WebView may be outdated"
   notice (`app/platform/WebViewInfo.kt:18`).
9. **Page settings**: no images on the page out of sight, no file access, no popups
   (`full/ui/LastFmHiddenPage.kt:204-212`); the app's own page served from the APK's assets
   (`app/auth/AppleAuthActivity.kt:83`).

## 2. The GeckoView way, operation by operation

GeckoView is a library (`org.mozilla.geckoview:geckoview`): one `GeckoRuntime` for the whole app, a
`GeckoSession` for each page, a `GeckoView` only to show one. The workarounds marked below all use
the same small WebExtension, written once and bundled in the APK's `assets/`.

| Need (section 1) | With GeckoView | Status |
|---|---|---|
| 1 Page shown in an Activity | A `GeckoView` in the layout, `setSession(session)`. The session has to survive the Activity being recreated, so it is kept outside it. | OK |
| 2 Page out of sight | `GeckoSession.open(runtime)` and `loadUri`, with no `GeckoView` at all. `setActive(true)` keeps its timers at full speed. | OK |
| 3 Script run, result read | No direct call. Kotlin sends a native message to the extension's background script, which passes it to a content script on the page; the value comes back the same way. | workaround |
| 4 Page calls the app | The content script's `browser.runtime.sendNativeMessage` arrives in `WebExtension.MessageDelegate.onMessage`. | OK |
| 5 Cookies read, set, cleared | `browser.cookies` in the extension; a site's data: the runtime's `StorageController.clearDataForBaseDomain`. | OK |
| 5 A jar per account | None: one runtime, one jar. The account's cookies go in before a page opens and the site is cleared after, one page per site at a time. | workaround |
| 5 Third-party cookies | A setting of the runtime (`ContentBlocking`, `CookieBehavior.ACCEPT_ALL`), not of one page. | OK |
| 6 Desktop identity | `GeckoSessionSettings.Builder().userAgentOverride(ua)`, or `userAgentMode(USER_AGENT_MODE_DESKTOP)`. | OK |
| 6 Client hints | Gecko sends no `sec-ch-ua` and has no `navigator.userAgentData`, so there is nothing to correct. | OK |
| 6 `X-Requested-With` | GeckoView never sends it. | OK |
| 7 Load ended, failed, HTTP error | `ProgressDelegate.onPageStop`, `NavigationDelegate.onLoadError`, `NavigationDelegate.onHttpError`. | OK |
| 7 Redirect, links | `NavigationDelegate.onLoadRequest` answers allow or deny. | OK |
| 7 Popup | `NavigationDelegate.onNewSession` returns a new session, shown in a second `GeckoView`. | OK |
| 7 Requests made by the page | The extension's `webRequest` listeners, which report to Kotlin and can also cancel or redirect. | workaround |
| 8 Renderer gone | `ContentDelegate.onCrash` and `onKill`: close the session and open a new one. The app itself is never killed. | OK |
| 8 Engine version | Fixed by the app: `GeckoRuntime.getVersion()`. The old-WebView notice is not needed. | OK |
| 9 No images, no popups | Popups: `onNewSession` returns null. Images: the extension's `webRequest` cancels them. | workaround |
| 9 The app's own page | Loaded from `resource://android/assets/`, or made a page of the extension. | workaround |

Four workarounds and no gap. They share one cost: a script's result crosses the extension as JSON,
so a call is a little slower than `evaluateJavascript`. The connectors poll every 250 ms or slower
(`full/ui/LastFmHiddenPage.kt:42`), which that does not disturb.

## 3. Size, license, flavors, distribution

### Size

Approximate: read from the published sizes of GeckoView-based browsers, not measured on a build of
Trackhop. The spike (section 4) replaces these numbers.

| ABI | Added to the APK |
|---|---|
| arm64-v8a | about 60-70 MB |
| armeabi-v7a | about 55-65 MB |
| x86_64 | about 65-75 MB |
| x86 | about 60-70 MB |

Another 10-15 MB or so go into every APK whatever its ABI (Gecko's own scripts and resources).
Nearly all of it is one native library, `libxul.so`, which no shrinker touches. An APK with all four
ABIs would gain about 270 MB, so the Gecko build is split per ABI: an arm64 one and an armeabi-v7a
one, each today's APK plus 65-85 MB. x86 stays in debug builds for emulators. The build downloads
one GeckoView AAR of about 250 MB. In memory, the engine stays loaded as long as the app runs.

### License

GeckoView is under the Mozilla Public License 2.0, which is fine for the GitHub build (AGPL-3.0)
and for F-Droid alike:

- An unmodified GeckoView may be bundled with a program under another license; Trackhop's license
  and its additional terms are not touched.
- The app must ship the MPL text, name GeckoView in `NOTICE` and in the About screen's list of
  components, and say where its source is (Mozilla's source archive of that release).
- Only a change to GeckoView's own files would have to be published under the MPL. Bundled as it
  comes, there is nothing to publish.
- "Firefox" is a Mozilla trademark: the engine is called GeckoView, and no Firefox logo is used.

### Flavors

Only `full` and `fdroid` have the web connectors built in; `play` and `appgallery` ship without them
(`STORE_BUILD` in `android/app/build.gradle`), so they are out. The engine is added to `full` alone,
as a new flavor `fullGecko` next to the others (`android/app/build.gradle:99`): the sources of
`full`, plus a `src/gecko` source set with the Gecko engine and the extension's files.

`fdroid` stays as it is for now. The license allows it, but F-Droid compiles the app from source
(`docs/guide/getting-started.md`) and, as far as this analysis knows, takes prebuilt binaries only
as an exception it reviews. GeckoView is about 250 MB of prebuilt native code. A `fdroidGecko`
flavor makes sense once F-Droid has answered whether it would build one. Until then a user of the
F-Droid build who needs the engine installs the Gecko file from GitHub: same package id and signing
key, so it replaces the app in place and keeps the accounts, and GitHub's update check takes over.

### Distribution

- **A. Bundled, in a variant of the app.** `fullGecko` has the package id and signing key of
  `full`. It is released on GitHub next to the other files, split per ABI. The self-update has to
  fetch the Gecko file of the same variant, or an update would quietly take the engine away.
- **B. A companion APK.** The main APK stays small and the engine is installed only by the phones
  that need it. But a page can not be shown or read across two apps for free: every sign-in screen
  and every page out of sight would be written a second time in the companion. The existing one,
  Trackhop Bridge (`docs/plugins.md`), holds whole connectors, not pages, and answers through a
  content provider with about 1 MB per call at most: less than the HTML of a heavy page.

**Recommendation: A, on GitHub Releases only.** B costs more than the engine itself and leaves the
main app with all of today's WebView code anyway.

## 4. Migration plan

Every step leaves the app shippable, with the system WebView as the engine until the Gecko one
passes the same checks connector by connector.

1. **Spike, on a branch that is not merged.** Add GeckoView to a debug build of `full`. Show one
   page in a `GeckoView`. Evaluate `1 + 1` in a session with no view, through the bundled
   extension. Read a cookie. Measure the real size per ABI, the time to the first page, memory, and
   what the engine downloads on its own when it first starts (the privacy policy has to say so).
   Then load last.fm's list page out of sight: whether the site's browser check accepts a Firefox
   engine is the main unknown. Decide here whether to go on.
2. **One interface for both engines.** `WebEngine` is already the name of the bridge's engine
   (`bridge/WebEngine.kt`), so the new ones are called `Page` and `Engine`:

   ```kotlin
   /** One open page: shown in an Activity, or out of sight. */
   interface Page {
       suspend fun open(url: String): Outcome          // Loaded, Http(code), Failed(why) or Gone
       suspend fun evaluate(script: String): String?   // a JSON literal, as evaluateJavascript gives it
       fun onRedirect(handler: (Uri) -> Boolean)       // true: the app takes the address, the page does not
       fun onPopup(show: () -> Unit)                   // the page's window.open()
       fun onGone(handler: () -> Unit)                 // a crash, or the system stopped the page
       fun close()
   }

   interface Engine {                                 // SystemEngine (today's code), GeckoEngine
       val userAgent: String
       fun newPage(ua: String?): Page
       fun attach(page: Page, container: ViewGroup)    // pages shown on screen only
       fun cookies(site: String): CookieAccess         // header(), put(header), clear()
   }
   ```

   `evaluate` keeps the shape `evaluateJavascript` has, so the callers' unwrapping of its result
   stays as it is.
3. **The system WebView behind the interface.** Move today's WebView code into `SystemEngine` with
   no change in behavior. The cookies move with it: `LastFmWebJar`, `Slots.cookies` and
   `WebSession.jar()` ask the engine instead of `CookieManager`.
4. **The Gecko engine.** `GeckoEngine` creates the one `GeckoRuntime` with the application context
   when a web connector is first used, not at start (it can not be shut down). `GeckoPage` maps the
   delegates of section 2 onto `Page`. The extension goes to `src/gecko/assets/`.
5. **Connector by connector.** After each: sign in, run the connector's flows (and, where there is
   one, its `androidTest` sign-in flow) on both engines, and keep the step only if both pass.
   1. last.fm's page out of sight (`LastFmHiddenPage`): already behind `LastFmWeb`'s `pageReader`
      and `pageWriter` (`full/providers/BuiltIn.kt:38-39`), one page at a time, no popups.
   2. The bridge's engine (`bridge/WebEngine`), then the pages that only run a script and read
      cookies: `SessionRenewal`, `YtmRenewal`, `SoundCloudRenewal`, `YtmWeb`, `TicketOnePage`.
   3. The pages that watch requests or take calls from the page: `SpotifyBridge`, `AmazonBridge`,
      `AppleBridge`.
   4. Sign-in screens without popups: `LoginActivity` (YouTube Music), `LastFmWebLoginActivity`,
      `AmazonLoginActivity`.
   5. Sign-in screens with popups: `WebLoginActivity`, one service at a time, then
      `AmazonCaptureActivity`.
   6. Screens that read the page they show: `SetlistSiteActivity`, `SetlistBrowseActivity`.
   7. The official sign-ins: `WebAuthActivity`, then `AppleAuthActivity` (its page moves into the
      extension). They are not web connectors, so they may stay on the system WebView, which keeps
      its "open in browser" way out.
6. **Choosing the engine.** A setting with three values: Automatic, System WebView, Mozilla.
   Automatic takes Mozilla when the build has it and the system WebView is missing, older than
   `WebViewAge`'s limit, or has failed (`SafeWebViewClient.onRenderProcessGone`, a load that keeps
   failing). On a phone with a sound WebView nothing changes.
7. **The variant and the release.** The `fullGecko` flavor, split per ABI; the self-update and the
   release notes name its files; `docs/guide/versions.md` says which phones want it; `NOTICE` and
   the privacy policy get their lines.

## 5. Risks and open questions

- **Bot protections know a browser by more than its User-Agent.** The bridge's engine sends the
  connectors' requests from the service's own page because that carries Chrome's TLS and HTTP
  fingerprint and its client hints (`bridge/WebEngine.kt:18-22`). GeckoView carries Firefox's. A
  Firefox fingerprint under a Chrome User-Agent is what a bot check looks for, so on Gecko the
  connectors must use Firefox's own User-Agent, in the page and in the app's requests. A service
  that refuses stays on the system WebView; the spike and step 5 find out which ones.
- **Accounts signed in as Chrome.** A saved session pairs the site's cookies with the User-Agent it
  was signed in under. Switching the engine may ask the user to sign in again to that service; the
  spike on last.fm tells.
- **One cookie jar.** Two accounts of one service can not have pages open at the same time. Today a
  sign-in screen already blocks the page out of sight for last.fm (`LastFmWebJar.signingIn`); every
  service needs the same rule.
- **A page out of sight has no real screen.** Check in the spike that a site which renders as the
  user scrolls still produces its list. If not, the session is attached to a `GeckoView` kept off
  screen at the screen's size.
- **Weight.** 65-85 MB more to download, and memory held for as long as the app runs. The page out
  of sight is already closed after a minute idle (`full/ui/LastFmHiddenPage.kt:43`); the runtime
  stays.
- **Upkeep.** A second engine for good. GeckoView gets a release every few weeks, and the app
  carries its security fixes where the system WebView updates on its own.
- **To confirm:** whether F-Droid would build a variant with GeckoView; that the chosen GeckoView
  release runs on devices with 16 KB memory pages; what the engine downloads when it first starts.
