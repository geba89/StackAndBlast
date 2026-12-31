package com.piotrgebski.stackandblast.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Help
import androidx.compose.material.icons.rounded.BarChart
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.Checklist
import androidx.compose.material.icons.rounded.EmojiEvents
import androidx.compose.material.icons.rounded.Leaderboard
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.SmartDisplay
import androidx.compose.material.icons.rounded.Verified
import androidx.compose.material.icons.rounded.WorkspacePremium
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.piotrgebski.stackandblast.AppContainer
import com.piotrgebski.stackandblast.R
import com.piotrgebski.stackandblast.data.DailyProgress
import com.piotrgebski.stackandblast.model.GameConstants
import com.piotrgebski.stackandblast.model.GameMode
import com.piotrgebski.stackandblast.model.grouped

/** The main menu. */
@Composable
fun MenuScreen(app: AppContainer, onPlay: (GameMode) -> Unit, onOpen: (Screen) -> Unit) {
    LaunchedEffect(Unit) { app.missions.refreshIfNewDay() }
    val saved = app.savedGames.scores
    val locale = currentLocale()
    Box(Modifier.fillMaxSize()) {
        CandyBackground()
        FloatingBlocks()
        LimitedFontScale {
            Column(Modifier.fillMaxSize().safeDrawingPadding(), horizontalAlignment = Alignment.CenterHorizontally) {
                Row(
                    Modifier.widthIn(max = 640.dp).fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp),
                    Arrangement.spacedBy(8.dp), Alignment.CenterVertically,
                ) {
                    // The level opens the skins it unlocks
                    LevelChip(app.level, Modifier.clip(CircleShape).clickable { onOpen(Screen.SKINS) })
                    Spacer(Modifier.weight(1f))
                    IconButton(Icons.Rounded.Leaderboard, stringResource(R.string.leaderboards), size = 40.dp, onClick = app.leaderboards::show)
                    IconButton(Icons.Rounded.EmojiEvents, stringResource(R.string.achievements), size = 40.dp) { onOpen(Screen.ACHIEVEMENTS) }
                    IconButton(Icons.Rounded.Palette, stringResource(R.string.skins), size = 40.dp) { onOpen(Screen.SKINS) }
                    IconButton(Icons.Rounded.BarChart, stringResource(R.string.stats), size = 40.dp) { onOpen(Screen.STATS) }
                    IconButton(Icons.Rounded.Settings, stringResource(R.string.settings), size = 40.dp) { onOpen(Screen.SETTINGS) }
                }
                // The logo takes what the buttons leave, and on a small screen the buttons scroll
                BoxWithConstraints(Modifier.widthIn(max = 500.dp).weight(1f).padding(horizontal = 20.dp)) {
                    val room = maxHeight
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Logo(Modifier.fillMaxWidth().weight(1f))
                        Row(Modifier.padding(vertical = 8.dp), Arrangement.spacedBy(10.dp)) {
                            val best = app.scores.best(GameMode.CLASSIC, app.settings.gridSize)
                            if (best > 0) Chip {
                                Icon(Icons.Rounded.WorkspacePremium, null, Modifier.size(17.dp), Crown)
                                GameText(stringResource(R.string.best_score, best.grouped(locale)), 14.sp, color = Crown, weight = FontWeight.ExtraBold)
                            }
                            if (app.daily.streak > 0) Streak(app.daily.streak)
                        }
                        Column(
                            Modifier.heightIn(max = room * 0.68f).verticalScroll(rememberScrollState()).padding(bottom = 10.dp),
                            Arrangement.spacedBy(10.dp),
                        ) { Buttons(app, saved[GameMode.CLASSIC]?.grouped(locale), onPlay, onOpen) }
                    }
                }
            }
        }
    }
}

@Composable
private fun Buttons(app: AppContainer, savedScore: String?, onPlay: (GameMode) -> Unit, onOpen: (Screen) -> Unit) {
    val saved = app.savedGames.scores
    // Brand-new players learn by doing first
    val isNew = !app.settings.hasCompletedTutorial && app.stats.gamesPlayed == 0
    MenuButton(
        Icons.Rounded.PlayArrow, stringResource(if (savedScore != null) R.string.continue_title else R.string.play),
        when {
            savedScore != null -> stringResource(R.string.play_saved, savedScore)
            isNew -> stringResource(R.string.play_new)
            else -> stringResource(R.string.play_classic_text)
        },
        ButtonColors.Green, isBig = true,
    ) { onPlay(if (isNew && savedScore == null) GameMode.TUTORIAL else GameMode.CLASSIC) }

    val canContinueDaily = saved[GameMode.DAILY_CHALLENGE] != null
    val isDailyDone = app.daily.isPlayedToday && !canContinueDaily
    MenuButton(
        if (isDailyDone) Icons.Rounded.Verified else Icons.Rounded.CalendarMonth,
        stringResource(if (isDailyDone) R.string.daily_done else R.string.daily_challenge_title),
        when {
            isDailyDone -> stringResource(R.string.daily_done_text)
            canContinueDaily -> stringResource(R.string.continue_run)
            else -> stringResource(R.string.daily_text, GameConstants.DAILY_CHALLENGE_SECONDS.toInt())
        },
        ButtonColors.Blue, tag = if (isDailyDone || canContinueDaily) null else stringResource(R.string.new_tag), enabled = !isDailyDone,
    ) { onPlay(GameMode.DAILY_CHALLENGE) }

    MenuButton(
        Icons.Rounded.Bolt, stringResource(R.string.blast_rush_title),
        if (saved[GameMode.BLAST_RUSH] != null) stringResource(R.string.continue_run)
        else stringResource(R.string.blast_rush_text, GameConstants.BLAST_RUSH_SECONDS.toInt(), GameConstants.BLAST_RUSH_BONUS_PER_BLAST.toInt()),
        ButtonColors.Orange,
    ) { onPlay(GameMode.BLAST_RUSH) }

    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        SmallButton(
            Icons.Rounded.Checklist, stringResource(R.string.missions_title), Modifier.weight(1f),
            badge = "${app.missions.completedCount}/${app.missions.missions.size}",
        ) { onOpen(Screen.MISSIONS) }
        SmallButton(Icons.AutoMirrored.Rounded.Help, stringResource(R.string.how_to_play), Modifier.weight(1f)) { onPlay(GameMode.TUTORIAL) }
    }
    if (app.daily.isBonusAvailable) {
        ChunkyButton({ app.ads.showRewarded(app.daily::claimBonus) }, ButtonColors.Glass, Modifier.fillMaxWidth(), corner = 16.dp, depth = 4.dp) {
            Row(Modifier.heightIn(min = 46.dp).padding(horizontal = 16.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                Icon(Icons.Rounded.SmartDisplay, null, Modifier.size(20.dp), Color.White)
                GameText(stringResource(R.string.bonus_ad, DailyProgress.BONUS_XP), 15.sp, Modifier.weight(1f), maxLines = 1, fit = true)
            }
        }
    }
}

@Composable
private fun MenuButton(
    icon: ImageVector, title: String, text: String, colors: ButtonColors, isBig: Boolean = false,
    tag: String? = null, enabled: Boolean = true, onClick: () -> Unit,
) {
    ChunkyButton(onClick, colors, Modifier.fillMaxWidth(), corner = 22.dp, depth = 6.dp, enabled = enabled) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = if (isBig) 76.dp else 62.dp).padding(horizontal = 18.dp, vertical = 5.dp),
            Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
        ) {
            Icon(icon, null, Modifier.size(if (isBig) 38.dp else 29.dp), Color.White)
            Column(Modifier.weight(1f)) {
                GameText(title, if (isBig) 27.sp else 20.sp, maxLines = 1, fit = true)
                GameText(text, 13.sp, weight = FontWeight.Bold, maxLines = 1, fit = true)
            }
            if (tag != null) Badge(tag)
        }
    }
}

@Composable
private fun SmallButton(icon: ImageVector, title: String, modifier: Modifier, badge: String? = null, onClick: () -> Unit) {
    ChunkyButton(onClick, ButtonColors.Glass, modifier, corner = 18.dp) {
        Row(Modifier.heightIn(min = 50.dp).padding(horizontal = 10.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
            Icon(icon, null, Modifier.size(21.dp), Color.White)
            GameText(title, 15.sp, Modifier.weight(1f, fill = false), maxLines = 1, fit = true)
            if (badge != null) Badge(badge)
        }
    }
}
