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
            Pages(home: home)
                .ignoresSafeArea(.container, edges: .bottom)
                .safeAreaInset(edge: .bottom, spacing: 0) { SyncStrip(long: home.long) }
                .safeAreaInset(edge: .top, spacing: 0) { Color.clear.frame(height: 0).background(Color(uiColor: home.sky)) }
                .background(Color(uiColor: home.ground).ignoresSafeArea())
                .preferredColorScheme(home.theme)
                .overlay { if home.state != .open { Waiting(home: home) } }
                .sheet(item: $home.shared) { Share(file: $0.url) }
                .modifier(LongScreens(home: home, long: home.long))
                .overlay { Locked(lock: home.lock) }
                .onChange(of: phase) { home.moved(to: $0) }
        }
    }
}

/// The question about a long sync, and its black screen.
struct LongScreens: ViewModifier {
    let home: Home
    @ObservedObject var long: LongSync
    func body(content: Content) -> some View {
        content
            .sheet(isPresented: $long.asks) { LongQuestion(long: long) { keep, remember in long.choose(keep: keep, remember: remember, home.server) } }
            .overlay { if long.dark { Dark(long: long) } }
            .statusBarHidden(long.dark)
    }
}

struct Pages: UIViewRepresentable {
    let home: Home
    func makeUIView(context: Context) -> WKWebView { home.web }
    func updateUIView(_ view: WKWebView, context: Context) {}
}

/// While the engine starts, or when it could not.
struct Waiting: View {
    @ObservedObject var home: Home
    var body: some View {
        ZStack {
            Color(uiColor: .systemBackground).ignoresSafeArea()
            if case .failed(let why) = home.state {
                VStack(spacing: 12) {
                    Text("Trackhop could not start").font(.headline)
                    Text(why).font(.footnote).foregroundColor(.secondary).multilineTextAlignment(.center)
                    Button("Try again") { home.again() }.buttonStyle(.borderedProminent)
                }.padding(32)
            } else { ProgressView() }
        }
    }
}

struct SharedFile: Identifiable { let url: URL; var id: String { url.path } }
struct Share: UIViewControllerRepresentable {
    let file: URL
    func makeUIViewController(context: Context) -> UIActivityViewController { UIActivityViewController(activityItems: [file], applicationActivities: nil) }
    func updateUIViewController(_ c: UIActivityViewController, context: Context) {}
}
