import XCTest

/// The app used as a person would, with a picture at each step. The tests go in the order of their names and build on each
/// other. Two servers answer: the ones of the tests' own program (FakeSubsonic), so that the same tests run on a real iPhone
/// far away; with SERVERS=navidrome, the two real Navidrome of prove/navidrome.sh, on a simulator only.
final class TrackhopUITests: XCTestCase {
    private var app: XCUIApplication!
    private static let real = ProcessInfo.processInfo.environment["SERVERS"] == "navidrome"
    private static let a = real ? "127.0.0.1:4533" : "127.0.0.1:14533"
    private static let b = real ? "127.0.0.1:4534" : "127.0.0.1:14534"
    /// Where nobody answers: the second server's first address, as a home server's is away from home.
    private static let nobody = "127.0.0.1:1"
    private static let fakes: [FakeSubsonic] = {
        if real { return [] }
        let made = [
            FakeSubsonic(port: 14533, songs: FakeSubsonic.few),
            FakeSubsonic(port: 14534, songs: Array(FakeSubsonic.few.prefix(6)) + FakeSubsonic.many),
        ]
        return made.filter { $0.start() }
    }()

    override func setUp() {
        continueAfterFailure = false
        XCTAssertEqual(Self.fakes.count, Self.real ? 0 : 2, "the tests' own servers did not start")
        app = XCUIApplication()
        XCUIDevice.shared.orientation = .portrait
    }

    override func tearDown() {
        // What was on the screen when it went wrong, in words too.
        if let run = testRun, run.failureCount > 0 {
            shot("failed-" + name.filter { $0.isLetter || $0.isNumber })
            print(app.debugDescription)
        }
    }

    func test1ServerAdded() {
        app.launch()
        XCTAssert(app.staticTexts["This is an alpha"].waitForExistence(timeout: 30))
        XCTAssertFalse(app.buttons["newSync"].exists)
        shot("01-first-start")

        tap("addServer")
        type(Self.a, in: "url", scheme: "http://")
        type("tester", in: "user")
        type("wrong", in: "password")
        shot("02-add-server")
        // The keyboard's own key: it covers the button.
        app.typeText("\n")
        XCTAssert(app.staticTexts["error"].waitForExistence(timeout: 20))
        shot("03-wrong-password")
        type("tester", in: "password", over: true)
        tap("saveServer")
        serverIsThere("subsonic")
        shot("04-server-added")
    }

    /// iOS's own file chooser, on the file the workflow has put in the app's folder ("Custom_Files", BrowserStack's name for it).
    /// On a simulator just made, the chooser stayed open however often the file was tapped (two runs of two, iOS 26.5); later,
    /// on the same simulator, the first tap was enough. There the app is opened again for another try, and the log says so.
    /// On a real iPhone the first try has to do.
    func test2FileImported() {
        #if targetEnvironment(simulator)
        let tries = 3
        #else
        let tries = 1
        #endif
        for n in 1...tries {
            // The last time after a look at Files, which sets up the same folders.
            if n == 3 { XCUIApplication(bundleIdentifier: "com.apple.DocumentsApp").launch(); sleep(5) }
            app.launch()
            if fileChosen() { break }
            print("CHOOSER: still open after the file was tapped, try \(n) of \(tries)")
            shot("05-files-stuck-\(n)")
            if n < tries { app.terminate() }
        }
        XCTAssert(element("list.songs").exists, "the chosen file did not arrive")
        XCTAssert(element("list.songs").label.contains("Songs: 12"))
        shot("06-file-imported")
    }

    private func fileChosen() -> Bool {
        tap("importFile")
        let file = app.cells.matching(text("songs")).firstMatch
        for step in 0..<8 {
            if file.waitForExistence(timeout: 4) { break }
            let next = ["Custom_Files", "Trackhop Alpha", "On My iPhone"].lazy.map { self.app.cells.matching(self.text($0)).firstMatch }.first { $0.exists }
            shot("05-files-\(step)")
            if let next { next.tap() } else if app.buttons["Browse"].firstMatch.exists { app.buttons["Browse"].firstMatch.tap() }
        }
        XCTAssert(file.exists, "the file is not in the chooser")
        shot("05-files")
        for _ in 0..<2 where file.exists && file.isHittable {
            file.tap()
            let open = app.buttons["Open"].firstMatch
            if open.waitForExistence(timeout: 2), open.isHittable { open.tap() }
            if element("list.songs").waitForExistence(timeout: 12) { return true }
        }
        return false
    }

    func test3ListToServer() {
        app.launch()
        tap("paste")
        type("Typed list", in: "pasteName")
        type("Radiohead - Karma Police\nDaft Punk - Digital Love\nNina Simone - Sinnerman\nThe Unfindables - A Song Nobody Has", in: "pasteText")
        shot("07-typed-list")
        tap("savePaste")
        XCTAssert(element("list.Typed list").waitForExistence(timeout: 20))

        tap("newSync")
        choose("from", "Typed list")
        type("Road trip", in: "newName")
        shot("08-new-sync")
        tap("create")
        tap("sync.Road trip")
        result("Done. Songs added: 3, not found: 1")
        shot("09-result")
        up(); up()
        XCTAssert(app.descendants(matching: .any).matching(text("A Song Nobody Has")).firstMatch.waitForExistence(timeout: 5))
        shot("10-not-found")

        // Closed and opened again: everything is still there, and a second run adds nothing.
        app.terminate()
        app.launch()
        XCTAssert(element("sync.Road trip").waitForExistence(timeout: 30))
        XCTAssert(element("list.Typed list").exists)
        XCTAssert(element("server.subsonic").exists)
        shot("11-opened-again")
        tap("sync.Road trip")
        result("Done. Songs added: 3, not found: 1")
        tap("syncNow")
        result("Done. Songs added: 0, not found: 1")
        shot("12-second-run")
    }

    func test4StopAndGoOn() {
        app.launch()
        tap("addServer")
        type(Self.nobody, in: "url", scheme: "http://")
        type(Self.b, in: "away", scheme: "http://")
        type("tester", in: "user")
        type("tester", in: "password")
        tap("saveServer")
        serverIsThere("subsonic@2")

        // To be stopped half way: our own server takes its time until then. A real one answers in a moment, so there the
        // list has to be long, and most of its songs are nowhere.
        Self.fakes.last?.wait = 3
        let songs = Self.real ? 2400 : 40
        let list = (1...songs).map { $0 % 8 == 0 ? "The Testers - Test Song Number \($0 / 8)" : "Nobody \($0) - Never Recorded \($0)" }.joined(separator: "\n")
        tap("paste")
        type("Long list", in: "pasteName")
        if Self.real {
            UIPasteboard.general.string = list
            let field = app.textViews["pasteText"]
            field.tap()
            field.press(forDuration: 1.2)
            let paste = app.menuItems["Paste"].firstMatch
            XCTAssert(paste.waitForExistence(timeout: 10))
            paste.tap()
            sleep(2)
        } else {
            type(list, in: "pasteText")
        }
        shot("13-long-list")
        tap("savePaste")
        XCTAssert(element("list.Long list").waitForExistence(timeout: 30))

        tap("newSync")
        choose("from", "Long list")
        choose("target", Self.nobody)
        type("Long", in: "newName")
        tap("create")
        tap("sync.Long")
        XCTAssert(app.staticTexts["count"].waitForExistence(timeout: 60))
        shot("14-running")
        tap("stop")
        result("Stopped by you", 60)
        shot("15-stopped")
        Self.fakes.last?.wait = 0
        tap("syncNow")
        result("Done. Songs added: \(songs / 8), not found: \(songs - songs / 8)", 600)
        shot("16-went-on")
    }

    func test5ServerToServer() {
        app.launch()
        tap("newSync")
        choose("source", Self.a)
        choose("from", "Road trip")
        choose("target", Self.nobody)
        type("From the other server", in: "newName")
        shot("17-server-to-server")
        tap("create")
        tap("sync.From the other server")
        // Two of the three: the second server has no Nina Simone.
        result("Done. Songs added: 2, not found: 1", 60)
        shot("18-server-to-server-result")
    }

    /// Every screen again, with the look the workflow has given the simulator: dark, or the largest text.
    func test6Looks() {
        guard let kind = ProcessInfo.processInfo.environment["LOOK"] else { return }
        app.launch()
        XCTAssert(element("alpha").waitForExistence(timeout: 30))
        shot("\(kind)-1-home")
        tap("alpha")
        sleep(1)
        shot("\(kind)-2-about")
        back()
        tap("addServer")
        XCTAssert(app.textFields["url"].waitForExistence(timeout: 10))
        shot("\(kind)-3-server")
        app.buttons["Cancel"].tap()
        tap("newSync")
        XCTAssert(element("from").waitForExistence(timeout: 10))
        shot("\(kind)-4-new-sync")
        // Opened again, to be back at the top of the first screen.
        app.terminate()
        app.launch()
        tap("sync.Road trip")
        XCTAssert(element("syncNow").waitForExistence(timeout: 10))
        shot("\(kind)-5-sync")
        up(); up()
        shot("\(kind)-6-sync-below")
        XCUIDevice.shared.orientation = .landscapeLeft
        sleep(2)
        shot("\(kind)-7-landscape")
    }

    /// Run by the workflow after it has emptied the Keychain, as for an app signed by another Apple ID.
    func test7PasswordLost() {
        guard ProcessInfo.processInfo.environment["LOST"] != nil else { return }
        app.launch()
        XCTAssert(element("sync.Road trip").waitForExistence(timeout: 30))
        shot("40-password-lost")
        tap("sync.Road trip")
        tap("signInAgain")
        type("tester", in: "password")
        shot("41-sign-in-again")
        app.typeText("\n")
        XCTAssert(element("syncNow").waitForExistence(timeout: 20))
        serverIsThere("subsonic", listed: false)
        tap("syncNow")
        result("Done. Songs added: 0, not found: 1")
        shot("42-signed-in-again")
    }

    /// A trial, not a check: what iOS lets a sync do once the app has left the screen. Its findings are the lines that
    /// start with "BG:", in the test's log. With its own server, list and sync, so that it can run alone on a phone that has
    /// nothing yet. It fails only when it could not be set up.
    func test8Background() {
        guard let server = Self.fakes.last else { return }
        app.launch()
        XCTAssert(element("alpha").waitForExistence(timeout: 30))
        tap("addServer")
        type(Self.b, in: "url", scheme: "http://")
        type("tester", in: "user")
        type("tester", in: "password")
        tap("saveServer")
        // The form closes once the server has answered; only then iOS asks about keeping the password, and takes its time
        // (run 51667128776: it came after five seconds and covered the screen).
        let form = element("saveServer")
        let closed = expectation(for: NSPredicate { _, _ in !form.exists }, evaluatedWith: nil)
        XCTAssert(XCTWaiter().wait(for: [closed], timeout: 40) == .completed, "the trial's server was not added")
        let later = app.buttons["Not Now"].firstMatch
        if later.waitForExistence(timeout: 12) { later.tap() }

        // Slow on purpose: about a search a second and a half reaches the server, as with a service that sets a pace,
        // for several minutes. None of these songs is there.
        server.wait = 6
        let list = (1...200).map { "Zq\($0) - Xv\($0)" }.joined(separator: "\n")
        tap("paste")
        type("Trial", in: "pasteName")
        type(list, in: "pasteText")
        tap("savePaste")
        XCTAssert(element("list.Trial").waitForExistence(timeout: 30))
        tap("newSync")
        choose("from", "Trial")
        choose("target", Self.b)
        type("Background trial", in: "newName")
        tap("create")
        tap("sync.Background trial")
        XCTAssert(app.staticTexts["count"].waitForExistence(timeout: 120), "the trial's sync did not start")
        sleep(10)
        let start = Date()
        say("in front for 10 s: \(server.searches.count) searches so far; \(UIDevice.current.model), iOS \(UIDevice.current.systemVersion)")

        // 1. The Home button, for three minutes.
        XCUIDevice.shared.press(.home)
        timeline(server, "home", from: Date(), seconds: 180)
        app.activate()
        _ = app.staticTexts["count"].waitForExistence(timeout: 20)
        say("back in front: " + onScreen())
        shot("50-after-home")

        // 2. The lock button, for two minutes: only where the tests can press it, and never a reason to fail.
        let lock = NSSelectorFromString("pressLockButton")
        if app.staticTexts["count"].exists, XCUIDevice.shared.responds(to: lock) {
            _ = XCUIDevice.shared.perform(lock)
            timeline(server, "locked", from: Date(), seconds: 120)
            XCUIDevice.shared.press(.home)
            sleep(2)
            XCUIDevice.shared.press(.home)
            sleep(2)
            app.activate()
            _ = app.staticTexts["count"].waitForExistence(timeout: 20)
            say("after the lock: " + onScreen())
            shot("51-after-lock")
        } else {
            say(app.staticTexts["count"].exists ? "lock: not tried, the tests cannot press the button here" : "lock: not tried, the sync was not running any more")
        }
        say("searches in all: \(server.searches.count), \(Int(Date().timeIntervalSince(start))) s after the first look")

        // What the app itself wrote down, read from its own screen.
        server.wait = 0
        if element("stop").exists, element("stop").isHittable { element("stop").tap() }
        back()
        tap("alpha")
        let lines = element("background.lines")
        for _ in 0..<12 where !lines.exists { up() }
        if lines.exists {
            for line in lines.label.split(separator: "\n") { say("app: " + String(line)) }
        } else {
            say("app: its lines are not on the screen")
        }
        shot("52-lines")
    }

    private func say(_ text: String) { print("BG: " + text) }

    /// The sync's screen in words: running with its count, or how it ended.
    private func onScreen() -> String {
        let count = app.staticTexts["count"], result = app.staticTexts["result"]
        if count.exists { return "still running, " + count.label }
        return result.exists ? "not running, result: " + result.label : "not running, no result on the screen"
    }

    /// How many searches reached the server in each ten seconds since the app left the screen.
    private func timeline(_ server: FakeSubsonic, _ name: String, from: Date, seconds: Int) {
        var line = [String]()
        for step in stride(from: 10, through: seconds, by: 10) {
            let wait = from.addingTimeInterval(Double(step)).timeIntervalSinceNow
            if wait > 0 { Thread.sleep(forTimeInterval: wait) }
            let all = server.searches
            let low = from.addingTimeInterval(Double(step - 10)), high = from.addingTimeInterval(Double(step))
            line.append(String(all.filter { $0 > low && $0 <= high }.count))
            // Something asked of the phone now and then, so that nobody takes the wait for a test that hangs.
            if step % 60 == 0 { _ = XCUIScreen.main.screenshot() }
        }
        let last = server.searches.last.map { Int($0.timeIntervalSince(from)) }
        let end = last.map { String($0) + " s" } ?? "never"
        say(name + ": searches each 10 s: " + line.joined(separator: " ") + "; the last one " + end + " after leaving")
    }

    // ------------------------------------------------------------------

    /// Scrolls, from a point no keyboard covers.
    private func up() {
        app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.5)).press(forDuration: 0.05, thenDragTo: app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.2)))
    }

    private func text(_ part: String) -> NSPredicate { NSPredicate(format: "label CONTAINS %@", part) }

    private func element(_ id: String) -> XCUIElement { app.descendants(matching: .any).matching(identifier: id).firstMatch }

    /// Taps it, after scrolling to it where it is further down.
    private func tap(_ id: String, file: StaticString = #filePath, line: UInt = #line) {
        let it = element(id)
        _ = it.waitForExistence(timeout: 10)
        for _ in 0..<8 where !(it.exists && it.isHittable) { up() }
        XCTAssert(it.exists && it.isHittable, "\(id) is not there to tap", file: file, line: line)
        it.tap()
    }

    private func type(_ what: String, in id: String, scheme: String = "", over: Bool = false) {
        let it = element(id)
        XCTAssert(it.waitForExistence(timeout: 10), "\(id) is not there")
        it.tap()
        // A password field empties itself at the first key when it is entered again; the keys to delete do no harm then.
        if over { it.typeText(String(repeating: XCUIKeyboardKey.delete.rawValue, count: 12)) }
        it.typeText(scheme + what)
    }

    private func choose(_ id: String, _ name: String) {
        tap(id)
        let it = app.buttons.matching(identifier: "choice." + name).firstMatch
        XCTAssert(it.waitForExistence(timeout: 20), "\(name) is not among the choices of \(id)")
        it.tap()
        XCTAssert(element(id).waitForExistence(timeout: 10))
    }

    private func result(_ expected: String, _ seconds: TimeInterval = 30, file: StaticString = #filePath, line: UInt = #line) {
        let it = app.staticTexts["result"]
        let done = expectation(for: NSPredicate { _, _ in it.exists && it.label == expected }, evaluatedWith: nil)
        let end = XCTWaiter().wait(for: [done], timeout: seconds)
        XCTAssert(end == .completed, "expected '\(expected)', on the screen: '\(it.exists ? it.label : "no result")'", file: file, line: line)
    }

    private func back() { app.navigationBars.buttons.element(boundBy: 0).tap() }

    /// The sign-in went through, and iOS's own question about keeping the password is out of the way.
    private func serverIsThere(_ id: String, listed: Bool = true) {
        if listed { XCTAssert(element("server." + id).waitForExistence(timeout: 30)) }
        let later = app.buttons["Not Now"].firstMatch
        if later.waitForExistence(timeout: 5) { later.tap() }
    }

    private func shot(_ name: String) {
        let picture = XCUIScreen.main.screenshot()
        let kept = XCTAttachment(screenshot: picture)
        kept.name = name
        kept.lifetime = .keepAlways
        add(kept)
        if let folder = ProcessInfo.processInfo.environment["SHOTS"] {
            try? picture.pngRepresentation.write(to: URL(fileURLWithPath: folder).appendingPathComponent(name + ".png"))
        }
    }
}
