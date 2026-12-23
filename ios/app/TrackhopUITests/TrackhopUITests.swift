import XCTest

/// The app used as a person would, on the simulator, against the two Navidrome of prove/navidrome.sh, with a picture at
/// each step in the folder TEST_RUNNER_SHOTS says. The tests go in the order of their names and build on each other.
final class TrackhopUITests: XCTestCase {
    private var app: XCUIApplication!

    override func setUp() {
        continueAfterFailure = false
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
        type("127.0.0.1:4533", in: "url", scheme: "http://")
        type("tester", in: "user")
        type("wrong", in: "password")
        shot("02-add-server")
        // The keyboard's own key: it covers the button.
        app.typeText("\n")
        XCTAssert(app.staticTexts["error"].waitForExistence(timeout: 20))
        shot("03-wrong-password")
        type("tester", in: "password", over: true)
        tap("saveServer")
        XCTAssert(app.buttons["newSync"].waitForExistence(timeout: 20))
        shot("04-server-added")
    }

    func test2ListToServer() {
        app.launch()
        importFile("songs")
        XCTAssert(element("list.songs").waitForExistence(timeout: 20))
        shot("06-file-imported")

        tap("newSync")
        choose("from", "songs")
        type("Road trip", in: "newName")
        shot("07-new-sync")
        tap("create")
        tap("sync.Road trip")
        result("Done. Songs added: 10, not found: 2")
        shot("08-result")
        up(); up()
        XCTAssert(app.staticTexts.containing(text("A Song Nobody Has")).firstMatch.waitForExistence(timeout: 5))
        shot("09-not-found")

        // Closed and opened again: everything is still there, and a second run adds nothing.
        app.terminate()
        app.launch()
        XCTAssert(element("sync.Road trip").waitForExistence(timeout: 30))
        XCTAssert(element("list.songs").exists)
        XCTAssert(element("server.subsonic").exists)
        shot("10-opened-again")
        tap("sync.Road trip")
        result("Done. Songs added: 10, not found: 2")
        tap("syncNow")
        result("Done. Songs added: 0, not found: 2")
        shot("11-second-run")
    }

    func test3StopAndGoOn() {
        app.launch()
        tap("addServer")
        // Nobody answers at the first address, as when away from home.
        type("127.0.0.1:1", in: "url", scheme: "http://")
        type("127.0.0.1:4534", in: "away", scheme: "http://")
        type("tester", in: "user")
        type("tester", in: "password")
        tap("saveServer")
        XCTAssert(element("server.subsonic@2").waitForExistence(timeout: 30))

        // Many songs the server does not have among those it has: long enough to be stopped on the way.
        UIPasteboard.general.string = (1...2400).map { $0 % 8 == 0 ? "The Testers - Test Song Number \($0 / 8)" : "Nobody \($0) - Never Recorded \($0)" }.joined(separator: "\n")
        tap("paste")
        type("Long list", in: "pasteName")
        let field = app.textViews["pasteText"]
        field.tap()
        field.press(forDuration: 1.2)
        let paste = app.menuItems["Paste"].firstMatch
        XCTAssert(paste.waitForExistence(timeout: 10))
        paste.tap()
        sleep(2)
        shot("12-pasted")
        tap("savePaste")
        XCTAssert(element("list.Long list").waitForExistence(timeout: 30))

        tap("newSync")
        choose("from", "Long list")
        choose("target", "127.0.0.1:1")
        type("Long", in: "newName")
        tap("create")
        tap("sync.Long")
        XCTAssert(app.staticTexts["count"].waitForExistence(timeout: 60))
        shot("13-running")
        tap("stop")
        result("Stopped by you", 60)
        shot("14-stopped")
        tap("syncNow")
        result("Done. Songs added: 300, not found: 2100", 600)
        shot("15-went-on")
    }

    func test4ServerToServer() {
        app.launch()
        tap("newSync")
        choose("source", "127.0.0.1:4533")
        choose("from", "Road trip")
        choose("target", "127.0.0.1:1")
        type("From the other server", in: "newName")
        shot("16-server-to-server")
        tap("create")
        tap("sync.From the other server")
        result("Done. Songs added: 6, not found: 4", 60)
        shot("17-server-to-server-result")
    }

    /// Every screen again, with the look the workflow has given the simulator: dark, or the largest text.
    func test5Looks() {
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
        app.buttons["Cancel"].tap()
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
    func test6PasswordLost() {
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
        tap("syncNow")
        result("Done. Songs added: 0, not found: 2")
        shot("42-signed-in-again")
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
        let it = app.buttons.matching(NSPredicate(format: "identifier BEGINSWITH %@", "choice." + name)).firstMatch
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

    /// iOS's own file chooser, on the file put by the workflow in "On My iPhone".
    private func importFile(_ name: String) {
        tap("importFile")
        let file = app.cells.matching(text(name)).firstMatch
        if !file.waitForExistence(timeout: 10) {
            shot("05a-files")
            let browse = app.buttons["Browse"].firstMatch
            if browse.exists { browse.tap() }
            let phone = app.descendants(matching: .any).matching(text("On My iPhone")).firstMatch
            if phone.waitForExistence(timeout: 5) { phone.tap() }
        }
        XCTAssert(file.waitForExistence(timeout: 10), "the file is not in the chooser")
        shot("05-files")
        file.tap()
        let open = app.buttons["Open"].firstMatch
        if open.waitForExistence(timeout: 2), open.isHittable { open.tap() }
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
