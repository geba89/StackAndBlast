package com.piotrgebski.stackandblast.ui

import android.content.Context
import android.content.Intent
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.EmojiEvents
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Leaderboard
import androidx.compose.material.icons.rounded.LocalFireDepartment
import androidx.compose.material.icons.rounded.MilitaryTech
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.SmartDisplay
import androidx.compose.material.icons.rounded.Stars
import androidx.compose.material.icons.rounded.WorkspacePremium
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.piotrgebski.stackandblast.AppContainer
import com.piotrgebski.stackandblast.R
import com.piotrgebski.stackandblast.game.GameUi
import com.piotrgebski.stackandblast.game.GameViewModel
import com.piotrgebski.stackandblast.model.BlockColor
import com.piotrgebski.stackandblast.model.BoosterType
import com.piotrgebski.stackandblast.model.DailyChallengeShare
import com.piotrgebski.stackandblast.model.DailyTier
import com.piotrgebski.stackandblast.model.GameMode
import com.piotrgebski.stackandblast.model.grouped
import com.piotrgebski.stackandblast.services.ReviewDialog
import kotlinx.coroutines.delay

/** The result of a game, the ad offers, and where to go next. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun GameOverCard(app: AppContainer, game: GameViewModel, ui: GameUi, onMenu: () -> Unit, onStart: (GameMode) -> Unit) {
    val context = LocalContext.current
    val activity = LocalActivity.current
    val locale = currentLocale()
    val isDaily = ui.mode == GameMode.DAILY_CHALLENGE

    // Once ever, at a good moment. A little later, so the player first sees the result.
    LaunchedEffect(Unit) {
        delay(1_500)
        if (activity != null && app.reviewPrompt.shouldAsk(game.isHappyMoment, app.stats.gamesPlayed) && ReviewDialog.show(activity)) {
            app.reviewPrompt.didAsk()
            app.ads.postponeInterstitial()
        }
    }

    Dimmed {
        Column(
            Modifier.widthIn(max = 400.dp).background(CardBrush, RoundedCornerShape(32.dp))
                .border(1.5.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(32.dp))
                .verticalScroll(rememberScrollState()).padding(horizontal = 22.dp, vertical = 20.dp),
            Arrangement.spacedBy(10.dp), Alignment.CenterHorizontally,
        ) {
            OutlinedTitle(
                stringResource(R.string.game_over), 36.sp,
                fill = listOf(Color.White, Color(0xFFE4DEFF)), outline = Color(0xFF2A1B7A), drop = Color(0xFF1A1060),
            )
            GameText(stringResource(R.string.score), 13.sp, color = Muted, weight = FontWeight.ExtraBold)
            OutlinedTitle(ui.score.grouped(locale), 52.sp)
            if (ui.isNewBest) NewBest() else if (ui.bestBefore > 0) {
                Chip(height = 30.dp) {
                    Icon(Icons.Rounded.WorkspacePremium, null, Modifier.size(17.dp), Crown)
                    GameText(stringResource(R.string.best_score, ui.bestBefore.grouped(locale)), 14.sp, color = Crown, weight = FontWeight.ExtraBold)
                }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (ui.xpEarned > 0) Chip { Xp(ui.xpEarned) }
                ui.tier?.let { Medal(it) }
                if (isDaily) Streak(app.daily.streak)
            }
            LevelProgress(app.level)
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), Arrangement.spacedBy(8.dp)) {
                Tile(stringResource(R.string.blasts), "${ui.blasts}", Modifier.weight(1f))
                Tile(stringResource(R.string.best_combo), if (ui.maxCombo > 0) "×${ui.maxCombo}" else "–", Modifier.weight(1f))
                Tile(stringResource(R.string.pieces), "${ui.pieces}", Modifier.weight(1f))
            }
            // Always shown when they apply: without an ad, tapping one says so
            if (ui.mode == GameMode.CLASSIC && !ui.hasContinued) {
                AdOffer(Icons.Rounded.LocalFireDepartment, stringResource(R.string.continue_title), stringResource(R.string.continue_text), ButtonColors.Orange, game::watchAdToContinue)
            }
            if (ui.xpEarned > 0 && !ui.hasDoubledXp) {
                AdOffer(
                    Icons.Rounded.Stars, stringResource(R.string.double_xp),
                    stringResource(R.string.double_xp_text, ui.xpEarned), ButtonColors.Blue, game::watchAdForDoubleXp,
                )
            }
            if (ui.canUse(BoosterType.UNDO)) {
                WideButton(stringResource(R.string.undo_last_move), Icons.AutoMirrored.Rounded.Undo, ButtonColors.Purple, height = 46.dp, size = 16.sp) {
                    game.use(BoosterType.UNDO)
                }
            }
            if (isDaily && !app.settings.reminder) {
                val turnOn = rememberReminderSwitch(app)
                WideButton(stringResource(R.string.remind_me), Icons.Rounded.NotificationsActive, ButtonColors.Purple, height = 46.dp, size = 16.sp) { turnOn(true) }
            }
            // The Daily is once a day, so after it Classic goes on
            WideButton(stringResource(if (isDaily) R.string.play_classic else R.string.play_again), Icons.Rounded.PlayArrow, ButtonColors.Green, height = 56.dp, size = 21.sp) {
                game.leaveFinishedGame { if (isDaily) onStart(GameMode.CLASSIC) else game.start(ui.mode) }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                WideButton(stringResource(R.string.share), Icons.Rounded.Share, ButtonColors.Glass, Modifier.weight(1f), 44.dp, 15.sp) {
                    share(context, shareText(context, ui, game.sharedColors))
                }
                IconButton(Icons.Rounded.Leaderboard, stringResource(R.string.leaderboards), onClick = app.leaderboards::show)
                WideButton(stringResource(R.string.menu), Icons.Rounded.Home, ButtonColors.Glass, Modifier.weight(1f), 44.dp, 15.sp) {
                    game.leaveFinishedGame(onMenu)
                }
            }
        }
    }
}

private fun shareText(context: Context, ui: GameUi, colors: List<BlockColor>): String {
    val locale = context.resources.configuration.locales[0]
    val result = if (ui.mode == GameMode.DAILY_CHALLENGE) {
        DailyChallengeShare.text(
            context.getString(R.string.share_daily, ui.dayKey), ui.score, ui.maxCombo, ui.tier?.medal, colors, locale,
            comboText = { context.getString(R.string.share_combo, it) },
            moreText = { context.getString(R.string.share_more, it) },
        )
    } else {
        context.getString(R.string.share_score, ui.score.grouped(locale))
    }
    return "$result\nhttps://play.google.com/store/apps/details?id=com.piotrgebski.stackandblast"
}

private fun share(context: Context, text: String) {
    val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
    context.startActivity(Intent.createChooser(send, null))
}

@Composable
private fun NewBest() {
    Row(
        Modifier.background(Brush.verticalGradient(listOf(Color(0xFFFFF1A6), Color(0xFFFFC53D))), CircleShape)
            .padding(horizontal = 16.dp, vertical = 6.dp),
        Arrangement.spacedBy(6.dp), Alignment.CenterVertically,
    ) {
        Icon(Icons.Rounded.EmojiEvents, null, Modifier.size(20.dp), Cocoa)
        GameText(stringResource(R.string.new_best), 17.sp, color = Cocoa)
    }
}

@Composable
private fun Medal(tier: DailyTier) {
    val (name, color) = when (tier) {
        DailyTier.BRONZE -> R.string.bronze to Color(0xFFEE9E59)
        DailyTier.SILVER -> R.string.silver to Color(0xFFD9D9D9)
        DailyTier.GOLD -> R.string.gold to Gold
    }
    Chip {
        Icon(Icons.Rounded.MilitaryTech, null, Modifier.size(19.dp), color)
        GameText("${stringResource(name)} · +${tier.xp} XP", 15.sp, color = color)
    }
}

/** Daily Challenges played in a row. */
@Composable
fun Streak(days: Int) = Chip {
    Icon(Icons.Rounded.LocalFireDepartment, null, Modifier.size(18.dp), Flame)
    GameText(stringResource(R.string.daily_streak, days), 14.sp, color = Flame, weight = FontWeight.ExtraBold)
}

@Composable
private fun Tile(label: String, value: String, modifier: Modifier) {
    Column(modifier.fillMaxHeight().candyCard(14.dp).padding(6.dp).semantics(mergeDescendants = true) { }, horizontalAlignment = Alignment.CenterHorizontally) {
        GameText(value, 21.sp, maxLines = 1)
        GameText(label, 11.sp, color = Muted, weight = FontWeight.ExtraBold, align = TextAlign.Center, maxLines = 2, fit = true)
    }
}

/** A reward for watching an ad. */
@Composable
private fun AdOffer(icon: ImageVector, title: String, text: String, colors: ButtonColors, onClick: () -> Unit) {
    ChunkyButton(onClick, colors, Modifier.fillMaxWidth(), corner = 18.dp) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 54.dp).padding(horizontal = 16.dp, vertical = 5.dp),
            Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
        ) {
            Icon(icon, null, Modifier.size(26.dp), Color.White)
            Column(Modifier.weight(1f)) {
                GameText(title, 17.sp, maxLines = 1, fit = true)
                GameText(text, 12.sp, weight = FontWeight.Bold)
            }
            Icon(Icons.Rounded.SmartDisplay, null, Modifier.size(22.dp), Color.White)
        }
    }
}
