package com.piotrgebski.stackandblast.data

import com.piotrgebski.stackandblast.services.Analytics

/** Extra movement of the blocks in some skins. */
enum class SkinEffect {
    /** The colours slowly run through the rainbow. */
    COLOR_SHIFT,

    /** A frosty glint. */
    SHIMMER,

    /** Flickers like fire. */
    EMBER,

    /** A pulsing neon outline. */
    NEON_PULSE,
}

/**
 * A look for the blocks. Skins are only cosmetic: free ones are unlocked by playing, the others
 * cost coins, which are also earned by playing.
 *
 * @property colors,darkColors ARGB, in the order of the block colours
 */
class Skin(
    val id: String, val colors: IntArray, val darkColors: IntArray,
    val games: Int = 0, val score: Int = 0, val blasts: Int = 0,
    val price: Int? = null, val effect: SkinEffect? = null,
    val gridLight: Int? = null, val gridDark: Int? = null,
)

/** All skins, and which ones the player owns. */
class Skins(
    private val store: KeyValueStore, private val settings: Settings, private val stats: Stats,
    private val wallet: Wallet, private val analytics: Analytics,
) {
    private var purchased by store.string("skins_purchased")

    val active: Skin get() = all.firstOrNull { it.id == settings.skinId } ?: all[0]

    fun isUnlocked(skin: Skin): Boolean =
        if (skin.price != null) skin.id in purchased.split(",")
        else stats.gamesPlayed >= skin.games && stats.highestScore >= skin.score && stats.totalBlasts >= skin.blasts

    /** Buy [skin] with coins and put it on. Returns `false` if there aren't enough. */
    fun buy(skin: Skin): Boolean {
        val price = skin.price ?: return false
        if (isUnlocked(skin) || !wallet.spend(price)) return false
        purchased = (purchased.split(",").filter(String::isNotEmpty) + skin.id).joinToString(",")
        settings.skinId = skin.id
        analytics.log("skin_unlocked", "id" to skin.id)
        return true
    }

    companion object {
        /** In the order they are shown. Converted from `SkinManager.swift`. */
        val all: List<Skin> = listOf(
            Skin(
                "default",
                palette(0xFFFF6A4D, 0xFF2F9BFF, 0xFF9B5CFF, 0xFF1FD18B, 0xFFFFC53D, 0xFFFF5FA8),
                palette(0xB2FF6A4D, 0xB22F9BFF, 0xB29B5CFF, 0xB21FD18B, 0xB2FFC53D, 0xB2FF5FA8),
            ),
            Skin(
                "neon",
                palette(0xFFFF3366, 0xFF00CCFF, 0xFFCC33FF, 0xFF33FF66, 0xFFFFFF33, 0xFFFF33CC),
                palette(0xFFCC1A33, 0xFF0099CC, 0xFF991ACC, 0xFF1ACC33, 0xFFCCCC1A, 0xFFCC1A99),
                games = 10,
            ),
            Skin(
                "pastel",
                palette(0xFFFFB5B5, 0xFFB5D4FF, 0xFFD4B5FF, 0xFFB5FFD4, 0xFFFFF5B5, 0xFFFFB5E0),
                palette(0xFFD98C8C, 0xFF8CADD9, 0xFFAD8CD9, 0xFF8CD9AD, 0xFFD9CC8C, 0xFFD98CBA),
                score = 1000,
            ),
            Skin(
                "retro",
                palette(0xFFCC4400, 0xFF0044CC, 0xFF660099, 0xFF006633, 0xFFCC9900, 0xFF990066),
                palette(0xFF992600, 0xFF002699, 0xFF400066, 0xFF00401A, 0xFF996600, 0xFF660040),
                blasts = 100,
            ),
            Skin(
                "monochrome",
                palette(0xFFE0E0E0, 0xFFB0B0B0, 0xFF808080, 0xFFBFBFBF, 0xFFD1D1D1, 0xFF8F8F8F),
                palette(0xFFB2B2B2, 0xFF808080, 0xFF595959, 0xFF919191, 0xFFA6A6A6, 0xFF666666),
                games = 50,
            ),
            Skin(
                "galaxy",
                palette(0xFFFF6B9E, 0xFF45B8D1, 0xFFDDA0DD, 0xFF98D8C8, 0xFFF7DC6F, 0xFFFF69B4),
                palette(0xFFCC4C73, 0xFF268CA6, 0xFFA673A6, 0xFF66A694, 0xFFBFA64C, 0xFFCC4C8C),
                score = 5000, blasts = 500,
            ),
            Skin(
                "ocean",
                palette(0xFF1AB2CC, 0xFF0080D9, 0xFF4C66BF, 0xFF33BFB2, 0xFF99D9E6, 0xFF6699E6),
                palette(0xFF0F8094, 0xFF005999, 0xFF334787, 0xFF248780, 0xFF6B99A1, 0xFF476BA1),
                price = 200,
            ),
            Skin(
                "sunset",
                palette(0xFFF25933, 0xFFCC4066, 0xFFA6338C, 0xFFFF9933, 0xFFFFCC4C, 0xFFF26680),
                palette(0xFFAB4024, 0xFF8F2E47, 0xFF752463, 0xFFB26B24, 0xFFB28F36, 0xFFAB4759),
                price = 200,
            ),
            Skin(
                "forest",
                palette(0xFF8C592B, 0xFF338C59, 0xFF668040, 0xFF26A64C, 0xFFBFB24C, 0xFF99734C),
                palette(0xFF63401F, 0xFF246340, 0xFF47592E, 0xFF1A7536, 0xFF877D36, 0xFF6B5236),
                price = 300,
            ),
            Skin(
                "candy",
                palette(0xFFFF4C80, 0xFF80BFFF, 0xFFCC66E6, 0xFF8CF28C, 0xFFFFE666, 0xFFFF80CC),
                palette(0xFFB23659, 0xFF5987B2, 0xFF8F47A1, 0xFF63AB63, 0xFFB2A147, 0xFFB2598F),
                price = 300,
            ),
            Skin(
                "ice",
                palette(0xFFD9EBFA, 0xFF99CCF2, 0xFFBFC7EB, 0xFFB2E6E0, 0xFFE6EBF2, 0xFFD1D9F2),
                palette(0xFF99A6B0, 0xFF6B8FAB, 0xFF878CA6, 0xFF7DA19E, 0xFFA1A6AB, 0xFF9499AB),
                price = 400, effect = SkinEffect.SHIMMER,
            ),
            Skin(
                "holographic",
                palette(0xFFFF6680, 0xFF4C99FF, 0xFFB24CE6, 0xFF33E699, 0xFFFFE64C, 0xFFFF66CC),
                palette(0xFFB24759, 0xFF366BB2, 0xFF7D36A1, 0xFF24A16B, 0xFFB2A136, 0xFFB2478F),
                price = 500, effect = SkinEffect.COLOR_SHIFT,
            ),
            Skin(
                "lava",
                palette(0xFFF2331A, 0xFFD9590D, 0xFFB2261A, 0xFFFF8C1A, 0xFFFFBF26, 0xFFE64033),
                palette(0xFFA61F0F, 0xFF993808, 0xFF7A140F, 0xFFB2610F, 0xFFB2851A, 0xFFA1261F),
                price = 300, effect = SkinEffect.EMBER, gridLight = 0xFF381A14.toInt(), gridDark = 0xFF2E120D.toInt(),
            ),
            Skin(
                "arctic",
                palette(0xFFB2E0F2, 0xFF73B8EB, 0xFFA6B2E0, 0xFF8CD9D9, 0xFFD9E6F2, 0xFFBFCCEB),
                palette(0xFF80A6B2, 0xFF4C80A6, 0xFF737A9E, 0xFF619999, 0xFF99A1AB, 0xFF858FA6),
                price = 300, gridLight = 0xFF242E38.toInt(), gridDark = 0xFF1C2630.toInt(),
            ),
            Skin(
                "sakura",
                palette(0xFFFFB8C4, 0xFFD1B2E0, 0xFFE699BF, 0xFFBFE0BF, 0xFFFFEBD1, 0xFFFF9EB8),
                palette(0xFFBF808A, 0xFF947D9E, 0xFFA16B87, 0xFF879E87, 0xFFB2A694, 0xFFB26E80),
                price = 400, gridLight = 0xFF33292B.toInt(), gridDark = 0xFF2B2124.toInt(),
            ),
            Skin(
                "midnight",
                palette(0xFF8C59BF, 0xFF334CB2, 0xFF6633A6, 0xFF4080A6, 0xFFCCC78C, 0xFF994C94),
                palette(0xFF613D85, 0xFF1F337A, 0xFF471F73, 0xFF295973, 0xFF8F8A61, 0xFF6B3366),
                blasts = 200, gridLight = 0xFF1A1A2E.toInt(), gridDark = 0xFF121224.toInt(),
            ),
            Skin(
                "tropical",
                palette(0xFFFF8059, 0xFF00BFCC, 0xFF738CD9, 0xFF1AD973, 0xFFFFD933, 0xFFFF7399),
                palette(0xFFB2593D, 0xFF00858F, 0xFF526199, 0xFF0F994C, 0xFFB29924, 0xFFB2526B),
                price = 400,
            ),
            Skin(
                "ember",
                palette(0xFFE67326, 0xFFBF8C40, 0xFF994C33, 0xFFD9A633, 0xFFFFCC40, 0xFFCC6640),
                palette(0xFFA14C1A, 0xFF856129, 0xFF6B3321, 0xFF997321, 0xFFB28F29, 0xFF8F4729),
                price = 500, effect = SkinEffect.EMBER, gridLight = 0xFF332414.toInt(), gridDark = 0xFF291A0D.toInt(),
            ),
            Skin(
                "prismatic",
                palette(0xFFFF4C4C, 0xFF3380FF, 0xFF9933E6, 0xFF1AE64C, 0xFFFFE61A, 0xFFFF4CB2),
                palette(0xFFB23333, 0xFF2459B2, 0xFF6B24A1, 0xFF0FA133, 0xFFB2A10F, 0xFFB2337D),
                price = 600, effect = SkinEffect.COLOR_SHIFT,
            ),
            Skin(
                "void",
                palette(0xFFE61A4C, 0xFF1A66E6, 0xFF801AD9, 0xFF1AD980, 0xFFD9D91A, 0xFFD91AA6),
                palette(0xFF8C0D2E, 0xFF0D408C, 0xFF4C0D85, 0xFF0D854C, 0xFF85850D, 0xFF850D66),
                price = 750, effect = SkinEffect.NEON_PULSE, gridLight = 0xFF14141A.toInt(), gridDark = 0xFF0D0D12.toInt(),
            ),
        )

        private fun palette(vararg argb: Long): IntArray = IntArray(argb.size) { argb[it].toInt() }
    }
}
