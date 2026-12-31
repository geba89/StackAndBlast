import Foundation
import Observation
import StoreKit

/// What players bought in versions before 1.2. Nothing is sold any more, but whoever paid
/// for "Remove Ads" or a skin keeps it — on new devices too.
@Observable
final class PurchaseHistory {

    static let shared = PurchaseHistory()

    private enum Product {
        static let removeAds = "com.piotrgebski.StackAndBlast.removeAds"
        static let starterBundle = "com.piotrgebski.StackAndBlast.starterBundle"
        static let neonSkin = "com.piotrgebski.StackAndBlast.skinBundle.neon"
        static let galaxySkin = "com.piotrgebski.StackAndBlast.skinBundle.galaxy"
        /// Consumables: coins still owed if a purchase was interrupted. Paid as XP since 1.3.
        static let coins = ["com.piotrgebski.StackAndBlast.coinPack.small": 500,
                            "com.piotrgebski.StackAndBlast.coinPack.large": 3000,
                            starterBundle: 1000]
    }

    private let defaults = UserDefaults.standard

    /// Product IDs of the lasting purchases this player owns.
    private var owned: Set<String> {
        didSet { defaults.set(Array(owned), forKey: "iap_ownedProducts") }
    }

    var hasRemovedAds: Bool { owned.contains(Product.removeAds) || owned.contains(Product.starterBundle) }

    func ownsSkin(_ skinID: String) -> Bool {
        switch skinID {
        case "neon": return owned.contains(Product.neonSkin)
        case "galaxy": return owned.contains(Product.galaxySkin)
        default: return false
        }
    }

    private init() {
        // Take over what 1.1 and older stored
        var known = Set(defaults.stringArray(forKey: "iap_ownedProducts") ?? [])
        if defaults.bool(forKey: "iap_hasRemovedAds") { known.insert(Product.removeAds) }
        if defaults.bool(forKey: "iap_hasStarterBundle") { known.insert(Product.starterBundle) }
        known.formUnion(defaults.stringArray(forKey: "iap_purchasedSkinBundles") ?? [])
        owned = known
        // The old flags must not bring a refunded purchase back on the next launch
        for key in ["iap_hasRemovedAds", "iap_hasStarterBundle", "iap_purchasedSkinBundles"] {
            defaults.removeObject(forKey: key)
        }
        defaults.set(Array(known), forKey: "iap_ownedProducts")
    }

    /// Check purchases with the App Store and keep listening for changes. Call once at launch.
    func start() {
        Task { await refresh() }
        Task {
            // Also delivers purchases that an earlier version never finished
            for await result in Transaction.updates {
                guard case .verified(let transaction) = result else { continue }
                await handle(transaction)
                await transaction.finish()
            }
        }
    }

    /// "Restore Purchases". Returns whether there is anything to restore, or `nil` if the
    /// App Store couldn't be reached (or the player cancelled signing in).
    func restore() async -> Bool? {
        do { try await AppStore.sync() } catch { return nil }
        await refresh()
        return !owned.isEmpty
    }

    @MainActor
    private func refresh() async {
        var current = Set<String>()
        for await result in Transaction.currentEntitlements {
            if case .verified(let transaction) = result { current.insert(transaction.productID) }
        }
        // Take something away only on proof of a refund — an empty answer may just mean the
        // App Store isn't signed in
        for productID in owned.subtracting(current) {
            if case .verified(let latest)? = await Transaction.latest(for: productID), latest.revocationDate != nil {
                owned.remove(productID)
            }
        }
        owned.formUnion(current)
    }

    @MainActor
    private func handle(_ transaction: Transaction) {
        guard transaction.revocationDate == nil else {
            owned.remove(transaction.productID)
            return
        }
        if transaction.productType == .nonConsumable { owned.insert(transaction.productID) }

        // Pay once per transaction, even if the app was killed before it was finished
        guard let coins = Product.coins[transaction.productID] else { return }
        var paid = defaults.stringArray(forKey: "iap_paidTransactions") ?? []
        let id = String(transaction.id)
        guard !paid.contains(id) else { return }
        paid.append(id)
        defaults.set(paid, forKey: "iap_paidTransactions")
        // Worth the same as coins that were bought but never spent before the update
        LevelManager.shared.earn(LevelManager.xpFromCoins(balance: coins, earned: coins), source: "iap")
    }
}
