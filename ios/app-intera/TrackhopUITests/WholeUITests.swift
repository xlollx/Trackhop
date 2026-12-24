import XCTest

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
        link("Services")
        link("Add connector")
        shot("02-services")
        link("TIDAL", part: true)
        shot("03-tidal")
        press("Connect")
        // iOS asks first whether the app may use the service's page to sign in.
        let asks = XCUIApplication(bundleIdentifier: "com.apple.springboard").alerts.buttons["Continue"]
        XCTAssert(asks.waitForExistence(timeout: 20), "iOS did not ask for the sign-in")
        shot("04-ios-asks")
        asks.tap()
        let allow = app.webViews.links["Allow"].firstMatch
        XCTAssert(allow.waitForExistence(timeout: 30), "the service's page did not open")
        shot("05-the-service")
        allow.tap()
        XCTAssert(text("tester").waitForExistence(timeout: 30), "not signed in")
        shot("06-signed-in")
    }

    func test2Playlists() {
        link("Playlists")
        shot("07-playlists")
        link("Road trip", part: true)
        XCTAssert(text("Karma Police").waitForExistence(timeout: 30))
        shot("08-a-playlist")
    }

    /// A tool of Android the small alpha has not: the songs a playlist has twice, found and taken away.
    func test3Duplicates() {
        link("Tools")
        shot("09-tools")
        link("Duplicates", part: true)
        shot("10-duplicates")
        app.swipeUp()
        shot("11-duplicates")
    }

    func test4InItalianAndDark() {
        app.terminate()
        open(language: "it")
        shot("12-italian")
    }

    /// The door closed by iOS while the app sleeps is open again when it comes back.
    func test5BackFromTheBackground() {
        XCUIDevice.shared.press(.home)
        sleep(20)
        app.activate()
        link("Tools")
        XCTAssert(web.links["Settings"].waitForExistence(timeout: 20))
        shot("13-back")
    }

    /// A service without a sign-in for apps: its own site in a window of the app, whose cookies (HttpOnly too) sign it in.
    func test6SignInOnTheSite() {
        link("Services")
        link("Add connector")
        // Deezer has two ways in: the page asks which.
        link("Deezer", part: true)
        shot("14-deezer")
        link("web", part: true)
        shot("15-deezer-web")
        link("Sign in on", part: true)
        let site = app.webViews["site"]
        XCTAssert(site.links["Allow"].waitForExistence(timeout: 20))
        shot("16-the-site")
        site.links["Allow"].tap()
        XCTAssert(site.staticTexts["Signed in"].waitForExistence(timeout: 20))
        app.navigationBars.buttons["Done"].tap()
        XCTAssert(text("web tester").waitForExistence(timeout: 30), "the cookies did not sign in")
        shot("17-signed-in")
    }

    private func open(language: String) {
        app.launchArguments = ["-AppleLanguages", "(\(language))", "-AppleLocale", language == "it" ? "it_IT" : "en_US"]
        app.launch()
        XCTAssert(web.links["Settings"].firstMatch.waitForExistence(timeout: 60), "the pages did not open")
    }
    private func text(_ part: String) -> XCUIElement { web.staticTexts.matching(NSPredicate(format: "label CONTAINS %@", part)).firstMatch }
    private func link(_ name: String, part: Bool = false) { tap(web.links.matching(NSPredicate(format: part ? "label CONTAINS %@" : "label == %@", name)).firstMatch, name) }
    private func press(_ name: String) { tap(web.buttons[name].firstMatch, name) }
    private func tap(_ e: XCUIElement, _ name: String) {
        XCTAssert(e.waitForExistence(timeout: 20), "no \(name) on the page")
        for _ in 0..<8 where !e.isHittable { app.swipeUp() }
        e.tap()
        sleep(1)
    }
    private func shot(_ name: String) {
        guard let folder = environment["SHOTS"] else { return }
        try? XCUIScreen.main.screenshot().pngRepresentation.write(to: URL(fileURLWithPath: folder).appendingPathComponent(name + ".png"))
    }
}
