import UIKit
import WebKit

/// A service's own site in a window of the app, for the services that have no sign-in for apps ("web"): once the person is
/// signed in there, "Done" takes what Desktop asks to copy by hand from a browser's tools, the site's cookies.
final class SiteSignIn: UIViewController {
    private let site: String, at: URL, name: String
    private let done: (_ cookies: String, _ agent: String) -> Void
    private let web: WKWebView

    /// [at]: where the site really is (the tests' own server, on a simulator).
    init(site: String, at: URL, name: String, done: @escaping (String, String) -> Void) {
        self.site = site; self.at = at; self.name = name; self.done = done
        let about = WKWebViewConfiguration()
        // Each sign-in starts from nothing, so a second account of a service is not the first one again.
        about.websiteDataStore = .nonPersistent()
        web = WKWebView(frame: .zero, configuration: about)
        super.init(nibName: nil, bundle: nil)
        title = site
    }
    required init?(coder: NSCoder) { fatalError() }

    override func loadView() { view = web }
    override func viewDidLoad() {
        super.viewDidLoad()
        web.accessibilityIdentifier = "site"
        navigationItem.leftBarButtonItem = UIBarButtonItem(title: say("cancel"), primaryAction: UIAction { [weak self] _ in self?.dismiss(animated: true) })
        // In words: iOS 26 draws its own "Done" as a tick, and the page before says to press Done.
        navigationItem.rightBarButtonItem = UIBarButtonItem(title: say("ios_press_done"), primaryAction: UIAction { [weak self] _ in self?.take() })
        web.load(URLRequest(url: at))
    }

    private func take() {
        web.evaluateJavaScript("navigator.userAgent") { [self] agent, _ in
            web.configuration.websiteDataStore.httpCookieStore.getAllCookies { all in
                // The same shape as a browser's cookie export, which the pages read already.
                let ours = all.map { c -> [String: Any] in
                    ["name": c.name, "value": c.value, "path": c.path, "domain": self.at.host == self.site ? c.domain : self.site]
                }
                let text = (try? JSONSerialization.data(withJSONObject: ours)).map { String(decoding: $0, as: UTF8.self) } ?? "[]"
                self.dismiss(animated: true) { self.done(text, agent as? String ?? "") }
            }
        }
    }
}
