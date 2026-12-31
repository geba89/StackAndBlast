package com.piotrgebski.stackandblast.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CardGiftcard
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.EmojiEvents
import androidx.compose.material.icons.rounded.Stars
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.piotrgebski.stackandblast.AppContainer
import com.piotrgebski.stackandblast.R
import com.piotrgebski.stackandblast.data.LoginStreak
import com.piotrgebski.stackandblast.data.Skins
import kotlinx.coroutines.delay

/** Replaces the whole app while there is no connection, so a paused board can't be studied. */
@Composable
fun OfflineScreen() = Box(Modifier.fillMaxSize(), Alignment.Center) {
    CandyBackground()
    Column(
        Modifier.safeDrawingPadding().widthIn(max = 440.dp).verticalScroll(rememberScrollState()).padding(32.dp)
            .semantics { liveRegion = LiveRegionMode.Polite },
        Arrangement.spacedBy(16.dp), Alignment.CenterHorizontally,
    ) {
        Icon(Icons.Rounded.CloudOff, null, Modifier.size(72.dp), Gold)
        GameText(stringResource(R.string.offline), 30.sp, Modifier.semantics { heading() }, align = TextAlign.Center)
        GameText(stringResource(R.string.offline_text), 17.sp, weight = FontWeight.Bold, align = TextAlign.Center)
        Row(Modifier.padding(top = 8.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
            CircularProgressIndicator(Modifier.size(20.dp), Color.White, 2.5.dp)
            GameText(stringResource(R.string.offline_waiting), 15.sp, color = Muted, weight = FontWeight.Bold)
        }
    }
}

/** Shown while an ad the player asked for is loading. */
@Composable
fun LoadingAd() = Dimmed {
    Row(
        Modifier.background(CardBrush, RoundedCornerShape(20.dp)).padding(24.dp).semantics { liveRegion = LiveRegionMode.Assertive },
        Arrangement.spacedBy(14.dp), Alignment.CenterVertically,
    ) {
        CircularProgressIndicator(Modifier.size(24.dp), Color.White, 3.dp)
        GameText(stringResource(R.string.loading_ad), 18.sp)
    }
}

/** A message with OK, or with another [action] and a way to close it. */
@Composable
fun MessageDialog(title: String, text: String, action: String? = null, onDismiss: () -> Unit, onAction: () -> Unit = {}) {
    AlertDialog(
        onDismissRequest = onDismiss, containerColor = Color(0xFF2E2B8F),
        title = { GameText(title, 20.sp) }, text = { GameText(text, 16.sp, weight = FontWeight.Bold) },
        dismissButton = if (action == null) null else ({ TextButton(onDismiss) { GameText(stringResource(R.string.close), 16.sp, color = Muted) } }),
        confirmButton = {
            TextButton({ onDismiss(); onAction() }) { GameText(action ?: stringResource(R.string.ok), 16.sp, color = Gold) }
        },
    )
}

private class Toast(val icon: ImageVector, val caption: Int, val title: String, val xp: Int?)

/** New levels, unlocked achievements and completed missions, one after the other. Touches pass through. */
@Composable
fun Toasts(app: AppContainer, modifier: Modifier) {
    val level = app.level.toasts.firstOrNull()
    val achievement = app.achievements.toasts.firstOrNull()
    val mission = app.missions.toasts.firstOrNull()
    val toast = when {
        level != null -> Toast(Icons.Rounded.Stars, R.string.level_up, levelUpText(level), null)
        achievement != null -> Toast(Icons.Rounded.EmojiEvents, R.string.achievement_unlocked, stringResource(achievement.title), achievement.reward)
        mission != null -> Toast(Icons.Rounded.CheckCircle, R.string.mission_complete, missionTitle(mission), mission.reward)
        else -> return
    }
    val visible = remember(level, achievement, mission) { MutableTransitionState(false).apply { targetState = true } }
    LaunchedEffect(visible) {
        delay(2_500)
        visible.targetState = false
        delay(350)
        // Moving on shows the next one
        when {
            level != null -> app.level.toasts.removeAt(0)
            achievement != null -> app.achievements.toasts.removeAt(0)
            else -> app.missions.toasts.removeAt(0)
        }
    }
    AnimatedVisibility(visible, modifier, enter = slideInVertically { -it } + fadeIn(), exit = slideOutVertically { -it } + fadeOut()) {
        Row(
            Modifier.padding(horizontal = 20.dp, vertical = 8.dp).widthIn(max = 420.dp).fillMaxWidth()
                .background(CardBrush, RoundedCornerShape(18.dp)).border(1.5.dp, Gold.copy(alpha = 0.6f), RoundedCornerShape(18.dp)).padding(14.dp)
                .semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
            Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
        ) {
            Icon(toast.icon, null, Modifier.size(28.dp), Mint)
            Column(Modifier.weight(1f)) {
                GameText(stringResource(toast.caption), 12.sp, color = Muted, weight = FontWeight.Bold)
                GameText(toast.title, 16.sp, maxLines = 2)
            }
            toast.xp?.let { Xp(it) }
        }
    }
}

/** "Level 5 · new skin: Candy", or only the level when it unlocks nothing. */
@Composable
private fun levelUpText(level: Int): String {
    val skin = Skins.all.firstOrNull { it.level == level } ?: return stringResource(R.string.level, level)
    return stringResource(R.string.level_skin, level, stringResource(skin.title))
}

/** Seven rewards for coming back every day, with a button for today's. */
@Composable
fun DailyRewardDialog(streak: LoginStreak, onDismiss: () -> Unit) {
    // Claiming moves the streak on, but the dialog keeps showing the day that was claimed
    val claimedDays = rememberSaveable { streak.current }
    var claimed by rememberSaveable { mutableIntStateOf(0) }
    val today = claimedDays % LoginStreak.SCHEDULE.size
    Dialog(onDismiss) {
        LimitedFontScale {
            Column(
                Modifier.widthIn(max = 420.dp).background(CardBrush, RoundedCornerShape(28.dp))
                    .border(1.5.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(28.dp))
                    .verticalScroll(rememberScrollState()).padding(20.dp),
                Arrangement.spacedBy(16.dp), Alignment.CenterHorizontally,
            ) {
                GameText(stringResource(R.string.daily_reward), 26.sp, Modifier.semantics { heading() }, maxLines = 1, fit = true)
                GameText(stringResource(R.string.day_number, claimedDays + 1), 18.sp, color = Flame)
                for (days in LoginStreak.SCHEDULE.withIndex().chunked(4)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        for ((index, xp) in days) RewardDay(index + 1, xp, index < today || (index == today && claimed > 0), index == today)
                    }
                }
                if (claimed > 0) {
                    Xp(claimed, 24.sp)
                    WideButton(stringResource(R.string.continue_button), null, ButtonColors.Green, onClick = onDismiss)
                } else {
                    WideButton(
                        stringResource(R.string.claim_xp, streak.todayReward), Icons.Rounded.CardGiftcard,
                        ButtonColors.GoldBar, textColor = Cocoa,
                    ) { claimed = streak.claim() }
                }
            }
        }
    }
}

@Composable
private fun RewardDay(day: Int, xp: Int, isDone: Boolean, isToday: Boolean) {
    val spoken = stringResource(R.string.day_spoken, day, xp)
    Column(
        Modifier.clearAndSetSemantics { contentDescription = spoken }.widthIn(min = 58.dp)
            .candyCard(14.dp, if (isToday) Gold else Color.White.copy(alpha = 0.1f)).padding(vertical = 8.dp),
        Arrangement.spacedBy(4.dp), Alignment.CenterHorizontally,
    ) {
        GameText(stringResource(R.string.day_short, day), 12.sp, color = if (isToday) Color.White else Muted, weight = FontWeight.Bold)
        if (isDone) Icon(Icons.Rounded.Check, null, Modifier.size(24.dp), Mint) else XpIcon(24.dp)
        GameText("$xp", 14.sp, color = if (isToday) Gold else Muted)
    }
}
