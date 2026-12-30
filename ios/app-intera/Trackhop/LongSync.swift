import SwiftUI
import TrackhopPages
import UIKit.UIGestureRecognizerSubclass
import UserNotifications

/// A sync of thousands of songs on a phone that stops every app that is not on the screen: how long it takes, what the person
/// chose to do meanwhile, the black screen that keeps Trackhop in front, the battery, the heat, and a word at the end.
/// Nothing here pretends to play or to look for a place to stay awake: the screen is on, or the sync waits.
final class LongSync: NSObject, ObservableObject, UNUserNotificationCenterDelegate {
    struct Count: Equatable { var title: String, service: String, done: Int, total: Int, pace: Double, left: Int }
    /// The songs of a sync that takes more than the half minute iOS gives off the screen; nil when none is at work.
    @Published private(set) var count: Count?
    @Published var asks = false
    @Published private(set) var dark = false
    /// Where the words stand on the black screen: they move, so that no point of it is lit all night.
    @Published private(set) var place = CGSize.zero
    /// Why the screen is not kept on, or the sync waits, just now.
    @Published private(set) var note: String?
    /// What ended while the screen was black.
    @Published private(set) var over: String?
    @Published private(set) var keeps = true
    /// iOS lets the syncs of now go on off the screen (KeepGoing): nothing has to stay on, and there is nothing to ask.
    @Published var goes = false { didSet { if goes != oldValue { asked = false; if goes { asks = false } } } }

    private var asked = false
    private var touched = Date(), moved = Date()
    private var light: CGFloat?
    private var hot: Date?
    @Published private(set) var tired = false
    private var darkAfter: TimeInterval = 45
    /// Only for the tests: a simulator is always charged and never warm.
    private var pretend = (low: false, warm: false)

    override init() {
        super.init()
        #if targetEnvironment(simulator)
        let given = ProcessInfo.processInfo.environment
        if let s = given["DARK_AFTER"].flatMap(TimeInterval.init) { darkAfter = s }
        pretend = (given["LOW_BATTERY"] != nil, given["WARM"] != nil)
        #endif
        UIDevice.current.isBatteryMonitoringEnabled = true
        UNUserNotificationCenter.current().delegate = self
    }

    /// False: iOS may turn the screen off by itself, as with any other app.
    var staysOn: Bool { !tired && (goes ? count != nil && keeps : count == nil || keeps) }

    /// Every two seconds while the app is on the screen.
    func tick(_ server: PhoneServer, shut: Bool, keep: KeepGoing) {
        let seen = read(server)
        if dark, let end = seen.ended.last { over = end; tell(say(seen.failed ? "ios_unfinished" : "ios_ended"), end) }
        guard let count else {
            asked = false; asks = false; note = nil
            // Still black after the last song: the words say so, and iOS turns the screen off when it wants.
            return
        }
        // Not over a door that is still closed.
        if !asked && !shut && !keep.asking {
            asked = true
            let wish = server.longSync
            keeps = wish == "keep" || !goes && (wish == "ask" || server.goesOn)
            // Where it could go on by itself and just now it cannot, the choice made for then does not hold.
            if !goes && (wish == "ask" || wish == "leave" && server.goesOn) { asks = true }
            if goes { UNUserNotificationCenter.current().requestAuthorization(options: [.alert, .sound]) { _, _ in } }
        }
        // Said until it is mended: the person can.
        if case .no(let why) = keep.state, !tired, hot == nil { note = why == .names || why == .silent && KeepGoing.oldSigner ? say("ios_old_signer") : why == .refresh ? say("ios_refresh_off") : nil }
        else if goes, !tired, hot == nil { note = nil }
        battery()
        heat(server)
        if keeps && !tired && !asks && !dark && Date().timeIntervalSince(touched) > darkAfter && count.total > 0 && UIApplication.shared.applicationState == .active { darken() }
        if dark && Date().timeIntervalSince(moved) > 60 { move() }
    }

    /// Every two seconds while the syncs go on after the app left the screen.
    func tickAway(_ server: PhoneServer) {
        let seen = read(server)
        if hot != nil { heat(server) }
        if Date().timeIntervalSince(warned) > 15 { warn(server) }
        if let end = seen.ended.last { tell(say(seen.failed ? "ios_unfinished" : "ios_ended"), end) }
    }

    /// The half minute is over: the sync ends the song it is at and waits.
    func pause(_ server: PhoneServer) {
        _ = read(server)
        server.sleep()
        paused = true
        Notice.send("paused", say("ios_tell_paused"), stopped(server))
    }

    /// Before iOS 26 it is always iOS that stops it; from there on the person can too, in iOS's own progress.
    private func stopped(_ server: PhoneServer) -> String {
        if server.goesOn { return count.map { say("ios_tell_song", said($0.done), said($0.total)) } ?? say("ios_tell_early") }
        return count.map { say("ios_tell_at", said($0.done), said($0.total)) } ?? say("ios_tell_before")
    }

    /// If iOS ends the app without a word, nobody is there to say it any more: said a minute ahead, and put off as long as the app is alive.
    private func warn(_ server: PhoneServer) {
        warned = Date()
        if paused { return }
        if server.syncing { Notice.send("paused", say("ios_tell_paused"), stopped(server), after: 60) } else { awayOver() }
    }
    private var warned = Date.distantPast
    private var paused = false
    func awayOver() { Notice.take(back: "paused") }

    func left(_ server: PhoneServer) {
        lighten()
        paused = false
        warn(server)
        // Without a question, and without a sound: in the list of notifications only. Who chose to stop when leaving was asked before.
        UNUserNotificationCenter.current().requestAuthorization(options: [.alert, .sound, .provisional]) { _, _ in }
    }

    func back(_ server: PhoneServer) {
        touched = Date()
        awayOver()
        UNUserNotificationCenter.current().removeAllDeliveredNotifications()
        if hot == nil { server.goOn() }
    }

    /// The answer to the question; kept for the next time, unless the person wants to be asked again.
    func choose(keep: Bool, remember: Bool, _ server: PhoneServer?) {
        keeps = keep; asks = false; touched = Date()
        server?.longSync = remember ? (keep ? "keep" : "leave") : "ask"
        UNUserNotificationCenter.current().requestAuthorization(options: [.alert, .sound]) { _, _ in }
    }

    func touch() { touched = Date() }

    func lighten() {
        touched = Date(); over = nil
        guard dark else { return }
        dark = false
        if let light { UIScreen.main.brightness = light }
        light = nil
    }

    private func darken() {
        light = UIScreen.main.brightness
        UIScreen.main.brightness = 0
        over = nil; dark = true
        move()
    }
    private func move() {
        moved = Date()
        let s = UIScreen.main.bounds.size
        place = CGSize(width: .random(in: -s.width * 0.12...s.width * 0.12), height: .random(in: -s.height * 0.35...s.height * 0.35))
    }

    private func read(_ server: PhoneServer) -> SyncLook {
        let seen = server.look()
        if let w = seen.work {
            let now = Count(title: w.title, service: w.service, done: Int(w.done), total: Int(w.total), pace: w.secondsPerSong, left: Int(w.secondsLeft))
            if count != nil || now.left > 60 { count = now }
        } else if !server.busy { count = nil }
        return seen
    }

    private func battery() {
        let d = UIDevice.current
        let low = d.batteryState == .unplugged && d.batteryLevel >= 0 && d.batteryLevel < 0.2 || pretend.low
        if low && !tired && keeps {
            tired = true; lighten()
            note = say("ios_battery")
            tell("Trackhop", note!)
        } else if tired && !low { tired = false; note = nil }
    }

    private func heat(_ server: PhoneServer) {
        let warm = ProcessInfo.processInfo.thermalState.rawValue >= ProcessInfo.ThermalState.serious.rawValue || pretend.warm
        if warm && hot == nil { hot = Date(); server.sleep(); note = say("ios_warm") }
        else if let since = hot, !warm, Date().timeIntervalSince(since) > 60 { hot = nil; note = nil; server.goOn() }
    }

    private func tell(_ title: String, _ text: String) { Notice.send(title, title, text) }
    /// On the screen, and black: shown all the same, for who looks at the phone in the morning.
    func userNotificationCenter(_ c: UNUserNotificationCenter, willPresent n: UNNotification, withCompletionHandler done: @escaping (UNNotificationPresentationOptions) -> Void) { done([.list, .banner, .sound]) }

    /// The language of the pages, for the numbers and the times iOS writes.
    static var spoken: Locale { Locale(identifier: PhoneServer.companion.language) }
    /// "2 hours", "1 hour and 40 minutes", "5 minutes": never finer than what the pace of a minute can say.
    static func about(_ seconds: Int) -> String {
        let f = DateComponentsFormatter()
        f.unitsStyle = .full
        f.calendar = { var c = Calendar.current; c.locale = spoken; return c }()
        f.allowedUnits = seconds >= 3600 ? [.hour, .minute] : [.minute]
        // To five minutes past the hour, to the minute below it.
        let step = seconds >= 3600 ? 300 : 60
        return f.string(from: TimeInterval(max(step, (seconds + step / 2) / step * step))) ?? ""
    }
}

/// A line in the phone's notifications; another one with the same [id] takes its place.
enum Notice {
    static func send(_ id: String, _ title: String, _ text: String, after seconds: TimeInterval? = nil) {
        let c = UNMutableNotificationContent()
        c.title = title; c.body = text; c.sound = .default
        UNUserNotificationCenter.current().add(UNNotificationRequest(identifier: id, content: c, trigger: seconds.map { UNTimeIntervalNotificationTrigger(timeInterval: $0, repeats: false) }))
    }
    static func take(back id: String) { UNUserNotificationCenter.current().removePendingNotificationRequests(withIdentifiers: [id]) }
}

/// Under the pages while a long sync is at work: how far it is, how long it takes, and what happens to the screen.
struct SyncStrip: View {
    @ObservedObject var long: LongSync
    @Environment(\.look) private var look
    var body: some View {
        if let c = long.count {
            VStack(alignment: .leading, spacing: 8) {
                HStack {
                    VStack(alignment: .leading, spacing: 2) {
                        Text(say("ios_of", said(c.done), said(c.total))).font(.callout.weight(.semibold)).monospacedDigit()
                        if c.left > 0 { Text(say("ios_left", LongSync.about(c.left))).font(.footnote).foregroundColor(look.faint) }
                    }
                    Spacer()
                    Button { long.asks = true } label: { Label(say(!long.keeps ? (long.goes ? "ios_goes" : "ios_stops") : long.tired ? "ios_screen_may" : "ios_screen_on"), systemImage: !long.keeps ? (long.goes ? "checkmark.circle" : "pause.circle") : long.tired ? "moon" : "sun.max").font(.footnote.weight(.semibold)).lineLimit(1).minimumScaleFactor(0.75) }.buttonStyle(PageButton(soft: true))
                }
                GeometryReader { g in
                    Capsule().fill(look.line).overlay(alignment: .leading) { Capsule().fill(look.accent).frame(width: g.size.width * CGFloat(c.done) / CGFloat(max(c.total, 1))) }
                }.frame(height: 4).accessibilityHidden(true)
                Text(long.note ?? (say(long.keeps ? "ios_leave_open" : long.goes ? "ios_goes_about" : "ios_outside") + (long.goes && !long.keeps ? " " + say("ios_asks") : "")))
                    .font(.footnote).foregroundColor(look.faint)
            }
            .foregroundColor(look.ink)
            .padding(.horizontal, 16).padding(.top, 14).padding(.bottom, 10)
            .frame(maxWidth: .infinity, alignment: .leading)
            .background(TopRound(radius: look.card).fill(look.surface).ignoresSafeArea(edges: .bottom))
            .accessibilityElement(children: .contain)
            .accessibilityIdentifier("long sync")
        }
    }
}

/// Asked once a sync turns out to be long: in a sheet whose rows are those of "New sync".
struct LongQuestion: View {
    @ObservedObject var long: LongSync
    let choose: (_ keep: Bool, _ remember: Bool) -> Void
    @State private var remember = true
    @Environment(\.look) private var look

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            if let c = long.count {
                if c.left > 0 { Text(say("ios_takes", LongSync.about(c.left))).font(.title2.weight(.semibold)).padding(.horizontal, 16) }
                Text(say("ios_pace", said(c.total - c.done), c.service, c.pace.formatted(.number.precision(.fractionLength(0...1)).locale(LongSync.spoken))))
                    .font(.subheadline).foregroundColor(look.faint).padding(.horizontal, 16).padding(.vertical, 8)
            }
            if long.goes { option(say("ios_long_go"), say("ios_goes_about") + " " + say("ios_asks"), "checkmark") { choose(false, remember) } }
            option(say("ios_long_keep"), say("ios_keep_about"), "sun.max") { choose(true, remember) }
            if !long.goes { option(say("ios_stop"), say("ios_stop_about"), "pause.fill") { choose(false, remember) } }
            Toggle(say("ios_every"), isOn: $remember).font(.callout).tint(look.on).padding(.horizontal, 16).padding(.vertical, 12)
            Text(say("ios_twice")).font(.footnote).foregroundColor(look.faint).padding(.horizontal, 16)
        }.frame(maxWidth: .infinity, alignment: .leading)
    }

    private func option(_ title: String, _ text: String, _ picture: String, _ act: @escaping () -> Void) -> some View {
        Button(action: act) {
            HStack(spacing: 16) {
                Image(systemName: picture).font(.system(size: 18)).foregroundColor(look.onDisc).frame(width: 40, height: 40).background(Circle().fill(look.disc)).accessibilityHidden(true)
                VStack(alignment: .leading, spacing: 2) {
                    Text(title).font(.callout.weight(.medium))
                    Text(text).font(.footnote).foregroundColor(look.faint)
                }.multilineTextAlignment(.leading)
                Spacer(minLength: 0)
                Image(systemName: "chevron.right").font(.footnote.weight(.semibold)).foregroundColor(look.faint).accessibilityHidden(true)
            }.padding(.horizontal, 16).padding(.vertical, 10).frame(minHeight: 56).contentShape(Rectangle())
        }.buttonStyle(.plain)
    }
}

/// The black screen: on an OLED one it uses next to nothing, and the app stays in front.
struct Dark: View {
    @ObservedObject var long: LongSync
    var body: some View {
        ZStack {
            Color.black
            Group {
                if let over = long.over { Text(over) }
                else if let c = long.count { Text(say("ios_black", said(c.done), said(c.total))) }
                else { Text(say("ios_black_done")) }
            }
            .font(.footnote).foregroundColor(Color(white: 0.45)).multilineTextAlignment(.center).padding(24)
            .offset(long.place)
        }
        .ignoresSafeArea()
        .contentShape(Rectangle())
        .onTapGesture { long.lighten() }
        .accessibilityElement(children: .combine).accessibilityAddTraits(.isButton).accessibilityIdentifier("black screen")
        .accessibilityAction { long.lighten() }
    }
}

/// Knows of each touch on the pages without taking it from them.
final class Touches: UIGestureRecognizer, UIGestureRecognizerDelegate {
    private let told: () -> Void
    init(_ told: @escaping () -> Void) {
        self.told = told
        super.init(target: nil, action: nil)
        cancelsTouchesInView = false
        delegate = self
    }
    override func touchesBegan(_ touches: Set<UITouch>, with event: UIEvent) { told(); state = .failed }
    func gestureRecognizer(_ g: UIGestureRecognizer, shouldRecognizeSimultaneouslyWith other: UIGestureRecognizer) -> Bool { true }
}
