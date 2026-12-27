package com.piotrgebski.stackandblast.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.CardGiftcard
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.EmojiEvents
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.SportsEsports
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.Verified
import androidx.compose.material.icons.rounded.Whatshot
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.piotrgebski.stackandblast.AppContainer
import com.piotrgebski.stackandblast.R
import com.piotrgebski.stackandblast.data.Achievement
import com.piotrgebski.stackandblast.data.Missions
import com.piotrgebski.stackandblast.data.Skin
import com.piotrgebski.stackandblast.data.Skins
import com.piotrgebski.stackandblast.model.BlockColor
import com.piotrgebski.stackandblast.model.DailyMission
import com.piotrgebski.stackandblast.model.GameConstants
import com.piotrgebski.stackandblast.model.GameMode
import com.piotrgebski.stackandblast.model.grouped
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import kotlinx.coroutines.delay

// region Skins

/** Choose a look for the blocks, or buy one with coins. */
@Composable
fun SkinsPage(app: AppContainer, onBack: () -> Unit) = Page(R.string.skins, onBack, trailing = { Chip { Coins(app.wallet.coins) } }) {
    LazyVerticalGrid(
        GridCells.Adaptive(154.dp), Modifier.widthIn(max = 720.dp).fillMaxSize(), contentPadding = PaddingValues(16.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp),
    ) { items(Skins.all, key = { it.id }) { SkinCard(app, it) } }
}

@Composable
private fun SkinCard(app: AppContainer, skin: Skin) {
    val isUnlocked = app.skins.isUnlocked(skin)
    val isActive = app.skins.active === skin
    val shape = RoundedCornerShape(20.dp)
    Column(
        Modifier.clip(shape).candyCard(border = if (isActive) Gold else Color.White.copy(alpha = 0.1f))
            .clickable(enabled = isUnlocked, role = Role.RadioButton) { app.settings.skinId = skin.id }
            .semantics { selected = isActive }.fillMaxWidth().heightIn(min = 166.dp).padding(12.dp),
        Arrangement.spacedBy(8.dp), Alignment.CenterHorizontally,
    ) {
        Column(Modifier.alpha(if (isUnlocked || skin.price != null) 1f else 0.5f), Arrangement.spacedBy(4.dp)) {
            for (row in skin.colors.toList().chunked(3)) {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) { for (color in row) CandyBlock(color, 28.dp) }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
            GameText(stringResource(skin.title), 16.sp, maxLines = 1)
            if (skin.effect != null) Icon(Icons.Rounded.AutoAwesome, stringResource(R.string.animated), Modifier.size(16.dp), Gold)
        }
        when {
            isActive -> Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.CheckCircle, null, Modifier.size(17.dp), Mint)
                GameText(stringResource(R.string.skin_active), 13.sp, color = Mint, weight = FontWeight.Bold)
            }
            isUnlocked -> GameText(stringResource(R.string.skin_select), 13.sp, color = Muted, weight = FontWeight.Bold)
            skin.price != null -> {
                val canAfford = app.wallet.coins >= skin.price
                val spoken = stringResource(R.string.skin_buy, stringResource(skin.title), skin.price)
                ChunkyButton({ app.skins.buy(skin) }, ButtonColors.GoldBar, corner = 13.dp, depth = 4.dp, enabled = canAfford, label = spoken) {
                    Box(Modifier.padding(horizontal = 18.dp, vertical = 5.dp)) { Coins(skin.price, 15.sp, color = Cocoa) }
                }
            }
            else -> Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Lock, null, Modifier.size(14.dp), Muted)
                GameText(skin.condition(), 12.sp, color = Muted, weight = FontWeight.Bold, align = TextAlign.Center)
            }
        }
    }
}

/** How to unlock a skin that isn't for sale. */
@Composable
private fun Skin.condition(): String {
    val locale = currentLocale()
    return when {
        score > 0 && blasts > 0 -> stringResource(R.string.unlock_score_blasts, score.grouped(locale), blasts)
        score > 0 -> stringResource(R.string.unlock_score, score.grouped(locale))
        blasts > 0 -> stringResource(R.string.unlock_blasts, blasts)
        else -> stringResource(R.string.unlock_games, games)
    }
}

private val Skin.title: Int
    get() = when (id) {
        "neon" -> R.string.skin_neon
        "pastel" -> R.string.skin_pastel
        "retro" -> R.string.skin_retro
        "monochrome" -> R.string.skin_monochrome
        "galaxy" -> R.string.skin_galaxy
        "ocean" -> R.string.skin_ocean
        "sunset" -> R.string.skin_sunset
        "forest" -> R.string.skin_forest
        "candy" -> R.string.skin_candy
        "ice" -> R.string.skin_ice
        "holographic" -> R.string.skin_holographic
        "lava" -> R.string.skin_lava
        "arctic" -> R.string.skin_arctic
        "sakura" -> R.string.skin_sakura
        "midnight" -> R.string.skin_midnight
        "tropical" -> R.string.skin_tropical
        "ember" -> R.string.skin_ember
        "prismatic" -> R.string.skin_prismatic
        "void" -> R.string.skin_void
        else -> R.string.skin_default
    }

// endregion
// region Achievements

/** All achievements with their rewards. */
@Composable
fun AchievementsPage(app: AppContainer, onBack: () -> Unit) = Page(
    R.string.achievements, onBack, trailing = { Badge("${app.achievements.unlockedCount}/${Achievement.entries.size}") },
) {
    PageColumn {
        for (achievement in Achievement.entries) {
            val isUnlocked = app.achievements.isUnlocked(achievement)
            Row(
                Modifier.fillMaxWidth().candyCard(border = if (isUnlocked) Gold.copy(alpha = 0.6f) else Color.White.copy(alpha = 0.1f))
                    .padding(14.dp).semantics(mergeDescendants = true) { },
                Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
            ) {
                Icon(if (isUnlocked) Icons.Rounded.EmojiEvents else Icons.Rounded.Lock, null, Modifier.size(30.dp), if (isUnlocked) Gold else Muted)
                Column(Modifier.weight(1f)) {
                    GameText(stringResource(achievement.title), 17.sp)
                    GameText(stringResource(achievement.description), 14.sp, color = Muted, weight = FontWeight.Bold)
                }
                if (isUnlocked) GameText(stringResource(R.string.earned), 14.sp, color = Mint) else Coins(achievement.reward, 15.sp, prefix = "+")
            }
        }
    }
}

val Achievement.title: Int
    get() = when (this) {
        Achievement.FIRST_BLAST -> R.string.ach_first_blast
        Achievement.CHAIN_MASTER -> R.string.ach_chain_master
        Achievement.CENTURION -> R.string.ach_centurion
        Achievement.SPEED_DEMON -> R.string.ach_speed_demon
        Achievement.MARATHONER -> R.string.ach_marathoner
        Achievement.HIGH_ROLLER -> R.string.ach_high_roller
        Achievement.BLAST_LEGEND -> R.string.ach_blast_legend
        Achievement.PIECE_MASTER -> R.string.ach_piece_master
        Achievement.CASCADE_KING -> R.string.ach_cascade_king
        Achievement.FIVE_THOUSAND -> R.string.ach_five_thousand
    }

private val Achievement.description: Int
    get() = when (this) {
        Achievement.FIRST_BLAST -> R.string.ach_first_blast_text
        Achievement.CHAIN_MASTER -> R.string.ach_chain_master_text
        Achievement.CENTURION -> R.string.ach_centurion_text
        Achievement.SPEED_DEMON -> R.string.ach_speed_demon_text
        Achievement.MARATHONER -> R.string.ach_marathoner_text
        Achievement.HIGH_ROLLER -> R.string.ach_high_roller_text
        Achievement.BLAST_LEGEND -> R.string.ach_blast_legend_text
        Achievement.PIECE_MASTER -> R.string.ach_piece_master_text
        Achievement.CASCADE_KING -> R.string.ach_cascade_king_text
        Achievement.FIVE_THOUSAND -> R.string.ach_five_thousand_text
    }

// endregion
// region Stats

/** Lifetime numbers and personal bests. */
@Composable
fun StatsPage(app: AppContainer, onBack: () -> Unit, onAchievements: () -> Unit) = Page(R.string.stats, onBack) {
    val stats = app.stats
    val locale = currentLocale()
    PageColumn {
        val cards = listOf(
            Triple(R.string.stat_games, stats.gamesPlayed.grouped(locale), Icons.Rounded.SportsEsports),
            Triple(R.string.stat_score, stats.totalScore.grouped(locale), Icons.Rounded.Star),
            Triple(R.string.stat_blasts, stats.totalBlasts.grouped(locale), Icons.Rounded.Whatshot),
            Triple(R.string.stat_pieces, stats.totalPieces.grouped(locale), Icons.Rounded.GridView),
            Triple(R.string.stat_combo, "×${stats.highestCombo}", Icons.Rounded.Bolt),
            Triple(R.string.stat_best, stats.highestScore.grouped(locale), Icons.Rounded.EmojiEvents),
            Triple(R.string.stat_earned, app.wallet.totalEarned.grouped(locale), Icons.Rounded.CardGiftcard),
            Triple(R.string.stat_spent, app.wallet.totalSpent.grouped(locale), Icons.Rounded.Palette),
        )
        for (row in cards.chunked(2)) Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            for ((label, value, icon) in row) {
                Column(
                    Modifier.weight(1f).candyCard().padding(12.dp).semantics(mergeDescendants = true) { },
                    Arrangement.spacedBy(2.dp), Alignment.CenterHorizontally,
                ) {
                    Icon(icon, null, Modifier.size(24.dp), Crown)
                    GameText(value, 23.sp, maxLines = 1, fit = true)
                    GameText(stringResource(label), 13.sp, color = Muted, weight = FontWeight.Bold, align = TextAlign.Center)
                }
            }
        }
        Column(Modifier.fillMaxWidth().candyCard().padding(16.dp), Arrangement.spacedBy(10.dp)) {
            GameText(stringResource(R.string.high_scores), 17.sp, Modifier.semantics { heading() })
            for (size in GameConstants.gridSizes) {
                BestRow(Icons.Rounded.GridView, stringResource(R.string.classic_size, size, size), app.scores.best(GameMode.CLASSIC, size).grouped(locale))
            }
            BestRow(Icons.Rounded.CalendarMonth, stringResource(R.string.daily_challenge), app.scores.best(GameMode.DAILY_CHALLENGE, 9).grouped(locale))
            BestRow(Icons.Rounded.Bolt, stringResource(R.string.blast_rush), app.scores.best(GameMode.BLAST_RUSH, 9).grouped(locale))
            BestRow(Icons.Rounded.Verified, stringResource(R.string.stat_dailies), app.daily.totalCompleted.grouped(locale))
        }
        WideButton(stringResource(R.string.achievements_button), Icons.Rounded.EmojiEvents, ButtonColors.Purple, onClick = onAchievements)
    }
}

@Composable
private fun BestRow(icon: ImageVector, label: String, value: String) {
    Row(Modifier.fillMaxWidth().semantics(mergeDescendants = true) { }, Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
        Icon(icon, null, Modifier.size(20.dp), Crown)
        GameText(label, 15.sp, Modifier.weight(1f), weight = FontWeight.Bold)
        GameText(value, 17.sp)
    }
}

// endregion
// region Missions

/** Today's three missions. */
@Composable
fun MissionsPage(app: AppContainer, onBack: () -> Unit) = Page(R.string.missions, onBack) {
    val missions = app.missions
    var left by remember { mutableStateOf(untilMidnight()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(10_000)
            left = untilMidnight()
            missions.refreshIfNewDay()
        }
    }
    PageColumn {
        GameText(stringResource(R.string.missions_left, left.toHours().toInt(), (left.toMinutes() % 60).toInt()), 15.sp, color = Muted, weight = FontWeight.Bold)
        missions.missions.forEachIndexed { index, mission ->
            MissionRow(missions.isCompleted(index), missionTitle(mission), missions.progress[index], mission.target, mission.reward)
        }
        MissionRow(missions.bonusAwarded, stringResource(R.string.missions_all), missions.completedCount, missions.missions.size, Missions.ALL_COMPLETE_BONUS)
        GameText(stringResource(R.string.missions_note), 14.sp, color = Muted, weight = FontWeight.Bold)
    }
}

private fun untilMidnight(): Duration = Duration.between(LocalDateTime.now(), LocalDate.now().plusDays(1).atStartOfDay())

@Composable
private fun MissionRow(isDone: Boolean, title: String, progress: Int, target: Int, reward: Int) {
    val locale = currentLocale()
    Row(
        Modifier.fillMaxWidth().candyCard(border = if (isDone) Mint.copy(alpha = 0.7f) else Color.White.copy(alpha = 0.1f))
            .padding(14.dp).semantics(mergeDescendants = true) { },
        Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
    ) {
        Icon(if (isDone) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked, null, Modifier.size(28.dp), if (isDone) Mint else Muted)
        Column(Modifier.weight(1f), Arrangement.spacedBy(6.dp)) {
            GameText(title, 16.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f).height(8.dp).background(Color.White.copy(alpha = 0.15f), CircleShape)) {
                    Box(Modifier.fillMaxHeight().fillMaxWidth(progress.toFloat() / target).background(if (isDone) Mint else Gold, CircleShape))
                }
                GameText("${progress.grouped(locale)}/${target.grouped(locale)}", 13.sp, color = Muted, weight = FontWeight.Bold)
            }
        }
        Coins(reward, 15.sp, prefix = "+")
    }
}

/** What a mission asks for. */
@Composable
fun missionTitle(mission: DailyMission): String {
    val target = mission.target
    val locale = currentLocale()
    return when (mission.kind) {
        DailyMission.Kind.BLAST_COLOR -> pluralStringResource(
            when (mission.color ?: BlockColor.BLUE) {
                BlockColor.CORAL -> R.plurals.mission_coral
                BlockColor.BLUE -> R.plurals.mission_blue
                BlockColor.PURPLE -> R.plurals.mission_purple
                BlockColor.GREEN -> R.plurals.mission_green
                BlockColor.YELLOW -> R.plurals.mission_yellow
                BlockColor.PINK -> R.plurals.mission_pink
            }, target, target,
        )
        DailyMission.Kind.BLASTS -> pluralStringResource(R.plurals.mission_blasts, target, target)
        DailyMission.Kind.BIG_BLAST -> stringResource(R.string.mission_big_blast, target)
        DailyMission.Kind.COMBO -> stringResource(R.string.mission_combo, target)
        DailyMission.Kind.SCORE -> stringResource(R.string.mission_score, target.grouped(locale))
        DailyMission.Kind.PIECES -> pluralStringResource(R.plurals.mission_pieces, target, target)
        DailyMission.Kind.POWER_UPS -> pluralStringResource(R.plurals.mission_power_ups, target, target)
        DailyMission.Kind.PLAY_BLAST_RUSH -> stringResource(R.string.mission_blast_rush)
        DailyMission.Kind.FINISH_DAILY -> stringResource(R.string.mission_daily)
    }
}

// endregion
