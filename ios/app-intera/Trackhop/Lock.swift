import LocalAuthentication
import SwiftUI

/// "Lock the app", the same setting as Android's: Face ID, Touch ID or the phone's code at the start, and after a minute away.
final class Lock: ObservableObject {
    @Published private(set) var closed = false { didSet { told?(closed || covered) } }
    /// For the pages' own view, which SwiftUI cannot hide from VoiceOver by itself: whether the door is shut.
    var told: ((Bool) -> Void)?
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
    @Published private(set) var covered = false { didSet { told?(closed || covered) } }

    func ask() {
        guard !asking else { return }
        let c = LAContext()
        // The face or the code; a simulator may know a face and have no code.
        var why: NSError?
        let ways: [LAPolicy] = [.deviceOwnerAuthentication, .deviceOwnerAuthenticationWithBiometrics]
        // A phone without either has nothing to ask: the app must not stay shut for ever.
        guard let way = ways.first(where: { c.canEvaluatePolicy($0, error: &why) }) else {
            NSLog("Trackhop: nothing to unlock with: %@", why?.localizedDescription ?? "")
            closed = false; return
        }
        asking = true
        c.evaluatePolicy(way, localizedReason: "Open Trackhop") { ok, _ in
            DispatchQueue.main.async { self.asking = false; if ok { self.closed = false } }
        }
    }
}

/// The door over the pages: nothing behind it is seen, nor read aloud by VoiceOver.
struct Locked: ViewModifier {
    @ObservedObject var lock: Lock
    @Environment(\.look) private var look
    private var shut: Bool { lock.closed || lock.covered }
    func body(content: Content) -> some View {
        content.accessibilityHidden(shut).overlay {
            if shut {
                ZStack {
                    look.ground.ignoresSafeArea()
                    if lock.closed {
                        VStack(spacing: 16) {
                            Image(systemName: "lock.fill").font(.largeTitle).foregroundColor(look.ink).accessibilityHidden(true)
                            Button("Unlock Trackhop") { lock.ask() }.buttonStyle(PageButton())
                        }
                    }
                }
            }
        }
    }
}
