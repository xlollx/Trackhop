import Foundation
#if canImport(CryptoKit)
import CryptoKit
#endif

/// A small Subsonic server inside the tests' own program, at 127.0.0.1 of the phone the tests run on: a real iPhone in
/// someone else's rack can reach no Navidrome of ours, and must reach no real account. User "tester", password "tester".
/// (The small alpha's tests have the same file: it goes away with them.) The libraries are the ones prove/songs.py gives the two Navidrome. Nothing is kept when the tests end.
final class FakeSubsonic: @unchecked Sendable {
    struct Song { let id, title, artist, album: String; let seconds: Int }
    private struct List { let id: String; var name: String; var songs: [Song] }

    static let few = [
        ("Karma Police", "Radiohead", "OK Computer", 261), ("No Surprises", "Radiohead", "OK Computer", 229),
        ("Jóga", "Björk", "Homogenic", 305), ("Bachelorette", "Björk", "Homogenic", 312),
        ("One More Time", "Daft Punk", "Discovery", 320), ("Digital Love", "Daft Punk", "Discovery", 301),
        ("Zitti e buoni", "Måneskin", "Teatro d'ira", 194), ("Sinnerman", "Nina Simone", "Pastel Blues", 622),
        ("Computerliebe", "Kraftwerk", "Computerwelt", 435), ("Here Comes the Sun", "The Beatles", "Abbey Road", 185),
    ]
    static let many = (1...300).map { ("Test Song Number \($0)", "The Testers", "Many Songs", 120 + $0) }

    private let port: UInt16
    private let songs: [Song]
    /// Each song's words, read once: the same in small letters and without accents.
    private let words: [[String]]
    private let lock = NSLock()
    private var slow: TimeInterval = 0
    /// How long each search takes: a test makes it long, for a run it can stop on the way.
    var wait: TimeInterval {
        get { lock.lock(); defer { lock.unlock() }; return slow }
        set { lock.lock(); slow = newValue; lock.unlock() }
    }
    /// One answer in so many seconds however many ask at once (none waits more than 25): the app asks more at a time as it goes, and
    /// a sync that must last a quarter of an hour would not.
    private var each: TimeInterval = 0, next = Date.distantPast
    var pace: TimeInterval {
        get { lock.lock(); defer { lock.unlock() }; return each }
        set { lock.lock(); each = newValue; next = Date(); lock.unlock() }
    }
    private func turn() -> TimeInterval {
        lock.lock(); defer { lock.unlock() }
        guard each > 0 else { return slow }
        next = min(max(next, Date()).addingTimeInterval(each), Date().addingTimeInterval(25))
        return next.timeIntervalSinceNow
    }
    /// When the last search came: how long an app off the screen goes on asking.
    private var heard = Date.distantPast
    var lastSearch: Date { lock.lock(); defer { lock.unlock() }; return heard }
    /// How many came so far.
    private var many = 0
    var searches: Int { lock.lock(); defer { lock.unlock() }; return many }
    private var lists: [List] = []
    private var made = 0

    init(port: UInt16, songs: [(String, String, String, Int)]) {
        self.port = port
        self.songs = songs.enumerated().map { Song(id: "s\(port)-\($0)", title: $1.0, artist: $1.1, album: $1.2, seconds: $1.3) }
        words = self.songs.map { Self.split("\($0.title) \($0.artist) \($0.album)") }
    }

    /// Listens until the program ends. False: the port is taken.
    func start() -> Bool {
        signal(SIGPIPE, SIG_IGN)
        #if canImport(Darwin)
        let s = socket(AF_INET, SOCK_STREAM, 0)
        #else
        let s = socket(AF_INET, Int32(SOCK_STREAM.rawValue), 0)
        #endif
        var on: Int32 = 1
        setsockopt(s, SOL_SOCKET, SO_REUSEADDR, &on, socklen_t(MemoryLayout<Int32>.size))
        var at = sockaddr_in()
        at.sin_family = sa_family_t(AF_INET)
        at.sin_port = port.bigEndian
        at.sin_addr.s_addr = UInt32(0x7F00_0001).bigEndian
        let bound = withUnsafePointer(to: &at) { $0.withMemoryRebound(to: sockaddr.self, capacity: 1) { bind(s, $0, socklen_t(MemoryLayout<sockaddr_in>.size)) } }
        guard s >= 0, bound == 0, listen(s, 64) == 0 else { return false }
        Thread.detachNewThread { [self] in
            while true {
                let one = accept(s, nil, nil)
                if one >= 0 { Thread.detachNewThread { self.serve(one) } } else { usleep(50_000) }
            }
        }
        return true
    }

    /// One request and one answer on each connection.
    private func serve(_ s: Int32) {
        defer { close(s) }
        var got = Data(), part = [UInt8](repeating: 0, count: 65_536), length = 0, body: Data.Index?
        while body == nil || got.count - body! < length {
            let n = recv(s, &part, part.count, 0)
            if n <= 0 { return }
            got.append(contentsOf: part[0..<n])
            if body == nil, let end = got.range(of: Data("\r\n\r\n".utf8)) {
                body = end.upperBound
                for line in String(decoding: got[..<end.lowerBound], as: UTF8.self).components(separatedBy: "\r\n") where line.lowercased().hasPrefix("content-length:") {
                    length = Int(line.dropFirst(15).trimmingCharacters(in: .whitespaces)) ?? 0
                }
            }
        }
        let first = String(decoding: got.prefix(while: { $0 != 13 }), as: UTF8.self).split(separator: " ")
        guard first.count > 1 else { return }
        let target = first[1].split(separator: "?", maxSplits: 1)
        let asked = Self.read((target.count > 1 ? target[1] + "&" : "") + String(decoding: got[body!...], as: UTF8.self))
        let call = (target[0].split(separator: "/").last ?? "").replacingOccurrences(of: ".view", with: "")
        let answer = (try? JSONSerialization.data(withJSONObject: ["subsonic-response": reply(call, asked)])) ?? Data()
        let head = "HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: \(answer.count)\r\nConnection: close\r\n\r\n"
        let out = [UInt8](Data(head.utf8) + answer)
        var sent = 0
        while sent < out.count {
            let n = out[sent...].withUnsafeBytes { send(s, $0.baseAddress!, $0.count, 0) }
            if n <= 0 { return }
            sent += n
        }
    }

    private func reply(_ call: String, _ asked: [(String, String)]) -> [String: Any] {
        func one(_ name: String) -> String { asked.first { $0.0 == name }?.1 ?? "" }
        func all(_ name: String) -> [String] { asked.filter { $0.0 == name }.map { $0.1 } }
        func ok(_ more: [String: Any] = [:]) -> [String: Any] {
            more.merging(["status": "ok", "version": "1.16.1", "type": "trackhop-tests", "serverVersion": "1", "openSubsonic": true]) { a, _ in a }
        }
        func no(_ code: Int, _ message: String) -> [String: Any] { ok(["status": "failed", "error": ["code": code, "message": message]]) }

        if call == "getOpenSubsonicExtensions" { return ok(["openSubsonicExtensions": [Any]()]) }
        guard one("u") == "tester", Self.right(one("t"), one("s")) else { return no(40, "Wrong username or password") }
        if call == "search3" {
            lock.lock(); heard = Date(); many += 1; lock.unlock()
            Thread.sleep(forTimeInterval: turn())
        }
        lock.lock(); defer { lock.unlock() }
        switch call {
        case "ping": return ok()
        case "getScanStatus": return ok(["scanStatus": ["scanning": false, "count": songs.count, "lastScan": "2026-01-01T00:00:00Z"] as [String: Any]])
        case "getStarred2": return ok(["starred2": [String: Any]()])
        case "search3":
            let wanted = Self.split(one("query"))
            let from = Int(one("songOffset")) ?? 0, most = Int(one("songCount")) ?? 20
            let found = songs.indices.filter { i in wanted.allSatisfy { w in words[i].contains { $0.hasPrefix(w) } } }
            return ok(["searchResult3": ["song": found.dropFirst(from).prefix(most).map { Self.json(songs[$0]) }]])
        case "getSong":
            guard let song = songs.first(where: { $0.id == one("id") }) else { return no(70, "data not found") }
            return ok(["song": Self.json(song)])
        case "getPlaylists": return ok(["playlists": ["playlist": lists.map { json($0) }]])
        case "getPlaylist":
            guard let list = lists.first(where: { $0.id == one("id") }) else { return no(70, "data not found") }
            return ok(["playlist": json(list, whole: true)])
        case "createPlaylist":
            let picked = all("songId").compactMap { id in songs.first { $0.id == id } }
            if let i = lists.firstIndex(where: { $0.id == one("playlistId") }) { lists[i].songs = picked; return ok(["playlist": json(lists[i], whole: true)]) }
            made += 1
            lists.append(List(id: "p\(port)-\(made)", name: one("name"), songs: picked))
            return ok(["playlist": json(lists.last!, whole: true)])
        case "updatePlaylist":
            guard let i = lists.firstIndex(where: { $0.id == one("playlistId") }) else { return no(70, "data not found") }
            if !one("name").isEmpty { lists[i].name = one("name") }
            for at in all("songIndexToRemove").compactMap({ Int($0) }).sorted(by: >) where at < lists[i].songs.count { lists[i].songs.remove(at: at) }
            lists[i].songs += all("songIdToAdd").compactMap { id in songs.first { $0.id == id } }
            return ok()
        case "deletePlaylist": lists.removeAll { $0.id == one("id") }; return ok()
        default: return no(0, "not in the tests' server: \(call)")
        }
    }

    private static func json(_ s: Song) -> [String: Any] {
        ["id": s.id, "isDir": false, "title": s.title, "artist": s.artist, "album": s.album, "duration": s.seconds]
    }
    private func json(_ l: List, whole: Bool = false) -> [String: Any] {
        var out: [String: Any] = ["id": l.id, "name": l.name, "owner": "tester", "public": false, "songCount": l.songs.count, "duration": l.songs.reduce(0) { $0 + $1.seconds }]
        if whole { out["entry"] = l.songs.map(Self.json) }
        return out
    }

    private static func read(_ form: String) -> [(String, String)] {
        form.split(separator: "&").map { pair in
            let sides = pair.split(separator: "=", maxSplits: 1, omittingEmptySubsequences: false).map { $0.replacingOccurrences(of: "+", with: " ").removingPercentEncoding ?? "" }
            return (sides[0], sides.count > 1 ? sides[1] : "")
        }
    }
    private static func split(_ text: String) -> [String] {
        text.folding(options: [.diacriticInsensitive, .caseInsensitive], locale: nil).split { !$0.isLetter && !$0.isNumber }.map(String.init)
    }
    private static func right(_ token: String, _ salt: String) -> Bool {
        #if canImport(CryptoKit)
        return token.lowercased() == Insecure.MD5.hash(data: Data(("tester" + salt).utf8)).map { String(format: "%02x", $0) }.joined()
        #else
        return true
        #endif
    }
}
