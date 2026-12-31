import Foundation

/// What the app reads of how it was signed, which is different on every iPhone: SideStore, AltStore and iloader add the id of the person's
/// team to the app's and some of them write its Info.plist again. Nothing here but Foundation: tried by prove/firma/main.swift.
enum Signing {
    /// The id of the person's team at Apple is theirs: never in a log.
    static func hidden(_ text: String) -> String { text.replacingOccurrences(of: "\\.[A-Z0-9]{10}(?![A-Za-z0-9])", with: ".[team]", options: .regularExpression) }

    /// A name for one run of the long task, made of what the installed Info.plist allows ([allowed]) for the installed id ([app]); nil when
    /// nothing fits. iOS wants it to begin with the app's id. SideStore before 0.6.4 leaves the names as they were, under the shorter id:
    /// then only the wide one fits. Asked for a name that is not allowed, iOS takes the request and never starts it, without an error.
    static func taskName(app: String, allowed: [String], run: String) -> String? {
        for wide in allowed where wide.hasSuffix(".*") {
            let start = String(wide.dropLast())
            if start.hasPrefix(app + ".") { return start + run }
            if (app + ".").hasPrefix(start) { return app + ".sync." + run }
        }
        return nil
    }

    /// Until when the app opens, by the profile it was installed with; nil without one (App Store, TestFlight, a simulator). Of the profile only
    /// this and [days] are read: it also names the person and their iPhones. SideStore renews without touching the app's files, so after that
    /// this is still the date of before, and nothing on the phone says the new one.
    static func ends(_ profile: Data?) -> Date? { plist(profile)?["ExpirationDate"] as? Date }
    static func days(_ profile: Data?) -> Int? { plist(profile)?["TimeToLive"] as? Int }
    private static func plist(_ profile: Data?) -> [String: Any]? {
        guard let profile, let from = profile.range(of: Data("<?xml".utf8)), let to = profile.range(of: Data("</plist>".utf8)), from.lowerBound < to.upperBound else { return nil }
        return (try? PropertyListSerialization.propertyList(from: profile.subdata(in: from.lowerBound..<to.upperBound), format: nil)) as? [String: Any]
    }

    static let before: TimeInterval = 2 * 86_400
    /// Whether to say it now. Past its date the app opens all the same: it was renewed, and nobody knows until when.
    static func soon(_ end: Date?, now: Date) -> Bool { end.map { $0 > now && $0.timeIntervalSince(now) <= before } ?? false }
    /// When the notification goes out; nil when that moment is gone.
    static func tellAt(_ end: Date?, now: Date) -> Date? { end.map { $0.addingTimeInterval(-before) }.flatMap { $0 > now ? $0 : nil } }
}
