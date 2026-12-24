import BackgroundTasks
import SwiftUI
import UIKit

/// A sync started by hand goes on after the app has left the screen, for as long as iOS lets it: about half a minute on
/// every iOS, and much longer from iOS 26, where iOS shows the progress itself and the person can stop it there.
/// This is a trial: every answer of iOS is written down with its time, to be read in the app ("This is an alpha").
/// Everything here runs on the main thread.
final class Keeper: ObservableObject {
    static let shared = Keeper()

    /// What iOS did, one line each, the newest last.
    @Published private(set) var lines: [String] = []
    /// Saves the engine's state at once: set by the model.
    var flush: () -> Void = {}

    private var assertion = UIBackgroundTaskIdentifier.invalid
    /// The task of iOS 26, once iOS has started it: a BGContinuedProcessingTask.
    private var task: BGTask?
    private var asked = false
    private var title = ""
    private var bar: Int64 = 0
    private var words = ""
    private var away: Date?
    private var beat = Date.distantPast
    private let file: URL
    private let clock: DateFormatter = {
        let f = DateFormatter()
        f.locale = Locale(identifier: "en_US_POSIX")
        f.dateFormat = "HH:mm:ss"
        return f
    }()

    private init() {
        let folder = FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask)[0].appendingPathComponent("Trackhop")
        try? FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
        file = folder.appendingPathComponent("background-trial.txt")
        lines = (try? String(contentsOf: file, encoding: .utf8))?.split(separator: "\n").suffix(150).map(String.init) ?? []
        note("app started, iOS \(UIDevice.current.systemVersion)")
    }

    func note(_ text: String) {
        lines = Array((lines + ["\(clock.string(from: Date())) \(text)"]).suffix(200))
        try? Data(lines.joined(separator: "\n").utf8).write(to: file, options: .atomic)
    }

    // ------------------------------------------------------------------ a run

    /// A sync has started: time is asked of iOS now, while the app is in front.
    func begin(_ name: String) {
        title = name
        bar = 0
        words = ""
        if assertion == .invalid {
            assertion = UIApplication.shared.beginBackgroundTask(withName: "sync") { [weak self] in
                self?.note("half minute: iOS says the time is up")
                self?.flush()
                self?.endAssertion()
            }
            note("run started; half minute \(assertion == .invalid ? "refused" : "granted")")
        }
        guard task == nil, !asked else { return }
        if #available(iOS 26.0, *) { ask() } else { note("longer run: not on this iOS (26 or later)") }
    }

    /// Where the run is. The bar only ever goes forward, and reaches its end only with the run.
    func show(step: String, done: Int, total: Int) {
        let part = total > 0 ? Double(min(done, total)) / Double(total) : 0
        let at: Double
        switch step {
        case "matching": at = 50 + 800 * part
        case "adding": at = 850 + 140 * part
        case "waiting", "network_retry": at = Double(bar)
        default: at = 10
        }
        bar = max(bar, min(990, Int64(at)))
        words = total > 0 && step != "waiting" && step != "network_retry" ? L("run.of", Int32(clamping: done), Int32(clamping: total)) : L("run." + step)
        if #available(iOS 26.0, *) { tell() }
        // While away, a sign of life every ten seconds: how long the app really went on.
        if let away, Date().timeIntervalSince(beat) >= 10 {
            beat = Date()
            note("away \(Int(Date().timeIntervalSince(away))) s, still running: \(step) \(done)/\(total), iOS gives \(remaining())")
        }
    }

    /// No sync is running any more.
    func end() {
        note("run ended" + (away.map { ", \(Int(Date().timeIntervalSince($0))) s after the app left the screen" } ?? ""))
        if #available(iOS 26.0, *) { finish(true) }
        asked = false
        endAssertion()
    }

    // ------------------------------------------------------------------ the app leaves and comes back

    func left() {
        away = Date()
        beat = Date()
        // A moment later: the figure is right only once the app is in the background.
        DispatchQueue.main.asyncAfter(deadline: .now() + 1) { [weak self] in
            guard let self, self.away != nil else { return }
            self.note("left the screen; iOS gives \(self.remaining()); longer run \(self.task != nil ? "started" : self.asked ? "asked, not started" : "not there")")
        }
    }

    func back() {
        guard let away else { return }
        note("back in front after \(Int(Date().timeIntervalSince(away))) s")
        self.away = nil
    }

    private func remaining() -> String {
        let seconds = UIApplication.shared.backgroundTimeRemaining
        return seconds > 100_000 ? "no limit" : "\(Int(seconds)) s"
    }

    private func endAssertion() {
        guard assertion != .invalid else { return }
        UIApplication.shared.endBackgroundTask(assertion)
        assertion = .invalid
    }

    // ------------------------------------------------------------------ iOS 26: the run that goes on

    /// The names iOS lets this app use for its tasks, as the installed app's Info.plist has them: an app signed again
    /// under another id (SideStore) may have them under the old one, and then iOS never starts the task.
    private var permitted: [String] { Bundle.main.object(forInfoDictionaryKey: "BGTaskSchedulerPermittedIdentifiers") as? [String] ?? [] }

    @available(iOS 26.0, *)
    private func ask() {
        let app = Bundle.main.bundleIdentifier ?? "?"
        // A name of its own for each run, under the app's real id.
        let name = "\(app).sync.\(UUID().uuidString.prefix(8))"
        let fits = permitted.contains { $0 == name || ($0.hasSuffix(".*") && name.hasPrefix(String($0.dropLast(1)))) }
        note("longer run: app id \(app); names allowed: \(permitted.joined(separator: ", ")); fits: \(fits); background refresh \(refresh()); low power \(ProcessInfo.processInfo.isLowPowerModeEnabled)")
        let taken = BGTaskScheduler.shared.register(forTaskWithIdentifier: name, using: DispatchQueue.main) { [weak self] task in
            self?.started(task)
        }
        guard taken else { note("longer run: iOS did not take the name"); return }
        let request = BGContinuedProcessingTaskRequest(identifier: name, title: title, subtitle: L("run.starting"))
        // Now or never: a run that starts later, with the sync long ended, would only confuse.
        request.strategy = .fail
        do {
            try BGTaskScheduler.shared.submit(request)
            asked = true
            note("longer run: asked")
        } catch {
            let e = error as NSError
            note("longer run: refused, \(e.domain) \(e.code)")
        }
    }

    @available(iOS 26.0, *)
    private func started(_ new: BGTask) {
        guard let continued = new as? BGContinuedProcessingTask, asked, task == nil else {
            note("longer run: started when not expected")
            new.setTaskCompleted(success: false)
            return
        }
        note("longer run: started by iOS")
        task = continued
        continued.progress.totalUnitCount = 1000
        continued.expirationHandler = { [weak self] in
            DispatchQueue.main.async {
                // iOS has no more time, or the person stopped it in iOS's own progress: which one, iOS does not say.
                self?.note("longer run: iOS says stop")
                self?.flush()
                self?.finish(false)
            }
        }
        tell()
    }

    @available(iOS 26.0, *)
    private func tell() {
        guard let continued = task as? BGContinuedProcessingTask else { return }
        if continued.progress.completedUnitCount != bar { continued.progress.completedUnitCount = bar }
        if continued.subtitle != words, !words.isEmpty { continued.updateTitle(title, subtitle: String(words.prefix(30))) }
    }

    @available(iOS 26.0, *)
    private func finish(_ whole: Bool) {
        guard let continued = task as? BGContinuedProcessingTask else { return }
        if whole { continued.progress.completedUnitCount = 1000 }
        continued.setTaskCompleted(success: whole)
        task = nil
        note("longer run: ended, \(whole ? "the sync is over" : "before the sync was")")
    }

    private func refresh() -> String {
        switch UIApplication.shared.backgroundRefreshStatus {
        case .available: return "on"
        case .denied: return "off"
        case .restricted: return "not allowed"
        @unknown default: return "?"
        }
    }
}

/// The trial's lines, in the app: what iOS did when the app left the screen.
struct KeeperLines: View {
    @ObservedObject private var keeper = Keeper.shared

    var body: some View {
        Section {
            Text(keeper.lines.suffix(60).joined(separator: "\n"))
                .font(.caption.monospaced())
                .accessibilityIdentifier("background.lines")
        } header: { Text("Background trial") } footer: { Text("What iOS let the app do after it left the screen. Times only: no names, no addresses.") }
    }
}
