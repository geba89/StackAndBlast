package com.piotrgebski.stackandblast

import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Looper
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.core.graphics.createBitmap
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.work.testing.WorkManagerTestInitHelper
import com.piotrgebski.stackandblast.engine.TutorialLesson
import com.piotrgebski.stackandblast.game.BoardScene
import com.piotrgebski.stackandblast.game.GameViewModel
import com.piotrgebski.stackandblast.model.GameMode
import com.piotrgebski.stackandblast.model.GameState
import com.piotrgebski.stackandblast.model.GridPosition
import com.piotrgebski.stackandblast.model.Piece
import java.io.File
import java.time.Duration
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog
import org.robolectric.shadows.ShadowNetworkCapabilities

/**
 * Plays the real app: the real activity, screens, engine and saves, with real touches on the board.
 * Only Android around it is simulated. Ads never load here, as on a phone without a filled ad.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h891dp-420dpi")
class ScreensTest {
    @get:Rule val compose = createEmptyComposeRule()

    private val app: Application = ApplicationProvider.getApplicationContext()
    private val container get() = (app as StackAndBlastApp).container
    private lateinit var scenario: ActivityScenario<MainActivity>
    private lateinit var game: GameViewModel

    @Before fun setUp() {
        compose.mainClock.autoAdvance = false
        WorkManagerTestInitHelper.initializeTestWorkManager(app)
        setOnline(true)
    }

    @After fun tearDown() {
        if (::scenario.isInitialized) scenario.close()
    }

    private fun setOnline(isOnline: Boolean) {
        val capabilities = ShadowNetworkCapabilities.newInstance()
        if (isOnline) {
            shadowOf(capabilities).addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            shadowOf(capabilities).addCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        }
        val manager = app.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        shadowOf(manager).setNetworkCapabilities(manager.activeNetwork, capabilities)
    }

    /** Skips onboarding, tutorial and the reward dialog, unless a test is about them. */
    private fun launchAsRegularPlayer() {
        container.settings.hasSeenOnboarding = true
        container.settings.hasCompletedTutorial = true
        container.streak.claim()
        launch()
    }

    private fun launch() {
        scenario = ActivityScenario.launch(MainActivity::class.java)
        scenario.onActivity { activity ->
            game = ViewModelProvider(activity)[GameViewModel::class.java]
        }
        pass(1_000)
    }

    /** Only with -Pscreenshots=folder. */
    private fun picture(name: String) {
        val folder = System.getProperty("screenshots") ?: return
        val bitmap = draw()
        File(folder).mkdirs()
        File(folder, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    /** What a screen reader says about the board, after its size. Chinese and Japanese begin with the size. */
    private val boardWords get() = app.getString(R.string.board_spoken).substringAfter("%2\$d")

    private val board get() = compose.onNode(
        SemanticsMatcher("game board") { node ->
            node.config.getOrElse(SemanticsProperties.ContentDescription) { emptyList() }.any { it.endsWith(boardWords) }
        }
    )

    private fun layout(name: String): Float =
        BoardScene::class.java.getDeclaredField(name).apply { isAccessible = true }.getFloat(game.scene)

    /** Drags [piece] from the tray to [target], like a finger does. */
    private fun drag(piece: Piece, target: GridPosition, drop: Boolean = true) {
        val slots = BoardScene::class.java.getDeclaredField("slots").apply { isAccessible = true }.get(game.scene) as List<*>
        val slot = slots.indexOfFirst { (it as Piece?)?.id == piece.id }
        val slotX = BoardScene::class.java.getDeclaredMethod("slotX", Int::class.java).apply { isAccessible = true }
        val cell = layout("cell")
        val from = Offset(slotX.invoke(game.scene, slot) as Float, layout("trayY"))
        val rows = piece.cells.maxOf { it.row } + 1
        val columns = piece.cells.maxOf { it.col } + 1
        // The piece hangs two cells above the finger
        val to = Offset(layout("left") + (target.col + columns / 2f) * cell, layout("boardTop") + (target.row + rows / 2f + 2) * cell)
        board.performTouchInput {
            down(from)
            for (step in 1..10) moveTo(Offset(from.x + (to.x - from.x) * step / 10, from.y + (to.y - from.y) * step / 10))
            if (drop) up()
        }
        pass()
    }

    /**
     * Lets [milliseconds] go by. The tests move both clocks (Compose's for frames, Android's for
     * everything else) by hand, because a board with a pulsing piece never comes to rest.
     */
    private fun pass(milliseconds: Long = 600) {
        val main = shadowOf(Looper.getMainLooper())
        repeat((milliseconds / 50).toInt()) {
            compose.mainClock.advanceTimeBy(50)
            main.idleFor(Duration.ofMillis(50))
        }
        compose.waitForIdle()
        draw() // the board measures itself when it is drawn
        compose.mainClock.advanceTimeBy(50)
    }

    private fun draw(): Bitmap {
        lateinit var bitmap: Bitmap
        scenario.onActivity { activity ->
            // A dialog has its own window on top of the activity's
            val dialog = ShadowDialog.getLatestDialog()?.takeIf { it.isShowing }
            val view = (dialog?.window ?: activity.window).decorView
            bitmap = createBitmap(view.width, view.height)
            view.draw(Canvas(bitmap))
        }
        return bitmap
    }

    private fun waitForMove() {
        repeat(100) { if (game.ui.isAnimating) pass(100) }
        assertFalse("the move must come to an end", game.ui.isAnimating)
    }

    private fun playMoves(count: Int) = repeat(count) {
        if (game.engine.state != GameState.PLAYING) return@repeat
        val piece = game.engine.tray.first { piece -> anyPlace(piece) != null }
        val before = game.engine.piecesPlaced
        drag(piece, anyPlace(piece)!!)
        waitForMove()
        assertEquals("the drag must place the piece", before + 1, game.engine.piecesPlaced)
    }

    private fun anyPlace(piece: Piece): GridPosition? {
        val size = game.engine.gridSize
        for (row in 0 until size) for (col in 0 until size) GridPosition(row, col).let { if (game.engine.canPlace(piece, it)) return it }
        return null
    }

    private fun tap(text: String) {
        compose.onNodeWithText(text).performClick()
        pass()
    }

    /** To the end of the page. (`performScrollTo` waits for a clock that these tests move by hand.) */
    private fun scrollDown() {
        compose.onNode(hasScrollAction()).performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, 10_000f) }
        pass(1_500)
    }

    @Test fun newPlayerLearnsAndThenPlaysClassic() {
        launch()
        picture("01-onboarding")
        repeat(3) { index ->
            tap("NEXT")
            picture("02-onboarding-${index + 2}")
        }
        tap("LET’S PLAY!")
        picture("03-menu-new-player")
        tap("PLAY")
        assertEquals(GameMode.TUTORIAL, game.ui.mode)
        repeat(4) { index ->
            picture("04-lesson-${index + 1}")
            val lesson = TutorialLesson.all()[index]
            if (index == 2) {
                drag(game.engine.tray.first(), lesson.target, drop = false)
                picture("05-chain-preview")
                board.performTouchInput { up() }
                pass()
            } else {
                drag(game.engine.tray.first(), lesson.target)
            }
            waitForMove()
            assertTrue("lesson ${index + 1} is done", game.ui.lessonDone)
            picture("06-lesson-${index + 1}-done")
            tap("NEXT")
        }
        picture("07-tutorial-end")
        tap("LET’S PLAY!")
        assertEquals(GameMode.CLASSIC, game.ui.mode)
        assertTrue(container.settings.hasCompletedTutorial)
        picture("08-classic-new")
    }

    @Test fun classicIsPlayedPausedSavedAndContinued() {
        launchAsRegularPlayer()
        tap("PLAY")
        playMoves(8)
        picture("10-classic")
        val piece = game.engine.tray.first { anyPlace(it) != null }
        drag(piece, anyPlace(piece)!!, drop = false)
        picture("11-dragging")
        board.performTouchInput { up() }
        waitForMove()
        scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        pass()
        assertTrue("back pauses", game.ui.isPaused)
        picture("12-paused")
        val score = game.engine.score
        val grid = game.engine.grid

        // Android closes the app: a new process starts with a new ViewModel and reads the save
        val save = container.savedGames.load(GameMode.CLASSIC)!!
        assertEquals(score, save.engine.score)
        tap("QUIT")
        picture("13-menu-continue")
        scenario.close()
        launch()
        tap("CONTINUE")
        assertEquals(score, game.engine.score)
        assertEquals(grid.map { row -> row.map { it?.color } }, game.engine.grid.map { row -> row.map { it?.color } })
        assertEquals(GameState.PLAYING, game.engine.state)
        playMoves(1)
    }

    @Test fun boostersWorkByTouch() {
        launchAsRegularPlayer()
        tap("PLAY")
        val first = game.engine.tray.map { it.id }
        playMoves(1)
        compose.onNodeWithContentDescription("Undo, 1 left", substring = true).performClick()
        pass()
        assertEquals(0, game.engine.piecesPlaced)
        assertEquals(first, game.engine.tray.map { it.id })
        compose.onNodeWithContentDescription("Shuffle, 1 left", substring = true).performClick()
        pass()
        assertTrue(game.engine.tray.none { it.id in first })
        compose.onNodeWithContentDescription("Shuffle, 0 left", substring = true).assertExists()
    }

    @Test fun earnedBombIsAimedCancelledAndDropped() {
        launchAsRegularPlayer()
        tap("PLAY")
        playMoves(4)
        scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        pass()
        tap("QUIT")
        // Four charge give a bomb; blasting for it would depend on which pieces come
        val save = container.savedGames.load(GameMode.CLASSIC)!!
        val withBomb = save.engine.copy(inventory = save.engine.inventory.addCharge(4).first)
        container.savedGames.save(save.copy(engine = withBomb))
        tap("CONTINUE")

        compose.onNodeWithContentDescription("Bomb, 1 left", substring = true).performClick()
        pass()
        assertTrue(game.ui.isTargeting)
        picture("15-bomb-hint")
        scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        pass()
        assertFalse("back cancels aiming and doesn't pause", game.ui.isTargeting || game.ui.isPaused)

        val blocks = game.engine.grid.sumOf { row -> row.count { it != null } }
        compose.onNodeWithContentDescription("Bomb, 1 left", substring = true).performClick()
        pass()
        val cell = layout("cell")
        val center = Offset(layout("left") + 2.5f * cell, layout("boardTop") + 2.5f * cell)
        board.performTouchInput { down(center) }
        pass(200)
        picture("16-bomb-aim")
        board.performTouchInput { up() }
        pass(200)
        picture("17-bomb-blast")
        waitForMove()
        assertTrue(game.engine.grid.sumOf { row -> row.count { it != null } } < blocks)
        compose.onNodeWithContentDescription("Bomb, 0 left", substring = true).assertExists()
    }

    @Test fun rotationKeepsTheGame() {
        launchAsRegularPlayer()
        tap("PLAY")
        playMoves(2)
        val ids = game.engine.tray.map { it.id }
        scenario.recreate()
        pass()
        compose.onNodeWithText("PAUSED").assertIsDisplayed()
        tap("RESUME")
        assertEquals(ids, game.engine.tray.map { it.id })
        playMoves(1)
    }

    @Test fun gameOverOffersAdsAndUndoAndSaysWhenThereIsNoAd() {
        launchAsRegularPlayer()
        tap("PLAY")
        while (game.engine.state == GameState.PLAYING) playMoves(1)
        assertTrue(game.ui.showsGameOver)
        picture("20-game-over")
        compose.onNodeWithContentDescription("GAME OVER").assertExists()
        compose.onNodeWithText("PLAY AGAIN").assertExists()
        compose.onNodeWithText("CONTINUE").performClick()
        pass(400)
        picture("21-loading-ad")
        pass(7_000)
        compose.onNodeWithText("No ad right now").assertExists()
        tap("OK")
        assertEquals(null, container.savedGames.load(GameMode.CLASSIC))
        assertEquals(1, container.stats.gamesPlayed)
        tap("PLAY AGAIN")
        assertEquals(GameState.PLAYING, game.engine.state)
        assertEquals(0, game.engine.score)
    }

    @Test fun offlineCoversTheGameAndPausesIt() {
        launchAsRegularPlayer()
        tap("PLAY")
        playMoves(2)
        val score = game.engine.score
        setOnline(false)
        compose.runOnUiThread { container.connectivity.refresh() }
        pass(3_000)
        compose.onNodeWithText("You’re offline").assertIsDisplayed()
        board.assertDoesNotExist()
        assertTrue(game.ui.isPaused)
        picture("30-offline")
        setOnline(true)
        compose.runOnUiThread { container.connectivity.refresh() }
        pass()
        compose.onAllNodesWithText("You’re offline").assertCountEquals(0)
        compose.onNodeWithText("PAUSED").assertIsDisplayed()
        assertEquals(score, game.engine.score)
    }

    @Test fun timedModesRunTheClockAndTheDailyIsOncePerDay() {
        launchAsRegularPlayer()
        tap("BLAST RUSH")
        picture("40-blast-rush")
        pass(5_000)
        assertTrue("${game.timeRemaining}", game.timeRemaining in 80.0..86.0)
        scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        pass()
        tap("QUIT")
        tap("DAILY CHALLENGE")
        assertFalse("no boosters in the Daily", game.ui.inventory.isEnabled)
        picture("41-daily")
        playMoves(3)
        pass(61_000)
        assertEquals(GameState.GAME_OVER, game.engine.state)
        compose.onNodeWithText("PLAY CLASSIC").assertExists()
        picture("42-daily-over")
        scrollDown()
        compose.onNodeWithText("MENU").performClick()
        pass()
        picture("43-menu-daily-done")
        compose.onNodeWithText("DAILY DONE").assertIsNotEnabled()
        assertEquals(1, container.daily.streak)
    }

    @Test fun everyPageOpens() {
        launchAsRegularPlayer()
        container.wallet.earn(800, "test")
        pass()
        picture("50-menu")
        for ((button, name) in listOf("Achievements" to "51-achievements", "Block Skins" to "52-skins", "Lifetime Stats" to "53-stats", "Settings" to "54-settings")) {
            compose.onNodeWithContentDescription(button).performClick()
            pass()
            picture(name)
            if (name.endsWith("settings")) {
                scrollDown()
                picture("55-settings-end")
            }
            compose.onNodeWithContentDescription("Back").performClick()
            pass()
        }
        tap("MISSIONS")
        picture("56-missions")
    }

    @Test fun dailyRewardIsClaimedOnce() {
        container.settings.hasSeenOnboarding = true
        container.settings.hasCompletedTutorial = true
        launch()
        picture("60-daily-reward")
        val before = container.wallet.coins
        tap("CLAIM ${container.streak.todayReward} COINS")
        assertTrue(container.wallet.coins > before)
        tap("CONTINUE")
        compose.onNodeWithText("DAILY REWARD").assertDoesNotExist()
    }

    @Test @Config(qualifiers = "pl-w360dp-h640dp-xhdpi", fontScale = 1.5f)
    fun polishFitsOnASmallPhoneWithLargeText() {
        launchAsRegularPlayer()
        picture("70-pl-menu")
        compose.onNodeWithText("GRAJ").performClick()
        pass()
        playMoves(3)
        picture("71-pl-game")
        while (game.engine.state == GameState.PLAYING) playMoves(1)
        assertTrue(game.ui.showsGameOver)
        picture("72-pl-game-over")
        scrollDown()
        compose.onNodeWithText("MENU").performClick()
        pass()
        compose.onNodeWithContentDescription("Ustawienia").performClick()
        pass()
        picture("73-pl-settings")
        compose.onNodeWithContentDescription("Wstecz").performClick()
        pass()
        scrollDown()
        compose.onNodeWithText("BLAST RUSH").performClick()
        pass()
        picture("74-pl-blast-rush")
    }

    @Test @Config(qualifiers = "w1280dp-h800dp-land-mdpi")
    fun landscapeTabletLaysOut() {
        launchAsRegularPlayer()
        picture("80-tablet-menu")
        tap("PLAY")
        playMoves(4)
        picture("81-tablet-game")
    }

    // ---- Google Play pictures: see tools/store/frame_screenshots.py. Skipped in a normal test run ----

    private fun storePictures(language: String) {
        assumeTrue(System.getProperty("screenshots") != null)
        fun press(text: Int) = tap(app.getString(text))
        launchAsRegularPlayer()
        container.wallet.earn(800, "test")
        pass()
        picture("android-$language-menu")
        press(R.string.missions_title)
        picture("android-$language-missions")
        compose.onNodeWithContentDescription(app.getString(R.string.back)).performClick()
        pass()
        press(R.string.how_to_play)
        picture("android-$language-tutorial")
        // A new start leaves the lesson; the saved coins and settings stay
        scenario.close()
        launch()
        press(R.string.play)
        playMoves(8)
        // A fuller board shows the game better. The limit is there because blasts empty it again.
        repeat(20) { if (game.engine.grid.sumOf { row -> row.count { it != null } } < 32) playMoves(1) }
        // The mission banner would cover the score
        pass(9_000)
        picture("android-$language-board")
        while (game.engine.state == GameState.PLAYING) playMoves(1)
        // The achievement banner would cover the title
        pass(6_000)
        picture("android-$language-gameover")
    }

    @Test @Config(qualifiers = "w411dp-h891dp-420dpi") fun storePicturesEn() = storePictures("en")
    @Test @Config(qualifiers = "pl-w411dp-h891dp-420dpi") fun storePicturesPl() = storePictures("pl")
    @Test @Config(qualifiers = "de-w411dp-h891dp-420dpi") fun storePicturesDe() = storePictures("de")
    @Test @Config(qualifiers = "es-w411dp-h891dp-420dpi") fun storePicturesEs() = storePictures("es")
    @Test @Config(qualifiers = "fr-w411dp-h891dp-420dpi") fun storePicturesFr() = storePictures("fr")
    @Test @Config(qualifiers = "it-w411dp-h891dp-420dpi") fun storePicturesIt() = storePictures("it")
    @Test @Config(qualifiers = "ja-w411dp-h891dp-420dpi") fun storePicturesJa() = storePictures("ja")
    @Test @Config(qualifiers = "ko-w411dp-h891dp-420dpi") fun storePicturesKo() = storePictures("ko")
    @Test @Config(qualifiers = "pt-rBR-w411dp-h891dp-420dpi") fun storePicturesPtbr() = storePictures("pt-BR")
    @Test @Config(qualifiers = "b+zh+Hans-w411dp-h891dp-420dpi") fun storePicturesZhhans() = storePictures("zh-Hans")
}
