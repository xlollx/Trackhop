import AppIntents
import UIKit

/// "Sync now" for Shortcuts and Siri: a person's own automation (a time of day, the charger, arriving home) can run it.
/// Without the app on the screen iOS gives an action about half a minute: what is not done by then goes on at the next
/// run, in the app or here. A trial: what happened is in the app's background lines.
@available(iOS 16.0, *)
struct SyncNowIntent: AppIntent {
    static var title: LocalizedStringResource = "Sync now"
    static var description = IntentDescription("Runs your Trackhop syncs. Without opening the app iOS gives it about half a minute: what is left goes on the next time.")

    @MainActor
    func perform() async throws -> some IntentResult & ProvidesDialog {
        let model = Model.shared
        let front = UIApplication.shared.applicationState == .active
        Keeper.shared.note("shortcut: started, app \(front ? "in front" : "not on the screen")")
        let ids = model.state.syncs.filter { $0.run == nil && $0.signIn == nil }.map { $0.id }
        if ids.isEmpty { return .result(dialog: "No sync to run.") }
        ids.forEach { model.engine.start(id: $0) }
        // In front there is no limit, and the app shows the rest. Away, well inside iOS's half minute.
        let end = Date().addingTimeInterval(front ? 2 : 22)
        try? await Task.sleep(nanoseconds: 1_500_000_000)
        while Date() < end, model.running { try? await Task.sleep(nanoseconds: 500_000_000) }
        if model.running && !front {
            // Stopped in good order rather than frozen half way: what was found is kept, the next run goes on from there.
            ids.forEach { model.engine.stop(id: $0) }
            let wait = Date().addingTimeInterval(4)
            while Date() < wait, model.running { try? await Task.sleep(nanoseconds: 250_000_000) }
            model.engine.flush()
            Keeper.shared.note("shortcut: time was up, stopped to go on later")
            return .result(dialog: "Not finished yet. Run it again, or open Trackhop to go on.")
        }
        Keeper.shared.note("shortcut: \(model.running ? "the app goes on" : "all done")")
        let said: IntentDialog = model.running ? "Syncing in Trackhop." : "All synced."
        return .result(dialog: said)
    }
}

@available(iOS 17.0, *)
struct TrackhopShortcuts: AppShortcutsProvider {
    static var appShortcuts: [AppShortcut] {
        AppShortcut(intent: SyncNowIntent(), phrases: ["Sync with \(.applicationName)", "\(.applicationName) sync now"],
                    shortTitle: "Sync now", systemImageName: "arrow.triangle.2.circlepath")
    }
}
