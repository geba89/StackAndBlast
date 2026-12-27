package com.piotrgebski.stackandblast.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.LocalFireDepartment
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.TrackChanges
import androidx.compose.material.icons.rounded.WorkspacePremium
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.piotrgebski.stackandblast.AppContainer
import com.piotrgebski.stackandblast.R
import com.piotrgebski.stackandblast.engine.TutorialLesson
import com.piotrgebski.stackandblast.game.GameUi
import com.piotrgebski.stackandblast.game.GameViewModel
import com.piotrgebski.stackandblast.game.hint
import com.piotrgebski.stackandblast.model.BoosterInventory
import com.piotrgebski.stackandblast.model.BoosterType
import com.piotrgebski.stackandblast.model.GameConstants
import com.piotrgebski.stackandblast.model.GameMode
import com.piotrgebski.stackandblast.model.GameState
import com.piotrgebski.stackandblast.model.grouped
import java.util.Locale

/** The player's language, for grouping digits. */
@Composable
fun currentLocale(): Locale = LocalConfiguration.current.locales[0]

/**
 * The running game: board, HUD, pause menu, tutorial card and game over.
 *
 * @param onMenu go back to the menu
 * @param onStart start a game of another mode (after the tutorial or the Daily)
 */
@Composable
fun GameScreen(app: AppContainer, game: GameViewModel, onMenu: () -> Unit, onStart: (GameMode) -> Unit, onSettings: () -> Unit) {
    val ui = game.ui
    val density = LocalDensity.current
    var hudHeight by remember { mutableIntStateOf(0) }
    val isTutorial = ui.mode == GameMode.TUTORIAL
    // The tutorial card changes its height with the text. It only ever pushes the board down, so
    // the board doesn't jump back and forth between the steps.
    var cardHeight by remember { mutableIntStateOf(with(density) { 190.dp.roundToPx() }) }

    BackHandler {
        when {
            isTutorial -> onMenu()
            ui.showsGameOver -> game.leaveFinishedGame(onMenu)
            ui.isPaused -> game.resume()
            ui.isContinuing -> Unit // the ad is watched: the bomb has to be placed
            !game.cancelTargeting() -> game.pause()
        }
    }

    Box(Modifier.fillMaxSize()) {
        CandyBackground()
        Box(Modifier.fillMaxSize().safeDrawingPadding()) {
            BoardView(
                game.scene, app.skins.active, app.settings.colorBlind,
                top = if (isTutorial) cardHeight + with(density) { 14.dp.toPx() } else hudHeight + with(density) { 16.dp.toPx() },
                description = stringResource(R.string.board_spoken, ui.gridSize, ui.gridSize), modifier = Modifier.fillMaxSize(),
            )
            LimitedFontScale {
                if (isTutorial) {
                    TutorialCard(
                        app, game, onSkip = { game.finishTutorial(); onStart(GameMode.CLASSIC) },
                        Modifier.align(Alignment.TopCenter).onSizeChanged { cardHeight = maxOf(cardHeight, it.height) },
                    )
                } else {
                    Column(Modifier.align(Alignment.TopCenter), horizontalAlignment = Alignment.CenterHorizontally) {
                        Hud(app, game, ui, Modifier.onSizeChanged { hudHeight = it.height })
                        AnimatedVisibility(ui.isContinuing || ui.isTargeting, enter = fadeIn(), exit = fadeOut()) {
                            BombHint(ui.isTargeting)
                        }
                    }
                }
            }
        }
        LimitedFontScale {
            AnimatedVisibility(ui.isPaused, enter = fadeIn(), exit = fadeOut()) {
                PauseMenu(
                    onResume = game::resume, onSettings = onSettings,
                    onRestart = if (ui.mode == GameMode.DAILY_CHALLENGE) null else game::restart,
                    onQuit = { game.quit(onMenu) },
                )
            }
            AnimatedVisibility(ui.showsGameOver, enter = fadeIn(), exit = fadeOut()) {
                GameOverCard(app, game, ui, onMenu, onStart)
            }
        }
    }
}

@Composable
private fun Hud(app: AppContainer, game: GameViewModel, ui: GameUi, modifier: Modifier) {
    Column(modifier.widthIn(max = 600.dp).padding(horizontal = 14.dp).padding(top = 6.dp), Arrangement.spacedBy(4.dp)) {
        Box(Modifier.fillMaxWidth()) {
            IconButton(Icons.Rounded.Pause, stringResource(R.string.pause), Modifier.align(Alignment.CenterStart), onClick = game::pause)
            Score(ui, Modifier.align(Alignment.Center))
            Chip(Modifier.align(Alignment.CenterEnd)) { Coins(app.wallet.coins) }
        }
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            Goal(ui.goal)
            if (ui.isTimed) Clock(game)
            Spacer(Modifier.weight(1f))
            // Without boosters (Daily) the row keeps its height, so every board has the same place
            Row(
                Modifier.height(62.dp).alpha(if (ui.state == GameState.PLAYING) 1f else 0f),
                Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
            ) {
                if (ui.inventory.isEnabled) for (booster in BoosterType.entries) {
                    BoosterButton(booster, ui.inventory, ui.canUse(booster), booster == BoosterType.BOMB && ui.isTargeting) { game.use(booster) }
                }
            }
        }
    }
}

/** The score, with the best score to beat (or the combo of the moment) above it. */
@Composable
private fun Score(ui: GameUi, modifier: Modifier) {
    val locale = currentLocale()
    Column(modifier.widthIn(max = 190.dp).semantics(mergeDescendants = true) { }, horizontalAlignment = Alignment.CenterHorizontally) {
        Row(Modifier.height(19.dp), Arrangement.spacedBy(4.dp), Alignment.CenterVertically) {
            if (ui.combo > 1) {
                GameText(stringResource(R.string.combo_hud, ui.combo), 14.sp, color = if (ui.combo >= 4) Gold else Flame, maxLines = 1)
            } else if (ui.bestBefore > 0) {
                Icon(Icons.Rounded.WorkspacePremium, stringResource(R.string.best), Modifier.size(16.dp), Crown)
                val text = if (ui.isNewBest) stringResource(R.string.new_best) else ui.bestBefore.grouped(locale)
                GameText(text, 14.sp, color = Crown, weight = FontWeight.ExtraBold, maxLines = 1)
            }
        }
        val spoken = stringResource(R.string.score_spoken, ui.score)
        GameText(
            ui.score.grouped(locale), 42.sp, Modifier.height(52.dp).clearAndSetSemantics { contentDescription = spoken },
            align = TextAlign.Center, maxLines = 1, fit = true,
        )
    }
}

@Composable
private fun Goal(goal: Int) {
    val spoken = stringResource(R.string.goal_spoken, goal)
    Chip(Modifier.clearAndSetSemantics { contentDescription = spoken }) {
        val color = Color(0xFFFFB86B)
        Icon(Icons.Rounded.TrackChanges, null, Modifier.size(16.dp), color)
        GameText(stringResource(R.string.goal), 12.sp, color = color, weight = FontWeight.ExtraBold, maxLines = 1)
        GameText("$goal", 19.sp, maxLines = 1)
    }
}

/** Reads the clock itself, so its ten updates a second only redraw this chip. */
@Composable
private fun Clock(game: GameViewModel) {
    val tenths = (game.timeRemaining * 10).toInt()
    val isUrgent = tenths < 100
    val color = if (isUrgent) Color(0xFFFF7B7B) else Color.White
    Chip(Modifier.semantics(mergeDescendants = true) { }) {
        Icon(Icons.Rounded.Timer, stringResource(R.string.time_left), Modifier.size(16.dp), color)
        val text = String.format(Locale.ROOT, "%d:%02d.%d", tenths / 600, tenths / 10 % 60, tenths % 10)
        GameText(text, 17.sp, Modifier.widthIn(min = 56.dp), color, maxLines = 1)
    }
}

val BoosterType.icon: ImageVector
    get() = when (this) {
        BoosterType.BOMB -> Icons.Rounded.LocalFireDepartment
        BoosterType.SHUFFLE -> Icons.Rounded.Shuffle
        BoosterType.UNDO -> Icons.AutoMirrored.Rounded.Undo
    }

val BoosterType.label: Int
    get() = when (this) {
        BoosterType.BOMB -> R.string.bomb
        BoosterType.SHUFFLE -> R.string.shuffle
        BoosterType.UNDO -> R.string.undo
    }

/** A booster with how many are left. The one the meter is filling up for shows the progress below it. */
@Composable
private fun BoosterButton(booster: BoosterType, inventory: BoosterInventory, enabled: Boolean, active: Boolean, onClick: () -> Unit) {
    val count = inventory.count(booster)
    val isNext = inventory.nextReward == booster
    val charge = if (isNext) stringResource(R.string.charge_spoken, inventory.charge, GameConstants.CHARGE_PER_BOOSTER) else ""
    val spoken = stringResource(R.string.booster_spoken, stringResource(booster.label), count, stringResource(booster.hint)) + " " + charge
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Box {
            ChunkyButton(
                onClick, if (active) ButtonColors.Orange else ButtonColors.Purple, corner = 14.dp, depth = 4.dp,
                enabled = enabled || active, label = spoken,
            ) {
                Box(Modifier.size(46.dp, 40.dp), Alignment.Center) { Icon(booster.icon, null, Modifier.size(24.dp), Color.White) }
            }
            Box(
                Modifier.align(Alignment.TopEnd).offset(6.dp, (-6).dp).size(20.dp)
                    .background(if (count > 0) Color(0xFF1FBF6B) else Color(0xFF6B6796), CircleShape),
                Alignment.Center,
            ) { GameText("$count", 12.sp, Modifier.clearAndSetSemantics { }, maxLines = 1) }
        }
        Row(Modifier.alpha(if (isNext) 1f else 0f), Arrangement.spacedBy(2.dp)) {
            repeat(GameConstants.CHARGE_PER_BOOSTER) { step ->
                Box(Modifier.size(9.dp, 4.dp).background(if (step < inventory.charge) Gold else Color.White.copy(alpha = 0.22f), CircleShape))
            }
        }
    }
}

@Composable
private fun BombHint(canCancel: Boolean) {
    Row(
        Modifier.padding(horizontal = 16.dp, vertical = 4.dp).background(Ink.copy(alpha = 0.92f), CircleShape)
            .border(1.5.dp, Flame, CircleShape).padding(horizontal = 16.dp, vertical = 9.dp)
            .semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
        Arrangement.spacedBy(8.dp), Alignment.CenterVertically,
    ) {
        Icon(Icons.Rounded.LocalFireDepartment, null, Modifier.size(20.dp), Flame)
        GameText(stringResource(if (canCancel) R.string.bomb_place_cancel else R.string.bomb_place), 14.sp, weight = FontWeight.Bold)
    }
}

/** Dims what is behind it and keeps touches away from it. */
@Composable
fun Dimmed(content: @Composable () -> Unit) {
    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.6f)).pointerInput(Unit) { }, Alignment.Center) {
        Box(Modifier.safeDrawingPadding().padding(12.dp)) { content() }
    }
}

@Composable
private fun PauseMenu(onResume: () -> Unit, onSettings: () -> Unit, onRestart: (() -> Unit)?, onQuit: () -> Unit) = Dimmed {
    Column(
        Modifier.widthIn(max = 340.dp).background(CardBrush, RoundedCornerShape(30.dp))
            .border(1.5.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(30.dp))
            .verticalScroll(rememberScrollState()).padding(26.dp),
        Arrangement.spacedBy(12.dp), Alignment.CenterHorizontally,
    ) {
        GameText(stringResource(R.string.paused), 36.sp, Modifier.padding(bottom = 6.dp).semantics { heading() }, maxLines = 1, fit = true)
        WideButton(stringResource(R.string.resume), Icons.Rounded.PlayArrow, ButtonColors.Green, onClick = onResume)
        if (onRestart != null) WideButton(stringResource(R.string.restart), Icons.Rounded.Refresh, ButtonColors.Blue, onClick = onRestart)
        WideButton(stringResource(R.string.settings_button), Icons.Rounded.Settings, ButtonColors.Glass, onClick = onSettings)
        WideButton(stringResource(R.string.quit), Icons.Rounded.Home, ButtonColors.Orange, onClick = onQuit)
    }
}

private class LessonText(val title: Int, val instruction: Int, val result: Int)

private val TutorialLesson.Id.text: LessonText
    get() = when (this) {
        TutorialLesson.Id.BLAST -> LessonText(R.string.lesson_blast, R.string.lesson_blast_do, R.string.lesson_blast_done)
        TutorialLesson.Id.PUSH -> LessonText(R.string.lesson_push, R.string.lesson_push_do, R.string.lesson_push_done)
        TutorialLesson.Id.CHAIN -> LessonText(R.string.lesson_chain, R.string.lesson_chain_do, R.string.lesson_chain_done)
        TutorialLesson.Id.POWER_UPS -> LessonText(R.string.lesson_power_ups, R.string.lesson_power_ups_do, R.string.lesson_power_ups_done)
    }

/** What to do in this lesson, then what happened, then NEXT. */
@Composable
private fun TutorialCard(app: AppContainer, game: GameViewModel, onSkip: () -> Unit, modifier: Modifier) {
    val ui = game.ui
    val lesson = game.lessonId?.text
    Column(
        modifier.widthIn(max = 520.dp).padding(horizontal = 14.dp).padding(top = 8.dp)
            .candyCard(border = Gold.copy(alpha = 0.55f), strength = 0.8f).padding(14.dp),
        Arrangement.spacedBy(6.dp),
    ) {
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            GameText(if (lesson != null) "${ui.lesson + 1}/${game.lessonCount}" else "🎉", 14.sp, color = Gold)
            GameText(stringResource(lesson?.title ?: R.string.lesson_ready), 18.sp, Modifier.weight(1f).semantics { heading() }, maxLines = 1, fit = true)
            if (lesson != null) {
                GameText(
                    stringResource(R.string.skip), 15.sp,
                    Modifier.clickable(role = Role.Button, onClick = onSkip).padding(horizontal = 10.dp, vertical = 8.dp), Muted, FontWeight.Bold,
                )
            }
        }
        val message = when {
            lesson == null -> stringResource(R.string.lesson_ready_text, GameConstants.initialMinGroupSize(app.settings.gridSize))
            ui.lessonDone -> stringResource(lesson.result)
            else -> stringResource(lesson.instruction, TutorialLesson.GOAL)
        }
        GameText(message, 15.sp, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, weight = FontWeight.Bold)
        if (ui.lessonDone || lesson == null) {
            ChunkyButton({ if (lesson != null) game.nextLesson() else onSkip() }, ButtonColors.Green, Modifier.align(Alignment.End), corner = 14.dp, depth = 4.dp) {
                GameText(stringResource(if (lesson != null) R.string.next else R.string.lets_play), 16.sp, Modifier.padding(horizontal = 22.dp, vertical = 9.dp))
            }
        }
    }
}
