import XCTest
@testable import StackAndBlastCore

/// When the game asks for an App Store rating (Apple's prompt does the asking).
final class ReviewPromptTests: XCTestCase {
    private var defaults: UserDefaults!

    override func setUp() {
        super.setUp()
        defaults = UserDefaults(suiteName: "ReviewPromptTests-\(UUID().uuidString)")!
    }

    func testAsksAfterAFewGames() {
        let reviews = ReviewPromptManager(defaults: defaults)
        XCTAssertFalse(reviews.shouldAsk(isHappyMoment: true, gamesPlayed: 2), "too early, even after a new best")
        XCTAssertTrue(reviews.shouldAsk(isHappyMoment: true, gamesPlayed: 3))
        XCTAssertFalse(reviews.shouldAsk(isHappyMoment: false, gamesPlayed: 5), "better to wait for a happy moment")
        XCTAssertTrue(reviews.shouldAsk(isHappyMoment: false, gamesPlayed: 6), "but not forever")
    }

    func testOnlyOnceEver() {
        ReviewPromptManager(defaults: defaults).didAsk()
        // A new instance: also not after a relaunch or an update
        XCTAssertFalse(ReviewPromptManager(defaults: defaults).shouldAsk(isHappyMoment: true, gamesPlayed: 500))
    }
}

final class AppStoreLinksTests: XCTestCase {
    func testLinksNeedARealAppID() {
        XCTAssertNil(AppStoreLinks.appPageURL(appID: ""))
        XCTAssertNil(AppStoreLinks.writeReviewURL(appID: "id6471234567"))
        XCTAssertEqual(AppStoreLinks.appPageURL(appID: "6471234567")?.absoluteString,
                       "https://apps.apple.com/app/id6471234567")
        XCTAssertEqual(AppStoreLinks.writeReviewURL(appID: "6471234567")?.absoluteString,
                       "https://apps.apple.com/app/id6471234567?action=write-review")
    }
}
