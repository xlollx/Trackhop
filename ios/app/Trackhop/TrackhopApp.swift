import SwiftUI
import TrackhopEngine
import UIKit

@main
struct TrackhopApp: App {
    // The one model: an action of Shortcuts reaches it too, when iOS starts the app without a screen.
    @StateObject private var model = Model.shared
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
    static let shared = Model()
    let engine: Engine
    @Published private(set) var state: AppState

    private init() {
        engine = EngineStart.shared.open()
        state = engine.state()
        Keeper.shared.flush = { [weak self] in self?.engine.flush() }
        engine.observe { [weak self] in
            guard let self else { return }
            let was = self.running
            self.state = $0
            // The screen does not turn off by itself during a sync: with the app in front it goes on without a limit.
            UIApplication.shared.isIdleTimerDisabled = self.running
            let run = self.state.syncs.first { $0.run != nil }
            // Asked of iOS as the sync starts, not as the app leaves the screen: then it can be too late.
            if let run, !was { Keeper.shared.begin(run.name) }
            if let now = run?.run { Keeper.shared.show(step: now.step, done: Int(now.done), total: Int(now.total)) }
            if run == nil, was { Keeper.shared.end() }
        }
    }

    var running: Bool { state.syncs.contains { $0.run != nil } }

    func moved(to phase: ScenePhase) {
        switch phase {
        case .background:
            engine.flush()
            Keeper.shared.left()
        case .active: Keeper.shared.back()
        default: break
        }
    }
}

/// A text of the app by its name in Localizable.strings, the one place where they all are.
func L(_ name: String, _ args: CVarArg...) -> String {
    let text = NSLocalizedString(name, comment: "")
    return args.isEmpty ? text : String(format: text, arguments: args)
}
