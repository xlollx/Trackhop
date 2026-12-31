import SwiftUI
import TrackhopPages
import WebKit

/// The whole Trackhop: the engine and the pages of Docker and Desktop, running inside the app and shown in its window.
/// What is here is only what pages cannot do by themselves on an iPhone: the sign-ins in the system's browser, the files
/// that leave the app, the screen kept on during a sync, the return from the background.
@main
struct WholeApp: App {
    @StateObject private var home = Home()
    @Environment(\.scenePhase) private var phase

    var body: some Scene {
        WindowGroup {
            Behind(home: home, lock: home.lock).modifier(Foot(long: home.long))
                .safeAreaInset(edge: .top, spacing: 0) { Told(home: home) }
                .safeAreaInset(edge: .top, spacing: 0) { Color.clear.frame(height: 0).background(Color(uiColor: home.sky).overlay(Color.black.opacity(home.shaded ? 0.5 : 0))) }
                .background(Color(uiColor: home.ground).ignoresSafeArea())
                .preferredColorScheme(home.theme)
                .overlay { if home.state != .open { Waiting(home: home) } }
                .sheet(item: $home.shared) { Share(file: $0.url) }
                .modifier(LongScreens(home: home, long: home.long))
                .modifier(Locked(lock: home.lock))
                .environment(\.look, home.look)
                .onChange(of: phase) { home.moved(to: $0) }
        }
    }
}

/// The pages reach the lower edge of the screen and keep clear of iOS's bar by themselves; while the strip is there they end above it,
/// with their own bar.
struct Foot: ViewModifier {
    @ObservedObject var long: LongSync
    func body(content: Content) -> some View {
        content.ignoresSafeArea(.container, edges: long.count == nil ? .bottom : []).safeAreaInset(edge: .bottom, spacing: 0) { SyncStrip(long: long) }
    }
}

/// The question about a long sync, and its black screen.
struct LongScreens: ViewModifier {
    let home: Home
    @ObservedObject var long: LongSync
    func body(content: Content) -> some View {
        content
            .accessibilityHidden(long.asks)
            .overlay {
                if long.asks {
                    BottomSheet(close: { long.asks = false }) { LongQuestion(long: long) { keep, remember in long.choose(keep: keep, remember: remember, home.server) } }
                        .transition(.opacity)
                }
            }
            .animation(.easeOut(duration: 0.2), value: long.asks)
            .overlay { if long.dark { Dark(long: long) } }
            .statusBarHidden(long.dark)
    }
}

/// The pages, and nothing at all in their place while the door is shut: their own process answers VoiceOver, whatever is said of its window.
struct Behind: View {
    let home: Home
    @ObservedObject var lock: Lock
    var body: some View { if lock.closed || lock.covered { Color.clear } else { Pages(home: home) } }
}

struct Pages: UIViewRepresentable {
    let home: Home
    func makeUIView(context: Context) -> WKWebView { home.web }
    func updateUIView(_ view: WKWebView, context: Context) {}
}

/// While the engine starts, or when it could not.
struct Waiting: View {
    @ObservedObject var home: Home
    @Environment(\.look) private var look
    /// Both work without the engine.
    private var ways: some View {
        VStack(spacing: 12) {
            Button(say("ios_again")) { home.again() }.buttonStyle(PageButton())
            Button(say("ios_share_log")) { home.shareLog() }.buttonStyle(PageButton(soft: true))
        }
    }
    var body: some View {
        ZStack {
            look.ground.ignoresSafeArea()
            if case .failed(let why) = home.state {
                VStack(spacing: 12) {
                    Text(say("ios_failed")).font(.headline)
                    // People send a picture of this screen: nothing of theirs on it that the log would not say.
                    Text(PhoneServer.companion.cleaned(text: why)).font(.footnote).foregroundColor(.secondary).multilineTextAlignment(.center)
                    ways
                }.foregroundColor(look.ink).padding(32)
            } else {
                VStack(spacing: 12) {
                    ProgressView()
                    if home.slow { Text(say("ios_slow")).font(.footnote).multilineTextAlignment(.center); ways }
                }.foregroundColor(look.ink).padding(32)
            }
        }
    }
}

/// At the head of the pages, one quiet line at a time: after a sudden end the log to share, then that the app is about to need a renewal.
struct Told: View {
    @ObservedObject var home: Home
    var body: some View {
        if home.state == .open {
            if home.fell { Line(words: say("ios_fell"), tap: { home.shareLog() }, away: { home.fell = false }) }
            else if let end = home.expires { Line(words: Expiry.words(end), tap: { home.read(Expiry.guide) }, away: { Expiry.sendAway(end); home.expires = nil }) }
        }
    }
}
private struct Line: View {
    let words: String, tap: () -> Void, away: () -> Void
    @Environment(\.look) private var look
    var body: some View {
        HStack(spacing: 4) {
            Button(action: tap) { Text(words).font(.footnote).multilineTextAlignment(.leading).frame(maxWidth: .infinity, minHeight: 44, alignment: .leading).contentShape(Rectangle()) }
            Button(action: away) { Image(systemName: "xmark").font(.footnote.weight(.semibold)).frame(width: 44, height: 44).contentShape(Rectangle()) }
                .accessibilityLabel(say("ios_shut"))
        }
        .buttonStyle(.plain).foregroundColor(look.ink).padding(.leading, 16)
        .background(look.surface)
    }
}

struct SharedFile: Identifiable { let url: URL; var id: String { url.path } }
struct Share: UIViewControllerRepresentable {
    let file: URL
    func makeUIViewController(context: Context) -> UIActivityViewController { UIActivityViewController(activityItems: [file], applicationActivities: nil) }
    func updateUIViewController(_ c: UIActivityViewController, context: Context) {}
}
