package com.piotrgebski.stackandblast.model

import java.text.NumberFormat
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale

/**
 * The "which day is it?" key, e.g. `"2026-09-24"`. It seeds the daily pieces, so it must be the
 * same on every device: always the Gregorian calendar and ASCII digits, whatever the phone's
 * language. ([LocalDate.toString] is defined that way; a locale-aware formatter isn't.)
 */
object DailyChallengeDate {
    fun key(instant: Instant = Instant.now(), zone: ZoneId = ZoneId.systemDefault()): String =
        instant.atZone(zone).toLocalDate().toString()

    /** The day before [key], or `null` if [key] isn't a date. */
    fun dayBefore(key: String): String? =
        runCatching { LocalDate.parse(key).minusDays(1).toString() }.getOrNull()
}

/** Medal for a Daily Challenge score. */
enum class DailyTier(val minimumScore: Int, val coins: Int, val medal: String) {
    BRONZE(0, 50, "🥉"),
    SILVER(1000, 100, "🥈"),
    GOLD(2000, 200, "🥇");

    companion object {
        fun forScore(score: Int): DailyTier = entries.last { score >= it.minimumScore }
    }
}

/**
 * Spoiler-free summary of a Daily Challenge to share. Everyone had the same pieces, so friends can
 * compare how they blasted:
 *
 *     Stack & Blast Daily 2026-09-24 🥇
 *     💥 2,450 · best combo ×3
 *     🟦🟦🟪🟥🟩🟨🟦🟧
 */
object DailyChallengeShare {
    private const val SQUARES_PER_LINE = 8
    private const val MAX_SQUARES = 24

    /**
     * @param title name of the game and the day, e.g. "Stack & Blast Daily 2026-09-24"
     * @param blastColors colour of every regular blast, in the order they happened
     * @param comboText,moreText translated versions of the two phrases with a number in them
     */
    fun text(
        title: String,
        score: Int,
        bestCombo: Int,
        medal: String?,
        blastColors: List<BlockColor>,
        locale: Locale = Locale.getDefault(),
        comboText: (Int) -> String = { "best combo ×$it" },
        moreText: (Int) -> String = { "+$it more blasts" },
    ): String = buildList {
        add(title + (medal?.let { " $it" } ?: ""))
        add("💥 ${score.grouped(locale)}" + if (bestCombo >= 2) " · ${comboText(bestCombo)}" else "")
        blastColors.take(MAX_SQUARES).chunked(SQUARES_PER_LINE)
            .forEach { line -> add(line.joinToString("") { it.shareSquare }) }
        if (blastColors.size > MAX_SQUARES) add(moreText(blastColors.size - MAX_SQUARES))
    }.joinToString("\n")
}

/** Closest square emoji. There is no pink one, so pink uses red. */
val BlockColor.shareSquare: String
    get() = when (this) {
        BlockColor.CORAL -> "🟧"
        BlockColor.BLUE -> "🟦"
        BlockColor.PURPLE -> "🟪"
        BlockColor.GREEN -> "🟩"
        BlockColor.YELLOW -> "🟨"
        BlockColor.PINK -> "🟥"
    }

/** "2,450", grouped the way the player's language does it. */
fun Int.grouped(locale: Locale = Locale.getDefault()): String = NumberFormat.getIntegerInstance(locale).format(this)
