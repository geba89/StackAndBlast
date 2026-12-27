package com.piotrgebski.stackandblast.game

import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import android.graphics.Typeface
import com.piotrgebski.stackandblast.R
import com.piotrgebski.stackandblast.data.Skin
import com.piotrgebski.stackandblast.data.SkinEffect
import com.piotrgebski.stackandblast.engine.BombResult
import com.piotrgebski.stackandblast.engine.GameEngine
import com.piotrgebski.stackandblast.model.BlastEvent
import com.piotrgebski.stackandblast.model.Grid
import com.piotrgebski.stackandblast.model.GridPosition
import com.piotrgebski.stackandblast.model.Piece
import com.piotrgebski.stackandblast.model.PowerUpType
import com.piotrgebski.stackandblast.model.PushedBlock
import com.piotrgebski.stackandblast.model.emptyGrid
import com.piotrgebski.stackandblast.model.grouped
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay

/** What the board asks and tells the game. */
interface BoardInput {
    val engine: GameEngine

    /** A tap on the board drops a bomb instead of picking up a piece. */
    val isPlacingBomb: Boolean

    /** Whether the player may touch the board right now. */
    val acceptsTouch: Boolean
    fun canDrop(piece: Piece, origin: GridPosition): Boolean
    fun onPickUp(piece: Piece)

    /** The drop point just started to make a blast. */
    fun onAimedAtBlast()
    fun onDrop(piece: Piece, origin: GridPosition)
    fun onBomb(center: GridPosition)
}

/** Moments of an animation that have a sound or a vibration. */
interface BlastFeedback {
    fun onCharge(chainLevel: Int)
    fun onBlast()
    fun onPowerUp(type: PowerUpType)
}

/**
 * Draws the board, the tray and all their animations on one canvas.
 *
 * It is a small retained scene: the game changes it (`setBoard`, `playBlasts`, …) and a loop in
 * the UI calls [advance] and [draw] once per display frame, but only while [needsFrames]. Drawing
 * uses cached bitmaps and reused objects, so 12×12 boards stay smooth on slow phones. It holds no
 * Activity, so it can live in the ViewModel and survive rotation. Main thread only.
 */
class BoardScene(private val input: BoardInput) {
    // region Setup

    /** Strings in the language of the screen. Set by the UI before anything is drawn. */
    lateinit var resources: Resources
    private var typeface: Typeface = Typeface.DEFAULT_BOLD
    private var dp = 1f

    /** Follows the system's "remove animations": no shaking, flying or pulsing. */
    var reduceMotion = false

    private var width = 0f
    private var height = 0f
    private var top = 0f
    private var skin: Skin? = null
    private var colorBlind = false
    private var art: BlockArt? = null
    private var gridSize = 9
    private var cell = 0f
    private var left = 0f
    private var boardTop = 0f
    private var trayY = 0f
    private var radius = 0f
    private var padding = 0f

    /** Fonts and pixel density of the display. */
    fun setUp(resources: Resources, typeface: Typeface, density: Float) {
        this.resources = resources
        this.typeface = typeface
        text.typeface = typeface
        if (dp != density) {
            dp = density
            layout()
        }
    }

    /** The canvas is [width]×[height] pixels, with the HUD covering the first [top]. */
    fun resize(width: Float, height: Float, top: Float) {
        if (width == this.width && height == this.height && abs(top - this.top) < 1) return
        this.width = width
        this.height = height
        this.top = top
        layout()
    }

    fun setLook(skin: Skin, colorBlind: Boolean) {
        if (skin === this.skin && colorBlind == this.colorBlind && art != null) return
        this.skin = skin
        this.colorBlind = colorBlind
        layout()
    }

    private fun layout() {
        val skin = skin ?: return
        val side = 16 * dp
        cell = min((width - side * 2) / gridSize, (height - top - 42 * dp) / (gridSize + 2.5f))
        if (cell < 4) {
            art = null // no room yet
            return
        }
        cell = floor(cell)
        radius = max(4 * dp, cell * 0.2f)
        padding = max(6 * dp, cell * 0.2f)
        trayY = height - cell * 1.25f - 8 * dp
        left = floor((width - cell * gridSize) / 2)
        // Centered between HUD and tray, but never under the HUD
        val room = trayY - cell * 1.25f - padding - 8 * dp - top
        boardTop = floor(max(top, top + (room - cell * gridSize) / 2))
        art = BlockArt(skin, colorBlind, cell, gridSize, radius, padding, dp)
        invalidate()
    }

    private fun x(col: Float) = left + (col + 0.5f) * cell
    private fun y(row: Float) = boardTop + (row + 0.5f) * cell

    // endregion
    // region Clock

    /** Seconds of animation time. Stands still while nothing moves. */
    private var clock = 0.0
    private var lastFrame = 0L
    private var busyUntil = 0.0
    private val wakeUp = Channel<Unit>(Channel.CONFLATED)

    /** Keep drawing for at least [seconds] more. */
    private fun animate(seconds: Double) {
        busyUntil = max(busyUntil, clock + seconds)
        wakeUp.trySend(Unit)
    }

    private fun invalidate() = animate(0.05)

    private val isLooping: Boolean
        get() = !reduceMotion && (isInDanger || targetCells.isNotEmpty() || skin?.effect != null ||
            (dragged != null && aimsAtBlast) || slots.any { it?.isPowerUp == true })

    val needsFrames: Boolean get() = clock < busyUntil || isLooping

    /** Suspends until there is something to animate. */
    suspend fun awaitWork() {
        while (!needsFrames) wakeUp.receive()
    }

    /** Move time on to the frame at [nanos]. */
    fun advance(nanos: Long) {
        val passed = (nanos - lastFrame) / 1e9
        lastFrame = nanos
        // After a pause the first frame continues where the last one stopped
        clock += if (passed in 0.0..0.25) passed else 1.0 / 60
        spawnAmbient()
    }

    // endregion
    // region Board and tray

    private class Sprite(val id: Long, val color: Int) {
        var row = 0f
        var col = 0f
        var fromRow = 0f
        var fromCol = 0f
        var moveStart = 0.0
        var moveTime = 0.0
        var fallsOff = false
        var landedAt = -1.0
        var burstAt = -1.0
        var burnsRed = false
        val phase = Random.nextFloat()

        fun place(row: Int, col: Int) {
            this.row = row.toFloat()
            this.col = col.toFloat()
            moveTime = 0.0
        }
    }

    private val sprites = HashMap<Long, Sprite>()
    private var drawList: Array<Sprite> = emptyArray()
    
    /** The tray by slot. Pieces keep their slot when a neighbour is used, so nothing jumps under the finger. */
    private var slots: List<Piece?> = emptyList()
    private var dealtAt = -1.0

    /** Show [grid] as it is, ending any movement. */
    fun setBoard(grid: Grid) {
        if (grid.size != gridSize) {
            gridSize = grid.size
            sprites.clear()
            layout()
        }
        val present = HashSet<Long>()
        val added = mutableListOf<Sprite>()
        for (row in grid) for (block in row) {
            if (block == null) continue
            present += block.id
            val sprite = sprites.getOrPut(block.id) { Sprite(block.id, block.color.ordinal).also(added::add) }
            sprite.place(block.position.row, block.position.col)
        }
        sprites.keys.retainAll(present)
        // A dropped piece lands with a little squash; a whole new board just appears
        if (added.size <= 5) added.forEach { it.landedAt = clock }
        drawList = sprites.values.toTypedArray()
        animate(0.2)
    }

    fun setTray(pieces: List<Piece>) {
        val shown = slots.mapNotNullTo(HashSet()) { it?.id }
        if (pieces.isNotEmpty() && pieces.all { it.id in shown }) {
            slots = slots.map { slot -> pieces.firstOrNull { it.id == slot?.id } }
        } else {
            slots = pieces
            dealtAt = clock
        }
        returning = null
        animate(0.3)
    }

    /** The piece has left the tray; the rest stays until [setTray]. */
    fun removeFromTray(piece: Piece) {
        slots = slots.map { slot -> slot?.takeIf { it.id != piece.id } }
        invalidate()
    }

    /** Forget all animations; a new game is starting. */
    fun reset() {
        sprites.clear()
        drawList = emptyArray()
        slots = emptyList()
        overlays.clear()
        for (particle in particles) particle.end = 0.0
        cancelDrag()
        bombCenter = null
        shakeStart = -10.0
        setTutorialTarget(emptyList())
        isInDanger = false
        invalidate()
    }

    /** Pulsing red frame while the board is nearly full. */
    var isInDanger = false
        set(value) {
            field = value
            invalidate()
        }

    private var targetCells: List<GridPosition> = emptyList()
    private var targetStart = 0.0

    /** Cells where the tutorial wants the piece; a hand shows the way. */
    fun setTutorialTarget(cells: List<GridPosition>) {
        targetCells = cells
        targetStart = clock
        invalidate()
    }

    // endregion
    // region Blasts

    /**
     * Play a move: [before] shows the dropped piece, then every step of the chain blasts, and
     * [after] is what remains. Cancel the coroutine to stop.
     */
    suspend fun playBlasts(events: List<BlastEvent>, before: Grid, after: Grid, feedback: BlastFeedback) {
        setBoard(before)
        events.filter { it.powerUpSource != null }.forEach { playPowerUp(it, feedback) }
        // Groups of the same step go off together, as in the rules: all clear, then all push
        val steps = events.filter { it.powerUpSource == null }.groupBy { it.cascadeLevel }.toSortedMap()
        for ((level, groups) in steps) {
            feedback.onCharge(level)
            groups.forEach { burst(it.clearedBlockIds) }
            pause(0.25)
            feedback.onBlast()
            shake(groups.sumOf { it.groupSize } + level * 4)
            var pushTime = 0.15
            for (group in groups) {
                explode(group.clearedPositions, group.groupColor.ordinal)
                addRing(group)
                overlays += ScorePopup(group)
                pushTime = max(pushTime, push(group))
            }
            pause(pushTime + 0.15)
        }
        setBoard(after)
    }

    private suspend fun pause(seconds: Double) {
        animate(seconds + 0.1)
        delay((seconds * 1000).toLong())
    }

    private fun burst(ids: List<Long>, burnsRed: Boolean = false) {
        for (id in ids) sprites[id]?.let {
            it.burstAt = clock
            it.burnsRed = burnsRed
        }
        animate(0.5)
    }

    /** Slide the pushed blocks. Returns how long that takes. */
    private fun push(event: BlastEvent): Double {
        val centerRow = event.clearedPositions.sumOf { it.row }.toFloat() / event.groupSize
        val centerCol = event.clearedPositions.sumOf { it.col }.toFloat() / event.groupSize
        var time = 0.0
        for (pushed in event.pushedBlocks) {
            val sprite = sprites[pushed.blockId] ?: continue
            sprite.fromRow = sprite.row
            sprite.fromCol = sprite.col
            sprite.moveStart = clock
            val to = pushed.to
            if (to != null) {
                sprite.row = to.row.toFloat()
                sprite.col = to.col.toFloat()
                sprite.moveTime = 0.2
            } else {
                // Off the board: fly on, away from the blast, and fade
                val dRow = pushed.from.row - centerRow
                val dCol = pushed.from.col - centerCol
                val distance = max(hypot(dRow, dCol), 0.1f)
                sprite.row += dRow / distance * 3
                sprite.col += dCol / distance * 3
                sprite.fallsOff = true
                sprite.moveTime = 0.3
            }
            time = max(time, sprite.moveTime)
        }
        return time
    }

    private suspend fun playPowerUp(event: BlastEvent, feedback: BlastFeedback) {
        val type = event.powerUpSource ?: return
        val origin = event.powerUpOrigin ?: return
        overlays += PowerUpFlash(type, origin, event)
        feedback.onPowerUp(type)
        shake(max(event.groupSize, 5))
        pause(0.2)
        burst(event.clearedBlockIds)
        // Row and column blasts hit blocks of any colour, so each bursts in its own
        for (id in event.clearedBlockIds) sprites[id]?.let { shards(x(it.col), y(it.row), it.color) }
        overlays += ScorePopup(event)
        pause(0.35)
    }

    /** Play a bomb. The board is updated by the caller afterwards. */
    suspend fun playBomb(result: BombResult, feedback: BlastFeedback) {
        bombCenter = null
        burst(result.clearedBlockIds, burnsRed = true)
        feedback.onBlast()
        shake(12)
        explode(result.clearedPositions, color = -1)
        pause(0.4)
    }

    private fun explode(cells: List<GridPosition>, color: Int) {
        if (cells.isEmpty()) return
        for (position in cells) {
            // A bomb throws coral and yellow pieces
            shards(x(position.col.toFloat()), y(position.row.toFloat()), if (color >= 0) color else if (Random.nextBoolean()) 0 else 4)
        }
        val tint = if (color >= 0) skin!!.colors[color] else 0xFFFF9900.toInt()
        val glow = particle(0.4) ?: return
        glow.x = x(cells.sumOf { it.col }.toFloat() / cells.size)
        glow.y = y(cells.sumOf { it.row }.toFloat() / cells.size)
        glow.size = cell * min(cells.size, 14) * 0.7f
        glow.growth = 1.4f
        glow.color = mix(tint, Color.WHITE, 0.35f)
    }

    private var shakeStart = -10.0
    private var shakeStrength = 0f

    private fun shake(intensity: Int) {
        if (reduceMotion) return
        shakeStart = clock
        shakeStrength = min(intensity * 0.5f, 9f) * dp
        animate(0.3)
    }

    // endregion
    // region Particles

    private class Particle {
        var shard = -1 // block colour of a solid piece, or -1 for a light
        var x = 0f
        var y = 0f
        var dx = 0f
        var dy = 0f
        var gravity = 0f
        var spin = 0f
        var size = 0f
        var growth = 0f
        var color = 0
        var start = 0.0
        var end = 0.0
    }

    // A fixed pool: animations never allocate, and the busiest blast can't slow the phone down
    private val particles = Array(480) { Particle() }
    private var nextParticle = 0

    private fun particle(life: Double): Particle? {
        repeat(particles.size) {
            val candidate = particles[nextParticle]
            nextParticle = (nextParticle + 1) % particles.size
            if (candidate.end <= clock) return candidate.apply {
                shard = -1
                dx = 0f
                dy = 0f
                gravity = 0f
                spin = 0f
                growth = 0.2f
                start = clock
                end = clock + life
                animate(life)
            }
        }
        return null
    }

    private fun random(from: Float, to: Float) = from + Random.nextFloat() * (to - from)

    /** Pieces of a burst block that fall under gravity, plus sparks. */
    private fun shards(x: Float, y: Float, color: Int) {
        repeat(if (reduceMotion) 0 else 4) {
            val p = particle(random(0.5f, 0.8f).toDouble()) ?: return
            p.shard = color
            p.x = x
            p.y = y
            p.size = cell * random(0.16f, 0.3f)
            p.growth = 1f
            p.dx = cell * random(-2.6f, 2.6f)
            p.dy = -cell * random(2f, 7f)
            p.gravity = cell * 24
            p.spin = random(-500f, 500f)
        }
        repeat(if (reduceMotion) 1 else 3) {
            val p = particle(random(0.25f, 0.45f).toDouble()) ?: return
            val angle = random(0f, 2 * PI.toFloat())
            val speed = if (reduceMotion) 0f else cell * random(2f, 5f)
            p.x = x
            p.y = y
            p.dx = cos(angle) * speed
            p.dy = sin(angle) * speed
            p.size = cell * 0.35f
            p.color = mix(skin!!.colors[color], Color.WHITE, 0.6f)
        }
    }

    private var nextAmbient = 0.0
    private val hsv = FloatArray(3)

    private fun hue(hue: Float, saturation: Float): Int {
        hsv[0] = hue * 360
        hsv[1] = saturation
        hsv[2] = 1f
        return Color.HSVToColor(hsv)
    }

    /** Snow, embers and the like that drift over the board with animated skins. */
    private fun spawnAmbient() {
        val effect = skin?.effect ?: return
        if (reduceMotion || art == null || clock < nextAmbient) return
        nextAmbient = clock + random(0.08f, 0.2f)
        val side = cell * gridSize
        val p = particle(random(2.5f, 4.5f).toDouble()) ?: return
        p.x = left + random(-0.05f, 1.05f) * side
        p.y = boardTop + side * 1.05f
        p.dx = random(-12f, 12f) * dp
        p.dy = -side / 3.5f
        p.size = random(6f, 14f) * dp
        when (effect) {
            SkinEffect.SHIMMER -> {
                p.y = boardTop - side * 0.05f
                p.dy = side / 4
                p.color = withAlpha(Color.WHITE, 0.6f)
            }
            SkinEffect.COLOR_SHIFT -> p.color = withAlpha(hue(Random.nextFloat(), 0.9f), 0.6f)
            SkinEffect.EMBER -> p.color = withAlpha(hue(random(0f, 0.12f), 0.95f), 0.8f)
            SkinEffect.NEON_PULSE -> {
                p.y = boardTop + Random.nextFloat() * side
                p.dx = random(-160f, 160f) * dp
                p.dy = random(-160f, 160f) * dp
                p.end = clock + 0.2
                p.color = Color.WHITE
            }
        }
    }

    private fun spawnTrail(x: Float, y: Float, color: Int) {
        if (reduceMotion) return
        val effect = skin?.effect
        repeat(2) {
            val p = particle(random(0.4f, 0.8f).toDouble()) ?: return
            p.x = x + random(-12f, 12f) * dp
            p.y = y + random(-8f, 8f) * dp
            p.dx = random(-25f, 25f) * dp
            p.dy = random(15f, 45f) * dp * if (effect == SkinEffect.EMBER) -1 else 1
            p.size = random(10f, 18f) * dp
            p.color = when (effect) {
                SkinEffect.SHIMMER -> hue(random(0.55f, 0.62f), 0.3f)
                SkinEffect.COLOR_SHIFT -> hue(Random.nextFloat(), 1f)
                SkinEffect.EMBER -> hue(random(0f, 0.12f), 0.95f)
                SkinEffect.NEON_PULSE -> Color.WHITE
                null -> mix(skin!!.colors[color], Color.WHITE, 0.3f)
            }
        }
    }

    // endregion
    // region Texts and rings above the board

    private abstract inner class Overlay(delay: Double, val duration: Double) {
        val start = clock + delay
        init {
            animate(delay + duration)
        }

        /** @param t seconds since the start */
        abstract fun draw(canvas: Canvas, t: Float)
    }

    private val overlays = ArrayList<Overlay>()

    /** 0→1 while [t] goes from [from] to [to]. */
    private fun ramp(t: Float, from: Float, to: Float) = ((t - from) / (to - from)).coerceIn(0f, 1f)
    private fun easeOut(p: Float) = 1 - (1 - p) * (1 - p)

    private fun addRing(event: BlastEvent) {
        if (reduceMotion) return
        val centerX = x(event.clearedPositions.sumOf { it.col }.toFloat() / event.groupSize)
        val centerY = y(event.clearedPositions.sumOf { it.row }.toFloat() / event.groupSize)
        val color = skin!!.colors[event.groupColor.ordinal]
        overlays += object : Overlay(0.0, 0.4) {
            override fun draw(canvas: Canvas, t: Float) {
                val p = easeOut(t / 0.4f)
                line.strokeWidth = (2 + 4 * (1 - p)) * dp
                line.color = withAlpha(color, 0.7f * (1 - p))
                canvas.drawCircle(centerX, centerY, cell * (0.5f + p * max(event.groupSize, 4) * 0.45f), line)
            }
        }
    }

    /** "+240" rising from a blast, with the multiplier for links of a chain. */
    private inner class ScorePopup(event: BlastEvent) : Overlay(0.0, 0.95) {
        private val points = "+${event.points.grouped(resources.configuration.locales[0])}"
        private val chain = if (event.cascadeLevel > 0) resources.getString(R.string.chain_badge, 1 shl event.cascadeLevel) else null
        private val centerX = x(event.clearedPositions.sumOf { it.col }.toFloat() / event.groupSize)
        private val centerY = y(event.clearedPositions.sumOf { it.row }.toFloat() / event.groupSize)

        override fun draw(canvas: Canvas, t: Float) {
            val alpha = 1 - ramp(t, 0.57f, 0.95f)
            val rise = if (reduceMotion) 0f else easeOut(ramp(t, 0.12f, 0.95f)) * cell * 1.5f
            val size = (if (chain != null) 30 else 24) * dp * (0.6f + 0.4f * easeOut(ramp(t, 0f, 0.12f)))
            val reach = measure(points, size) / 2 + 6 * dp
            val x = centerX.coerceIn(reach, max(reach, width - reach))
            drawText(canvas, points, x, centerY - rise + 2.5f * dp, size, withAlpha(AMBER, alpha))
            drawText(canvas, points, x, centerY - rise, size, withAlpha(GOLD, alpha))
            if (chain != null) drawText(canvas, chain, x, centerY - rise + size * 0.8f, 14 * dp, withAlpha(Color.WHITE, alpha))
        }
    }

    /** A card in the middle of the board, e.g. "NEW BEST!". [delay] lets several follow each other. */
    fun showBanner(title: String, subtitle: String, color: Int, delay: Double) {
        overlays += object : Overlay(delay, 1.5) {
            override fun draw(canvas: Canvas, t: Float) {
                val alpha = ramp(t, 0f, 0.15f) * (1 - ramp(t, 1.2f, 1.5f))
                val centerX = left + cell * gridSize / 2
                val centerY = boardTop + cell * gridSize / 2
                val half = min(cell * gridSize * 0.46f, 175 * dp)
                canvas.save()
                if (!reduceMotion) {
                    val scale = 0.6f + 0.4f * easeOut(ramp(t, 0f, 0.2f))
                    canvas.scale(scale, scale, centerX, centerY)
                }
                box.set(centerX - half, centerY - 44 * dp, centerX + half, centerY + 44 * dp)
                fill.color = withAlpha(INK, 0.9f * alpha)
                canvas.drawRoundRect(box, 18 * dp, 18 * dp, fill)
                line.color = withAlpha(color, 0.8f * alpha)
                line.strokeWidth = 2.5f * dp
                canvas.drawRoundRect(box, 18 * dp, 18 * dp, line)
                val room = half * 2 - 24 * dp
                drawText(canvas, title, centerX, centerY - 13 * dp, 32 * dp, withAlpha(color, alpha), room)
                drawText(canvas, subtitle, centerX, centerY + 20 * dp, 15 * dp, withAlpha(Color.WHITE, alpha), room)
                canvas.restore()
            }
        }
    }

    /** "COMBO ×3!" for several blasts in one move. */
    fun showCombo(count: Int) {
        val title = resources.getString(R.string.combo, count)
        val color = if (count >= 4) GOLD else if (count >= 3) 0xFFFF5A3C.toInt() else 0xFFFF9A3C.toInt()
        overlays += object : Overlay(0.0, 1.0) {
            override fun draw(canvas: Canvas, t: Float) {
                val alpha = 1 - ramp(t, 0.7f, 1f)
                val size = 36 * dp * if (reduceMotion) 1.2f else 0.5f + easeOut(ramp(t, 0f, 0.3f))
                val centerX = left + cell * gridSize / 2
                val centerY = boardTop + cell * gridSize / 2
                val room = cell * gridSize
                drawText(canvas, title, centerX, centerY + 3 * dp, size, withAlpha(INK, 0.8f * alpha), room)
                drawText(canvas, title, centerX, centerY, size, withAlpha(color, alpha), room)
            }
        }
    }

    /** A beam along the row or column, or a glow on every block a colour bomb hits. */
    private inner class PowerUpFlash(val type: PowerUpType, val origin: GridPosition, val event: BlastEvent) : Overlay(0.0, 0.45) {
        override fun draw(canvas: Canvas, t: Float) {
            val alpha = 1 - ramp(t, 0.25f, 0.45f)
            val open = if (reduceMotion) 1f else easeOut(ramp(t, 0f, 0.15f))
            val side = cell * gridSize
            val middleX = left + side / 2
            val middleY = boardTop + side / 2
            if (type == PowerUpType.COLOR_BOMB) {
                val color = skin!!.colors[event.groupColor.ordinal]
                fill.color = withAlpha(mix(color, Color.WHITE, 0.4f), 0.55f * alpha)
                for (index in event.clearedPositions.indices) {
                    val position = event.clearedPositions[index]
                    canvas.drawCircle(x(position.col.toFloat()), y(position.row.toFloat()), cell * 0.7f * open, fill)
                }
                drawText(canvas, "★", middleX, middleY, 90 * dp * open, withAlpha(color, alpha))
                return
            }
            val thick = cell * 0.4f
            val reach = (side / 2 + 10 * dp) * open
            if (type == PowerUpType.ROW_BLAST) {
                box.set(middleX - reach, y(origin.row.toFloat()) - thick, middleX + reach, y(origin.row.toFloat()) + thick)
                fill.color = withAlpha(0xFFD94D, 0.75f * alpha)
            } else {
                box.set(x(origin.col.toFloat()) - thick, middleY - reach, x(origin.col.toFloat()) + thick, middleY + reach)
                fill.color = withAlpha(0x4DD9FF, 0.75f * alpha)
            }
            canvas.drawRoundRect(box, radius, radius, fill)
            line.color = withAlpha(Color.WHITE, 0.9f * alpha)
            line.strokeWidth = 2 * dp
            canvas.drawRoundRect(box, radius, radius, line)
        }
    }

    // endregion
    // region Touch

    private var dragged: Piece? = null
    private var dragX = 0f
    private var dragY = 0f
    private var pickedUpAt = 0.0
    private var pickedUpX = 0f
    private var hover: GridPosition? = null
    private var hoverIsValid = false
    private var aimsAtBlast = false
    private var group: List<GridPosition> = emptyList()
    private var pushes: List<PushedBlock> = emptyList()
    private var blastCenterX = 0f
    private var blastCenterY = 0f
    private var badge: String? = null
    private var trailX = 0f
    private var trailY = 0f
    private var bombCenter: GridPosition? = null

    // A piece dropped where it doesn't fit slides back to its place in the tray
    private var returning: Piece? = null
    private var returnedAt = 0.0
    private var returnX = 0f
    private var returnY = 0f

    fun touchDown(x: Float, y: Float) {
        if (!input.acceptsTouch || art == null) return
        if (input.isPlacingBomb) {
            bombCenter = cellAt(x, y)
            invalidate()
            return
        }
        // Generous hit areas overlap, so the piece whose centre is nearest wins
        val index = slots.indices.filter { slots[it] != null && abs(slotX(it) - x) <= cell * 2 && abs(trayY - y) <= cell * 2 }
            .minByOrNull { abs(slotX(it) - x) } ?: return
        val piece = slots[index] ?: return
        dragged = piece
        returning = null
        pickedUpAt = clock
        pickedUpX = slotX(index)
        trailX = x
        trailY = y
        animate(0.15)
        touchMove(x, y)
        input.onPickUp(piece)
    }

    fun touchMove(x: Float, y: Float) {
        if (input.isPlacingBomb) {
            cellAt(x, y)?.let { bombCenter = it }
            invalidate()
            return
        }
        val piece = dragged ?: return
        dragX = x
        dragY = y - cell * 2 // above the finger, or the hand would hide it
        if (hypot(x - trailX, y - trailY) > 4 * dp) {
            trailX = x
            trailY = y
            spawnTrail(dragX, dragY, piece.color.ordinal)
        }
        val origin = cellAt(dragX - (piece.columns() - 1) * cell / 2, dragY - (piece.rows() - 1) * cell / 2)
        if (origin != hover) {
            hover = origin
            updatePreview(piece, origin)
        }
        invalidate()
    }

    fun touchUp(x: Float, y: Float) {
        if (input.isPlacingBomb) {
            bombCenter = null
            invalidate()
            if (input.acceptsTouch) cellAt(x, y)?.let(input::onBomb)
            return
        }
        val piece = dragged ?: return
        val origin = hover
        if (origin != null && hoverIsValid && input.acceptsTouch) {
            clearDrag()
            input.onDrop(piece, origin)
        } else {
            cancelDrag()
        }
    }

    /** Put the piece back, e.g. because the game was paused. */
    fun cancelDrag() {
        dragged?.let {
            returning = it
            returnedAt = clock
            returnX = dragX
            returnY = dragY
            animate(0.25)
        }
        bombCenter = null
        clearDrag()
    }

    private fun clearDrag() {
        dragged = null
        hover = null
        updatePreview(null, null)
        invalidate()
    }

    private fun cellAt(x: Float, y: Float): GridPosition? =
        GridPosition(floor((y - boardTop) / cell).toInt(), floor((x - left) / cell).toInt()).takeIf { it.isValid(gridSize) }

    /** Work out what dropping here would do. Runs only when the piece moves to another cell. */
    private fun updatePreview(piece: Piece?, origin: GridPosition?) {
        group = emptyList()
        pushes = emptyList()
        badge = null
        hoverIsValid = piece != null && origin != null && input.canDrop(piece, origin)
        var willBlast = false
        if (piece != null && origin != null && hoverIsValid && !piece.isPowerUp) {
            group = input.engine.projectedGroup(piece, origin)
            val goal = input.engine.currentMinGroupSize
            willBlast = group.size >= goal
            badge = "${group.size}/$goal"
            if (willBlast) {
                val blasts = input.engine.previewBlasts(piece, origin)
                blasts.firstOrNull()?.let { first ->
                    // All groups of the first step push before the chain starts
                    pushes = blasts.filter { it.cascadeLevel == 0 }.flatMap { it.pushedBlocks }
                    blastCenterX = x(first.clearedPositions.sumOf { it.col }.toFloat() / first.groupSize)
                    blastCenterY = y(first.clearedPositions.sumOf { it.row }.toFloat() / first.groupSize)
                }
                badge = if (blasts.size > 1) resources.getString(R.string.preview_chain, blasts.size)
                else resources.getString(R.string.preview_blast, group.size)
            }
        }
        if (willBlast && !aimsAtBlast) input.onAimedAtBlast()
        aimsAtBlast = willBlast
    }

    private fun Piece.rows() = cells.maxOf { it.row } + 1
    private fun Piece.columns() = cells.maxOf { it.col } + 1

    private fun trayWidth() = min(cell * gridSize + 32 * dp, width - 8 * dp)
    private fun slotX(index: Int) = (width - trayWidth()) / 2 + trayWidth() / max(slots.size, 1) * (index + 0.5f)

    // endregion
    // region Drawing

    private val image = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val light = Paint(Paint.FILTER_BITMAP_FLAG).apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.ADD) }
    private val lightLine = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        xfermode = PorterDuffXfermode(PorterDuff.Mode.ADD)
    }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val box = RectF()
    private val chevron = Path()

    private fun measure(string: String, size: Float): Float {
        text.textSize = size
        return text.measureText(string)
    }

    /** Text centered on a point, made smaller if it is wider than [room]. */
    private fun drawText(canvas: Canvas, string: String, x: Float, y: Float, size: Float, color: Int, room: Float = Float.MAX_VALUE) {
        val wide = measure(string, size)
        if (wide > room) text.textSize = size * room / wide
        text.color = color
        canvas.drawText(string, x, y - (text.ascent() + text.descent()) / 2, text)
    }

    /** A value that swings between 0 and 1 every [period] seconds. */
    private fun pulse(period: Double, offset: Float = 0f): Float =
        if (reduceMotion) 1f else (0.5 - 0.5 * cos((clock / period + offset) * 2 * PI)).toFloat()

    fun draw(canvas: Canvas) {
        val art = art ?: return
        drawTrayPanel(canvas)

        canvas.save()
        val sinceShake = (clock - shakeStart).toFloat()
        if (sinceShake < 0.25f) {
            val strength = shakeStrength * (1 - sinceShake / 0.25f)
            canvas.translate(strength * sin(sinceShake * 97), strength * cos(sinceShake * 83))
        }
        image.alpha = 255
        canvas.drawBitmap(art.board, left - art.boardPadding, boardTop - art.boardPadding, image)
        for (sprite in drawList) if (sprite.burstAt < 0) drawSprite(canvas, art, sprite)
        for (sprite in drawList) if (sprite.burstAt >= 0) drawSprite(canvas, art, sprite)
        canvas.restore()

        drawTutorialTarget(canvas)
        drawPreview(canvas)
        drawBombArea(canvas)
        if (isInDanger) drawDangerFrame(canvas)
        drawTray(canvas, art)
        drawParticles(canvas, art)
        drawDragged(canvas, art)
        drawBadge(canvas)
        drawHand(canvas)

        var index = 0
        while (index < overlays.size) {
            val overlay = overlays[index]
            val t = (clock - overlay.start).toFloat()
            if (t >= overlay.duration) {
                overlays.removeAt(index)
                continue
            }
            if (t >= 0) overlay.draw(canvas, t)
            index++
        }
    }

    private fun drawTrayPanel(canvas: Canvas) {
        val half = trayWidth() / 2
        box.set(width / 2 - half, trayY - cell * 1.25f, width / 2 + half, trayY + cell * 1.25f)
        fill.color = withAlpha(INK, 0.45f)
        canvas.drawRoundRect(box, 24 * dp, 24 * dp, fill)
        line.color = withAlpha(Color.WHITE, 0.07f)
        line.strokeWidth = 2 * dp
        canvas.drawRoundRect(box, 24 * dp, 24 * dp, line)
    }

    private fun drawSprite(canvas: Canvas, art: BlockArt, sprite: Sprite) {
        var row = sprite.row
        var col = sprite.col
        var alpha = 1f
        var scale = 1f
        var flash = 0f
        if (sprite.moveTime > 0) {
            val p = ramp((clock - sprite.moveStart).toFloat(), 0f, sprite.moveTime.toFloat())
            val eased = if (sprite.fallsOff) p * p else easeOut(p)
            row = sprite.fromRow + (row - sprite.fromRow) * eased
            col = sprite.fromCol + (col - sprite.fromCol) * eased
            if (sprite.fallsOff) alpha = 1 - p
        }
        if (sprite.landedAt >= 0 && !reduceMotion) {
            val t = (clock - sprite.landedAt).toFloat()
            scale = if (t < 0.07f) 1.12f - 0.18f * t / 0.07f else min(1f, 0.94f + 0.06f * (t - 0.07f) / 0.08f)
        }
        if (sprite.burstAt >= 0) {
            val t = (clock - sprite.burstAt).toFloat()
            flash = ramp(t, 0f, 0.1f)
            val gone = ramp(t, 0.1f, 0.25f)
            alpha = 1 - gone
            scale = if (reduceMotion) 1f else 1 + gone * if (sprite.burnsRed) -0.7f else 0.4f
        }
        if (alpha <= 0) return
        val x = x(col)
        val y = y(row)
        drawBlockBitmap(canvas, art.blocks[sprite.color], x, y, cell * scale, alpha)
        if (flash > 0) {
            fill.color = withAlpha(if (sprite.burnsRed) 0xFF7A4D else 0xFFFFFF, flash * alpha * 0.9f)
            canvas.drawRoundRect(box, radius, radius, fill)
        } else {
            drawSkinEffect(canvas, sprite.color, sprite.phase)
        }
    }

    /** Draws into [box], which stays set to the block's outline for effects on top. */
    private fun drawBlockBitmap(canvas: Canvas, bitmap: Bitmap, x: Float, y: Float, size: Float, alpha: Float) {
        val half = size / 2 * (1 - 3 * dp / cell)
        box.set(x - half, y - half, x + half, y + half)
        image.alpha = (alpha * 255).toInt()
        canvas.drawBitmap(bitmap, null, box, image)
    }

    /** The living light of animated skins. The block's own colour never changes, so colours stay easy to tell apart. */
    private fun drawSkinEffect(canvas: Canvas, color: Int, phase: Float) {
        val skin = skin ?: return
        val effect = skin.effect ?: return
        val corner = radius * box.width() / cell
        if (effect == SkinEffect.NEON_PULSE) {
            lightLine.strokeWidth = max(2 * dp, box.width() * 0.08f)
            lightLine.color = withAlpha(mix(skin.colors[color], Color.WHITE, 0.5f), 0.35f + 0.65f * pulse(2.2, phase))
            box.inset(lightLine.strokeWidth / 2, lightLine.strokeWidth / 2)
            canvas.drawRoundRect(box, corner, corner, lightLine)
            return
        }
        light.color = when (effect) {
            // A glint, then a rest
            SkinEffect.SHIMMER -> withAlpha(Color.WHITE, if (reduceMotion) 0.1f else 0.28f * max(0f, sin(((clock / 2.6 + phase) % 1.0 * 2 * PI).toFloat())))
            SkinEffect.COLOR_SHIFT -> withAlpha(hue(((clock / 4.2 + phase) % 1.0).toFloat(), 0.9f), 0.2f)
            // Two waves that don't fit together look like an uneven flame
            else -> withAlpha(0xFF7A1A, 0.05f + 0.13f * pulse(0.7, phase) + 0.13f * pulse(0.43, phase * 3))
        }
        canvas.drawRoundRect(box, corner, corner, light)
    }

    private fun drawPiece(canvas: Canvas, art: BlockArt, piece: Piece, x: Float, y: Float, unit: Float, alpha: Float) {
        val startX = x - (piece.columns() - 1) * unit / 2
        val startY = y - (piece.rows() - 1) * unit / 2
        for (index in piece.cells.indices) {
            val position = piece.cells[index]
            val bitmap = piece.powerUp?.let { art.powerUps[it.ordinal] } ?: art.blocks[piece.color.ordinal]
            drawBlockBitmap(canvas, bitmap, startX + position.col * unit, startY + position.row * unit, unit, alpha)
            if (!piece.isPowerUp) drawSkinEffect(canvas, piece.color.ordinal, index * 0.17f)
        }
    }

    private fun drawTray(canvas: Canvas, art: BlockArt) {
        val dealt = if (reduceMotion) 1f else easeOut(ramp((clock - dealtAt).toFloat(), 0f, 0.2f))
        for (index in slots.indices) {
            val piece = slots[index] ?: continue
            var x = slotX(index)
            var y = trayY
            var unit = cell * TRAY_SCALE * (0.6f + 0.4f * dealt)
            if (piece.isPowerUp) unit *= 0.95f + 0.15f * pulse(1.0)
            if (piece === returning) {
                val p = easeOut(ramp((clock - returnedAt).toFloat(), 0f, 0.18f))
                x = returnX + (x - returnX) * p
                y = returnY + (y - returnY) * p
                unit = cell + (unit - cell) * p
            }
            drawPiece(canvas, art, piece, x, y, unit, if (piece === dragged) 0.3f else 1f)
        }
    }

    private fun drawDragged(canvas: Canvas, art: BlockArt) {
        val piece = dragged ?: return
        val p = if (reduceMotion) 1f else easeOut(ramp((clock - pickedUpAt).toFloat(), 0f, 0.1f))
        val unit = cell * (TRAY_SCALE + (1.05f - TRAY_SCALE) * p)
        drawPiece(canvas, art, piece, pickedUpX + (dragX - pickedUpX) * p, trayY + (dragY - trayY) * p, unit, 0.9f)
    }

    private fun drawCell(canvas: Canvas, position: GridPosition, fillColor: Int, lineColor: Int, thickness: Float) {
        val half = cell / 2 - 1.5f * dp
        val x = x(position.col.toFloat())
        val y = y(position.row.toFloat())
        box.set(x - half, y - half, x + half, y + half)
        fill.color = fillColor
        canvas.drawRoundRect(box, radius, radius, fill)
        line.color = lineColor
        line.strokeWidth = thickness * dp
        canvas.drawRoundRect(box, radius, radius, line)
    }

    /** Where the piece will land, the group it joins, and where its blast pushes the neighbours. */
    private fun drawPreview(canvas: Canvas) {
        val piece = dragged ?: return
        val origin = hover ?: return
        val tint = if (piece.isPowerUp || aimsAtBlast) PREVIEW_GOLD else if (hoverIsValid) 0xFF4DFF88.toInt() else 0xFFFF4D4D.toInt()
        if (piece.isPowerUp && !hoverIsValid) return
        if (!piece.isPowerUp && hoverIsValid) {
            for (index in group.indices) {
                val position = group[index]
                if (index < piece.cells.size) continue // the piece's own cells come first in the group
                drawCell(
                    canvas, position, if (aimsAtBlast) withAlpha(PREVIEW_GOLD, 0.25f) else Color.TRANSPARENT,
                    if (aimsAtBlast) PREVIEW_GOLD else withAlpha(Color.WHITE, 0.8f), 2f,
                )
            }
        }
        for (index in piece.cells.indices) {
            val offset = piece.cells[index]
            val row = origin.row + offset.row
            val col = origin.col + offset.col
            if (row !in 0 until gridSize || col !in 0 until gridSize) continue
            val half = cell / 2 - 1.5f * dp
            box.set(x(col.toFloat()) - half, y(row.toFloat()) - half, x(col.toFloat()) + half, y(row.toFloat()) + half)
            fill.color = withAlpha(tint, if (aimsAtBlast) 0.4f else 0.28f)
            canvas.drawRoundRect(box, radius, radius, fill)
            line.color = withAlpha(tint, if (aimsAtBlast) 0.9f else 0.6f)
            line.strokeWidth = 2 * dp
            canvas.drawRoundRect(box, radius, radius, line)
        }
        for (index in pushes.indices) drawArrow(canvas, pushes[index])
    }

    /** An arrow on a block that will be pushed; red if it will fall off the board. */
    private fun drawArrow(canvas: Canvas, push: PushedBlock) {
        val fromX = x(push.from.col.toFloat())
        val fromY = y(push.from.row.toFloat())
        val to = push.to
        val dx: Float
        val dy: Float
        if (to != null) {
            dx = x(to.col.toFloat()) - fromX
            dy = y(to.row.toFloat()) - fromY
        } else {
            // A block in a corner has two ways out: the one pointing away from the blast
            val last = gridSize - 1
            val atSide = push.from.col == 0 || push.from.col == last
            val atTopOrBottom = push.from.row == 0 || push.from.row == last
            val sideways = atSide && (!atTopOrBottom || abs(fromX - blastCenterX) > abs(fromY - blastCenterY))
            dx = if (sideways) (if (push.from.col == 0) -cell else cell) else 0f
            dy = if (sideways) 0f else if (push.from.row == 0) -cell else cell
        }
        canvas.save()
        canvas.translate(fromX + dx * 0.2f, fromY + dy * 0.2f)
        canvas.rotate((atan2(dy, dx) * 180 / PI).toFloat())
        chevron.rewind()
        chevron.moveTo(-cell * 0.08f, -cell * 0.15f)
        chevron.lineTo(cell * 0.08f, 0f)
        chevron.lineTo(-cell * 0.08f, cell * 0.15f)
        line.strokeWidth = cell * 0.16f
        line.color = withAlpha(INK, 0.75f)
        canvas.drawPath(chevron, line)
        line.strokeWidth = cell * 0.085f
        line.color = if (to == null) 0xFFFF6B85.toInt() else Color.WHITE
        canvas.drawPath(chevron, line)
        canvas.restore()
    }

    /** "7/10" while building a group, "BLAST! 12" or "CHAIN ×3!" once it goes off. */
    private fun drawBadge(canvas: Canvas) {
        val piece = dragged ?: return
        val origin = hover ?: return
        val string = badge ?: return
        val size = max(14 * dp, cell * 0.42f) * if (aimsAtBlast) 1 + 0.1f * pulse(0.5) else 1f
        val half = measure(string, size) / 2 + size * 0.6f
        val x = x(origin.col + (piece.columns() - 1) / 2f).coerceIn(half + 4 * dp, max(half + 4 * dp, width - half - 4 * dp))
        // Above the floating piece, so it is never hidden by it
        val y = max(dragY - piece.rows() * cell * 0.55f - size, size)
        box.set(x - half, y - size * 0.8f, x + half, y + size * 0.8f)
        fill.color = if (aimsAtBlast) PREVIEW_GOLD else withAlpha(INK, 0.88f)
        canvas.drawRoundRect(box, size, size, fill)
        line.color = if (aimsAtBlast) Color.WHITE else withAlpha(PREVIEW_GOLD, 0.6f)
        line.strokeWidth = 1.5f * dp
        canvas.drawRoundRect(box, size, size, line)
        drawText(canvas, string, x, y, size, if (aimsAtBlast) 0xFF3A2200.toInt() else Color.WHITE)
    }

    private fun drawBombArea(canvas: Canvas) {
        val center = bombCenter ?: return
        for (row in max(center.row - 2, 0)..min(center.row + 3, gridSize - 1)) {
            for (col in max(center.col - 2, 0)..min(center.col + 3, gridSize - 1)) {
                val half = cell / 2 - dp
                box.set(x(col.toFloat()) - half, y(row.toFloat()) - half, x(col.toFloat()) + half, y(row.toFloat()) + half)
                fill.color = withAlpha(0xFF3B30, 0.35f)
                canvas.drawRoundRect(box, radius, radius, fill)
                line.color = withAlpha(0xFF9F0A, 0.8f)
                line.strokeWidth = 1.5f * dp
                canvas.drawRoundRect(box, radius, radius, line)
            }
        }
    }

    private fun drawDangerFrame(canvas: Canvas) {
        val outset = padding + 3 * dp
        val side = cell * gridSize
        box.set(left - outset, boardTop - outset, left + side + outset, boardTop + side + outset)
        val alpha = 0.25f + 0.75f * pulse(0.9)
        val corner = padding + radius + 3 * dp
        line.strokeWidth = 10 * dp
        line.color = withAlpha(DANGER, alpha * 0.3f)
        canvas.drawRoundRect(box, corner, corner, line)
        line.strokeWidth = 4 * dp
        line.color = withAlpha(DANGER, alpha)
        canvas.drawRoundRect(box, corner, corner, line)
    }

    private fun drawTutorialTarget(canvas: Canvas) {
        val alpha = 0.4f + 0.6f * pulse(1.2)
        for (index in targetCells.indices) {
            drawCell(canvas, targetCells[index], withAlpha(PREVIEW_GOLD, 0.22f * alpha), withAlpha(PREVIEW_GOLD, alpha), 2.5f)
        }
    }

    /** A hand that shows how to drag the piece to the target. */
    private fun drawHand(canvas: Canvas) {
        if (targetCells.isEmpty() || dragged != null || slots.all { it == null }) return
        val t = if (reduceMotion) 0.4f else ((clock - targetStart) % 2.6).toFloat()
        val p = ramp(t, 0.45f, 1.45f).let { it * it * (3 - 2 * it) }
        val endX = x(targetCells.sumOf { it.col }.toFloat() / targetCells.size)
        val endY = y(targetCells.sumOf { it.row }.toFloat() / targetCells.size)
        text.textSize = cell
        text.color = Color.WHITE
        text.alpha = (255 * min(ramp(t, 0f, 0.25f), 1 - ramp(t, 1.75f, 2f))).toInt()
        val startX = slotX(0)
        canvas.drawText(HAND, startX + (endX - startX) * p + cell * 0.15f, trayY + (endY - trayY) * p + cell * 0.95f, text)
    }

    private fun drawParticles(canvas: Canvas, art: BlockArt) {
        for (p in particles) {
            if (p.end <= clock) continue
            val t = (clock - p.start).toFloat()
            val progress = t / (p.end - p.start).toFloat()
            val x = p.x + p.dx * t
            val y = p.y + p.dy * t + p.gravity * t * t / 2
            val half = p.size * (1 + (p.growth - 1) * progress) / 2
            box.set(x - half, y - half, x + half, y + half)
            if (p.shard >= 0) {
                canvas.save()
                canvas.rotate(p.spin * t, x, y)
                image.alpha = (255 * (1 - ramp(progress, 0.6f, 1f))).toInt()
                canvas.drawBitmap(art.blocks[p.shard], null, box, image)
                canvas.restore()
            } else {
                light.color = withAlpha(p.color, Color.alpha(p.color) / 255f * (1 - progress))
                canvas.drawBitmap(art.glow, null, box, light)
            }
        }
    }

    // endregion

    private companion object {
        /** Size of pieces in the tray compared to the board. */
        const val TRAY_SCALE = 0.6f
        const val HAND = "👆"
        const val INK = 0xFF0E0C3A.toInt()
        const val GOLD = 0xFFFFE27A.toInt()
        const val AMBER = 0xFFC25A00.toInt()
        const val PREVIEW_GOLD = 0xFFFFC733.toInt()
        const val DANGER = 0xFFFF4033.toInt()
    }
}
