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
        app.launchEnvironment["ENDS"] = "outside" // By these tests, at any moment: nothing to be told about.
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

    /// iOS 25 and before stop an app about half a minute after it leaves the screen: measured from the server's side, which hears
    /// the last question. The app must have paused by itself before, say so, and go on from there when it is opened again. From
    /// iOS 26 on the sync must simply go on. (On a simulator, which has no such time to give, always the first.)
    func test5HalfAMinuteOffTheScreen() {
        Self.server?.wait = 4
        defer { Self.server?.wait = 0 }
        noLookUps()
        paste("Long list", (1...120).map { "Nobody \($0) - Never Recorded \($0)" })
        send("Long list")
        press("Run now")
        if !goesOn {
            let asks = app.staticTexts.matching(NSPredicate(format: "label BEGINSWITH 'This will take about'")).firstMatch
            XCTAssert(asks.waitForExistence(timeout: 90), "no question about a long sync")
            shot("09-question")
            app.buttons.matching(NSPredicate(format: "label BEGINSWITH 'Keep the screen on'")).firstMatch.tap()
        }
        let strip = strip(of: 120)
        if goesOn { mayLeave() }
        shot("10-strip")
        let before = number(strip.label), left = Date()
        XCUIDevice.shared.press(.home)
        // The notification passes by after about half a minute: looked for while it does.
        let paused = board.descendants(matching: .any).matching(NSPredicate(format: "label CONTAINS 'iOS stopped Trackhop'")).firstMatch
        let told = paused.waitForExistence(timeout: goesOn ? 20 : 60)
        shot("11-off-the-screen")
        sleep(UInt32(max(1, 75 - Date().timeIntervalSince(left))))
        let last = Self.server?.lastSearch.timeIntervalSince(left) ?? -1
        print("PHONE: off the screen the app went on asking the server for \(Int(last)) seconds of 75")
        print("PHONE: a notification says it paused: \(told)")
        if !told, !goesOn {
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
        let back = moves(strip, "when it left \(before)")
        if goesOn { XCTAssertGreaterThan(last, 60, "it did not go on"); XCTAssertGreaterThan(back, before) } else { XCTAssertLessThan(last, 45, "it was not stopped") }
        shot("12-goes-on")
        // To its end, now that the server is quick again: the next tests find it finished.
        Self.server?.wait = 0
        toTheEnd(strip)
        shot("12-the-end")
    }

    /// iOS 26 and later: a sync of a few hundred songs on a slow service, off the screen for ten minutes, then behind the lock button,
    /// then stopped from iOS's own progress, and taken up again. On a simulator the app only behaves as if iOS had given it a minute.
    func test5LongerOffTheScreen() {
        #if targetEnvironment(simulator)
        app.terminate(); app.launchEnvironment["GOES_ON"] = "60"; start()
        let stay = 50
        #else
        // Not a skip, which "throws": BrowserStack would not find the test (prove/ipa.sh).
        guard goesOn else { return print("PHONE: iOS \(UIDevice.current.systemVersion) stops every app after half a minute: not tried for longer") }
        let stay = 600
        #endif
        guard let server = Self.server else { return }
        server.pace = 3
        defer { server.pace = 0 }
        noLookUps()
        let had = server.searches
        paste("Longer list", (1...700).map { "Xq \($0) - Zv \($0)" })
        send("Longer list")
        press("Run now")
        let strip = strip(of: 700)
        // The choice of the test before this one, where it was asked.
        if app.buttons["Screen stays on"].waitForExistence(timeout: 5) {
            // A slow machine loses a tap while the page under it is drawn again.
            let out = app.buttons.matching(NSPredicate(format: "label BEGINSWITH 'Go on outside Trackhop'")).firstMatch
            for _ in 0..<4 where !out.exists { app.buttons["Screen stays on"].firstMatch.tap(); _ = out.waitForExistence(timeout: 8) }
            shot("48-the-choice-again")
            out.tap()
        }
        mayLeave()
        shot("50-you-can-leave")
        app.buttons["You can leave"].firstMatch.tap()
        XCTAssert(app.buttons.matching(NSPredicate(format: "label BEGINSWITH 'Go on outside Trackhop'")).firstMatch.waitForExistence(timeout: 10))
        shot("51-the-choice")
        app.buttons.matching(NSPredicate(format: "label BEGINSWITH 'Go on outside Trackhop'")).firstMatch.tap()

        // Counted by the questions that reach the tests' server: not before the first one of this sync.
        let asked = Date()
        while server.searches == had, Date().timeIntervalSince(asked) < 120 { sleep(2) }
        XCTAssertGreaterThan(server.searches, had, "the sync asks the server nothing")

        // 1. The Home button.
        var before = number(strip.label), left = Date()
        XCUIDevice.shared.press(.home)
        sleep(8)
        shot("52-home")
        away("home", seconds: stay - 8)
        shot("53-home-at-the-end")
        XCTAssertGreaterThan(server.lastSearch.timeIntervalSince(left), Double(stay) - 40, "it did not go on")
        #if targetEnvironment(simulator)
        let told = board.descendants(matching: .any).matching(NSPredicate(format: "label CONTAINS 'Paused at song'")).firstMatch
        XCTAssert(told.waitForExistence(timeout: 40), "no notification of the pause")
        shot("54-paused")
        sleep(15)
        XCTAssertLessThan(server.lastSearch.timeIntervalSince(left), 80, "stopped, and still searching")
        #endif
        app.activate()
        XCTAssert(strip.waitForExistence(timeout: 30), "the sync is not there any more")
        XCTAssertGreaterThan(moves(strip, "Home: when it left \(before)"), before)
        shot("55-back")

        #if !targetEnvironment(simulator)
        // 2. The lock button, where the tests can press it: never a reason to fail.
        let lock = NSSelectorFromString("pressLockButton")
        if XCUIDevice.shared.responds(to: lock) {
            before = number(strip.label); left = Date()
            _ = XCUIDevice.shared.perform(lock)
            sleep(5)
            // On iOS 27.2 the button did nothing, and the app stayed on the screen (run 52769534639): that would measure nothing.
            let locked = app.state != .runningForeground
            print("PHONE: the lock button locked it: \(locked)")
            // After some minutes iOS asks on the lock screen whether to go on (iOS 26.6, run 52834040852): nobody answers here, and the log says what it did.
            if locked { away("locked", seconds: 780) }
            shot("56-locked")
            print("PHONE: locked, the last question came \(Int(server.lastSearch.timeIntervalSince(left))) s after the button")
            XCUIDevice.shared.press(.home); sleep(2); XCUIDevice.shared.press(.home); sleep(2)
            app.activate()
            _ = strip.waitForExistence(timeout: 30)
            _ = moves(strip, "lock: when it left \(before)")
        } else { print("PHONE: the tests cannot press the lock button here") }

        // 3. Stopped from iOS's own progress: a long press on it opens it, with its button.
        before = number(strip.label); left = Date()
        XCUIDevice.shared.press(.home)
        sleep(10)
        let stopped = stopFromOutside()
        print("PHONE: stopped from iOS's own progress: \(stopped)")
        if stopped {
            let told = board.descendants(matching: .any).matching(NSPredicate(format: "label CONTAINS 'Paused at song'")).firstMatch
            let said = told.waitForExistence(timeout: 15)
            shot("58-stopped")
            sleep(20)
            let quiet = server.lastSearch.timeIntervalSince(left)
            print("PHONE: after that it asked for \(Int(quiet)) s since it left; a notification says so: \(said)")
        }
        app.activate()
        XCTAssert(strip.waitForExistence(timeout: 30), "the sync is not there after the stop")
        XCTAssertGreaterThanOrEqual(moves(strip, "stopped: when it left \(before)"), before)
        shot("59-goes-on")
        #endif

        server.pace = 0
        toTheEnd(strip)
        answers()
        shot("60-log")
    }

    /// TRIAL: a new task every four minutes, off the screen.
    func test8Parts() { trial("parts", pace: 3, parts: "240", minutes: 18) }
    /// TRIAL: one task, at the pace of a real service (about 40 songs a minute).
    func test8Pace() { trial("pace", pace: 0.3, parts: nil, minutes: 18) }
    /// TRIAL: one task, slow, nobody answers.
    func test8NoAnswer() { trial("silence", pace: 3, parts: nil, minutes: 28) }
    private func trial(_ what: String, pace: Double, parts: String?, minutes: Int) {
        guard goesOn, let server = Self.server else { return print("PHONE: not here") }
        app.terminate(); app.launchEnvironment["PARTS"] = parts; start()
        server.pace = pace
        defer { server.pace = 0 }
        noLookUps()
        let had = server.searches
        paste("List \(what)", (1...900).map { "Xq\(what) \($0) - Zv \($0)" })
        send("List \(what)")
        press("Run now")
        _ = strip(of: 900)
        let out = app.buttons.matching(NSPredicate(format: "label BEGINSWITH 'Go on outside Trackhop'")).firstMatch
        if out.waitForExistence(timeout: 5) { out.tap() }
        let asked = Date()
        while server.searches == had, Date().timeIntervalSince(asked) < 120 { sleep(2) }
        let left = Date()
        let lock = NSSelectorFromString("pressLockButton")
        if XCUIDevice.shared.responds(to: lock) { _ = XCUIDevice.shared.perform(lock) }
        sleep(5)
        print("PHONE: \(what): locked \(app.state != .runningForeground)")
        if app.state == .runningForeground { XCUIDevice.shared.press(.home) }
        var all: [Int] = [], seen = false
        for minute in 1...minutes {
            let before = server.searches
            sleep(55)
            all.append(server.searches - before)
            let question = board.descendants(matching: .any).matching(NSPredicate(format: "label CONTAINS 'Do you want to continue'")).firstMatch.exists
            if question != seen { seen = question; print("PHONE: \(what): iOS's question is \(question ? "there" : "gone") at \(Int(Date().timeIntervalSince(left))) s"); shot("8-\(what)-\(minute)-\(question)") }
            else if minute % 6 == 0 { shot("8-\(what)-\(minute)") }
            if Date().timeIntervalSince(server.lastSearch) > 90 { break }
        }
        print("PHONE: \(what): searches in each minute \(all.map(String.init).joined(separator: " ")); the last \(Int(server.lastSearch.timeIntervalSince(left))) s after leaving")
        shot("8-\(what)-end")
        XCUIDevice.shared.press(.home); sleep(2); XCUIDevice.shared.press(.home); sleep(2)
        app.activate(); sleep(5)
        shot("8-\(what)-back")
        server.pace = 0
        toTheEnd(app.staticTexts.matching(NSPredicate(format: "label MATCHES '[0-9]+ of 900'")).firstMatch)
        answers()
        app.terminate(); app.launchEnvironment["PARTS"] = nil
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
    /// The log people can send: from its page, after a sudden end, and (a simulator only) when the engine cannot start.
    func test6ZTheLog() {
        place("Settings")
        link("Log", part: true)
        XCTAssert(words("Something wrong?").waitForExistence(timeout: 20))
        shot("61-log")
        link("Share the log")
        shareSheet("62-share")
        link("Report on GitHub")
        // GitHub's form is in Safari, or in GitHub's own app where there is one: nothing of it stays over Trackhop.
        XCTAssert(app.wait(for: .runningBackgroundSuspended, timeout: 5) || app.wait(for: .runningBackground, timeout: 25), "GitHub's form did not open")
        sleep(5)
        shot("63-github")
        app.activate()
        XCTAssert(words("Something wrong?").waitForExistence(timeout: 20))
        XCTAssert(words("Something wrong?").isHittable, "something stays over the log")
        shot("63-after-github")
        window()

        // Ended with the app on the screen, which nobody does by hand.
        sleep(3)
        app.terminate(); app.launchEnvironment["ENDS"] = nil; app.launch()
        let line = app.buttons["Trackhop closed unexpectedly: share the log?"]
        XCTAssert(line.waitForExistence(timeout: 60), "nothing about the sudden end")
        shot("64-sudden-end")
        line.tap()
        shareSheet("65-share-after")
        XCTAssertFalse(line.exists, "said again")
        // Left first, as a person does: nothing to say.
        XCUIDevice.shared.press(.home); sleep(5)
        // It opens where it was.
        app.terminate(); start()
        XCTAssertFalse(line.waitForExistence(timeout: 5), "an ordinary end is told as a sudden one")
        answers()

        #if targetEnvironment(simulator)
        // A day and a half before the profile ends; then five days before, when there is nothing to say yet.
        let ends = app.buttons.matching(NSPredicate(format: "label BEGINSWITH 'Trackhop stops opening on'")).firstMatch
        app.terminate(); app.launchEnvironment["ENDS"] = "outside"; app.launchEnvironment["EXPIRES"] = "36"; app.launch()
        XCTAssert(ends.waitForExistence(timeout: 60), "nothing about the renewal")
        shot("66-renew")
        app.buttons["Close"].firstMatch.tap()
        XCTAssertFalse(ends.waitForExistence(timeout: 3), "the line stays")
        app.terminate(); app.launchEnvironment["EXPIRES"] = "120"; start()
        XCTAssertFalse(ends.waitForExistence(timeout: 3), "said too early")
        app.launchEnvironment["EXPIRES"] = nil

        app.terminate(); app.launchEnvironment["BROKEN"] = "1"; app.launch()
        XCTAssert(app.staticTexts["Trackhop could not start"].waitForExistence(timeout: 60))
        XCTAssertFalse(app.staticTexts.matching(NSPredicate(format: "label CONTAINS 'opensesame' OR label CONTAINS 'nas.example.org'")).firstMatch.exists, "the screen says what the log hides")
        shot("67-could-not-start")
        app.buttons["Share the log"].firstMatch.tap()
        shareSheet("68-share-without-the-engine")
        #endif
    }
    /// Any other link opens in Safari's window over the app. On real iPhones the tests' tap on its button did nothing (run 52769534639): which way closes it?
    private func window() {
        place("Settings")
        link("Source code")
        let button = app.buttons.matching(NSPredicate(format: "label IN {'Done', 'Close'}")).firstMatch
        XCTAssert(button.waitForExistence(timeout: 30), "nothing opened over the app")
        sleep(5)
        shot("64-window")
        var way = "it stays"
        for (n, how) in ["a tap", "a tap", "a finger on its place", "a finger on its place", "a swipe from the edge"].enumerated() where way == "it stays" {
            if n < 2 { if button.exists { button.tap() } }
            else if n < 4 { app.coordinate(withNormalizedOffset: .zero).withOffset(CGVector(dx: button.frame.midX, dy: button.frame.midY)).press(forDuration: 0.15) }
            else { app.coordinate(withNormalizedOffset: CGVector(dx: 0, dy: 0.5)).press(forDuration: 0.1, thenDragTo: app.coordinate(withNormalizedOffset: CGVector(dx: 0.9, dy: 0.5))) }
            sleep(4)
            if web.links["Settings"].firstMatch.isHittable { way = "\(how), at the try \(n + 1)" }
        }
        print("PHONE: closing Safari's window: \(way)")
        shot("64-after-the-window")
        #if targetEnvironment(simulator)
        XCTAssertNotEqual(way, "it stays", "Safari's window stays")
        #endif
    }
    /// iOS's share sheet with the file, closed again.
    private func shareSheet(_ picture: String) {
        let sheet = app.otherElements["ActivityListView"].firstMatch
        XCTAssert(sheet.waitForExistence(timeout: 30), "no share sheet")
        let named = app.descendants(matching: .any).matching(NSPredicate(format: "label CONTAINS 'trackhop-log-'")).firstMatch
        print("PHONE: \(picture): the sheet names the file: \(named.waitForExistence(timeout: 10))")
        shot(picture)
        let close = app.buttons["Close"].firstMatch
        if close.exists, close.isHittable { close.tap() } else { app.swipeDown(velocity: .fast) }
        let until = Date().addingTimeInterval(10)
        while sheet.exists, Date() < until { sleep(1) }
        XCTAssertFalse(sheet.exists, "the share sheet stays")
    }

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

    /// iOS 26 and later let a sync go on after the app has left the screen; a simulator has no such time to give.
    private var goesOn: Bool {
        #if targetEnvironment(simulator)
        return false
        #else
        return ProcessInfo.processInfo.operatingSystemVersion.majorVersion >= 26
        #endif
    }
    /// iOS gave the sync its time. If not, why, in the app's own words.
    private func mayLeave() {
        if app.buttons["You can leave"].waitForExistence(timeout: 20) { return }
        shot("49-no-time")
        for b in ["Stop when I leave", "I'll stop when I leave"] { let b = app.buttons.matching(NSPredicate(format: "label BEGINSWITH %@", b)).firstMatch; if b.exists { b.tap(); break } }
        answers()
        XCTFail("iOS did not let the sync go on off the screen")
    }
    /// What iOS answered, as the app wrote it down.
    private func answers() {
        place("Settings")
        link("Log", part: true)
        XCTAssert(words("Something wrong?").waitForExistence(timeout: 20))
        for line in web.staticTexts.matching(NSPredicate(format: "label CONTAINS '[iPhone]'")).allElementsBoundByIndex.prefix(3) {
            for part in line.label.split(separator: "\n").filter({ $0.contains("[iPhone]") }).prefix(25) { print("PHONE: log: \(part.prefix(300))") }
        }
    }
    /// "12 of 400", under the pages, once the sync counts songs; iOS's question about notifications comes with it.
    private func strip(of songs: Int) -> XCUIElement {
        let strip = app.staticTexts.matching(NSPredicate(format: "label MATCHES '[0-9]+ of \(songs)'")).firstMatch
        XCTAssert(strip.waitForExistence(timeout: 90), "nothing says how far the sync is")
        let allow = board.alerts.buttons["Allow"]
        if allow.waitForExistence(timeout: 10) { allow.tap() }
        return strip
    }
    /// How many questions reach the server in each minute the app is off the screen.
    private func away(_ what: String, seconds: Int) {
        var all: [Int] = [], rest = seconds
        while rest > 0 {
            let had = Self.server?.searches ?? 0
            sleep(UInt32(min(60, rest))); rest -= 60
            all.append((Self.server?.searches ?? 0) - had)
        }
        print("PHONE: \(what), \(seconds) s: searches in each minute \(all.map(String.init).joined(separator: " "))")
    }
    /// The number under the pages goes up again: eight songs at a time on a slow server, so half a minute and more between two. Answers the first one seen.
    private func moves(_ strip: XCUIElement, _ what: String) -> Int {
        let back = number(strip.label), again = Date()
        while number(strip.label) <= back, Date().timeIntervalSince(again) < 90 { sleep(2) }
        let now = number(strip.label)
        print("PHONE: songs looked for: \(what), when it came back \(back), \(now) after \(Int(Date().timeIntervalSince(again))) seconds")
        XCTAssertGreaterThan(now, back, "it does not go on by itself")
        return back
    }
    private func toTheEnd(_ strip: XCUIElement) {
        let end = Date()
        while strip.exists, Date().timeIntervalSince(end) < 150 { sleep(3) }
        print("PHONE: \(strip.exists ? "not at its end" : "at its end") after \(Int(Date().timeIntervalSince(end))) seconds more")
    }
    /// iOS's progress is in the island at the head of the screen, or in the list of notifications: whichever has a button that stops it.
    private func stopFromOutside() -> Bool {
        let button = board.buttons.matching(NSPredicate(format: "label IN {'Stop', 'Cancel', 'Close', 'Stop Task', 'Cancel Task', 'End'} OR identifier CONTAINS[c] 'cancel' OR identifier CONTAINS[c] 'stop'")).firstMatch
        for way in 0..<2 {
            let head = board.coordinate(withNormalizedOffset: CGVector(dx: way == 0 ? 0.5 : 0.3, dy: way == 0 ? 0.03 : 0.005))
            if way == 0 { head.press(forDuration: 1.5) } else { head.press(forDuration: 0.1, thenDragTo: board.coordinate(withNormalizedOffset: CGVector(dx: 0.3, dy: 0.8))) }
            sleep(2)
            shot("57-ios-progress-\(way)")
            if button.exists { print("PHONE: its button is \(button.label) \(button.identifier)"); button.tap(); sleep(2)
                // iOS may ask again.
                let sure = board.alerts.buttons.matching(NSPredicate(format: "label IN {'Stop', 'Cancel Task', 'End', 'Yes'}")).firstMatch
                if sure.exists { shot("57-sure"); sure.tap() }
                return true
            }
            // Opened, the island has its round button at the right, whatever its name (seen on iPhone 17 and 18 Pro, run 52740356680).
            if way == 0 {
                print("BOARD: " + board.buttons.allElementsBoundByIndex.prefix(60).map { "\($0.label)|\($0.identifier)" }.joined(separator: "; "))
                let had = Self.server?.searches ?? 0
                board.coordinate(withNormalizedOffset: CGVector(dx: 0.87, dy: 0.067)).tap()
                sleep(3); shot("57-after-the-tap"); sleep(32)
                let since = Date().timeIntervalSince(Self.server?.lastSearch ?? Date())
                print("PHONE: tapped the island's button by its place: \((Self.server?.searches ?? 0) - had) searches after it, the last \(Int(since)) s ago")
                if since > 15 { return true }
                continue
            }
            print("BOARD \(way): " + board.buttons.allElementsBoundByIndex.prefix(60).map { "\($0.label)|\($0.identifier)" }.joined(separator: "; "))
        }
        XCUIDevice.shared.press(.home)
        return false
    }

    /// The songs of these tests are made up: no public catalogue is asked for them, and the sync asks the tests' server from its first song.
    private func noLookUps() {
        place("Settings")
        let box = web.descendants(matching: .any).matching(NSPredicate(format: "label CONTAINS 'look up missing ISRC' AND (elementType == %d OR elementType == %d)", XCUIElement.ElementType.switch.rawValue, XCUIElement.ElementType.checkBox.rawValue)).firstMatch
        guard box.waitForExistence(timeout: 20) else { return print("PHONE: the choice about look-ups is not where it was") }
        print("PHONE: look-ups in public catalogues: \(box.value ?? "?")")
        guard "\(box.value ?? "")" != "0" else { return }
        tap(box, "the look-ups")
        // Its button may be under the bar, where a real iPhone cannot say whether it can be touched.
        app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.6)).press(forDuration: 0.05, thenDragTo: app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.35)))
        sleep(1)
        save(under: box)
    }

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
