package com.piotrgebski.stackandblast

import com.piotrgebski.stackandblast.engine.PieceGenerator
import com.piotrgebski.stackandblast.model.DailyChallengeDate
import com.piotrgebski.stackandblast.model.GameConstants
import com.piotrgebski.stackandblast.model.PieceDefinitions
import java.time.Instant
import java.time.ZoneId
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PieceGeneratorTest {
    @Test fun categoryWeightsAreSplitAcrossShapes() {
        for (category in PieceDefinitions.Category.entries) {
            val total = PieceDefinitions.all.filter { it.category == category }.sumOf(PieceDefinitions::spawnWeight)
            assertEquals(category.weight, total, 1e-9)
        }
    }

    @Test fun randomPieceSizesMatchDesignedDistribution() {
        val generator = PieceGenerator().apply { setSeed(12345uL) }
        val draws = 60_000
        val counts = IntArray(6)
        repeat(draws) { counts[generator.randomTemplate().cells.size] += 1 }
        listOf(0.10, 0.15, 0.30, 0.30, 0.15).forEachIndexed { index, share ->
            assertEquals("${index + 1}-cell pieces", share, counts[index + 1].toDouble() / draws, 0.01)
        }
    }

    @Test fun everyTrayHasABigPiece() {
        val generator = PieceGenerator().apply { setSeed(7uL) }
        repeat(500) {
            val tray = generator.generateTray()
            assertEquals(GameConstants.PIECES_PER_TRAY, tray.size)
            assertTrue(tray.any { !it.isPowerUp && it.cellCount >= 3 })
        }
    }

    // Dates

    private val utc = ZoneId.of("UTC")

    @Test fun keyIgnoresDeviceCalendarAndDigits() {
        val before = Locale.getDefault()
        try {
            for (tag in listOf("en-US", "th-TH-u-ca-buddhist", "ar-EG-u-nu-arab")) {
                Locale.setDefault(Locale.forLanguageTag(tag))
                assertEquals("2026-09-24", DailyChallengeDate.key(Instant.ofEpochSecond(1_790_251_200), utc))
            }
        } finally {
            Locale.setDefault(before)
        }
    }

    @Test fun keyUsesLocalDay() {
        val lateEvening = Instant.ofEpochSecond(1_790_292_600) // 23:30 UTC
        assertEquals("2026-09-24", DailyChallengeDate.key(lateEvening, utc))
        assertEquals("2026-09-25", DailyChallengeDate.key(lateEvening, ZoneId.of("Asia/Tokyo")))
    }

    @Test fun dayBefore() {
        assertEquals("2028-02-29", DailyChallengeDate.dayBefore("2028-03-01"))
        assertEquals("2026-12-31", DailyChallengeDate.dayBefore("2027-01-01"))
        assertNull(DailyChallengeDate.dayBefore(""))
    }
}
