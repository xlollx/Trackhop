import MetricKit
import os
import TrackhopPages
import UIKit

/// The log people can send us, and what only the shell of the app knows for it: the iPhone, how the app is signed, what iOS answered,
/// why the last run ended. Nothing leaves the phone without a tap. While the engine is not there (it starts, or it cannot) the lines
/// wait in a file of their own; then they go in its log, which Settings › Log shows. Everything here is on the main thread.
enum Diary {
    private static let folder = URL(fileURLWithPath: NSSearchPathForDirectoriesInDomains(.applicationSupportDirectory, .userDomainMask, true)[0])
    private static let early = folder.appendingPathComponent("shell.log"), mark = folder.appendingPathComponent("life.json")
    private static let reports = Reports()
    private static let clock: DateFormatter = { let f = DateFormatter(); f.locale = Locale(identifier: "en_US_POSIX"); f.dateFormat = "yyyy-MM-dd HH:mm:ss"; return f }()

    static func note(_ text: String) {
        if let s = Engine.server { return s.note(text: text) }
        var all = (try? String(contentsOf: early, encoding: .utf8)) ?? ""
        // An engine that never starts must not fill the phone.
        if all.count > 60_000 { all = String(all.suffix(30_000)) }
        write((all + clock.string(from: Date()) + " [iPhone] " + text + "\n").data(using: .utf8), early)
    }

    /// The engine has a log of its own from here on.
    static func handOver(to s: PhoneServer) {
        guard let all = try? String(contentsOf: early, encoding: .utf8) else { return }
        for line in all.split(separator: "\n") { s.note(text: line.replacingOccurrences(of: " [iPhone]", with: "")) }
        try? FileManager.default.removeItem(at: early)
    }

    private static func write(_ data: Data?, _ to: URL) {
        try? FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
        try? data?.write(to: to, options: .atomic)
    }

    // ------------------------------------------------------------------ why the last run ended

    /// Left on the disk while the app runs. iOS says nothing to an app it ends off the screen, which is its way: only an end with the
    /// app on the screen is one nobody asked for (to close an app, a person leaves its screen first).
    private struct Life: Codable { var front: Bool; var busy: Bool; var last: Date; var place: String; var closed = false }
    private static var life: Life?

    /// At the start of the window: whether the last run ended all of a sudden.
    static func begin() -> Bool {
        guard life == nil else { return false }
        let was = (try? Data(contentsOf: mark)).flatMap { try? JSONDecoder().decode(Life.self, from: $0) }
        life = Life(front: false, busy: false, last: Date(), place: Bundle.main.bundlePath)
        save()
        MXMetricManager.shared.add(reports)
        NotificationCenter.default.addObserver(forName: UIApplication.didReceiveMemoryWarningNotification, object: nil, queue: .main) { _ in note("iOS warns that memory is short: \(memory)") }
        NotificationCenter.default.addObserver(forName: UIApplication.willTerminateNotification, object: nil, queue: .main) { _ in life?.closed = true; save() }
        var sudden = false, how = "no run before this one"
        if let was {
            let at = "last seen \(clock.string(from: was.last))" + (was.busy ? ", with a sync at work" : "")
            if was.closed { how = "the last run was closed (\(at))" }
            else if was.place != life?.place { how = "the app was installed or updated since the last run (\(at))" }
            else if let boot, boot > was.last { how = "the iPhone was restarted since the last run (\(at))" }
            else if !was.front { how = "iOS ended the last run off the screen, as it does (\(at))" }
            else { sudden = true; how = "the last run ended suddenly, on the screen (\(at))" }
        }
        note("Trackhop \(version) starts: \(how)")
        // The tests end the app from outside, at any moment.
        return sudden && ProcessInfo.processInfo.environment["ENDS"] != "outside"
    }

    static func seen(front: Bool, busy: Bool) {
        guard let l = life, l.front != front || l.busy != busy || Date().timeIntervalSince(l.last) > 30 else { return }
        life?.front = front; life?.busy = busy; life?.last = Date()
        save()
    }
    private static func save() { write(life.flatMap { try? JSONEncoder().encode($0) }, mark) }

    private static var boot: Date? {
        var t = timeval(), size = MemoryLayout<timeval>.stride, of = [CTL_KERN, KERN_BOOTTIME]
        return sysctl(&of, 2, &t, &size, nil, 0) == 0 ? Date(timeIntervalSince1970: TimeInterval(t.tv_sec)) : nil
    }

    // ------------------------------------------------------------------ this iPhone

    private static func info(_ key: String) -> String { Bundle.main.object(forInfoDictionaryKey: key) as? String ?? "?" }
    static var version: String { "\(info("CFBundleShortVersionString")) (\(info("CFBundleVersion"))), engine \(PhoneServer.companion.built)" }
    private static var memory: String { "\(os_proc_available_memory() / 1_048_576) MB left to the app" }

    /// The id of the person's team at Apple, which SideStore adds to the app's, is theirs.
    static func hidden(_ text: String) -> String { text.replacingOccurrences(of: "\\.[A-Z0-9]{10}(?![A-Za-z0-9])", with: ".[team]", options: .regularExpression) }

    /// How the app is signed: from the profile whoever signed it left inside. Only its dates and its kind: it also names the person and their iPhones.
    static func signed(_ profile: Data?, now: Date = Date()) -> String {
        guard let profile, let from = profile.range(of: Data("<?xml".utf8)), let to = profile.range(of: Data("</plist>".utf8)), from.lowerBound < to.upperBound,
              let p = try? PropertyListSerialization.propertyList(from: profile.subdata(in: from.lowerBound..<to.upperBound), format: nil) as? [String: Any],
              let end = p["ExpirationDate"] as? Date else { return "no profile inside (App Store, TestFlight or a simulator)" }
        let days = Int((end.timeIntervalSince(now) / 86_400).rounded(.down))
        return "for \(p["TimeToLive"] as? Int ?? 0) days, " + (days < 0 ? "ended" : "\(days) left") + " (until \(clock.string(from: end)))"
    }

    static func facts(_ home: Home?) -> String {
        var u = utsname(); uname(&u)
        let machine = withUnsafeBytes(of: &u.machine) { String(decoding: $0.prefix { $0 != 0 }, as: UTF8.self) }
        let model = ProcessInfo.processInfo.environment["SIMULATOR_MODEL_IDENTIFIER"].map { $0 + " (simulator)" } ?? machine
        let app = UIApplication.shared
        let names = (Bundle.main.object(forInfoDictionaryKey: "BGTaskSchedulerPermittedIdentifiers") as? [String] ?? []).joined(separator: ", ")
        let profile = try? Data(contentsOf: Bundle.main.bundleURL.appendingPathComponent("embedded.mobileprovision"))
        let free = (try? folder.resourceValues(forKeys: [.volumeAvailableCapacityForImportantUsageKey]))?.volumeAvailableCapacityForImportantUsage
        return """
            App: \(version), \(hidden(Bundle.main.bundleIdentifier ?? "?"))
            iPhone: \(model), iOS \(ProcessInfo.processInfo.operatingSystemVersionString), \(memory), \(free.map { "\($0 / 1_073_741_824) GB free" } ?? "free space unknown")
            Signed: \(signed(profile))
            Off the screen: names allowed \(hidden(names)); \(KeepGoing.possible ? "iOS can let a sync go on" : "half a minute"); background refresh \(["restricted", "off", "on"][min(max(app.backgroundRefreshStatus.rawValue, 0), 2)]); low power \(ProcessInfo.processInfo.isLowPowerModeEnabled ? "on" : "off")
            Window: \(home.map { "\($0.state)" } ?? "none")
            """
    }

    // ------------------------------------------------------------------ to send it

    /// The whole text, on the main thread as its answer. Without the engine: the last lines of its log and the shell's own, cleaned by the
    /// same rules, which then know no name, address or password of this person: only what looks like one goes.
    static func text(_ home: Home?, then: @escaping (String) -> Void) {
        let facts = facts(home)
        var answered = false
        let once = { (all: String) in DispatchQueue.main.async { if !answered { answered = true; then(all) } } }
        let without = {
            DispatchQueue.global(qos: .userInitiated).async {
                let last = { (u: URL) in ((try? String(contentsOf: u, encoding: .utf8)) ?? "").split(separator: "\n").suffix(200).map { "  " + $0 }.joined(separator: "\n") }
                once(PhoneServer.companion.cleaned(text: "Trackhop for iPhone, without its engine\n\(facts)\n\nLog:\n\(last(folder.appendingPathComponent("Trackhop/songport.log")))\n\(last(early))\n"))
            }
        }
        guard let server = Engine.server else { return without() }
        DispatchQueue.global(qos: .userInitiated).async { once(server.report(phone: facts)) }
        // An engine that is there and answers nothing any more: what is on the disk, rather than nothing.
        DispatchQueue.main.asyncAfter(deadline: .now() + 10) { if !answered { without() } }
    }

    static func file(_ home: Home?, then: @escaping (SharedFile) -> Void) {
        text(home) { all in
            let to = FileManager.default.temporaryDirectory.appendingPathComponent("trackhop-log-\(clock.string(from: Date()).prefix(10)).txt")
            do { try Data(all.utf8).write(to: to, options: .atomic); then(SharedFile(url: to)) } catch { note("the log could not be written: \(error.localizedDescription)") }
        }
    }
}

/// What iOS itself writes down of the app's crashes and hangs, given to the app at a later start (iOS 15 and later; hangs once a day).
private final class Reports: NSObject, MXMetricManagerSubscriber {
    func didReceive(_ payloads: [MXMetricPayload]) {}
    func didReceive(_ payloads: [MXDiagnosticPayload]) {
        var all: [String] = []
        for p in payloads {
            for c in p.crashDiagnostics ?? [] {
                all.append("iOS on a crash of \(c.applicationVersion): exception \(c.exceptionType ?? 0), code \(c.exceptionCode ?? 0), signal \(c.signal ?? 0)\(c.terminationReason.map { ", " + $0 } ?? "") at \(Self.frames(c.callStackTree))")
            }
            for h in p.hangDiagnostics ?? [] { all.append("iOS on a hang of \(h.applicationVersion): \(h.hangDuration) at \(Self.frames(h.callStackTree))") }
        }
        DispatchQueue.main.async { all.forEach(Diary.note) }
    }

    /// The stack that ended it, "Trackhop+1234 < …": enough to find the line with the build's symbols.
    static func frames(_ tree: MXCallStackTree) -> String {
        guard let all = (try? JSONSerialization.jsonObject(with: tree.jsonRepresentation())) as? [String: Any], let stacks = all["callStacks"] as? [[String: Any]],
              let stack = stacks.first(where: { $0["threadAttributed"] as? Bool == true }) ?? stacks.first else { return "?" }
        var next = (stack["callStackRootFrames"] as? [[String: Any]])?.first, said: [String] = []
        while let f = next, said.count < 14 {
            said.append("\(f["binaryName"] as? String ?? "?")+\(f["offsetIntoBinaryTextSegment"] as? Int ?? 0)")
            next = (f["subFrames"] as? [[String: Any]])?.first
        }
        return said.joined(separator: " < ")
    }
}
