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
    let web: WKWebView
    private var server: PhoneServer?
    private var signIn: ASWebAuthenticationSession?
    private var background = UIBackgroundTaskIdentifier.invalid
    private var watch: Timer?
    private var downloads: [ObjectIdentifier: URL] = [:]
    /// The page the person was on, and how far down it, when iOS ended the app: opened again at the next start.
    private var before: Any?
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
        web = WKWebView(frame: .zero, configuration: about)
        super.init()
        web.navigationDelegate = self
        web.uiDelegate = self
        web.allowsBackForwardNavigationGestures = true
        web.accessibilityIdentifier = "pages"
        start()
    }

    func start() {
        state = .starting
        if server == nil, let was = try? Data(contentsOf: kept) { before = was; try? FileManager.default.removeItem(at: kept) }
        let pretend = pretend
        DispatchQueue.global(qos: .userInitiated).async {
            let support = NSSearchPathForDirectoriesInDomains(.applicationSupportDirectory, .userDomainMask, true)[0]
            if let pretend { PhoneServer.companion.pretend(at: pretend) }
            do {
                let s = try PhoneServer.companion.start(folder: support + "/Trackhop", language: Locale.preferredLanguages.first ?? "en",
                                                              store: Bundle.main.object(forInfoDictionaryKey: "TrackhopEdition") as? String == "store")
                let first = s.entrance()
                DispatchQueue.main.async { self.server = s; self.web.load(URLRequest(url: URL(string: first)!)) }
            } catch {
                DispatchQueue.main.async { self.state = .failed(error.localizedDescription) }
            }
        }
        watch = Timer.scheduledTimer(withTimeInterval: 2, repeats: true) { [weak self] _ in
            // A sync goes on only while the app is on the screen, so the screen does not turn off by itself meanwhile.
            UIApplication.shared.isIdleTimerDisabled = self?.server?.busy == true
            if self?.server?.busy != true { self?.endBackground() }
        }
    }

    func moved(to phase: ScenePhase) {
        guard let server else { return }
        switch phase {
        case .background:
            server.away()
            if let now = web.interactionState as? Data { try? now.write(to: kept, options: .atomic) }
            // iOS gives about half a minute more: enough for a short sync to end, not for a long one.
            if server.busy, background == .invalid {
                background = UIApplication.shared.beginBackgroundTask { [weak self] in self?.server?.away(); self?.endBackground() }
            }
        case .active:
            endBackground()
            do { try server.back() } catch { state = .failed(error.localizedDescription) }
        default: break
        }
    }

    /// "Try again": the engine is there once started, only its door may have to open again.
    func again() {
        guard let server else { return start() }
        do { try server.back(); state = .open; web.reload() } catch { state = .failed(error.localizedDescription) }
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
        let asks = URLComponents(url: url, resolvingAgainstBaseURL: false)?.queryItems?.contains { $0.name == "redirect_uri" || $0.name == "redirect_url" || $0.name == "cb" } ?? false
        guard asks else {
            if url.scheme == "http" || url.scheme == "https" { top?.present(SFSafariViewController(url: url), animated: true) } else { UIApplication.shared.open(url) }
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
        top.present(shown, animated: true)
    }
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
        // The first page made this window the owner's: from there, back to where the person was.
        if let was = before { before = nil; w.interactionState = was } else { state = .open }
    }
    func webView(_ w: WKWebView, didFailProvisionalNavigation n: WKNavigation!, withError e: Error) {
        // Not a failure: a page that became a download, or a sign-in opened outside.
        if (e as NSError).code == 102 || (e as NSError).code == NSURLErrorCancelled { return }
        if state != .open { state = .failed(e.localizedDescription) }
    }
    /// The pages' process was ended by iOS while the app slept: the same page again.
    func webViewWebContentProcessDidTerminate(_ w: WKWebView) { w.reload() }
    /// target=_blank.
    func webView(_ w: WKWebView, createWebViewWith c: WKWebViewConfiguration, for a: WKNavigationAction, windowFeatures: WKWindowFeatures) -> WKWebView? {
        if let url = a.request.url { if ours(url) { w.load(a.request) } else { outside(url) } }
        return nil
    }
    func webView(_ w: WKWebView, runJavaScriptAlertPanelWithMessage m: String, initiatedByFrame f: WKFrameInfo, completionHandler: @escaping () -> Void) {
        ask(m, cancel: false) { _ in completionHandler() }
    }
    func webView(_ w: WKWebView, runJavaScriptConfirmPanelWithMessage m: String, initiatedByFrame f: WKFrameInfo, completionHandler: @escaping (Bool) -> Void) {
        ask(m, cancel: true, then: completionHandler)
    }
    private func ask(_ m: String, cancel: Bool, then: @escaping (Bool) -> Void) {
        guard let top else { return then(false) }
        let a = UIAlertController(title: nil, message: m, preferredStyle: .alert)
        if cancel { a.addAction(UIAlertAction(title: NSLocalizedString("Cancel", bundle: Bundle(for: UIApplication.self), comment: ""), style: .cancel) { _ in then(false) }) }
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
