@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class, kotlinx.cinterop.BetaInteropApi::class)

package com.xlollx.songport.phone

import com.xlollx.songport.server.PhoneFace
import com.xlollx.songport.server.PhoneView
import com.xlollx.songport.server.PhoneViewEvents
import com.xlollx.songport.server.PhoneViews
import com.xlollx.songport.server.faceAt
import com.xlollx.songport.server.withAccountChoice
import kotlinx.cinterop.ObjCSignatureOverride
import kotlinx.cinterop.useContents
import platform.CoreGraphics.CGRectMake
import platform.Foundation.NSDate
import platform.Foundation.NSError
import platform.Foundation.NSHTTPCookie
import platform.Foundation.NSJSONSerialization
import platform.Foundation.NSJSONWritingFragmentsAllowed
import platform.Foundation.NSOperatingSystemVersion
import platform.Foundation.NSProcessInfo
import platform.Foundation.NSString
import platform.Foundation.NSURL
import platform.Foundation.NSURLRequest
import platform.Foundation.NSUTF8StringEncoding
import platform.Foundation.NSUUID
import platform.Foundation.create
import platform.Foundation.dataUsingEncoding
import platform.Foundation.dateWithTimeIntervalSince1970
import platform.Foundation.timeIntervalSince1970
import platform.UIKit.NSForegroundColorAttributeName
import platform.UIKit.UIAction
import platform.UIKit.UIApplication
import platform.UIKit.UIBarButtonItem
import platform.UIKit.UIColor
import platform.UIKit.UINavigationBarAppearance
import platform.UIKit.UINavigationController
import platform.UIKit.UIRectEdgeNone
import platform.UIKit.UIScreen
import platform.UIKit.UIView
import platform.UIKit.UIViewAutoresizingFlexibleHeight
import platform.UIKit.UIViewAutoresizingFlexibleWidth
import platform.UIKit.UIViewController
import platform.UIKit.UIWindow
import platform.UIKit.accessibilityElementsHidden
import platform.UIKit.labelColor
import platform.UIKit.navigationItem
import platform.UIKit.resolvedColorWithTraitCollection
import platform.UIKit.setModalInPresentation
import platform.UIKit.systemBackgroundColor
import platform.Foundation.HTTPMethod
import platform.Foundation.setValue
import platform.WebKit.WKAudiovisualMediaTypeAll
import platform.WebKit.WKContentMode
import platform.WebKit.WKNavigation
import platform.WebKit.WKNavigationAction
import platform.WebKit.WKNavigationActionPolicy
import platform.WebKit.WKNavigationDelegateProtocol
import platform.WebKit.WKScriptMessage
import platform.WebKit.WKScriptMessageHandlerProtocol
import platform.WebKit.WKUIDelegateProtocol
import platform.WebKit.WKUserContentController
import platform.WebKit.WKUserScript
import platform.WebKit.WKUserScriptInjectionTime
import platform.WebKit.WKWebView
import platform.WebKit.WKWebViewConfiguration
import platform.WebKit.WKWebpagePreferences
import platform.WebKit.WKWebsiteDataStore
import platform.WebKit.WKWindowFeatures
import platform.darwin.DISPATCH_TIME_NOW
import platform.darwin.NSObject
import platform.darwin.dispatch_async
import platform.darwin.dispatch_get_main_queue
import platform.darwin.dispatch_semaphore_create
import platform.darwin.dispatch_semaphore_signal
import platform.darwin.dispatch_semaphore_wait
import platform.darwin.dispatch_time

/** Something done on the screen's thread, waited for here: [work] is given what to call with its result. Never on that thread. */
private fun <T> onScreen(seconds: Int = 20, work: ((T?) -> Unit) -> Unit): T? {
    check(!platform.Foundation.NSThread.isMainThread) { "a web view is asked for from the screen's own thread" }
    val done = dispatch_semaphore_create(0)
    var got: T? = null
    dispatch_async(dispatch_get_main_queue()) { work { got = it; dispatch_semaphore_signal(done) } }
    dispatch_semaphore_wait(done, dispatch_time(DISPATCH_TIME_NOW, seconds * 1_000_000_000L))
    return got
}
private fun host(): UIWindow? = UIApplication.sharedApplication.windows.mapNotNull { it as? UIWindow }.let { all -> all.firstOrNull { it.keyWindow } ?: all.firstOrNull() }
/** What a window of the app's goes over: the topmost one there is. */
internal fun front(): UIViewController? {
    var top = host()?.rootViewController ?: return null
    while (true) { top = top.presentedViewController?.takeIf { !it.beingDismissed } ?: return top }
}
internal fun later(work: () -> Unit) = dispatch_async(dispatch_get_main_queue(), work)

/** Any value JSON knows, a bare one too. */
private fun json(value: Any?): String? = value?.let { NSJSONSerialization.dataWithJSONObject(it, NSJSONWritingFragmentsAllowed, null) }?.let { NSString.create(it, NSUTF8StringEncoding) as String? }

/** The iPhone's own web views behind [PhoneViews]: Safari's engine, with Safari's own names. */
internal object WebViews : PhoneViews {
    private val system: String = NSProcessInfo.processInfo.operatingSystemVersion.useContents { "$majorVersion.$minorVersion" }
    override val version: String = "iOS $system"

    /** iOS 17 keeps a store of its own for each profile; before, one lasts as long as the app, and the pages get the kept cookies back. */
    private val lasting = system.substringBefore('.').toInt() >= 17
    /** Only on the screen's thread. */
    private val stores = HashMap<String, WKWebsiteDataStore>()
    private fun store(profile: String): WKWebsiteDataStore = stores.getOrPut(profile) {
        if (!lasting) return@getOrPut WKWebsiteDataStore.nonPersistentDataStore()
        val h = profile.filter { it.isDigit() || it in 'a'..'f' }.padEnd(32, '0').take(32)
        WKWebsiteDataStore.dataStoreForIdentifier(NSUUID(uUIDString = "${h.take(8)}-${h.substring(8, 12)}-${h.substring(12, 16)}-${h.substring(16, 20)}-${h.substring(20)}"))
    }

    override fun cookies(profile: String): String = onScreen<String> { done ->
        store(profile).httpCookieStore.getAllCookies { all ->
            done(json(all.orEmpty().mapNotNull { it as? NSHTTPCookie }.map { c ->
                listOfNotNull(
                    "name" to c.name, "value" to c.value, "domain" to c.domain, "path" to c.path, "secure" to c.secure, "httpOnly" to c.HTTPOnly,
                    c.expiresDate?.let { "expires" to it.timeIntervalSince1970 }, if (c.expiresDate == null) "session" to true else null, c.sameSitePolicy?.let { "sameSite" to it },
                ).toMap()
            }))
        }
    } ?: "[]"

    override fun putCookies(profile: String, cookies: String) {
        val all = (cookies as NSString).dataUsingEncoding(NSUTF8StringEncoding)?.let { NSJSONSerialization.JSONObjectWithData(it, 0u, null) } as? List<*> ?: return
        onScreen<Unit> { done ->
            val into = store(profile).httpCookieStore
            val made = all.mapNotNull { e ->
                val c = e as? Map<*, *> ?: return@mapNotNull null
                // The browser protocol's words: a cookie of a single host has that host's address, not a domain.
                val domain = c["domain"] as? String ?: (c["url"] as? String)?.let { NSURL.URLWithString(it)?.host } ?: return@mapNotNull null
                NSHTTPCookie.cookieWithProperties(listOfNotNull<Pair<Any?, Any?>>(
                    "Name" to c["name"], "Value" to c["value"].toString(), "Domain" to domain, "Path" to (c["path"] ?: "/"),
                    if (c["secure"] == true) "Secure" to "TRUE" else null, if (c["httpOnly"] == true) "HttpOnly" to "TRUE" else null,
                    (c["expires"] as? Number)?.let { "Expires" to NSDate.dateWithTimeIntervalSince1970(it.toDouble()) }, (c["sameSite"] as? String)?.let { "SameSite" to it },
                ).toMap())
            }
            var left = made.size
            if (left == 0) done(Unit)
            made.forEach { c -> into.setCookie(c) { if (--left == 0) done(Unit) } }
        }
    }

    override fun forget(profile: String) {
        onScreen<Unit> { done -> store(profile).removeDataOfTypes(WKWebsiteDataStore.allWebsiteDataTypes(), NSDate.dateWithTimeIntervalSince1970(0.0)) { done(Unit) } }
    }

    override fun open(profile: String, title: String?, face: PhoneFace, wide: Boolean, on: PhoneViewEvents): PhoneView =
        onScreen<PhoneView> { done -> done(View(store(profile), title, face, wide, on)) } ?: throw IllegalStateException("the screen did not answer")

    /** "Version/18.5", as this iPhone's Safari says it. */
    private val mark = "Version/$system"
    private const val COMPUTER = "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/605.1.15 (KHTML, like Gecko)" // What WebKit itself sends for "Request Desktop Website".

    /** One web view, or a window with one; every line of it on the screen's thread. */
    private class View(store: WKWebsiteDataStore, title: String?, private val face: PhoneFace, wide: Boolean, private val on: PhoneViewEvents) : PhoneView {
        private val window = title != null
        private val about = WKWebViewConfiguration().apply {
            websiteDataStore = store
            preferences.javaScriptCanOpenWindowsAutomatically = window
            // Nothing plays by itself: these pages are for signing in and for the calls.
            mediaTypesRequiringUserActionForPlayback = WKAudiovisualMediaTypeAll
            allowsInlineMediaPlayback = true
        }
        private val eyes = Eyes()
        private val web: WKWebView
        private var own: String? = null
        private var screen: UINavigationController? = null
        private var over = false
        /** Google said no to the view as it is: from then on it carries Safari's ending there too, once. */
        private var ending = false
        private var google: String? = null
        private val popups = ArrayList<WKWebView>()
        private val room = UIView(CGRectMake(0.0, 0.0, 390.0, 700.0))

        init {
            val size = UIScreen.mainScreen.bounds.useContents { size.width to size.height }
            val (w, h) = if (wide) WIDE to WIDE * size.second / size.first else size
            web = WKWebView(CGRectMake(0.0, 0.0, if (window || !wide) w else WIDE, if (window || !wide) h else 900.0), about)
            web.navigationDelegate = eyes; web.UIDelegate = eyes
            open.add(this)
            if (window) show(title!!, wide) else host()?.let { place ->
                // Behind the app's page and in its window: iOS lets a view that is nowhere fall asleep.
                web.userInteractionEnabled = false; web.accessibilityElementsHidden = true
                place.insertSubview(web, 0)
            }
        }


        private fun show(title: String, wide: Boolean) {
            web.setValue("site", forKey = "accessibilityIdentifier")
            room.backgroundColor = UIColor.systemBackgroundColor
            val page = Room(room) { fit(wide) }
            // Below the bar, not under it: on a dark site its title could not be read.
            page.edgesForExtendedLayout = UIRectEdgeNone
            room.addSubview(web)
            page.title = title
            // In words: iOS 26 draws its own "Done" as a tick, and the page before says to press Done.
            page.navigationItem.leftBarButtonItem = button("cancel", false)
            page.navigationItem.rightBarButtonItem = button("ios_press_done", true)
            val nav = UINavigationController(rootViewController = page)
            val from = front() ?: return on.closed(false)
            // The bar's two colours are the app's, fixed together: iOS 26 gives the title the colours of the site below it, white on white over a dark one.
            fun now(c: UIColor) = c.resolvedColorWithTraitCollection(from.traitCollection)
            UINavigationBarAppearance().let {
                it.configureWithOpaqueBackground()
                it.backgroundColor = now(UIColor.systemBackgroundColor); it.titleTextAttributes = mapOf<Any?, Any?>(NSForegroundColorAttributeName to now(UIColor.labelColor))
                nav.navigationBar.standardAppearance = it; nav.navigationBar.scrollEdgeAppearance = it; nav.navigationBar.compactAppearance = it
            }
            nav.setModalInPresentation(true)
            screen = nav
            from.presentViewController(nav, true, null)
        }
        private fun button(word: String, done: Boolean) = UIBarButtonItem(primaryAction = UIAction.actionWithTitle(PhoneServer.say(word, emptyList()), null, null) { on.closed(done); end() })

        /** The page fills the window; one that wants a computer's width is laid out so wide and drawn smaller. */
        private fun fit(wide: Boolean) {
            val (w, h) = room.bounds.useContents { size.width to size.height }
            val scale = if (wide && w < WIDE) w / WIDE else 1.0
            web.transform = platform.CoreGraphics.CGAffineTransformMakeScale(scale, scale)
            web.setBounds(CGRectMake(0.0, 0.0, w / scale, h / scale))
            web.setCenter(platform.CoreGraphics.CGPointMake(w / 2, h / 2))
        }

        override val address: String? get() = onScreen<String> { it(web.URL?.absoluteString) }
        override fun load(url: String) = later { NSURL.URLWithString(url)?.let { web.loadRequest(NSURLRequest.requestWithURL(it)) } ?: on.failed("not an address") }
        override fun blank(origin: String) = later { web.loadHTMLString("<!doctype html>", NSURL.URLWithString("$origin/")) }
        override fun show(html: String, address: String) = later { web.loadHTMLString(html, NSURL.URLWithString(address)) }
        override fun script(source: String) = later { web.configuration.userContentController.addUserScript(WKUserScript(source, WKUserScriptInjectionTime.WKUserScriptInjectionTimeAtDocumentStart, false)) }
        override fun listen() = later { web.configuration.userContentController.addScriptMessageHandler(eyes, "trackhop") }
        override fun ask(expression: String): String? = onScreen<String> { done -> web.evaluateJavaScript(expression) { r, e -> done(if (e == null) json(r) else null) } }
        override fun close() = later { end() }

        private fun end() {
            if (over) return
            over = true
            popups.forEach { it.stopLoading(); it.removeFromSuperview() }
            web.stopLoading()
            web.configuration.userContentController.removeAllScriptMessageHandlers()
            val gone = { web.navigationDelegate = null; web.UIDelegate = null; web.removeFromSuperview(); open.remove(this); Unit }
            screen?.let { it.dismissViewControllerAnimated(true, gone) } ?: gone()
        }

        // ---- the names it goes by

        /** What the view sends for [to]; null: what WebKit sends by itself. */
        private fun agent(to: PhoneFace): String? = when {
            to == PhoneFace.DESKTOP -> "$COMPUTER $mark Safari/605.1.15"
            to == PhoneFace.PHONE || ending -> own?.replace(" Mobile/", " $mark Mobile/")?.plus(" Safari/604.1")
            else -> null
        }
        private fun wear(view: WKWebView, to: PhoneFace): Boolean {
            val wanted = agent(to)
            if (view.customUserAgent.orEmpty() == wanted.orEmpty()) return false
            view.customUserAgent = wanted
            return true
        }

        /** What WebKit tells and asks. */
        private inner class Eyes : NSObject(), WKNavigationDelegateProtocol, WKUIDelegateProtocol, WKScriptMessageHandlerProtocol {
            override fun webView(webView: WKWebView, decidePolicyForNavigationAction: WKNavigationAction, preferences: WKWebpagePreferences, decisionHandler: (WKNavigationActionPolicy, WKWebpagePreferences?) -> Unit) {
                val act = decidePolicyForNavigationAction
                fun say(go: Boolean) = decisionHandler(if (go) WKNavigationActionPolicy.WKNavigationActionPolicyAllow else WKNavigationActionPolicy.WKNavigationActionPolicyCancel, preferences)
                val url = act.request.URL ?: return say(true)
                // A link to the service's app or to the App Store: the sign-in stays in this window, as on Android.
                if (url.scheme?.lowercase() !in listOf("http", "https", "about", "blob", "data")) return say(false)
                if (act.targetFrame?.mainFrame != true) return say(true)
                val to = faceAt(face, url.host)
                if (to == PhoneFace.DESKTOP) preferences.preferredContentMode = WKContentMode.WKContentModeDesktop
                if (own == null && (to != PhoneFace.OWN || ending)) {
                    // The first page of all: the view is asked its own name before it goes anywhere.
                    say(false)
                    webView.evaluateJavaScript("navigator.userAgent") { a, _ -> own = a as? String ?: ""; webView.loadRequest(act.request) }
                    return
                }
                if (url.host == "accounts.google.com") {
                    if (google == null) google = url.absoluteString
                    // Turned away as an app's view: once more with the ending of this iPhone's own Safari, never as anything else.
                    if (url.path?.contains("/signin/rejected") == true && !ending && to == PhoneFace.OWN) {
                        ending = true
                        PhoneServer.note("Google turned the sign-in away; once more with Safari's own ending")
                        say(false)
                        NSURL.URLWithString(google!!)?.let { webView.loadRequest(NSURLRequest.requestWithURL(it)) }
                        return
                    }
                }
                val changed = wear(webView, to)
                val asks = if (face == PhoneFace.OWN) null else url.absoluteString?.let { withAccountChoice(it) }
                // The name changes with the next request, so this one starts again with it; a form that was sent goes on as it is.
                if ((changed || asks != null) && (act.request.HTTPMethod ?: "GET") == "GET") {
                    say(false)
                    webView.loadRequest(if (asks != null) NSURLRequest.requestWithURL(NSURL.URLWithString(asks)!!) else act.request)
                } else say(true)
            }

            @ObjCSignatureOverride override fun webView(webView: WKWebView, didCommitNavigation: WKNavigation?) { if (webView == web) on.arrived(web.URL?.absoluteString.orEmpty()) }
            @ObjCSignatureOverride override fun webView(webView: WKWebView, didFinishNavigation: WKNavigation?) { if (webView == web) on.loaded() }
            @ObjCSignatureOverride override fun webView(webView: WKWebView, didFailProvisionalNavigation: WKNavigation?, withError: NSError) = failed(webView, withError)
            @ObjCSignatureOverride override fun webView(webView: WKWebView, didFailNavigation: WKNavigation?, withError: NSError) = failed(webView, withError)
            private fun failed(view: WKWebView, e: NSError) {
                // -999 and 102: stopped by ourselves, to start again with another name.
                if (view != web || e.code == -999L || e.code == 102L) return
                on.failed((NET[e.code]?.let { "$it: " } ?: "") + "${e.localizedDescription} (${e.code})")
            }
            override fun webViewWebContentProcessDidTerminate(webView: WKWebView) { if (window) webView.reload() else on.closed(false) }

            // ---- "Continue with Facebook", Apple's own window…: a real second page above the first, which gets its answer back

            override fun webView(webView: WKWebView, createWebViewWithConfiguration: WKWebViewConfiguration, forNavigationAction: WKNavigationAction, windowFeatures: WKWindowFeatures): WKWebView? {
                if (!window) return null
                val popup = WKWebView(room.bounds, createWebViewWithConfiguration)
                popup.autoresizingMask = UIViewAutoresizingFlexibleWidth or UIViewAutoresizingFlexibleHeight
                popup.setValue("popup", forKey = "accessibilityIdentifier")
                popup.navigationDelegate = this; popup.UIDelegate = this
                popup.customUserAgent = webView.customUserAgent
                room.addSubview(popup)
                popups += popup
                return popup
            }
            override fun webViewDidClose(webView: WKWebView) { if (popups.remove(webView)) webView.removeFromSuperview() }

            override fun userContentController(userContentController: WKUserContentController, didReceiveScriptMessage: WKScriptMessage) { (didReceiveScriptMessage.body as? String)?.let { on.said(it) } }
        }
    }

    /** iOS holds a view's helpers loosely: they stay here while the view is open. */
    private val open = HashSet<View>()
    private const val WIDE = 1280.0
    /** The names the engine tells a lost connection by (NetWords). */
    private val NET = mapOf(-1009L to "ERR_INTERNET_DISCONNECTED", -1003L to "ERR_NAME_NOT_RESOLVED", -1006L to "ERR_NAME_NOT_RESOLVED", -1001L to "ERR_CONNECTION_TIMED_OUT", -1004L to "ERR_CONNECTION_REFUSED", -1005L to "ERR_CONNECTION_RESET")
}

private class Room(private val room: UIView, private val laid: () -> Unit) : UIViewController(nibName = null, bundle = null) {
    override fun loadView() { view = room }
    override fun viewDidLayoutSubviews() { super.viewDidLayoutSubviews(); laid() }
}
