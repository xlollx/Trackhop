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
    var staysOn: Bool { !tired && (count == nil || keeps) }

    /// Every two seconds while the app is on the screen.
    func tick(_ server: PhoneServer, shut: Bool) {
        let seen = read(server)
        if dark, let end = seen.ended.last { over = end; tell(seen.failed ? "Not finished" : "Done", end) }
        guard let count else {
            asked = false; asks = false; note = nil
            // Still black after the last song: the words say so, and iOS turns the screen off when it wants.
            return
        }
        // Not over a door that is still closed.
        if !asked && !shut {
            asked = true
            keeps = server.longSync != "leave"
            if server.longSync == "ask" { asks = true }
        }
        battery()
        heat(server)
        if keeps && !tired && !asks && !dark && Date().timeIntervalSince(touched) > darkAfter && count.total > 0 && UIApplication.shared.applicationState == .active { darken() }
        if dark && Date().timeIntervalSince(moved) > 60 { move() }
    }

    /// Every two seconds in the half minute after the app left the screen.
    func tickAway(_ server: PhoneServer) {
        let seen = read(server)
        if let end = seen.ended.last { tell(seen.failed ? "Not finished" : "Done", end) }
    }

    /// The half minute is over: the sync ends the song it is at and waits.
    func pause(_ server: PhoneServer) {
        _ = read(server)
        server.sleep()
        tell("Sync paused", count.map { "iOS stopped Trackhop at \($0.done.formatted()) of \($0.total.formatted()) songs. Tap to go on." } ?? "iOS stopped Trackhop before the sync ended. Tap to go on.")
    }

    func left() {
        lighten()
        // Without a question, and without a sound: in the list of notifications only. Who chose to stop when leaving was asked before.
        UNUserNotificationCenter.current().requestAuthorization(options: [.alert, .sound, .provisional]) { _, _ in }
    }

    func back(_ server: PhoneServer) {
        touched = Date()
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
            note = "Battery under 20% and not charging: Trackhop no longer keeps the screen on."
            tell("Trackhop", note!)
        } else if tired && !low { tired = false; note = nil }
    }

    private func heat(_ server: PhoneServer) {
        let warm = ProcessInfo.processInfo.thermalState.rawValue >= ProcessInfo.ThermalState.serious.rawValue || pretend.warm
        if warm && hot == nil { hot = Date(); server.sleep(); note = "Your iPhone is warm: pausing for a minute." }
        else if let since = hot, !warm, Date().timeIntervalSince(since) > 60 { hot = nil; note = nil; server.goOn() }
    }

    private func tell(_ title: String, _ text: String) {
        let c = UNMutableNotificationContent()
        c.title = title; c.body = text; c.sound = .default
        UNUserNotificationCenter.current().add(UNNotificationRequest(identifier: title, content: c, trigger: nil))
    }
    /// On the screen, and black: shown all the same, for who looks at the phone in the morning.
    func userNotificationCenter(_ c: UNUserNotificationCenter, willPresent n: UNNotification, withCompletionHandler done: @escaping (UNNotificationPresentationOptions) -> Void) { done([.list, .banner, .sound]) }

    /// "2 hours", "1 hour and 40 minutes", "5 minutes": never finer than what the pace of a minute can say.
    static func about(_ seconds: Int) -> String {
        let f = DateComponentsFormatter()
        f.unitsStyle = .full
        f.allowedUnits = seconds >= 3600 ? [.hour, .minute] : [.minute]
        // To five minutes past the hour, to the minute below it.
        let step = seconds >= 3600 ? 300 : 60
        return f.string(from: TimeInterval(max(step, (seconds + step / 2) / step * step))) ?? ""
    }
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
                        Text("\(c.done.formatted()) of \(c.total.formatted())").font(.callout.weight(.semibold)).monospacedDigit()
                        if c.left > 0 { Text("about \(LongSync.about(c.left)) left").font(.footnote).foregroundColor(look.faint) }
                    }
                    Spacer()
                    Button { long.asks = true } label: { Label(!long.keeps ? "Stops when I leave" : long.tired ? "Screen may turn off" : "Screen stays on", systemImage: !long.keeps ? "pause.circle" : long.tired ? "moon" : "sun.max").font(.footnote.weight(.semibold)).lineLimit(1).minimumScaleFactor(0.75) }.buttonStyle(PageButton(soft: true))
                }
                GeometryReader { g in
                    Capsule().fill(look.line).overlay(alignment: .leading) { Capsule().fill(look.accent).frame(width: g.size.width * CGFloat(c.done) / CGFloat(max(c.total, 1))) }
                }.frame(height: 4).accessibilityHidden(true)
                Text(long.note ?? (long.keeps ? "Leave Trackhop open. The screen will turn black soon: that is how it should be." : "Outside the app iOS gives half a minute. When you come back it goes on from where it was."))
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
                if c.left > 0 { Text("This will take about \(LongSync.about(c.left))").font(.title2.weight(.semibold)).padding(.horizontal, 16) }
                Text("\((c.total - c.done).formatted()) songs to go on \(c.service), one every \(c.pace.formatted(.number.precision(.fractionLength(0...1)))) seconds or so.")
                    .font(.subheadline).foregroundColor(look.faint).padding(.horizontal, 16).padding(.vertical, 8)
            }
            option("Keep the screen on", "The sure way. Leave Trackhop open: the screen turns black and uses little. Best on the charger.", "sun.max") { choose(true, remember) }
            option("I'll stop when I leave", "Outside the app iOS gives half a minute. When you come back you go on from where you were.", "pause.fill") { choose(false, remember) }
            Toggle("Do this for every long sync", isOn: $remember).font(.callout).tint(look.on).padding(.horizontal, 16).padding(.vertical, 12)
            Text("Either way, nothing is ever added twice.").font(.footnote).foregroundColor(look.faint).padding(.horizontal, 16)
        }.frame(maxWidth: .infinity, alignment: .leading)
    }

    private func option(_ title: LocalizedStringKey, _ text: LocalizedStringKey, _ picture: String, _ act: @escaping () -> Void) -> some View {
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
                else if let c = long.count { Text("Syncing · \(c.done.formatted()) of \(c.total.formatted()) · Tap to see") }
                else { Text("Done · Tap to see") }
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
