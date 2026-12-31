// The checks of app-intera/Trackhop/Signing.swift, on a Mac: swiftc app-intera/Trackhop/Signing.swift prove/firma/main.swift -o build/firma && build/firma
import Foundation

var wrong = 0
func check(_ what: String, _ right: Bool) { if !right { wrong += 1; print("error: \(what)") } }

let id = "com.example.app", team = "com.example.app.ABCDE12345"
func name(_ app: String, _ allowed: [String]) -> String? { Signing.taskName(app: app, allowed: allowed, run: "R1") }
let ours = [id + ".sync.*", id + ".*"]
check("as built", name(id, ours) == id + ".sync.R1")
check("a longer id, the names as they were (SideStore 0.6.3)", name(team, ours) == team + ".sync.R1")
check("a longer id, the names written again (SideStore 0.6.4, iloader)", name(team, [team + ".sync.*", team + ".*"]) == team + ".sync.R1")
check("names nobody expected", name(team, [team + ".other.*"]) == team + ".other.R1")
check("another id altogether", name("org.else.x", ["org.else.x.sync.*"]) == "org.else.x.sync.R1")
check("only the narrow name of the shorter id", name(team, [id + ".sync.*"]) == nil)
check("no names, or without a star", name(id, []) == nil && name(id, [id + ".sync"]) == nil)
check("an id that only begins the same", name(id + "ple", ours) == nil)
for (app, allowed) in [(id, ours), (team, ours), (team, [team + ".sync.*", team + ".*"])] {
    let n = name(app, allowed)!
    check("\(n) is allowed and the app's own", n.hasPrefix(app + ".") && allowed.contains { n.hasPrefix($0.dropLast()) })
}
check("the team in a log", Signing.hidden("\(team).sync.R1, \(team)") == "com.example.app.[team].sync.R1, com.example.app.[team]" && Signing.hidden(id) == id)

let now = ISO8601DateFormatter().date(from: "2027-01-04T10:00:00Z")!, day: TimeInterval = 86_400
func profile(_ end: String) -> Data {
    Data([0x30, 0x80, 0xff, 0x00]) + Data("""
        <?xml version="1.0" encoding="UTF-8"?><plist version="1.0"><dict><key>Name</key><string>Made up</string>
        <key>ExpirationDate</key><date>\(end)</date><key>TimeToLive</key><integer>7</integer></dict></plist>
        """.utf8) + Data([0x00, 0xfe, 0x31])
}
let end = Signing.ends(profile("2027-01-11T10:00:00Z"))
check("the date in a profile", end == now.addingTimeInterval(7 * day) && Signing.days(profile("2027-01-11T10:00:00Z")) == 7)
check("no profile, or not one", Signing.ends(nil) == nil && Signing.ends(Data("nothing".utf8)) == nil && Signing.ends(Data("</plist><?xml".utf8)) == nil)
check("a week before", !Signing.soon(end, now: now) && Signing.tellAt(end, now: now) == now.addingTimeInterval(5 * day))
check("a day before", Signing.soon(end, now: now.addingTimeInterval(6 * day)) && Signing.tellAt(end, now: now.addingTimeInterval(6 * day)) == nil)
check("past it, and it opens: renewed", !Signing.soon(end, now: now.addingTimeInterval(8 * day)))
check("installed again: the new date", !Signing.soon(Signing.ends(profile("2027-01-17T10:00:00Z")), now: now.addingTimeInterval(6 * day)))
check("no date", !Signing.soon(nil, now: now) && Signing.tellAt(nil, now: now) == nil)
print(wrong == 0 ? "Signing: all right" : "Signing: \(wrong) wrong")
exit(wrong == 0 ? 0 : 1)
