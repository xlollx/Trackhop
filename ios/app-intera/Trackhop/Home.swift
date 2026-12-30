import AuthenticationServices
import SafariServices
import SwiftUI
import TrackhopPages
import WebKit

/// The engine, the window on its pages, and what passes between them and the phone.
final class Home: NSObject, ObservableObject {
    enum State: Equatable { case starting, open, failed(String) }
    @Published private(set) var state = State.starting
    /// A file the pages gave (a backup, a playlist): iOS asks where it goes.
    @Published var shared: SharedFile?
    /// The last run ended all of a sudden: said once, in one line, with the log to share.
    @Published var fell = false
    /// Until when the app opens, when that is near: [Expiry].
    @Published var expires: Date?
    /// The first page takes so long that the person may want to do something about it.
    @Published private(set) var slow = false
    private var entered = Date()
    /// When iOS last ended the pages' process: twice in a moment, and opening them again would go on for ever.
    private var lost = Date.distantPast
    /// The colours of the page, at its foot and at its head: the strips of the screen it does not reach wear them too.
    @Published private(set) var ground = UIColor.systemBackground
    @Published private(set) var sky = UIColor.systemBackground
    @Published private(set) var shaded = false
    private var address: NSKeyValueObservation?
    /// The style the pages wear, for the app's own pieces.
    @Published private(set) var look = Look()
    /// The theme chosen in the pages' settings; nil: the phone's own.
    @Published private(set) var theme: ColorScheme?
    let web: WKWebView
    let long = LongSync()
    private let keep = KeepGoing()
    private var saved = Date()
    let lock = Lock()
    private(set) var server: PhoneServer?
    private var signIn: ASWebAuthenticationSession?
    private var background = UIBackgroundTaskIdentifier.invalid
    private var watch: Timer?
    private var downloads: [ObjectIdentifier: URL] = [:]
    /// The page the person was on when iOS ended the app, or when another app took the pages' port: opened again.
    private struct Before: Codable { var page: String; var base: String; var state: Data? }
    private var before: Before?
    /// A page that could not be reached is asked for once more, after the engine's door was opened again.
    private var retried = false
    /// Off the screen since the last time it was on it: only then can iOS have closed the engine's door.
    private var slept = false
    /// The syncs were asked to wait, before iOS stops the app.
    private var waits = false
    /// When the app left the screen, and the seconds the tests give it there: a simulator stops nobody.
    private var since = Date()
    private var given: TimeInterval? {
        #if targetEnvironment(simulator)
        return ProcessInfo.processInfo.environment["GIVEN"].flatMap(TimeInterval.init)
        #else
        return nil
        #endif
    }
    private let kept = URL(fileURLWithPath: NSSearchPathForDirectoriesInDomains(.applicationSupportDirectory, .userDomainMask, true)[0]).appendingPathComponent("last-page")
    /// The tests' own services instead of the real ones (never in the app for a phone).
    fileprivate var pretend: String? {
        #if targetEnvironment(simulator)
        return ProcessInfo.processInfo.environment["PRETEND"]
        #else
        return nil
        #endif
    }

    override init() {
        let about = WKWebViewConfiguration()
        // The owner's cookie lasts as long as the engine: nothing of the pages stays in the web view's own store.
        about.websiteDataStore = .nonPersistent()
        about.userContentController.add(Errors(), name: "wrong")
        about.userContentController.addUserScript(WKUserScript(source: """
            { let n = 0; const tell = t => { if (n++ < 5) webkit.messageHandlers.wrong.postMessage(String(t).slice(0, 300)) };
              addEventListener('error', e => tell(e.message + ' at ' + String(e.filename).replace(/^\\w+:\\/\\/[^/]+/, '').split('?')[0] + ':' + e.lineno));
              addEventListener('unhandledrejection', e => tell(e.reason)) }
            """, injectionTime: .atDocumentStart, forMainFrameOnly: true))
        web = WKWebView(frame: .zero, configuration: about)
        super.init()
        fell = Diary.begin()
        expires = Expiry.look()
        web.navigationDelegate = self
        web.uiDelegate = self
        web.allowsBackForwardNavigationGestures = true
        // A link held down would show the page as somebody else sees it (nothing), and offer to keep an address that means nothing outside.
        web.allowsLinkPreview = false
        web.accessibilityIdentifier = "pages"
        // Between two pages, and before the first: the phone's own background, not a white flash in the dark theme.
        web.isOpaque = false
        web.backgroundColor = .systemBackground
        web.scrollView.backgroundColor = .systemBackground
        // A sheet of the page is a place in its address ("#new-sync"): its shade goes on over the head of the screen too.
        address = web.observe(\.url) { [weak self] w, _ in
            w.evaluateJavaScript("!!document.querySelector('.sheet:target')") { is_, _ in self?.shaded = is_ as? Bool ?? false }
        }
        web.addGestureRecognizer(Touches { [weak self] in self?.long.touch() })
        keep.stopped = { [weak self] in self?.stopped() }
        keep.over = { [weak self] in self?.over() }
        start()
    }

    func start() {
        entered = Date()
        state = .starting
        if server == nil, let was = try? Data(contentsOf: kept) {
            before = try? PropertyListDecoder().decode(Before.self, from: was)
            try? FileManager.default.removeItem(at: kept)
        }
        // Started before by Shortcuts, without a window: iOS may have closed its door meanwhile, and its syncs may be waiting.
        let there = Engine.server != nil
        if let pretend { PhoneServer.companion.pretend(at: pretend) }
        Engine.start { [weak self] done in
            guard let self else { return }
            switch done {
            case .failure(let e): self.state = .failed(e.localizedDescription)
            case .success(let s):
                if self.server == nil { s.whenSyncsChange { [weak self] in DispatchQueue.main.async { self?.follow() } } }
                self.server = s
                if there {
                    do { try s.back() } catch { self.state = .failed(error.localizedDescription); return }
                    s.goOn()
                }
                self.lock.arrived(on: s.locked, first: true); self.enter()
            }
        }
        watch?.invalidate()
        watch = Timer.scheduledTimer(withTimeInterval: 2, repeats: true) { [weak self] _ in self?.tick() }
    }

    /// The time iOS 26 gives a sync off the screen: asked for as soon as one starts, and told how far it is.
    private func follow() {
        guard let server else { return }
        keep.follow(server, front: !slept)
        if long.goes != keep.on { long.goes = keep.on }
        // Granted a moment after the app had left: the half minute is not needed.
        if keep.on, !waits { endBackground() }
    }

    private func tick() {
        // Time off the screen is not waited by anybody.
        if state != .starting || slept { entered = Date() }
        let late = Date().timeIntervalSince(entered) > 15
        if late != slow { slow = late; if late { Diary.note("no page after 15 s, the engine \(server == nil ? "is not there" : "is there")") } }
        Diary.seen(front: UIApplication.shared.applicationState == .active, busy: server?.busy ?? false)
        guard let server else { return }
        follow()
        if !slept {
            long.tick(server, shut: lock.closed, keep: keep)
            // Where a sync goes on only while the app is on the screen, the screen does not turn off by itself meanwhile.
            UIApplication.shared.isIdleTimerDisabled = server.busy && long.staysOn
            return
        }
        guard keep.on || background != .invalid else { return }
        long.tickAway(server)
        if keep.on {
            // iOS may also end the app without a word.
            if Date().timeIntervalSince(saved) > 20 { saved = Date(); server.away() }
            return
        }
        let left = min(UIApplication.shared.backgroundTimeRemaining, given.map { $0 - Date().timeIntervalSince(since) } ?? .infinity)
        if !server.busy { long.awayOver(); return endBackground() }
        // Not at the last instant: the song at hand is answered first, and it may take several questions to a slow service.
        if left < 16, !waits { wait() }
    }

    /// iOS is about to stop the app: every sync ends the song it is at and waits, and the last words are on the disk.
    private func wait() {
        guard let server, !waits else { return }
        waits = true
        long.pause(server)
        settle(until: Date().addingTimeInterval(12))
    }
    private func settle(until end: Date) {
        guard let server, waits, slept else { return }
        // iOS wants its long task back in a few seconds; what is left of the half minute is for a service that answers slowly.
        if server.still || Date() > end.addingTimeInterval(-9) { keep.finish(whole: false) }
        if server.still || Date() > end || UIApplication.shared.backgroundTimeRemaining < 4 { server.away(); server.note(text: server.still ? "the syncs wait" : "the app stops with a question open"); return endBackground() }
        DispatchQueue.main.asyncAfter(deadline: .now() + 0.25) { [weak self] in self?.settle(until: end) }
    }

    /// iOS, or the person in iOS's own progress, ended the sync's time off the screen.
    private func stopped() {
        long.goes = false
        guard slept else { return keep.finish(whole: false) }
        // Before the task is given back: from then on there may be no time to ask for.
        takeBackground()
        wait()
    }

    /// The syncs that went on off the screen are over: said, and on the disk, before iOS may stop the app.
    private func over() {
        guard let server, slept else { return }
        takeBackground()
        long.tickAway(server)
        long.awayOver()
        server.away()
        DispatchQueue.main.asyncAfter(deadline: .now() + 3) { [weak self] in if self?.server?.busy == false { self?.endBackground() } }
    }

    private func takeBackground() {
        guard background == .invalid else { return }
        background = UIApplication.shared.beginBackgroundTask { [weak self] in self?.server?.away(); self?.endBackground() }
    }

    func moved(to phase: ScenePhase) {
        Diary.seen(front: phase == .active, busy: server?.busy ?? false)
        guard let server else { return }
        switch phase {
        case .background:
            // A tap a moment before: iOS still takes the request now.
            follow()
            slept = true; waits = false; since = Date()
            keep.moved(front: false)
            lock.left(on: server.locked)
            long.left(server)
            server.away()
            if let now = here(), let data = try? PropertyListEncoder().encode(now) { try? data.write(to: kept, options: .atomic) }
            // iOS gives about half a minute more: enough for a short sync to end, not for a long one.
            if server.busy, !keep.on { takeBackground() }
        case .active:
            expires = Expiry.look()
            endBackground()
            if !keep.on { keep.finish(whole: false) }
            if slept { slept = false; waits = false; keep.moved(front: true); lock.arrived(on: server.locked, first: false); reach { _ in }; long.back(server); follow(); refresh() }
        default: break
        }
    }

    /// The page drawn while the syncs waited still says "paused", and offers to go on, when they are at work again.
    private func refresh() {
        guard server?.busy == true else { return }
        DispatchQueue.main.asyncAfter(deadline: .now() + 0.8) { [weak self] in
            guard let self, self.server?.busy == true, self.server?.still == false else { return }
            self.web.evaluateJavaScript("if (!/^(INPUT|TEXTAREA|SELECT)$/.test((document.activeElement || {}).tagName) && (location.pathname == '/' || document.querySelector('form[action$=\"/resume\"]'))) location.reload()")
        }
    }

    private func dress() {
        let chosen = server?.theme
        let now: ColorScheme? = chosen == "dark" ? .dark : chosen == "light" ? .light : nil
        if now != theme { theme = now }
        web.callAsyncJavaScript("""
            const c = e => { for (; e; e = e.parentElement) { const b = getComputedStyle(e).backgroundColor; if (b && b !== 'transparent' && !/[,/] *0\\)$/.test(b)) return b } return '' };
            // A style painted with a picture (Vinyl's grooves) ends in the last colour of its picture.
            const last = (getComputedStyle(document.body).backgroundImage.match(/(rgba?|color)\\([^)]*\\)/g) || []).pop() || '';
            const probe = document.createElement('i'); document.body.appendChild(probe);
            const v = n => { probe.style.color = ''; probe.style.color = 'var(--' + n + ')'; return probe.style.color && getComputedStyle(document.documentElement).getPropertyValue('--' + n) ? getComputedStyle(probe).color : '' };
            const all = {}; for (const n of names) all[n] = v(n);
            probe.remove();
            const px = n => { const p = parseFloat(getComputedStyle(document.documentElement).getPropertyValue('--' + n)); return isNaN(p) ? '22' : String(p) };
            // At the head of the screen: the bar of an inner page (or of a wide window), else the page itself, whose title stands on nothing.
            const has = s => { const e = document.querySelector(s); return e && getComputedStyle(e).display !== 'none' };
            const barred = has('.top') || document.body.classList.contains('in') && has('.head');
            const ground = c(document.body) || last;
            all[':ground'] = ground; all[':sky'] = barred ? all.bar || c(document.querySelector('.head')) || ground : ground;
            all[':card'] = px('card-r'); all[':button'] = px('btn-r');
            return all
            """, arguments: ["names": Look.names], in: nil, in: .page) { [weak self] answer in
            guard let self, let said = (try? answer.get()) as? [String: String] else { return }
            var colours: [String: UIColor] = [:]
            for n in Look.names { colours[n] = said[n].flatMap(Home.colour) }
            let look = Look(colours: colours, card: said[":card"].flatMap(Double.init).map { CGFloat($0) } ?? 22, button: said[":button"].flatMap(Double.init).map { CGFloat($0) } ?? 22)
            if look != self.look { self.look = look }
            if let c = Home.colour(said[":ground"] ?? "") { self.ground = c; self.web.backgroundColor = c; self.web.scrollView.backgroundColor = c }
            if let c = Home.colour(said[":sky"] ?? "") { self.sky = c }
        }
    }
    /// "rgb(250, 247, 240)", "rgba(…, 0.9)" or "color(srgb 0.98 0.97 0.94)", as WebKit writes a colour.
    static func colour(_ text: String) -> UIColor? {
        let n = text.components(separatedBy: CharacterSet(charactersIn: "0123456789.").inverted).compactMap(Double.init)
        guard n.count >= 3 else { return nil }
        let most = text.hasPrefix("rgb") ? 255.0 : 1.0
        return UIColor(red: n[0] / most, green: n[1] / most, blue: n[2] / most, alpha: 1)
    }

    /// "Try again": the engine is there once started, only its door may have to open again.
    func again() {
        entered = Date(); state = .starting
        guard server != nil else { return start() }
        reach { if $0.here() == nil { $0.enter() } else { $0.web.reload() } }
    }

    /// The window's first page: it makes this window the owner's, once.
    private func enter() {
        guard let server, let first = URL(string: server.entrance()) else { return }
        state = .starting
        web.load(URLRequest(url: first))
    }

    /// Opens the engine's door again, closed by iOS while the app slept. When another app has its port by now the pages are
    /// somewhere else: the window goes in again from there and finds the page it was on; if not, [then].
    private func reach(then: (Home) -> Void) {
        guard let server else { return }
        let was = server.base, page = here()
        do { try server.back() } catch { state = .failed(error.localizedDescription); return }
        if server.base == was { then(self) } else { before = page; enter() }
    }

    /// Where the person is now; nothing on a page that is asked for only once (the way in, the end of a sign-in).
    private func here() -> Before? {
        guard let server, let at = web.url?.absoluteString, at.hasPrefix(server.base + "/") else { return nil }
        let page = String(at.dropFirst(server.base.count))
        return page.hasPrefix("/unlock") || page.hasPrefix("/callback") ? nil : Before(page: page, base: server.base, state: web.interactionState as? Data)
    }

    private func endBackground() {
        guard background != .invalid else { return }
        UIApplication.shared.endBackgroundTask(background)
        background = .invalid
    }

    fileprivate var top: UIViewController? {
        var c = UIApplication.shared.connectedScenes.compactMap { ($0 as? UIWindowScene)?.windows.first { $0.isKeyWindow } }.first?.rootViewController
        while let up = c?.presentedViewController { c = up }
        return c
    }

    /// A page outside: a service's sign-in opens in the system's own window, which gives back only the answer meant for the
    /// app; anything else is read in Safari's window, over the app (the app stays in front, so its engine goes on).
    private func outside(_ url: URL) {
        if url.scheme == "songport", url.host == "web-signin" { return siteSignIn(url) }
        if url.scheme == "songport", url.host == "log" { return url.path == "/share" ? shareLog() : reportLog() }
        let asks = URLComponents(url: url, resolvingAgainstBaseURL: false)?.queryItems?.contains { $0.name == "redirect_uri" || $0.name == "redirect_url" || $0.name == "cb" } ?? false
        guard asks else {
            if url.scheme == "http" || url.scheme == "https" { read(url) } else { UIApplication.shared.open(url) }
            return
        }
        var at = url
        if let pretend, var c = URLComponents(url: url, resolvingAgainstBaseURL: false), let p = URLComponents(string: pretend) {
            c.scheme = p.scheme; c.host = p.host; c.port = p.port; at = c.url!
        }
        signIn = ASWebAuthenticationSession(url: at, callbackURLScheme: "songport") { [weak self] answer, _ in
            guard let self, let answer, let page = self.server?.ended(answer: answer.absoluteString) else { return }
            self.web.load(URLRequest(url: URL(string: page)!))
        }
        signIn?.presentationContextProvider = self
        signIn?.start()
    }
}

extension Home {
    /// "songport://web-signin?connector=…&site=…", from a page: the site's own window, then its cookies in the page's own form.
    private func siteSignIn(_ url: URL) {
        let asked = URLComponents(url: url, resolvingAgainstBaseURL: false)?.queryItems ?? []
        guard let id = asked.first(where: { $0.name == "connector" })?.value, let site = asked.first(where: { $0.name == "site" })?.value, let top else { return }
        let at = URL(string: pretend.map { $0 + "/site/" + site } ?? "https://" + site + "/")!
        let window = SiteSignIn(site: site, at: at, name: id) { [weak self] cookies, agent in
            self?.web.callAsyncJavaScript("""
                const f = document.createElement('form'); f.method = 'post'; f.action = '/connectors/' + encodeURIComponent(id) + '/connect'; f.hidden = true;
                for (const [k, v] of Object.entries({ cookies: cookies, userAgent: agent })) { const i = document.createElement('textarea'); i.name = k; i.value = v; f.appendChild(i) }
                document.body.appendChild(f); f.submit()
                """, arguments: ["id": id, "cookies": cookies, "agent": agent], in: nil, in: .page)
        }
        let shown = UINavigationController(rootViewController: window)
        shown.isModalInPresentation = true
        shown.navigationBar.tintColor = look.tint
        top.present(shown, animated: true)
    }
}

extension Home {
    /// Safari's window over the app.
    func read(_ url: URL) {
        let window = SFSafariViewController(url: url)
        window.delegate = Reader.shared
        top?.present(window, animated: true)
    }

    /// The log as a file, for iOS's share sheet: Mail, Messages, Files. The person sees where it goes, and sends it.
    func shareLog() {
        fell = false
        Diary.file(self) { [weak self] in self?.shared = $0 }
    }
    /// A new GitHub issue filled in with it: the person reads it, takes out what they like and sends it with their own account. A link
    /// carries only so much: the whole is in the clipboard before the app is left, as on Android. In Safari itself, where the person may be
    /// signed in to GitHub already; the window inside an app knows nothing of that, and on real iPhones the tests could not close it.
    fileprivate func reportLog() {
        Diary.text(self) { [weak self] all in
            guard let self, let server = self.server, let at = URL(string: server.issue(report: all)) else { return }
            UIPasteboard.general.string = all
            UIApplication.shared.open(at) { if !$0 { self.read(at) } }
        }
    }
}

/// Safari's window closes by itself at its button. On real iPhones the tests' taps on that button did nothing (run 52769534639): written
/// down when it says it is done, and closed from here if it is still there a second later.
private final class Reader: NSObject, SFSafariViewControllerDelegate {
    static let shared = Reader()
    func safariViewControllerDidFinish(_ c: SFSafariViewController) {
        Diary.note("Safari's window was closed")
        DispatchQueue.main.asyncAfter(deadline: .now() + 1) { if c.presentingViewController != nil, !c.isBeingDismissed { c.dismiss(animated: true) } }
    }
}

/// What goes wrong in the pages' own scripts, for the log.
private final class Errors: NSObject, WKScriptMessageHandler {
    func userContentController(_ c: WKUserContentController, didReceive m: WKScriptMessage) { Diary.note("in a page: \(m.body)") }
}

extension Home: ASWebAuthenticationPresentationContextProviding {
    func presentationAnchor(for session: ASWebAuthenticationSession) -> ASPresentationAnchor { web.window ?? ASPresentationAnchor() }
}

extension Home: WKNavigationDelegate, WKUIDelegate, WKDownloadDelegate {
    private func ours(_ url: URL) -> Bool { server.map { url.absoluteString.hasPrefix($0.base + "/") } ?? false }

    func webView(_ w: WKWebView, decidePolicyFor a: WKNavigationAction, decisionHandler: @escaping (WKNavigationActionPolicy) -> Void) {
        guard let url = a.request.url, a.targetFrame?.isMainFrame != false else { return decisionHandler(.allow) }
        if ours(url) || url.scheme == "about" || url.scheme == "blob" { return decisionHandler(a.shouldPerformDownload ? .download : .allow) }
        decisionHandler(.cancel)
        outside(url)
    }
    func webView(_ w: WKWebView, decidePolicyFor r: WKNavigationResponse, decisionHandler: @escaping (WKNavigationResponsePolicy) -> Void) {
        let file = (r.response as? HTTPURLResponse)?.value(forHTTPHeaderField: "Content-Disposition")?.hasPrefix("attachment") == true
        decisionHandler(file || !r.canShowMIMEType ? .download : .allow)
    }
    func webView(_ w: WKWebView, navigationAction: WKNavigationAction, didBecome d: WKDownload) { d.delegate = self }
    func webView(_ w: WKWebView, navigationResponse: WKNavigationResponse, didBecome d: WKDownload) { d.delegate = self }
    func webView(_ w: WKWebView, didFinish n: WKNavigation!) {
        retried = false
        dress()
        // WebKit may never answer the question below: the page was whole and its cover stayed on it (on the simulator, run 52731599147).
        if state == .starting {
            DispatchQueue.main.asyncAfter(deadline: .now() + 4) { [weak self] in
                guard let self, self.state == .starting else { return }
                NSLog("Trackhop: the first page is there, and its cover was still on it"); self.state = .open
            }
        }
        // The first page made this window the owner's: from there, back to where the person was.
        if let was = before, let server {
            before = nil
            if was.base == server.base, let all = was.state { w.interactionState = all } else { w.load(URLRequest(url: URL(string: server.base + was.page)!)) }
        } else if state != .open {
            // Known is not drawn: the cover goes away when the page is there to be seen, not on a white window.
            w.callAsyncJavaScript("await new Promise(r => { requestAnimationFrame(() => requestAnimationFrame(r)); setTimeout(r, 1000) }); return document.body ? document.body.innerText.trim().length : 0", arguments: [:], in: nil, in: .page) { [weak self] answer in
                guard let self else { return }
                if let n = (try? answer.get()) as? Int, n == 0 { return self.fail(say("ios_blank"), "the first page is empty") }
                if self.state != .open { Diary.note("the first page is there") }
                self.state = .open
            }
        }
    }
    func webView(_ w: WKWebView, didFailProvisionalNavigation n: WKNavigation!, withError e: Error) {
        // Not a failure: a page that became a download, or a sign-in opened outside.
        if (e as NSError).code == 102 || (e as NSError).code == NSURLErrorCancelled { return }
        Diary.note("a page did not open: \((e as NSError).domain) \((e as NSError).code)")
        guard !retried else { return state = .failed(e.localizedDescription) }
        retried = true
        reach { home in
            if let url = (e as NSError).userInfo[NSURLErrorFailingURLErrorKey] as? URL { home.web.load(URLRequest(url: url)) } else { home.web.reload() }
        }
    }
    /// The pages' process was ended by iOS while the app slept: the same page again.
    func webViewWebContentProcessDidTerminate(_ w: WKWebView) {
        let again = Date().timeIntervalSince(lost) < 10
        lost = Date()
        if again { return fail(say("ios_blank"), "iOS ended the pages' process twice in a moment") }
        Diary.note("iOS ended the pages' process\(slept ? ", off the screen" : "")")
        w.reload()
    }
    private func fail(_ words: String, _ why: String) { Diary.note(why); state = .failed(words) }
    /// target=_blank.
    func webView(_ w: WKWebView, createWebViewWith c: WKWebViewConfiguration, for a: WKNavigationAction, windowFeatures: WKWindowFeatures) -> WKWebView? {
        if let url = a.request.url { if ours(url) { w.load(a.request) } else { outside(url) } }
        return nil
    }
    func webView(_ w: WKWebView, contextMenuConfigurationForElement e: WKContextMenuElementInfo, completionHandler: @escaping (UIContextMenuConfiguration?) -> Void) { completionHandler(nil) }
    func webView(_ w: WKWebView, runJavaScriptAlertPanelWithMessage m: String, initiatedByFrame f: WKFrameInfo, completionHandler: @escaping () -> Void) {
        ask(m, cancel: false) { _ in completionHandler() }
    }
    func webView(_ w: WKWebView, runJavaScriptConfirmPanelWithMessage m: String, initiatedByFrame f: WKFrameInfo, completionHandler: @escaping (Bool) -> Void) {
        ask(m, cancel: true, then: completionHandler)
    }
    private func ask(_ m: String, cancel: Bool, then: @escaping (Bool) -> Void) {
        guard let top else { return then(false) }
        let a = UIAlertController(title: nil, message: m, preferredStyle: .alert)
        if cancel { a.addAction(UIAlertAction(title: say("cancel"), style: .cancel) { _ in then(false) }) }
        a.addAction(UIAlertAction(title: "OK", style: .default) { _ in then(true) })
        top.present(a, animated: true)
    }

    func download(_ d: WKDownload, decideDestinationUsing r: URLResponse, suggestedFilename name: String, completionHandler: @escaping (URL?) -> Void) {
        let dir = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString)
        try? FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
        let to = dir.appendingPathComponent(name)
        downloads[ObjectIdentifier(d)] = to
        completionHandler(to)
    }
    func downloadDidFinish(_ d: WKDownload) { if let to = downloads.removeValue(forKey: ObjectIdentifier(d)) { shared = SharedFile(url: to) } }
    func download(_ d: WKDownload, didFailWithError e: Error, resumeData: Data?) { downloads.removeValue(forKey: ObjectIdentifier(d)) }
}
