import XCTest

/// Every sign-in made on a service's own page, clicked through once in the app's own window, against the made-up sites of
/// prove/siti.py; before it, with nobody signed in yet, a look at the first page of real ones. Only when asked for (WAYS), with the connectors in the list (prove/intera.sh).
final class WaysInTests: XCTestCase {
    private var app: XCUIApplication!
    private let environment = ProcessInfo.processInfo.environment
    private var page: XCUIElement { app.webViews.firstMatch }
    private var site: XCUIElement { app.webViews["site"] }

    /// The connector as the list has it, what its site is called, and whether the window can tell by itself that somebody is signed in.
    private let ways: [(String, String, Bool)] = [
        ("YouTube Music", "YouTube Music", true), ("Apple Music (web)", "Apple Music", true), ("Apple Music", "Apple Music", true), ("Spotify (web)", "Spotify", true),
        ("Deezer (web)", "Deezer", true), ("SoundCloud (web)", "SoundCloud", true), ("Amazon Music (web)", "Amazon Music", true), ("Audiomack (web)", "Audiomack", true),
        ("Tunefind (web)", "Tunefind", false), ("LiveOne (web)", "LiveOne", true), ("Gaana (web)", "Gaana", true), ("Qobuz (web)", "Qobuz", false), ("Anghami (web)", "Anghami", true),
    ]

    override func setUpWithError() throws {
        try XCTSkipIf(environment["WAYS"] == nil, "only when asked for")
        continueAfterFailure = true // One service's trouble is not the others'.
    }

    func testBEveryWayIn() {
        start(environment["PRETEND"] ?? "http://127.0.0.1:18080")
        for (n, way) in ways.enumerated() {
            let (name, called, byItself) = way, picture = String(format: "way-%02d-", n + 1) + name.filter { $0.isLetter }
            guard connector(name) else { fails(name, "not in the list"); continue }
            signedOut(); notices()
            shot(picture + "-1-page")
            // Once: closed with "Cancel", nothing is kept and the page says so.
            if n == 0 {
                sign(in: called); XCTAssert(site.waitForExistence(timeout: 20)); app.navigationBars.buttons["Cancel"].tap()
                if !text("sign-in cancelled").waitForExistence(timeout: 20) { fails(name, "Cancel is not said") }
            }
            sign(in: called)
            if name == "Apple Music" {
                // MusicKit's own window, above the app's.
                let ask = app.webViews["popup"].links["Allow"].firstMatch
                guard ask.waitForExistence(timeout: 30) else { fails(name, "Apple's window did not open"); shot(picture + "-failed"); cancel(); continue }
                sleep(1); shot(picture + "-2-site"); middle(ask)
            } else {
                let into = site.links["Sign in"].firstMatch
                guard into.waitForExistence(timeout: 30) else { fails(name, "the site did not open"); shot(picture + "-failed"); cancel(); continue }
                sleep(1); shot(picture + "-2-site"); into.tap()
                // A tap on a window that is still sliding in can get lost.
                if !byItself { _ = site.staticTexts.matching(NSPredicate(format: "label CONTAINS 'signed in'")).firstMatch.waitForExistence(timeout: 15); app.navigationBars.buttons["Done"].tap() }
            }
            let closed = gone(site, 25)
            if !closed { fails(name, "the window stayed open"); shot(picture + "-failed"); cancel(); continue }
            let ok = page.buttons["Disconnect"].firstMatch.waitForExistence(timeout: 60)
            shot(picture + "-3-after")
            if ok { print("WAY \(name): signed in") } else { fails(name, "not signed in: " + page.staticTexts.allElementsBoundByIndex.prefix(14).map(\.label).joined(separator: " | ")) }
        }
    }

    /// The first page of real sites, only those whose robots.txt lets a program open it, and only looked at: nothing is typed, and it is closed.
    /// Only in the run of the ways in: other people's sites change by the day, and are no part of a verdict on the app.
    func testARealFirstPages() throws {
        try XCTSkipUnless(environment["REAL"] == "1")
        start((environment["PRETEND"] ?? "http://127.0.0.1:18080") + "#real")
        for (name, called) in [("YouTube Music", "YouTube Music"), ("Apple Music (web)", "Apple Music"), ("Deezer (web)", "Deezer"), ("SoundCloud (web)", "SoundCloud"), ("Tunefind (web)", "Tunefind"), ("Gaana (web)", "Gaana"), ("Anghami (web)", "Anghami")] {
            guard connector(name) else { fails(name, "not in the list"); continue }
            signedOut(); notices()
            sign(in: called)
            guard site.waitForExistence(timeout: 20) else { fails(name, "no window"); continue }
            sleep(15)
            shot("real-" + name.filter { $0.isLetter })
            print("REAL \(name): " + words(site).replacingOccurrences(of: "\n", with: " ").prefix(700))
            cancel()
        }
    }

    /// A folder of the phone, chosen in iOS's own window: its songs are read, and it is still open after the app was ended.
    func testCFolderFromFiles() {
        start(environment["PRETEND"] ?? "http://127.0.0.1:18080")
        guard connector("Clone Hero / YARG") else { return fails("Folder", "Clone Hero is not in the list") }
        shot("folder-1-page")
        tap(page.buttons["Choose a folder"].firstMatch)
        // iOS's window starts in Trackhop's own folder.
        let it = app.cells.matching(NSPredicate(format: "label CONTAINS 'Band songs' OR identifier CONTAINS 'Band songs'")).firstMatch
        guard it.waitForExistence(timeout: 30) else { shot("folder-failed"); print(app.debugDescription); return fails("Folder", "iOS's window does not show the folder") }
        shot("folder-2-files")
        it.tap(); sleep(2)
        let open = app.buttons["Open"].firstMatch
        guard open.waitForExistence(timeout: 10) else { shot("folder-failed"); print(app.debugDescription); return fails("Folder", "no Open in iOS's window") }
        shot("folder-3-chosen"); open.tap()
        if !text("Band songs").waitForExistence(timeout: 30) { shot("folder-failed"); return fails("Folder", "not in the page") }
        shot("folder-4-after")
        // Left as a person leaves it: what changed is written then (or half a second later by itself), and iOS ends the app only after that.
        XCUIDevice.shared.press(.home); sleep(2)
        app.terminate(); start(environment["PRETEND"] ?? "http://127.0.0.1:18080")
        tap(page.links["Services"].firstMatch); tap(page.links.matching(NSPredicate(format: "label CONTAINS 'Playlists'")).firstMatch); tap(page.links["Clone Hero / YARG"].firstMatch); sleep(3)
        shot("folder-5-after-a-restart")
        let read = text("2 tracks").waitForExistence(timeout: 20) 
        if read { print("WAY Folder: chosen, and read after a restart") } else { fails("Folder", "not read after a restart: " + page.staticTexts.allElementsBoundByIndex.prefix(14).map(\.label).joined(separator: " | ")) }
    }

    /// setlist.fm without a key: its site in the app's window, a concert opened there, "Done", and its songs.
    func testDSetlistSite() {
        start(environment["PRETEND"] ?? "http://127.0.0.1:18080")
        tap(page.links["Discover"].firstMatch); tap(page.links.matching(NSPredicate(format: "label CONTAINS 'Setlists'")).firstMatch)
        tap(page.buttons["Browse setlist.fm"].firstMatch)
        let concert = site.links["The Made Ups, Milan"].firstMatch
        guard concert.waitForExistence(timeout: 30) else { shot("setlist-failed"); return fails("setlist.fm", "its site did not open") }
        sleep(1); concert.tap()
        guard site.staticTexts["The Made Ups"].firstMatch.waitForExistence(timeout: 20) else { shot("setlist-failed"); return fails("setlist.fm", "the concert did not open") }
        shot("setlist-1-site"); app.navigationBars.buttons["Done"].tap()
        // The concert is the head of a folded list, no plain text.
        let read = page.descendants(matching: .any).matching(NSPredicate(format: "label CONTAINS 'Made-up Arena'")).firstMatch.waitForExistence(timeout: 30); shot("setlist-2-after")
        if read { print("WAY setlist.fm: read") } else { fails("setlist.fm", "not read: " + words(page)) }
    }

    private func start(_ pretend: String) {
        app = XCUIApplication()
        app.launchEnvironment["PRETEND"] = pretend
        app.launchArguments = ["-AppleLanguages", "(en)", "-AppleLocale", "en_US"]
        app.launch()
        // The app opens where it was left: on an inner page there is "Back", not the bar.
        XCTAssert(page.links.matching(NSPredicate(format: "label IN {'Services', '‹ Back'}")).firstMatch.waitForExistence(timeout: 60), "the pages did not open")
        sleep(2)
        for _ in 0..<4 { let back = page.links["‹ Back"].firstMatch; if page.links["Services"].firstMatch.exists || !back.exists { break }; middle(back); sleep(2) }
    }
    private func connector(_ name: String) -> Bool {
        for _ in 0..<4 where !page.links["Services"].firstMatch.waitForExistence(timeout: 3) { let back = page.links["‹ Back"].firstMatch; if back.exists { middle(back) } }
        middle(page.links["Services"].firstMatch)
        let it = page.links[name].firstMatch
        guard it.waitForExistence(timeout: 20) else { return false }
        tap(it)
        return page.staticTexts[name].firstMatch.waitForExistence(timeout: 20)
    }
    /// Signed in on a made-up site by an earlier test: out again.
    private func signedOut() {
        guard page.buttons["Disconnect"].firstMatch.waitForExistence(timeout: 3) else { return }
        tap(page.buttons["Disconnect"].firstMatch)
        let sure = app.buttons.matching(NSPredicate(format: "label IN {'OK', 'Disconnect'}")).allElementsBoundByIndex.last; sleep(1); if let sure, sure.isHittable { sure.tap() }
        _ = gone(page.buttons["Disconnect"].firstMatch, 15)
    }
    /// What is asked before a service's page opens: once for all of them, and Amazon's own.
    private func notices() {
        let yes = page.buttons["I understand and accept"].firstMatch
        if yes.waitForExistence(timeout: 2) { shot("way-00-notice"); tap(yes); sleep(1) }
        let amazon = page.switches.firstMatch.exists ? page.switches.firstMatch : page.checkBoxes.firstMatch
        if page.staticTexts["Amazon Music: read this first"].firstMatch.exists { shot("way-00-amazon"); tap(amazon); tap(page.buttons["Go on"].firstMatch) }
    }
    private func sign(in name: String) {
        let button = page.buttons.matching(NSPredicate(format: "label IN %@", ["Sign in on \(name)", "Connect"])).firstMatch
        guard button.waitForExistence(timeout: 20) else { return fails(name, "no button to sign in: " + page.staticTexts.allElementsBoundByIndex.prefix(14).map(\.label).joined(separator: " | ")) }
        tap(button)
    }
    private func cancel() { let b = app.navigationBars.buttons["Cancel"]; if b.exists { b.tap(); _ = gone(site, 10) } }
    private func gone(_ e: XCUIElement, _ seconds: Int) -> Bool { for _ in 0..<seconds { if !e.exists { return true }; sleep(1) }; return !e.exists }
    private func fails(_ name: String, _ why: String) { print("WAY \(name): WRONG, \(why)".replacingOccurrences(of: "\n", with: " ")); XCTFail("\(name): \(why)") }
    private func text(_ part: String) -> XCUIElement { page.staticTexts.matching(NSPredicate(format: "label CONTAINS %@", part)).firstMatch }
    /// What a page says, read at once: a real one changes under the hand.
    private func words(_ e: XCUIElement) -> String {
        func all(_ s: XCUIElementSnapshot) -> [String] { [s.label] + s.children.flatMap(all) }
        guard let s = try? e.snapshot() else { return "(not read)" }
        return all(s).filter { !$0.isEmpty }.reduce(into: [String]()) { if $0.last != $1 { $0.append($1) } }.joined(separator: " | ")
    }
    private func middle(_ e: XCUIElement) { e.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.5)).tap(); sleep(1) }
    private func tap(_ e: XCUIElement) {
        guard e.waitForExistence(timeout: 20) else { return }
        // Clear of the title above and of the floating bar below, a short way at a time: a whole swipe can carry it under the title, and the tap is the title's.
        for _ in 0..<12 {
            let y = e.frame.midY
            if y > app.frame.minY + 170, y < app.frame.maxY - 130 { break }
            let from = app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.5))
            from.press(forDuration: 0.05, thenDragTo: from.withOffset(CGVector(dx: 0, dy: max(-300, min(300, app.frame.midY - y)))), withVelocity: .slow, thenHoldForDuration: 0.1)
            if abs(e.frame.midY - y) < 2 { break } // The end of the page, or a button of the bar itself.
        }
        e.tap(); sleep(1)
    }
    private func shot(_ name: String) {
        guard let folder = environment["SHOTS"] else { return }
        try? XCUIScreen.main.screenshot().pngRepresentation.write(to: URL(fileURLWithPath: folder).appendingPathComponent(name + ".png"))
    }
}
