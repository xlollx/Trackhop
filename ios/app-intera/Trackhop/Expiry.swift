import UIKit
import UserNotifications

/// An app installed with a free Apple Account opens for 7 days, then has to be renewed. Said from two days before, in one quiet line and, only
/// to who already allows notifications, in one of those. A renewal by SideStore is not to be seen from here ([Signing.ends]): so the words are
/// true either way, and the person can send the line away, which holds for that date.
enum Expiry {
    static var date: Date? {
        #if targetEnvironment(simulator)
        // Only for the tests: in so many hours.
        if let hours = ProcessInfo.processInfo.environment["EXPIRES"].flatMap(TimeInterval.init) { return Date().addingTimeInterval(hours * 3600) }
        #endif
        return Signing.ends(profile)
    }
    static let profile = try? Data(contentsOf: Bundle.main.bundleURL.appendingPathComponent("embedded.mobileprovision"))

    private static let key = "expiry-sent-away"
    /// At every start and return: the date to say now, if any; and the notification for the date of today's profile, in place of the one before.
    static func look() -> Date? {
        let end = date, now = Date()
        let away = end != nil && abs(UserDefaults.standard.double(forKey: key) - end!.timeIntervalSince1970) < 60
        let center = UNUserNotificationCenter.current()
        if let end, !away, let at = Signing.tellAt(end, now: now) {
            center.getNotificationSettings { s in
                guard s.authorizationStatus == .authorized else { return Notice.take(back: "expiry") }
                DispatchQueue.main.async { Notice.send("expiry", "Trackhop", words(end), after: at.timeIntervalSinceNow) }
            }
        } else { Notice.take(back: "expiry") }
        return !away && Signing.soon(end, now: now) ? end : nil
    }
    static func sendAway(_ end: Date) { UserDefaults.standard.set(end.timeIntervalSince1970, forKey: key); Notice.take(back: "expiry") }

    static func words(_ end: Date) -> String {
        let f = DateFormatter(); f.locale = LongSync.spoken; f.setLocalizedDateFormatFromTemplate("dMMMM")
        return say("ios_expires", f.string(from: end))
    }
    /// The chapter of the guide on the renewal.
    static var guide: URL { URL(string: LongSync.spoken.identifier.hasPrefix("it") ? "https://trackhop.org/guide/alpha-su-iphone#ogni-7-giorni" : "https://trackhop.org/guide/iphone-alpha#every-7-days")! }
}
