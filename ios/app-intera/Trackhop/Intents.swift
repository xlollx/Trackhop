import AppIntents
import TrackhopPages
import UIKit

/// The one engine of the app: started by its window, or without one by Shortcuts.
enum Engine {
    private(set) static var server: PhoneServer?
    private static var waiting: [(Result<PhoneServer, Error>) -> Void]?

    /// On the main thread, as its answer.
    static func start(then: @escaping (Result<PhoneServer, Error>) -> Void) {
        if let server { return then(.success(server)) }
        if waiting != nil { waiting!.append(then); return }
        waiting = [then]
        DispatchQueue.global(qos: .userInitiated).async {
            let support = NSSearchPathForDirectoriesInDomains(.applicationSupportDirectory, .userDomainMask, true)[0]
            PhoneServer.companion.speak(languages: Locale.preferredLanguages)
            let done = Result {
                #if targetEnvironment(simulator)
                // Only for the tests: an engine that cannot start.
                if ProcessInfo.processInfo.environment["BROKEN"] != nil { throw NSError(domain: "Trackhop", code: 1, userInfo: [NSLocalizedDescriptionKey: "made to fail, at http://nas.example.org:4533/?password=opensesame"]) }
                #endif
                return try PhoneServer.companion.start(folder: support + "/Trackhop", languages: Locale.preferredLanguages,
                                                                store: Bundle.main.object(forInfoDictionaryKey: "TrackhopEdition") as? String == "store") }
            DispatchQueue.main.async {
                switch done {
                case .success(let s): server = s; s.goesOn = KeepGoing.possible; Diary.handOver(to: s)
                case .failure(let e): Diary.note("the engine did not start: \(e.localizedDescription)")
                }
                let all = waiting ?? []; waiting = nil
                all.forEach { $0(done) }
            }
        }
    }
}

/// "Sync now" for Shortcuts and Siri: a person's own automation (a time of day, the charger, arriving home) can run it.
/// Without the app on the screen iOS gives an action about half a minute: what is not done by then waits, and goes on at the
/// next run, or in the app. It opens nothing and promises nothing: the automation is the person's.
@available(iOS 16.0, *)
struct SyncNow: AppIntent {
    static var title: LocalizedStringResource = "Sync now"
    static var description = IntentDescription("Runs the syncs that are due, or all of them. Without opening the app iOS gives it about half a minute: the rest goes on the next time.")

    @MainActor
    func perform() async throws -> some IntentResult & ProvidesDialog {
        // Counted from here: starting the engine takes its part of the half minute.
        let end = Date().addingTimeInterval(22)
        let server = try await withCheckedThrowingContinuation { go in Engine.start { go.resume(with: $0) } }
        guard server.syncNow() > 0 else { return .result(dialog: IntentDialog(stringLiteral: say("ios_short_none"))) }
        let front = { UIApplication.shared.applicationState == .active }
        while Date() < end, server.syncing {
            // On the screen there is no limit, and the app shows the rest.
            if front() { return .result(dialog: IntentDialog(stringLiteral: say("ios_short_front"))) }
            try? await Task.sleep(nanoseconds: 500_000_000)
        }
        if server.syncing && !front() {
            // Stopped in good order rather than frozen half way.
            server.sleep()
            let last = Date().addingTimeInterval(4)
            while Date() < last, !server.still { try? await Task.sleep(nanoseconds: 250_000_000) }
            server.away()
            server.note(text: "Shortcuts: the time was up, the syncs wait")
            Notice.send("paused", say("ios_tell_paused"), say("ios_short_left"))
            return .result(dialog: IntentDialog(stringLiteral: say("ios_short_left")))
        }
        server.away()
        server.note(text: "Shortcuts: done")
        return .result(dialog: IntentDialog(stringLiteral: say("ios_short_done")))
    }
}

@available(iOS 17.0, *)
struct TrackhopShortcuts: AppShortcutsProvider {
    static var appShortcuts: [AppShortcut] {
        AppShortcut(intent: SyncNow(), phrases: ["Sync with \(.applicationName)"], shortTitle: "Sync now", systemImageName: "arrow.triangle.2.circlepath")
    }
}
