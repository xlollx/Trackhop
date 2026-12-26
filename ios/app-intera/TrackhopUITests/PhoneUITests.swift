import LocalAuthentication
import XCTest

/// The whole app on a real iPhone (BrowserStack, .github/workflows/browserstack.yml), and on a simulator before each release
/// (prove/telefono.sh). No real service and no made-up one either on the phone's side: the app is the one people get, and the
/// music server is a Subsonic server inside the tests' own program (FakeSubsonic), signed in to by its address, as at home.
/// The tests go in the order of their names and build on each other. Lines with "PHONE:" say what only a real phone can tell.
final class PhoneUITests: XCTestCase {
    private var app: XCUIApplication!
    private var web: XCUIElement { app.webViews.firstMatch }
    private let board = XCUIApplication(bundleIdentifier: "com.apple.springboard")
    private static let server: FakeSubsonic? = { let s = FakeSubsonic(port: 14533, songs: FakeSubsonic.few); return s.start() ? s : nil }()

    override func setUp() {
        continueAfterFailure = false
        XCTAssertNotNil(Self.server, "the tests' own server did not start")
        app = XCUIApplication()
        app.launchArguments = ["-AppleLanguages", "(en)", "-AppleLocale", "en_US"]
        #if targetEnvironment(simulator)
        app.launchEnvironment["GIVEN"] = "30" // A simulator stops nobody: the seconds iOS gives are the app's to count.
        #endif
        XCUIDevice.shared.orientation = .portrait
        start()
    }

    override func tearDown() {
        if let run = testRun, run.failureCount > 0 {
            shot("failed-" + name.filter { $0.isLetter || $0.isNumber })
            print(app.debugDescription)
        }
    }

    func test1StartsAndShowsTheSyncs() {
        let c = LAContext()
        var why: NSError?
        let code = c.canEvaluatePolicy(.deviceOwnerAuthentication, error: &why)
        let face = c.canEvaluatePolicy(.deviceOwnerAuthenticationWithBiometrics, error: &why)
        print("PHONE: iOS \(UIDevice.current.systemVersion), a code is set: \(code), Face ID or Touch ID ready: \(face)\(why.map { " (\($0.code))" } ?? "")")
        XCTAssert(words("Syncs").waitForExistence(timeout: 20))
        XCTAssert(words("No syncs yet").waitForExistence(timeout: 20))
        shot("01-syncs")
    }

    func test2SignsInToAServer() {
        place("Services")
        link("Add connector")
        let find = web.searchFields.firstMatch
        XCTAssert(find.waitForExistence(timeout: 20))
        find.tap(); find.typeText("navidrome\n")
        link("Subsonic / Navidrome", part: true)
        press("Add")
        type("http://127.0.0.1:14533", field: 0)
        type("tester", field: 2)
        type("wrong", field: 0, secret: true)
        press("Check and save")
        XCTAssert(words("Wrong username or password").waitForExistence(timeout: 30), "a wrong password is not said")
        shot("02-wrong-password")
        // The address and the name are still there, the password is not.
        type("tester", field: 0, secret: true)
        press("Check and save")
        XCTAssert(words("Connected").waitForExistence(timeout: 30), "not signed in")
        XCTAssert(words("tester").exists)
        shot("03-signed-in")
    }

    /// Closed and opened again: the password is read back from the phone's Keychain. When the Keychain cannot be used the app
    /// keeps the sign-ins in its own folder and its log says so: on a phone it must not.
    func test3TheKeychainKeepsTheSignIn() {
        place("Services")
        link("Subsonic / Navidrome", part: true)
        press("Test the connection")
        XCTAssert(words("Signed in").waitForExistence(timeout: 30), "the password is lost")
        shot("04-still-signed-in")
        place("Settings")
        link("Log", part: true)
        XCTAssert(words("Something wrong?").waitForExistence(timeout: 20))
        let folder = words("Keychain cannot be used").exists
        print("PHONE: the sign-ins are in \(folder ? "the app's own folder: the Keychain cannot be used" : "the Keychain")")
        XCTAssertFalse(folder)
        shot("05-log")
    }

    func test4AListGoesToTheServer() {
        paste("Typed list", ["Radiohead - Karma Police", "Daft Punk - Digital Love", "Nina Simone - Sinnerman", "The Unfindables - A Song Nobody Has"])
        shot("06-list")
        send("Typed list")
        shot("07-new-sync")
        press("Run now")
        // The sync's own page, which reads itself again until the end.
        XCTAssert(words("+3").waitForExistence(timeout: 90), "the three songs did not arrive")
        XCTAssert(words("1 not found").exists)
        shot("08-synced")
    }

    /// iOS stops an app about half a minute after it leaves the screen: measured from the server's side, which hears the last
    /// question. The app must have paused by itself before, say so, and go on from there when it is opened again.
    func test5HalfAMinuteOffTheScreen() {
        Self.server?.wait = 4
        defer { Self.server?.wait = 0 }
        paste("Long list", (1...120).map { "Nobody \($0) - Never Recorded \($0)" })
        send("Long list")
        press("Run now")
        let asks = app.staticTexts.matching(NSPredicate(format: "label BEGINSWITH 'This will take about'")).firstMatch
        XCTAssert(asks.waitForExistence(timeout: 90), "no question about a long sync")
        shot("09-question")
        app.buttons.matching(NSPredicate(format: "label BEGINSWITH 'Keep the screen on'")).firstMatch.tap()
        let allow = board.alerts.buttons["Allow"]
        if allow.waitForExistence(timeout: 10) { allow.tap() }
        let strip = app.staticTexts.matching(NSPredicate(format: "label MATCHES '[0-9]+ of 120'")).firstMatch
        XCTAssert(strip.waitForExistence(timeout: 30))
        shot("10-strip")
        let before = number(strip.label), left = Date()
        XCUIDevice.shared.press(.home)
        // The notification passes by after about half a minute: looked for while it does.
        let paused = board.descendants(matching: .any).matching(NSPredicate(format: "label CONTAINS 'iOS stopped Trackhop'")).firstMatch
        let told = paused.waitForExistence(timeout: 60)
        shot("11-off-the-screen")
        sleep(UInt32(max(1, 75 - Date().timeIntervalSince(left))))
        let last = Self.server?.lastSearch.timeIntervalSince(left) ?? -1
        print("PHONE: off the screen the app went on asking the server for \(Int(last)) seconds")
        print("PHONE: a notification says it paused: \(told)")
        if !told {
            // A phone that keeps its banners quiet has it in the list all the same: pulled down from the top.
            board.coordinate(withNormalizedOffset: CGVector(dx: 0.3, dy: 0.005)).press(forDuration: 0.1, thenDragTo: board.coordinate(withNormalizedOffset: CGVector(dx: 0.3, dy: 0.8)))
            print("PHONE: it is in the list of notifications: \(paused.waitForExistence(timeout: 8))")
            shot("11-the-list")
            // On iOS 15 the list stays over the app that is opened, which then waits behind it.
            XCUIDevice.shared.press(.home)
            sleep(2)
        }
        app.activate()
        XCTAssert(strip.waitForExistence(timeout: 30), "the sync is not there any more")
        let back = number(strip.label)
        // Eight songs at a time, each on a server that takes four seconds: half a minute and more between two numbers.
        let again = Date()
        while number(strip.label) <= back, Date().timeIntervalSince(again) < 90 { sleep(2) }
        print("PHONE: songs looked for: \(before) when it left, \(back) when it came back, \(number(strip.label)) after \(Int(Date().timeIntervalSince(again))) seconds")
        XCTAssertGreaterThan(number(strip.label), back, "it does not go on by itself")
        XCTAssertLessThan(last, 45, "it was not stopped")
        shot("12-goes-on")
        // To its end, now that the server is quick again: the next tests find it finished.
        Self.server?.wait = 0
        let end = Date()
        while strip.exists, Date().timeIntervalSince(end) < 150 { sleep(3) }
        print("PHONE: \(strip.exists ? "not at its end" : "at its end") after \(Int(Date().timeIntervalSince(end))) seconds more")
        shot("12-the-end")
    }

    /// The five places of the bar and a form, in the light theme and in the dark one: for who looks at them, beside Android's.
    func test6TheFiveScreensLightAndDark() {
        for (theme, name) in [("Light", "20-light"), ("Dark", "30-dark")] {
            place("Settings")
            tap(words(theme, whole: true), theme)
            // The page's new colours are the answer.
            save(under: words(theme, whole: true), says: nil)
            for (n, at) in ["Syncs", "Services", "Discover", "Tools", "Settings"].enumerated() {
                place(at)
                sleep(2)
                shot("\(name)-\(n + 1)-\(at)")
            }
            place("Tools")
            app.swipeUp(); app.swipeUp()
            sleep(1)
            shot("\(name)-6-scrolled")
            // A sync's page: its buttons stay at the foot, and the keyboard comes over them.
            place("Syncs")
            link("Typed list", part: true)
            let field = web.textFields.matching(NSPredicate(format: "value == 'Typed list' OR label == 'Name'")).firstMatch
            tap(field, "the sync's name")
            sleep(1)
            shot("\(name)-7-keyboard")
            closeKeyboard()
            shot("\(name)-8-form")
        }
    }

    /// "Lock the app". Last: on a phone with a code nobody here can open it again.
    func test7TheLock() {
        place("Settings")
        let box = words("Require unlock to open")
        tap(box, "the lock's box")
        save(under: box)
        app.terminate()
        app.launch()
        let code = LAContext().canEvaluatePolicy(.deviceOwnerAuthentication, error: nil)
        let closed = app.buttons["Unlock Trackhop"].waitForExistence(timeout: 20)
        shot("13-locked")
        print("PHONE: a code is set: \(code), the app stays closed: \(closed)")
        #if !targetEnvironment(simulator)
        // A simulator says that there is a code, and lets everybody in.
        XCTAssertEqual(closed, code, "closed only where there is a code to open it with")
        #endif
    }

    // ------------------------------------------------------------------

    /// A list typed in Tools › File playlists.
    private func paste(_ name: String, _ songs: [String]) {
        place("Tools")
        link("File playlists", part: true)
        // iOS 15 calls a field by its example, not by its label.
        let title = web.textFields.matching(NSPredicate(format: "label == 'Name' OR placeholderValue == 'From the radio'")).firstMatch
        tap(title, "the list's name"); write(name, in: title); closeKeyboard()
        let text = web.textViews.matching(NSPredicate(format: "label BEGINSWITH 'One song per line' OR placeholderValue BEGINSWITH 'Moderat'")).firstMatch
        tap(text, "the songs"); write(songs.joined(separator: "\n"), in: text); closeKeyboard()
        press("Save as a File playlist")
        XCTAssert(words("Saved \(name)").waitForExistence(timeout: 30), "the list was not saved")
    }

    /// The list just saved to a new playlist of the server.
    private func send(_ name: String) {
        // Its own row's: the page of a list says "Send to a service" once for each.
        // iOS 27 reads the name and the count beside it as one text.
        let row = web.staticTexts.matching(NSPredicate(format: "label BEGINSWITH %@", name)).firstMatch
        XCTAssert(row.waitForExistence(timeout: 20))
        let sends = web.links.matching(NSPredicate(format: "label == 'Send to a service'")).allElementsBoundByIndex
        let own = sends.first { $0.frame.minY >= row.frame.minY } ?? sends.first
        XCTAssertNotNil(own)
        tap(own!, "Send to a service")
        press("Next")
        press("Create")
        XCTAssert(words("Sync created").waitForExistence(timeout: 30), "no sync was made")
    }

    private func number(_ words: String) -> Int { Int(words.components(separatedBy: " of ")[0].filter(\.isNumber)) ?? -1 }

    private func start() {
        app.launch()
        // It opens where it was: a page behind one of the five places may have no bar, only the way back.
        let there = web.links.matching(NSPredicate(format: "label IN {'Settings', '‹ Back', 'Back'}")).firstMatch
        XCTAssert(there.waitForExistence(timeout: 60), "the pages did not open")
        sleep(2)
    }
    private func words(_ part: String, whole: Bool = false) -> XCUIElement { web.staticTexts.matching(NSPredicate(format: whole ? "label == %@" : "label CONTAINS %@", part)).firstMatch }
    /// One of the five places of the bar at the bottom; a page without the bar is left by its arrow, as a person would.
    private func place(_ name: String) {
        for _ in 0..<5 where !web.links[name].firstMatch.waitForExistence(timeout: 3) {
            let back = web.links.matching(NSPredicate(format: "label IN {'‹ Back', 'Back'}")).firstMatch
            if back.exists { middle(back) }
        }
        let there = web.links[name].firstMatch
        XCTAssert(there.exists, "no \(name) in the bar")
        // It floats over the page: always in reach, whatever iOS says of what is under it. Each place has its name as its title.
        for _ in 0..<3 {
            // iOS 15 says that an icon is where its hidden name would be written: the icon's middle is where the name begins.
            if ProcessInfo.processInfo.operatingSystemVersion.majorVersion < 16 { there.coordinate(withNormalizedOffset: CGVector(dx: 0.05, dy: 0.5)).tap(); sleep(1) } else { middle(there) }
            if web.otherElements[name].firstMatch.waitForExistence(timeout: 8) { return }
        }
        XCTFail("the bar did not lead to \(name)")
    }
    private func middle(_ e: XCUIElement) { e.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.5)).tap(); sleep(1) }
    /// Every form of the settings has its own "Save": the first one under [e] is its.
    private func save(under e: XCUIElement, says: String? = "Saved.") {
        let save = web.buttons.matching(identifier: "Save").allElementsBoundByIndex.filter { $0.frame.minY > e.frame.minY }.min { $0.frame.minY < $1.frame.minY }
        XCTAssertNotNil(save, "no button under it")
        tap(save!, "Save")
        if let says { XCTAssert(words(says).waitForExistence(timeout: 20)) } else { sleep(3) }
    }
    private func link(_ name: String, part: Bool = false) { tap(web.links.matching(NSPredicate(format: part ? "label CONTAINS %@" : "label == %@", name)).firstMatch, name) }
    private func press(_ name: String) {
        tap(web.buttons[name].firstMatch, name)
        // iOS's own question about keeping a password.
        for b in [app.buttons["Not Now"].firstMatch, board.buttons["Not Now"].firstMatch] where b.exists { b.tap() }
    }
    private func type(_ what: String, field n: Int, secret: Bool = false) {
        let it = (secret ? web.secureTextFields : web.textFields).element(boundBy: n)
        tap(it, "the field \(n)")
        write(what, in: it)
        closeKeyboard()
    }
    /// The first keyboard of a slow machine can take twenty seconds to come: what is typed before goes nowhere.
    private func write(_ what: String, in e: XCUIElement) {
        for _ in 0..<3 {
            _ = app.keyboards.firstMatch.waitForExistence(timeout: 30)
            e.typeText(what)
            sleep(1)
            let there = e.value as? String ?? ""
            if !there.isEmpty && there != e.placeholderValue { return }
            e.tap()
        }
        XCTFail("nothing can be typed")
    }
    /// On a real phone it stays, over the next field and the button; and while a cursor blinks in a page, iOS 18 makes each step wait a minute.
    private func closeKeyboard() {
        let done = app.toolbars.buttons["Done"].firstMatch
        if done.waitForExistence(timeout: 3) { done.tap(); sleep(1) }
    }
    private func tap(_ e: XCUIElement, _ name: String) {
        XCTAssert(e.waitForExistence(timeout: 20), "no \(name) on the page")
        // A page that reads itself again has its links for a moment without a place.
        for _ in 0..<5 where e.exists && e.frame.isEmpty { sleep(1) }
        for _ in 0..<12 where !e.isHittable { app.swipeUp() }
        // Under the bar or the buttons at the foot, which float over the page: brought up from there, if the page has more to show.
        if e.frame.midY > app.frame.height * 0.78 {
            app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.6)).press(forDuration: 0.05, thenDragTo: app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.35)))
            sleep(1)
        }
        e.tap()
        sleep(1)
    }
    private func shot(_ name: String) {
        let picture = XCUIScreen.main.screenshot().pngRepresentation
        let kept = XCTAttachment(data: picture, uniformTypeIdentifier: "public.png")
        kept.name = name; kept.lifetime = .keepAlways
        add(kept)
        // A picture comes back from BrowserStack without its name: known again by its size (browserstack.py).
        print("SHOT: \(name) \(picture.count)")
        guard let folder = ProcessInfo.processInfo.environment["SHOTS"] else { return }
        try? picture.write(to: URL(fileURLWithPath: folder).appendingPathComponent(name + ".png"))
    }
}
