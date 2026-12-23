import SwiftUI
import TrackhopEngine
import UIKit

@main
struct TrackhopApp: App {
    @StateObject private var model = Model()
    @Environment(\.scenePhase) private var phase

    var body: some Scene {
        WindowGroup {
            NavigationView { HomeView() }
                .navigationViewStyle(.stack)
                .environmentObject(model)
                .onChange(of: phase) { model.moved(to: $0) }
        }
    }
}

/// The engine and the last state it gave. The screens draw `state` and call `engine`: every decision is the engine's.
final class Model: ObservableObject {
    let engine: Engine
    @Published private(set) var state: AppState
    private var background = UIBackgroundTaskIdentifier.invalid

    init() {
        engine = EngineStart.shared.open()
        state = engine.state()
        engine.observe { [weak self] in
            self?.state = $0
            // A sync goes on only while the app is open: the screen does not turn off by itself meanwhile.
            UIApplication.shared.isIdleTimerDisabled = self?.running == true
            if self?.running == false { self?.endBackground() }
        }
    }

    var running: Bool { state.syncs.contains { $0.run != nil } }

    func moved(to phase: ScenePhase) {
        switch phase {
        case .background:
            engine.flush()
            // iOS gives about half a minute more: enough for a short sync to end, not for a long one.
            if running, background == .invalid {
                background = UIApplication.shared.beginBackgroundTask { [weak self] in
                    self?.engine.flush()
                    self?.endBackground()
                }
            }
        case .active: endBackground()
        default: break
        }
    }

    private func endBackground() {
        guard background != .invalid else { return }
        UIApplication.shared.endBackgroundTask(background)
        background = .invalid
    }
}

/// A text of the app by its name in Localizable.strings, the one place where they all are.
func L(_ name: String, _ args: CVarArg...) -> String {
    let text = NSLocalizedString(name, comment: "")
    return args.isEmpty ? text : String(format: text, arguments: args)
}
