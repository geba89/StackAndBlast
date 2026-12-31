import XCTest
@testable import StackAndBlastCore

final class LevelManagerTests: XCTestCase {

    private var defaults: UserDefaults!

    override func setUp() {
        defaults = UserDefaults(suiteName: "LevelManagerTests")
        defaults.removePersistentDomain(forName: "LevelManagerTests")
    }

    // MARK: - XP for a score

    func testFirstGameOverAwardsXPForScore() {
        XCTAssertEqual(LevelManager.xpToAward(forScore: 1500, alreadyAwarded: 0), 50)
    }

    /// Regression test: after a bomb continue the second game over paid the full
    /// amount again (50 + 75), instead of topping up to the new total (75).
    func testSecondGameOverOnlyTopsUp() {
        let first = LevelManager.xpToAward(forScore: 1500, alreadyAwarded: 0)
        let second = LevelManager.xpToAward(forScore: 2500, alreadyAwarded: first)
        XCTAssertEqual(first + second, LevelManager.xpForScore(2500))
        XCTAssertEqual(LevelManager.xpToAward(forScore: 1600, alreadyAwarded: 50), 0)
    }

    // MARK: - Levels

    /// The same numbers are tested in the Android app, so both stay equal.
    func testLevelCurve() {
        XCTAssertEqual([1, 2, 3, 4, 5, 10, 25].map(LevelCurve.xpToReach), [0, 100, 250, 450, 700, 2_700, 16_200])
        XCTAssertEqual([0, 99, 100, 249, 250, 16_199, 16_200].map(LevelCurve.level), [1, 1, 2, 2, 3, 24, 25])
    }

    func testEarningLevelsUpAndIsRemembered() {
        let manager = LevelManager(defaults: defaults)
        XCTAssertEqual(manager.level, 1)
        manager.earn(90, source: "test")
        XCTAssertEqual(manager.levelUps, [])
        manager.earn(170, source: "test") // over level 2 straight to 3
        XCTAssertEqual(manager.levelUps, [3])
        XCTAssertEqual(manager.progress.done, 10)
        XCTAssertEqual(manager.progress.needed, 200)
        manager.earn(-50, source: "test")
        XCTAssertEqual(LevelManager(defaults: defaults).xp, 260)
    }

    // MARK: - Coins of version 1.2 and older

    func testCoinsBecomeXPOnce() {
        defaults.set(300, forKey: "coin_balance")
        defaults.set(1_000, forKey: "coin_totalEarned")
        let manager = LevelManager(defaults: defaults)
        XCTAssertEqual(manager.xp, 1_300)
        XCTAssertEqual(manager.levelUps, [], "no toast for progress from before the update")
        manager.earn(10, source: "test")
        XCTAssertEqual(LevelManager(defaults: defaults).xp, 1_310)
    }
}
