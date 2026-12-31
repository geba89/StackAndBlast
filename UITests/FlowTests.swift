import XCTest

/// Taps through the real app (with Google's test ads) and keeps a screenshot of every step.
/// Runs on GitHub (UI Screenshots workflow); too heavy for a quick local run.
final class FlowTests: XCTestCase {
    private var app: XCUIApplication!

    override func setUp() {
        super.setUp()
        continueAfterFailure = false
        XCUIDevice.shared.orientation = .portrait
    }

    /// Start as a returning player: introductions done, a few games played.
    private func launch(scenario: String? = nil, extra: [String] = []) {
        app = XCUIApplication()
        app.launchArguments = ["-hasSeenOnboarding", "YES", "-hasCompletedTutorial", "YES",
                               "-stats_totalGamesPlayed", "5", "-AppleLanguages", "(en)"] + extra
        if let scenario { app.launchEnvironment["SCREENSHOT_SCENARIO"] = scenario }
        app.launch()
    }

    private func snap(_ name: String) {
        let attachment = XCTAttachment(screenshot: XCUIScreen.main.screenshot())
        attachment.name = name
        attachment.lifetime = .keepAlways
        add(attachment)
    }

    private func button(_ text: String) -> XCUIElement {
        app.buttons.matching(NSPredicate(format: "label CONTAINS %@", text)).firstMatch
    }

    /// Get the system's questions and the daily reward out of the way.
    private func settle() {
        let springboard = XCUIApplication(bundleIdentifier: "com.apple.springboard")
        for _ in 0..<12 {
            for title in ["Ask App Not to Track", "Don’t Allow", "Not Now"] where springboard.buttons[title].exists {
                snap("system-question")
                springboard.buttons[title].tap()
            }
            if button("CLAIM").exists {
                snap("daily-reward")
                button("CLAIM").tap()
                XCTAssertTrue(button("CONTINUE").waitForExistence(timeout: 5))
                snap("daily-reward-claimed")
                button("CONTINUE").tap()
            }
            sleep(1)
        }
        answerPrivacyQuestion()
    }

    /// Refuse Google's privacy question (Europe), which covers the menu on the first start.
    /// Once answered, Google keeps an invisible copy (for "Privacy choices") in the tree, so its existence proves
    /// nothing: the question is only being asked while the menu can't be tapped.
    private func answerPrivacyQuestion() {
        let refusal = app.webViews.buttons["Do not consent"].firstMatch
        guard refusal.exists, !button("Settings").isHittable else { return }
        snap("privacy-question")
        refusal.tap()
        // Apple's tracking question follows the answer
        let tracking = XCUIApplication(bundleIdentifier: "com.apple.springboard").buttons["Ask App Not to Track"]
        if tracking.waitForExistence(timeout: 10) {
            snap("tracking-question")
            tracking.tap()
        }
        // XCTest needs a moment to notice that the menu can be tapped again
        for _ in 0..<15 where !button("Settings").isHittable { sleep(1) }
    }

    /// Whether an ad covers the screen. Google labels its test ads; web views alone could be the privacy form.
    private func waitForAd(timeout: TimeInterval) -> Bool {
        let label = NSPredicate(format: "label CONTAINS[c] 'test ad' OR label CONTAINS[c] 'test mode'")
        return app.descendants(matching: .any).matching(label).firstMatch.waitForExistence(timeout: timeout)
    }

    func testAGameIsStillThereAfterClosingTheApp() {
        launch()
        settle()
        snap("menu")
        button("Settings").tap()
        XCTAssertTrue(app.staticTexts["Music"].waitForExistence(timeout: 5))
        snap("settings")
        app.swipeUp()
        snap("settings-bottom")
        app.buttons["Done"].tap()

        button("Classic · endless").tap()
        XCTAssertTrue(button("Shuffle").waitForExistence(timeout: 5))
        sleep(1)
        // Drop the first piece on the board: from the tray's left slot to the middle
        let window = app.windows.firstMatch
        window.coordinate(withNormalizedOffset: CGVector(dx: 0.2, dy: 0.88))
            .press(forDuration: 0.2, thenDragTo: window.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.68)))
        sleep(1)
        snap("game-first-piece")
        button("Shuffle").tap()
        sleep(1)
        snap("game-shuffled")
        XCTAssertTrue(app.descendants(matching: .any)["Shuffle, 0 left"].exists, "the shuffle was used up")

        XCUIDevice.shared.press(.home)
        sleep(2)
        app.terminate()
        launch()
        settle()
        XCTAssertTrue(button("CONTINUE").waitForExistence(timeout: 5), "the menu offers the saved game")
        snap("menu-continue")
        button("CONTINUE").tap()
        XCTAssertTrue(app.descendants(matching: .any)["Shuffle, 0 left"].waitForExistence(timeout: 5),
                      "the same game, not a new one")
        snap("game-continued")
    }

    /// Asking for an ad must end in an ad or a message, never in silence.
    func testRewardedAdOrAMessage() {
        launch()
        settle()
        sleep(8) // time to preload
        button("WATCH AD FOR 50 XP").tap()
        let hasAd = waitForAd(timeout: 12)
        snap("rewarded-ad")
        if !hasAd {
            XCTAssertTrue(app.alerts["No ad right now"].exists, "neither an ad nor a message")
            XCTFail("Google's test ad didn't load, but the player was told")
        }
        sleep(12)
        snap("rewarded-ad-later")
    }

    /// Quitting a game when an ad is due shows one; the menu follows.
    func testAdBetweenGames() {
        launch()
        settle()
        // A new game, or the one another test left behind
        (button("Classic · endless").exists ? button("Classic · endless") : button("CONTINUE")).tap()
        XCTAssertTrue(button("Pause").waitForExistence(timeout: 5))
        sleep(UInt32(185)) // AdPacing.longestGap since app start
        button("Pause").tap()
        XCTAssertTrue(button("QUIT").waitForExistence(timeout: 5))
        snap("paused")
        button("QUIT").tap()
        let hasAd = waitForAd(timeout: 10)
        snap("interstitial")
        XCTAssertTrue(hasAd, "an ad between games")
    }

    /// The level opens the skins; the leaderboards say how to sign in to Game Center.
    func testLevelAndLeaderboards() {
        launch()
        settle()
        button("Level ").tap()
        XCTAssertTrue(app.staticTexts["Block Skins"].waitForExistence(timeout: 5))
        snap("skins")
        button("Done").tap()
        XCTAssertTrue(button("Leaderboards").waitForExistence(timeout: 5))
        button("Leaderboards").tap()
        XCTAssertTrue(app.alerts["Leaderboards"].waitForExistence(timeout: 5))
        snap("leaderboards-signed-out")
        app.alerts["Leaderboards"].buttons["OK"].tap()
        XCTAssertTrue(app.alerts["Leaderboards"].waitForNonExistence(timeout: 5))
    }

    func testOfflineScreen() {
        launch(scenario: "offline")
        XCTAssertTrue(app.staticTexts["You're offline"].waitForExistence(timeout: 8))
        snap("offline")
    }

    /// Resizable windows: the board has to fit in landscape too (iPad only).
    func testLandscape() throws {
        try XCTSkipUnless(UIDevice.current.userInterfaceIdiom == .pad)
        launch(scenario: "menu")
        XCUIDevice.shared.orientation = .landscapeLeft
        sleep(3)
        snap("landscape-menu")
        app.terminate()
        launch(scenario: "board")
        sleep(4)
        snap("landscape-board")
        app.terminate()
        launch(scenario: "gameover")
        sleep(5)
        snap("landscape-gameover")
    }
}
