import XCTest
@testable import StackAndBlastCore

/// When full-screen ads between games may appear.
final class AdPacingTests: XCTestCase {
    private let start = Date(timeIntervalSince1970: 1_800_000_000)

    func testEverySecondGame() {
        var pacing = AdPacing(now: start)
        pacing.gameFinished()
        XCTAssertFalse(pacing.isInterstitialDue(now: start + 30, lifetimeGames: 10))
        pacing.gameFinished()
        XCTAssertTrue(pacing.isInterstitialDue(now: start + 60, lifetimeGames: 11))
        pacing.interstitialShown(now: start + 60)
        XCTAssertFalse(pacing.isInterstitialDue(now: start + 125, lifetimeGames: 11), "the count starts again")
    }

    func testAfterOneLongGame() {
        var pacing = AdPacing(now: start)
        pacing.gameFinished()
        XCTAssertTrue(pacing.isInterstitialDue(now: start + 180, lifetimeGames: 5))
    }

    func testNeverAfterTheVeryFirstGame() {
        var pacing = AdPacing(now: start)
        pacing.gameFinished()
        XCTAssertFalse(pacing.isInterstitialDue(now: start + 900, lifetimeGames: 1))
    }

    func testNotRightAfterARewardedAdOrTheRatingPrompt() {
        var pacing = AdPacing(now: start)
        pacing.gameFinished()
        pacing.gameFinished()
        pacing.otherInterruptionShown(now: start + 200)
        XCTAssertFalse(pacing.isInterstitialDue(now: start + 259, lifetimeGames: 9))
        XCTAssertTrue(pacing.isInterstitialDue(now: start + 260, lifetimeGames: 9), "postponed, not cancelled")
    }

    func testRetriesSlowDown() {
        XCTAssertEqual((1...8).map(AdPacing.retryDelay(afterFailures:)), [5, 10, 20, 40, 80, 160, 300, 300])
    }
}
