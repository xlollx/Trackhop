import LocalAuthentication
import SwiftUI

/// "Lock the app", the same setting as Android's: Face ID, Touch ID or the phone's code at the start, and after a minute away.
final class Lock: ObservableObject {
    @Published private(set) var closed = false
    private var since: Date?
    private var asking = false

    /// The engine has just started, or the app is back on the screen.
    func arrived(on: Bool, first: Bool) {
        let long = first || since.map { Date().timeIntervalSince($0) > 60 } ?? false
        since = nil; covered = false
        closed = on && (long || closed)
        if closed { ask() }
    }
    /// Off the screen: covered already in the picture iOS shows of the open apps.
    func left(on: Bool) { since = since ?? Date(); if on { covered = true } }
    @Published var covered = false

    func ask() {
        guard !asking else { return }
        let c = LAContext()
        // A phone without a code has nothing to ask: the app must not stay shut for ever.
        guard c.canEvaluatePolicy(.deviceOwnerAuthentication, error: nil) else { closed = false; return }
        asking = true
        c.evaluatePolicy(.deviceOwnerAuthentication, localizedReason: "Open Trackhop") { ok, _ in
            DispatchQueue.main.async { self.asking = false; if ok { self.closed = false } }
        }
    }
}

struct Locked: View {
    @ObservedObject var lock: Lock
    var body: some View {
        if lock.closed || lock.covered {
            ZStack {
                Color(uiColor: .systemBackground).ignoresSafeArea()
                if lock.closed {
                    VStack(spacing: 16) {
                        Image(systemName: "lock.fill").font(.largeTitle).accessibilityHidden(true)
                        Button("Unlock Trackhop") { lock.ask() }.buttonStyle(.borderedProminent)
                    }
                }
            }
        }
    }
}
