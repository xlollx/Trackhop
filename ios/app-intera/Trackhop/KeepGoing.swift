import BackgroundTasks
import TrackhopPages
import UIKit

/// iOS 26 and later: a sync the person started goes on after the app has left the screen, for as long as iOS lets it. iOS shows
/// how far it is, and the person can stop it there. It is asked for at the tap, while the app is in front: iOS starts none later.
/// One task for all the syncs of a moment. What iOS answers is in the app's log. Everything here runs on the main thread.
final class KeepGoing {
    enum State: Equatable { case idle, asked(Date), on, no(Why) }
    enum Why { case oldSystem, names, refresh, refused, silent, ended }
    private(set) var state = State.idle
    /// iOS or the person ended it before the syncs were over: which of the two, iOS does not say.
    var stopped: () -> Void = {}
    /// The syncs are over: the last thing to do before iOS stops the app, which it may do as soon as it is told.
    var over: () -> Void = {}

    private var task: BGTask?
    private var name = ""
    private var before: Going?
    private var told = Date.distantPast
    private var refused = Date.distantPast, tries = 0
    /// Only for the tests: a simulator has no such tasks. After these seconds off the screen it is ended, as iOS would.
    private let pretend: TimeInterval?
    private var left: Date?
    private var log: (String) -> Void = { _ in }

    init() {
        #if targetEnvironment(simulator)
        pretend = ProcessInfo.processInfo.environment["GOES_ON"].flatMap(TimeInterval.init)
        #else
        pretend = nil
        #endif
    }

    var on: Bool { state == .on }
    /// Still waiting for iOS's answer, which comes in an instant or never.
    var asking: Bool { if case .asked = state { return true }; return false }

    /// Whether this iPhone can do it at all, for what the settings offer.
    static var possible: Bool {
        #if targetEnvironment(simulator)
        return ProcessInfo.processInfo.environment["GOES_ON"] != nil
        #else
        if #available(iOS 26.0, *) { return free() != nil }
        return false
        #endif
    }

    /// Every two seconds, and at each start and end of a sync.
    func follow(_ server: PhoneServer, front: Bool) {
        log = { server.note(text: $0) }
        var now = server.going()
        // A sync that a sleep broke may have been begun again by the last look.
        if now == nil, on { over(); now = server.going() }
        guard let going = now else {
            before = nil; tries = 0
            switch state {
            case .on: finish(whole: true); state = .idle; log("the syncs are over")
            case .asked: cancel(); state = .idle
            default: state = .idle
            }
            return
        }
        before = going
        switch state {
        case .idle: if front { ask(going) }
        case .asked(let at): if Date().timeIntervalSince(at) > 8 { cancel(); no(.silent, "iOS took the request and never answered; background refresh \(UIApplication.shared.backgroundRefreshStatus.rawValue), low power \(ProcessInfo.processInfo.isLowPowerModeEnabled), names \(Self.oldSigner ? "of a shorter id" : "of this id")") }
        case .on: tell(going); if !front { part(going) }
        // Busy a moment ago, iOS may not be now: asked again while the app is still in front, a few times.
        case .no(let why): if front, why == .refused || why == .silent, tries < 4, Date().timeIntervalSince(refused) > 20 { ask(going) }
        }
        if let pretend, on, let left, Date().timeIntervalSince(left) > pretend { expired() }
    }

    func moved(front: Bool) {
        left = front ? nil : Date()
        // Ended or refused before: the person is back with a sync at work, and it may be asked for again. Four times for the syncs of a moment, never more.
        if front, tries < 4, case .no(let why) = state, why != .oldSystem, why != .names { state = .idle }
    }

    /// The syncs wait, all of them, or there is no more time for it: iOS may stop the app.
    func finish(whole: Bool) {
        guard let task else { return }
        self.task = nil
        if whole, #available(iOS 26.0, *), let t = task as? BGContinuedProcessingTask { t.progress.completedUnitCount = t.progress.totalUnitCount }
        task.setTaskCompleted(success: whole)
    }

    // ------------------------------------------------------------------ iOS's side

    private static var allowed: [String] { Bundle.main.object(forInfoDictionaryKey: "BGTaskSchedulerPermittedIdentifiers") as? [String] ?? [] }

    /// A new name each time, from what the Info.plist of the app as it is installed allows ([Signing.taskName]).
    private static func free() -> String? { Signing.taskName(app: Bundle.main.bundleIdentifier ?? "", allowed: allowed, run: String(UUID().uuidString.prefix(8))) }

    /// Signed again under a longer id with the names left as they were: iOS wants them to begin with the app's id.
    static var oldSigner: Bool { !allowed.contains { $0.hasPrefix((Bundle.main.bundleIdentifier ?? "") + ".") } }

    private func no(_ why: Why, _ words: String) { state = .no(why); refused = Date(); log("a sync cannot go on off the screen: " + words) }

    private func ask(_ going: Going) {
        #if targetEnvironment(simulator)
        state = pretend != nil ? .on : .no(.oldSystem); return
        #else
        guard #available(iOS 26.0, *) else { state = .no(.oldSystem); return }
        let app = Bundle.main.bundleIdentifier ?? ""
        guard let name = Self.free() else { return no(.names, Signing.hidden("the app is \(app), the names allowed are \(Self.allowed.joined(separator: ", "))")) }
        self.name = name; tries += 1
        guard BGTaskScheduler.shared.register(forTaskWithIdentifier: name, using: .main, launchHandler: { [weak self] in self?.started($0) }) else { return no(.names, Signing.hidden("iOS did not take the name \(name)")) }
        let request = BGContinuedProcessingTaskRequest(identifier: name, title: going.title, subtitle: going.words)
        // Now or never: one that starts later, with the sync long ended, would only confuse.
        request.strategy = .fail
        do { try BGTaskScheduler.shared.submit(request); state = .asked(Date()) } catch {
            let e = error as NSError
            no(UIApplication.shared.backgroundRefreshStatus == .available ? .refused : .refresh, "\(e.domain) \(e.code), background refresh \(UIApplication.shared.backgroundRefreshStatus.rawValue), low power \(ProcessInfo.processInfo.isLowPowerModeEnabled)")
        }
        #endif
    }

    private func cancel() { if !name.isEmpty { BGTaskScheduler.shared.cancel(taskRequestWithIdentifier: name) } }

    private func started(_ new: BGTask) {
        guard #available(iOS 26.0, *), let t = new as? BGContinuedProcessingTask, asking, let before else { return new.setTaskCompleted(success: false) }
        task = t; state = .on; tries = 0; began = Date()
        t.expirationHandler = { [weak self] in DispatchQueue.main.async { self?.expired() } }
        told = .distantPast
        tell(before)
        log(Signing.hidden("a sync may go on off the screen, as \(name)"))
    }

    // TRIAL, not for the app: a new task from off the screen every PARTS seconds, to see whether iOS allows it and whether it still asks.
    private let parts = ProcessInfo.processInfo.environment["PARTS"].flatMap(TimeInterval.init)
    private var began = Date(), tried = Date.distantPast, next: String?
    private func part(_ going: Going) {
        guard let parts, #available(iOS 26.0, *), Date().timeIntervalSince(began) > parts, Date().timeIntervalSince(tried) > 60 else { return }
        tried = Date()
        guard let name = Self.free(), BGTaskScheduler.shared.register(forTaskWithIdentifier: name, using: .main, launchHandler: { [weak self] in self?.follows($0) }) else { return log("PART: the name was not taken") }
        let request = BGContinuedProcessingTaskRequest(identifier: name, title: going.title, subtitle: going.words)
        request.strategy = .fail
        do { try BGTaskScheduler.shared.submit(request); next = name; log("PART: iOS took the request made off the screen") } catch { let e = error as NSError; log("PART: iOS refused it off the screen: \(e.domain) \(e.code)") }
    }
    private func follows(_ new: BGTask) {
        guard #available(iOS 26.0, *), let t = new as? BGContinuedProcessingTask, on, let before else { return new.setTaskCompleted(success: false) }
        let old = task
        task = t; began = Date(); told = .distantPast
        t.expirationHandler = { [weak self] in DispatchQueue.main.async { self?.expired() } }
        tell(before)
        old?.setTaskCompleted(success: true)
        log("PART: a new task began off the screen")
    }

    private func expired() {
        guard on else { return }
        log("iOS, or the person in iOS's own progress, stopped the sync" + (left.map { " \(Int(Date().timeIntervalSince($0))) s after the app left the screen" } ?? ", with the app on the screen"))
        state = .no(.ended)
        stopped()
    }

    private func tell(_ going: Going) {
        guard #available(iOS 26.0, *), let t = task as? BGContinuedProcessingTask else { return }
        t.progress.totalUnitCount = going.total
        t.progress.completedUnitCount = going.done
        // Its words are drawn again each time: not more often than one reads them.
        if t.title != going.title || t.subtitle != going.words, Date().timeIntervalSince(told) >= 4 { told = Date(); t.updateTitle(going.title, subtitle: going.words) }
    }
}
