import XCTest

// The system's own notifications, by which the simulator is told that a face is known and has been seen.
@_silgen_name("notify_register_check") private func notifyCheck(_ name: UnsafePointer<CChar>, _ token: UnsafeMutablePointer<Int32>) -> UInt32
@_silgen_name("notify_set_state") private func notifyState(_ token: Int32, _ state: UInt64) -> UInt32
@_silgen_name("notify_post") private func notifyPost(_ name: UnsafePointer<CChar>) -> UInt32

/// The whole app used as a person would, with a picture at each step, against the made-up TIDAL of prove/tidal-finto.py
/// (PRETEND: its address). The tests go in the order of their names and build on each other.
final class WholeUITests: XCTestCase {
    private var app: XCUIApplication!
    private let environment = ProcessInfo.processInfo.environment
    private var web: XCUIElement { app.webViews.firstMatch }

    override func setUp() {
        continueAfterFailure = false
        app = XCUIApplication()
        app.launchEnvironment["PRETEND"] = environment["PRETEND"] ?? "http://127.0.0.1:18080"
        app.launchEnvironment["DARK_AFTER"] = "15"
        app.launchEnvironment["ENDS"] = "outside"
        app.launchEnvironment["GIVEN"] = "30"
        XCUIDevice.shared.orientation = .portrait
        open(language: "en")
    }

    override func tearDown() {
        if let run = testRun, run.failureCount > 0 {
            shot("failed-" + name.filter { $0.isLetter || $0.isNumber })
            print(app.debugDescription)
        }
    }

    /// The service's own page in the system's window, and back in the app with the account's name.
    func test1SignInToTidal() {
        shot("01-home")
        place("Services")
        link("Add connector")
        shot("02-services")
        link("TIDAL", part: true)
        shot("03-tidal")
        // The very first tap on a page can get lost, here too (run 52915886206).
        if !web.buttons["Add"].firstMatch.waitForExistence(timeout: 8) { link("TIDAL", part: true) }
        press("Add")
        press("Connect")
        // iOS asks first whether the app may use the service's page to sign in.
        let asks = XCUIApplication(bundleIdentifier: "com.apple.springboard").alerts.buttons["Continue"]
        // The very first tap on a phone just switched on can get lost.
        if !asks.waitForExistence(timeout: 20) { shot("04-again"); press("Connect") }
        XCTAssert(asks.waitForExistence(timeout: 20), "iOS did not ask for the sign-in")
        shot("04-ios-asks")
        asks.tap()
        let allow = app.webViews.links["Allow"].firstMatch
        // This one too, on a slow machine (run 52731599147).
        if !allow.waitForExistence(timeout: 10), asks.exists { asks.tap() }
        XCTAssert(allow.waitForExistence(timeout: 30), "the service's page did not open")
        shot("05-the-service")
        allow.tap()
        // A tap on a page that is still sliding in can get lost.
        if !text("tester").waitForExistence(timeout: 15), allow.exists { allow.tap() }
        XCTAssert(text("tester").waitForExistence(timeout: 30), "not signed in")
        shot("06-signed-in")
    }

    func test2Playlists() {
        place("Services")
        link("Playlists", part: true)
        link("TIDAL")
        shot("07-playlists")
        link("Road trip", part: true)
        XCTAssert(text("Karma Police").waitForExistence(timeout: 30))
        shot("08-a-playlist")
    }

    /// A tool of Android the small alpha has not: the songs a playlist has twice, found and taken away.
    func test3Duplicates() {
        place("Tools")
        shot("09-tools")
        link("Remove duplicates", part: true)
        shot("10-duplicates")
        app.swipeUp()
        shot("11-duplicates")
    }

    func test4InItalianAndDark() {
        app.terminate()
        open(language: "it")
        place("Sync")
        shot("12-italian")
        place("Opzioni")
        XCTAssert(text("Questo iPhone").waitForExistence(timeout: 20), "the phone is Italian, its settings are not")
        shot("12b-italian-settings")
    }

    /// The door closed by iOS while the app sleeps is open again when it comes back.
    func test5BackFromTheBackground() {
        XCUIDevice.shared.press(.home)
        sleep(20)
        app.activate()
        place("Tools")
        XCTAssert(web.links["Settings"].waitForExistence(timeout: 20))
        shot("13-back")
    }

    /// A service without a sign-in for apps: its own site in a window of the app, whose cookies (HttpOnly too) sign it in.
    func test6SignInOnTheSite() {
        place("Services")
        link("Add connector")
        // The list shows a few of each kind: looked for by name, with the keyboard.
        let find = web.searchFields.firstMatch
        XCTAssert(find.waitForExistence(timeout: 20))
        find.tap(); find.typeText("Deezer\n")
        // The answer to the search takes the place of the list: found on the one and tapped on the other, the tap is lost.
        XCTAssert(web.links["Clear search"].waitForExistence(timeout: 20))
        link("Deezer", part: true)
        if !web.buttons["Add"].firstMatch.waitForExistence(timeout: 8) { link("Deezer", part: true) }
        shot("14-deezer")
        // Two ways in, the quick one first.
        press("Add")
        // Android's notice about the web players, once.
        press("I understand and accept")
        shot("15-deezer-web")
        press("Sign in on Deezer")
        let site = app.webViews["site"]
        XCTAssert(site.links["Sign in"].waitForExistence(timeout: 20))
        sleep(1); shot("16-the-site")
        site.links["Sign in"].tap() // The window closes by itself.
        XCTAssert(text("web tester").waitForExistence(timeout: 30), "the cookies did not sign in")
        shot("17-signed-in")
    }

    /// Ended by iOS while in the background (as it does with any app it needs the memory of): the same page again, not the first one.
    func test7EndedAndBack() {
        place("Tools")
        link("Where is this song?", part: true)
        let title = web.staticTexts["Where is this song?"].firstMatch
        XCTAssert(title.waitForExistence(timeout: 20))
        XCUIDevice.shared.press(.home)
        sleep(3)
        app.terminate()
        app.launch()
        XCTAssert(title.waitForExistence(timeout: 60), "not on the page it was on")
        XCTAssert(web.links["‹ Back"].firstMatch.exists)
        shot("18-ended-and-back")
    }

    /// The largest ordinary text of Settings > Display > Text size, then one of the accessibility sizes.
    func test8LargeText() {
        for (size, name) in [("UICTContentSizeCategoryXXXL", "19-large-text"), ("UICTContentSizeCategoryAccessibilityL", "20-larger-text")] {
            app.terminate()
            open(language: "en", more: ["-UIPreferredContentSizeCategoryName", size])
            shot(name)
            place("Services")
            shot(name + "-services")
        }
    }

    /// What Apple's own check of accessibility finds on the main pages: written down, not a failure. Then the pages as pictures (this test alone runs on a small phone too).
    func test9LookAtThePages() throws {
        for (page, name) in [("Syncs", "21-syncs"), ("Services", "22-services"), ("Discover", "23-discover"), ("Tools", "24-tools"), ("Settings", "25-settings")] {
            place(page)
            shot(name)
            var found: [String: Int] = [:]
            guard #available(iOS 17.0, *) else { continue }
            try app.performAccessibilityAudit { issue in
                found["\(issue.compactDescription) | \(issue.element?.elementType.rawValue ?? 0) \(issue.element?.label.prefix(60) ?? "")", default: 0] += 1
                return true
            }
            for (what, n) in found.sorted(by: { $0.key < $1.key }) { print("AUDIT \(name) \(n) \(what)") }
            print("AUDIT \(name) total \(found.values.reduce(0, +))")
        }
        // The sheet of "New sync", and a form with its buttons pinned at the foot.
        place("Syncs"); link("New sync"); shot("32-new-sync")
        let kind = web.links.matching(NSPredicate(format: "label CONTAINS 'Classic'")).firstMatch
        XCTAssert(kind.waitForExistence(timeout: 10), "New sync asks for no kind"); kind.tap(); sleep(2); shot("33-new-sync-form")
    }

    /// A list from the phone's own files (the folder Trackhop has in Files) in, and a file out to iOS's share window.
    func testFilesInAndOut() {
        place("Tools")
        link("File playlists", part: true)
        shot("26-files")
        // The field for a file: iOS asks where it is, then shows its own window of files.
        let field = web.descendants(matching: .any).matching(NSPredicate(format: "label BEGINSWITH 'Choose File' OR label BEGINSWITH 'Add a playlist file'")).allElementsBoundByIndex.last { $0.elementType != .staticText && $0.frame.height < 90 }
        tap(field ?? web.buttons["Choose File"].firstMatch, "the field for a file")
        let choose = app.buttons.matching(NSPredicate(format: "label BEGINSWITH 'Choose File'")).allElementsBoundByIndex.last { $0.isHittable }
        shot("27-where-from"); choose?.tap(); sleep(3)
        shot("28-ios-files")
        for step in ["Browse", "On My iPhone"] { let e = app.descendants(matching: .any).matching(NSPredicate(format: "label == %@ AND elementType != 48", step)).firstMatch; if e.waitForExistence(timeout: 5), e.isHittable { e.tap(); sleep(2) } }
        let folder = app.cells.matching(NSPredicate(format: "label BEGINSWITH 'Trackhop'")).firstMatch
        if folder.waitForExistence(timeout: 10) { folder.tap(); sleep(2) }
        shot("29-the-folder")
        let file = app.cells.matching(NSPredicate(format: "label BEGINSWITH 'From the phone'")).firstMatch
        XCTAssert(file.waitForExistence(timeout: 20), "the list is not in Trackhop's folder in Files")
        file.tap()
        if app.navigationBars.buttons["Open"].waitForExistence(timeout: 3) { app.navigationBars.buttons["Open"].tap() }
        sleep(2)
        press("Upload")
        XCTAssert(text("From the phone").waitForExistence(timeout: 30), "the list did not come in")
        shot("30-file-in")
        // In the row's own menu, as in the app.
        tap(web.descendants(matching: .any).matching(NSPredicate(format: "label == 'More: From the phone'")).firstMatch, "the list's menu")
        link("CSV")
        let share = app.otherElements["ActivityListView"]
        XCTAssert(share.waitForExistence(timeout: 20), "iOS did not ask where the file goes")
        shot("31-file-out")
    }

    /// A sync of minutes, on a phone made ready by prove/intera.sh (a list of 600 songs, and a service that takes its time):
    /// the question, the strip, the black screen, half a minute off the screen, the notification, an app that iOS ends.
    func testLongSync() throws {
        try XCTSkipUnless(environment["LONG"] == "1", "only on the phone made ready for it")
        let board = XCUIApplication(bundleIdentifier: "com.apple.springboard")
        place("Syncs")
        press("Run now")
        let asks = app.staticTexts.matching(NSPredicate(format: "label BEGINSWITH 'This will take about'")).firstMatch
        XCTAssert(asks.waitForExistence(timeout: 60), "no question about a long sync")
        shot("40-question")
        app.buttons.matching(NSPredicate(format: "label BEGINSWITH 'Keep the screen on'")).firstMatch.tap()
        let allow = board.alerts.buttons["Allow"]
        if allow.waitForExistence(timeout: 10) { shot("41-notifications"); allow.tap() }
        XCTAssert(app.buttons["Screen stays on"].waitForExistence(timeout: 10), "nothing under the pages says how the sync goes")
        shot("42-strip")
        let black = app.descendants(matching: .any)["black screen"].firstMatch
        XCTAssert(black.waitForExistence(timeout: 60), "the screen did not turn black")
        shot("43-black")
        let one = number(black.label)
        sleep(8)
        XCTAssertGreaterThan(number(black.label), one, "it does not count while black")
        black.tap()
        XCTAssert(app.buttons["Screen stays on"].waitForExistence(timeout: 10))
        // Off the screen: half a minute later it waits, and says so.
        XCUIDevice.shared.press(.home)
        let paused = board.descendants(matching: .any).matching(NSPredicate(format: "label CONTAINS 'iOS stopped Trackhop at'")).firstMatch
        XCTAssert(paused.waitForExistence(timeout: 60), "no notification of the pause")
        shot("44-paused")
        sleep(20)
        app.activate()
        let strip = app.staticTexts.matching(NSPredicate(format: "label MATCHES '[0-9.,]+ of 900'")).firstMatch
        XCTAssert(strip.waitForExistence(timeout: 30))
        let back = number(strip.label)
        sleep(12)
        XCTAssertGreaterThan(number(strip.label), back, "it does not go on by itself")
        shot("45-goes-on")
        // Ended by iOS in the middle, without a word.
        app.terminate()
        open(language: "en")
        place("Syncs")
        XCTAssert(text("Paused since").waitForExistence(timeout: 20), "the first page does not say it")
        shot("46-paused-since")
        place("Syncs"); press("Go on")
        XCTAssert(strip.waitForExistence(timeout: 60), "it does not go on after the end of the app")
        XCTAssertGreaterThanOrEqual(number(strip.label), back, "it began again from the start")
        shot("47-goes-on-again")
        // Stopped by iOS with questions open, for longer than a service is waited for: on a real iPhone 17 the sync ended there.
        let then = number(strip.label)
        XCUIDevice.shared.press(.home)
        sleep(3)
        XCTAssertEqual(nap(seconds: 50), 1, "the app was not stopped")
        app.activate()
        XCTAssert(strip.waitForExistence(timeout: 30), "the sync is not there after the sleep")
        shot("47b-awake")
        let awake = number(strip.label)
        XCTAssertGreaterThanOrEqual(awake, then)
        sleep(15)
        XCTAssertGreaterThan(number(strip.label), awake, "it does not go on after the sleep")
        shot("47c-goes-on-after-the-sleep")
        // A battery nearly empty: the screen is no longer kept on, and the person reads why. Then a phone that is warm: it waits.
        for (what, words, name) in [("LOW_BATTERY", "Battery under 20%", "48-battery"), ("WARM", "Your iPhone is warm", "49-warm")] {
            app.terminate()
            app.launchEnvironment[what] = "1"
            open(language: "en")
            place("Syncs"); press("Go on")
            XCTAssert(app.staticTexts.matching(NSPredicate(format: "label BEGINSWITH %@", words)).firstMatch.waitForExistence(timeout: 60), "nothing about: \(words)")
            shot(name)
            app.launchEnvironment[what] = nil
        }
        sleep(5)
        let held = number(strip.label)
        sleep(10)
        XCTAssertEqual(number(strip.label), held, "warm, and still searching")
    }
    /// The newer pages, each with something on it (prove/giro.py), as pictures: from its head and further down. And what only the app can
    /// give them: iOS's questions, its window of files, its share sheet and its printing, the keyboard, the swipe back.
    func testTour() throws {
        guard let data = environment["TOUR"] else { throw XCTSkip("only on the phone made ready for it") }
        continueAfterFailure = true
        func page(_ path: String, _ name: String, down: Int = 1) {
            app.terminate()
            let there = try? PropertyListSerialization.data(fromPropertyList: ["page": path, "base": "another"], format: .xml, options: 0)
            do { try there?.write(to: support(data).appendingPathComponent("last-page")) } catch { XCTFail("the page to open was not written: \(error)") }
            open(language: "en"); sleep(2)
            shot("60-" + name)
            for n in 0..<down { app.swipeUp(); sleep(1); shot("60-\(name)-\(n + 2)") }
        }
        let share = app.otherElements["ActivityListView"]
        func shared(_ what: String) {
            let came = share.waitForExistence(timeout: 20)
            print("TOUR \(what): \(came ? "iOS asks where it goes" : "no share sheet")"); XCTAssert(came, what)
            shot("61-shared-" + what)
            if came { let close = app.buttons["Close"].firstMatch; if close.exists { close.tap() } else { app.swipeDown(velocity: .fast) }; sleep(2) }
        }
        // A sync, then as it was before it.
        page("/", "whats-new", down: 0)
        let read = web.buttons["Got it"].firstMatch
        if read.waitForExistence(timeout: 5) { app.swipeUp(); sleep(1); shot("60-whats-new-2"); tap(read, "Got it") } else { print("TOUR no sheet of what is new"); XCTFail("no sheet of what is new") }
        page("/", "syncs", down: 0)
        press("Run now")
        sleep(12)
        page("/log", "log")
        do { let csv = web.links.matching(NSPredicate(format: "label CONTAINS 'CSV'")).firstMatch; if csv.exists { tap(csv, "CSV"); shared("runs-csv") } else { print("TOUR no CSV on the log's page") } }
        page("/log", "log-again", down: 0)
        link("Put it back as it was before this sync", part: true); sleep(3)
        shot("60-undo"); app.swipeUp(); sleep(1); shot("60-undo-2")
        let back = web.buttons.matching(NSPredicate(format: "label CONTAINS[c] 'as it was' OR label CONTAINS[c] 'Restore' OR label CONTAINS[c] 'Put back'")).firstMatch
        if back.waitForExistence(timeout: 5) {
            tap(back, "the way back")
            shot("60-undo-asks")
            let yes = app.alerts.buttons["OK"]; if yes.waitForExistence(timeout: 5) { yes.tap() }
            sleep(6); shot("60-undo-done")
        } else { print("TOUR no button to put it back") }
        // Back with the finger from the edge of the screen, as everywhere on iOS.
        page("/tools", "tools", down: 0)
        link("Where is this song?", part: true)
        let title = web.staticTexts["Where is this song?"].firstMatch
        XCTAssert(title.waitForExistence(timeout: 20))
        app.coordinate(withNormalizedOffset: CGVector(dx: 0.0, dy: 0.5)).press(forDuration: 0.05, thenDragTo: app.coordinate(withNormalizedOffset: CGVector(dx: 0.95, dy: 0.5)))
        sleep(2); shot("61-swiped-back")
        XCTAssert(web.links["Settings"].firstMatch.waitForExistence(timeout: 5), "the swipe did not go back")
        page("/playlists/news", "news", down: 3)
        page("/connectors/csv", "file-folders", down: 2)
        page("/syncs/new/pick?pick=src&svc=csv", "pick")
        page("/tools/aisongs?service=csv", "ai", down: 0)
        let look = web.buttons.matching(NSPredicate(format: "label CONTAINS[c] 'Look' OR label CONTAINS[c] 'Check' OR label CONTAINS[c] 'Find'")).firstMatch
        if look.waitForExistence(timeout: 5) { tap(look, "the look"); sleep(6) } else { print("TOUR no button to look for AI songs") }
        page("/tools/aisongs?service=csv", "ai-found", down: 3)
        page("/tools/hopback", "hopback")
        page("/tools/hopback/tour", "hopback-story", down: 4)
        // The listens a service exports, from the phone's own files.
        page("/tools/lifetime", "lifetime", down: 0)
        choose("StreamingHistory0"); shot("60-lifetime-chosen")
        press("Read it"); sleep(4)
        shot("60-lifetime-read"); app.swipeUp(); sleep(1); shot("60-lifetime-read-2")
        let card = web.links["lt-card"].exists ? web.links["lt-card"] : web.links.matching(NSPredicate(format: "label CONTAINS[c] 'card' OR label CONTAINS[c] 'picture'")).firstMatch
        if card.waitForExistence(timeout: 5) { tap(card, "the card"); shared("lifetime-card") } else { print("TOUR no card of the listens") }
        page("/tools/poster?service=tidal&playlist=pl-1", "poster", down: 3)
        let printing = web.buttons.matching(NSPredicate(format: "label BEGINSWITH 'Print'")).firstMatch
        if printing.waitForExistence(timeout: 5) {
            tap(printing, "Print"); sleep(4); shot("61-print")
            let asks = app.navigationBars.matching(NSPredicate(format: "identifier CONTAINS[c] 'print' OR label CONTAINS[c] 'print'")).firstMatch.exists || app.staticTexts["Printer"].firstMatch.exists
            print("TOUR printing: \(asks)"); XCTAssert(asks, "nothing to print with")
        }
        // A playlist as a link: to iOS's share sheet from the page's own button, where the page may ask for it.
        page("/playlists/tidal/pl-1?for=link", "link")
        let send = web.buttons.matching(NSPredicate(format: "label BEGINSWITH 'Share'")).firstMatch
        if send.waitForExistence(timeout: 5) { tap(send, "Share"); shared("link") } else { print("TOUR no Share button beside the link"); XCTFail("no Share button beside the link") }
        for (path, name) in [("/tools/wanted", "wanted"), ("/tools/wanted/where?open=folder", "wanted-folder"), ("/tools/setlists", "setlists"), ("/tools/concerts", "concerts"), ("/tools/timemachine", "time-machine"), ("/tools/stats", "stats"),
                             ("/tools/unplayable", "unplayable"), ("/tools/dedupe", "dedupe"), ("/settings", "settings"), ("/settings/notifications", "notifications"), ("/settings/profiles", "profiles"), ("/syncs/small", "sync"), ("/settings/whats-new", "whats-new-again"), ("/settings/howto", "how-to"), ("/discover", "discover"), ("/connectors", "services"), ("/connectors/add", "add"), ("/tools/shared", "shared"), ("/notifications", "bell")] { page(path, name) }
        // The keyboard, over a page that has its button at the foot.
        page("/syncs/small/edit", "edit", down: 0)
        let field = web.textFields.firstMatch
        if field.waitForExistence(timeout: 5) { tap(field, "a field"); sleep(2); shot("61-keyboard"); XCTAssert(field.isHittable, "the field is under the keyboard") } else { print("TOUR no field to write in") }
    }
    /// The app's Application Support as it is now: [data] was its folder before Xcode put the app on the phone again, at another address.
    private func support(_ data: String) -> URL {
        let old = URL(fileURLWithPath: data).deletingLastPathComponent(), apps = old.deletingLastPathComponent().deletingLastPathComponent().deletingLastPathComponent()
        for one in (try? FileManager.default.contentsOfDirectory(at: apps, includingPropertiesForKeys: nil)) ?? [] {
            let said = NSDictionary(contentsOf: one.appendingPathComponent(".com.apple.mobile_container_manager.metadata.plist"))
            if said?["MCMMetadataIdentifier"] as? String == "com.xlollx.trackhop.whole" { return one.appendingPathComponent("Library/Application Support") }
        }
        return old
    }
    /// [file], from Trackhop's place in Files, for the page's first field that wants one.
    private func choose(_ file: String) {
        let field = web.descendants(matching: .any).matching(NSPredicate(format: "label BEGINSWITH 'Choose File'")).allElementsBoundByIndex.last { $0.elementType != .staticText && $0.frame.height < 90 }
        tap(field ?? web.buttons["Choose File"].firstMatch, "the field for a file")
        app.buttons.matching(NSPredicate(format: "label BEGINSWITH 'Choose File'")).allElementsBoundByIndex.last { $0.isHittable }?.tap(); sleep(3)
        for step in ["Browse", "On My iPhone"] { let e = app.descendants(matching: .any).matching(NSPredicate(format: "label == %@ AND elementType != 48", step)).firstMatch; if e.waitForExistence(timeout: 5), e.isHittable { e.tap(); sleep(2) } }
        let folder = app.cells.matching(NSPredicate(format: "label BEGINSWITH 'Trackhop'")).firstMatch
        if folder.waitForExistence(timeout: 5) { folder.tap(); sleep(2) }
        let one = app.cells.matching(NSPredicate(format: "label BEGINSWITH %@", file)).firstMatch
        XCTAssert(one.waitForExistence(timeout: 20), "\(file) is not in Trackhop's place in Files")
        if one.exists { one.tap(); if app.navigationBars.buttons["Open"].waitForExistence(timeout: 3) { app.navigationBars.buttons["Open"].tap() } }
        sleep(2)
    }
    /// Asks the made-up service, which runs on the Mac, to stop the app's program for a while (prove/tidal-finto.py); how many it stopped.
    private func nap(seconds: Int) -> Int {
        var ask = URLRequest(url: URL(string: environment["PRETEND"]! + "/nap?s=\(seconds)")!); ask.timeoutInterval = 120
        var stopped = -1; let done = DispatchSemaphore(value: 0)
        URLSession.shared.dataTask(with: ask) { d, _, _ in
            stopped = d.flatMap { try? JSONSerialization.jsonObject(with: $0) as? [String: Int] }?["stopped"] ?? -1
            done.signal()
        }.resume()
        done.wait()
        return stopped
    }
    /// Settings › This iPhone › "Require unlock to open": closed at the next start, open again with the face the simulator pretends to see.
    func testZLock() {
        continueAfterFailure = true // To the end, whatever happens: the lock goes off again.
        var token: Int32 = 0
        _ = notifyCheck("com.apple.BiometricKit.enrollmentChanged", &token)
        _ = notifyState(token, 1); _ = notifyPost("com.apple.BiometricKit.enrollmentChanged")
        lock()
        app.terminate(); app.launch()
        let unlock = app.buttons["Unlock Trackhop"]
        XCTAssert(unlock.waitForExistence(timeout: 30), "it opened without asking")
        XCTAssertFalse(web.links["Settings"].firstMatch.exists, "the pages can be read behind the door")
        sleep(2)
        // The first time iOS asks whether the app may use the face at all.
        let board = XCUIApplication(bundleIdentifier: "com.apple.springboard")
        for name in ["Allow", "OK", "Continue"] { let b = board.alerts.buttons[name]; if b.exists { b.tap(); sleep(2) } }
        shot("52-locked")
        for _ in 0..<5 where unlock.exists { _ = notifyPost("com.apple.BiometricKit_Sim.pearl.match"); sleep(3) }
        XCTAssert(web.links["Settings"].firstMatch.waitForExistence(timeout: 20), "the face did not open it")
        shot("53-unlocked")
        lock() // As it was, for the tests that follow.
    }
    private func lock() {
        place("Settings")
        let box = text("Require unlock to open")
        tap(box, "the lock's box")
        // Every form of the page has its own "Save": the first one under the box is its.
        let save = web.buttons.matching(identifier: "Save").allElementsBoundByIndex.filter { $0.frame.minY > box.frame.minY }.min { $0.frame.minY < $1.frame.minY }
        XCTAssertNotNil(save, "no button under the lock's box")
        save?.tap()
        XCTAssert(text("Saved.").waitForExistence(timeout: 20))
    }

    /// A link to somewhere else opens over the app, which stays in front with its engine.
    func testLinkOutside() {
        place("Settings")
        link("Source code")
        let done = app.buttons.matching(NSPredicate(format: "label IN {'Done', 'Close'}")).firstMatch
        XCTAssert(done.waitForExistence(timeout: 20), "nothing opened over the app")
        shot("51-outside")
        done.tap()
        XCTAssert(web.links["Settings"].firstMatch.waitForExistence(timeout: 20))
    }

    private func number(_ words: String) -> Int { Int(words.components(separatedBy: " of ")[0].filter(\.isNumber)) ?? -1 }

    /// Settings › This iPhone, and what it does at the next start. A simulator has no code: nothing to ask, and the app must open.
    func testThisIPhonesSettings() {
        place("Settings")
        shot("50-settings")
        XCTAssert(text("This iPhone").waitForExistence(timeout: 20))
        XCTAssert(web.descendants(matching: .any).matching(NSPredicate(format: "label == 'Long syncs' AND elementType != 48")).firstMatch.exists, "the field has not its label's name")
    }

    private func open(language: String, more: [String] = []) {
        app.launchArguments = ["-AppleLanguages", "(\(language))", "-AppleLocale", language == "it" ? "it_IT" : "en_US"] + more
        app.launch()
        // A page behind one of the five places may have no bar: the app opens where it was.
        let there = web.links.matching(NSPredicate(format: "label IN {'Settings', 'Opzioni', '‹ Back', '‹ Indietro'}")).firstMatch
        let skip = web.buttons.matching(NSPredicate(format: "label IN {'Skip', 'Salta'}")).firstMatch
        // The sheet of what is new hides the page under it from whoever cannot see it, and so from here.
        let news = web.buttons["Got it"].firstMatch
        for _ in 0..<60 where !there.exists && !skip.exists && !news.exists { sleep(1) }
        // The very first start: the welcome, page by page to its end.
        if skip.exists {
            sleep(2)
            for n in 1...4 {
                shot("00-welcome-\(n)")
                let next = web.links.matching(NSPredicate(format: "label BEGINSWITH 'Next' OR label BEGINSWITH 'Avanti'")).firstMatch
                if next.exists { middle(next); sleep(1) } else { break }
            }
            let start = web.buttons.matching(NSPredicate(format: "label IN {%@, 'Skip', 'Salta'}", "Let's start")).firstMatch
            XCTAssert(start.exists, "the welcome has no end"); if start.exists { middle(start) }
        }
        XCTAssert(news.exists || there.waitForExistence(timeout: 60), "the pages did not open")
        sleep(2) // Known to iOS before it is drawn: a picture taken at once is white.
    }
    private func text(_ part: String) -> XCUIElement { web.staticTexts.matching(NSPredicate(format: "label CONTAINS %@", part)).firstMatch }
    /// One of the five places of the bar at the bottom; a page without the bar is left by its arrow, as a person would.
    private func place(_ name: String) {
        for _ in 0..<5 where !web.links[name].firstMatch.waitForExistence(timeout: 3) { let back = web.links.matching(NSPredicate(format: "label IN {'‹ Back', '‹ Indietro'}")).firstMatch; if back.exists { middle(back) } }
        let there = web.links[name].firstMatch
        XCTAssert(there.exists, "no \(name) in the bar")
        // It floats over the page: always in reach, whatever iOS says of what is under it. Each place has its name as its title.
        for _ in 0..<3 { middle(there); if web.otherElements[name].firstMatch.waitForExistence(timeout: 8) { return } }
        XCTFail("the bar did not lead to \(name)")
    }
    private func middle(_ e: XCUIElement) { e.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.5)).tap(); sleep(1) }
    private func link(_ name: String, part: Bool = false) { tap(web.links.matching(NSPredicate(format: part ? "label CONTAINS %@" : "label == %@", name)).firstMatch, name) }
    private func press(_ name: String) { tap(web.buttons[name].firstMatch, name) }
    private func tap(_ e: XCUIElement, _ name: String) {
        XCTAssert(e.waitForExistence(timeout: 20), "no \(name) on the page")
        guard e.exists else { return } // The tour goes on with its next page.
        for _ in 0..<8 where !e.isHittable { app.swipeUp() }
        // Said to be in reach also under the bar that floats at the foot of the page: a tap there is the bar's.
        for _ in 0..<4 where e.frame.midY > app.frame.maxY - 130 && web.links["Settings"].firstMatch.exists && e.frame.height < 60 { app.swipeUp() }
        e.tap()
        sleep(1)
    }
    private func shot(_ name: String) {
        guard let folder = environment["SHOTS"] else { return }
        try? XCUIScreen.main.screenshot().pngRepresentation.write(to: URL(fileURLWithPath: folder).appendingPathComponent(name + ".png"))
    }
}
