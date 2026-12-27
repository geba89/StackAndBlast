package com.piotrgebski.stackandblast.game

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import com.piotrgebski.stackandblast.data.Skin
import com.piotrgebski.stackandblast.model.BlockColor
import com.piotrgebski.stackandblast.model.PowerUpType
import kotlin.math.max
import kotlin.math.roundToInt

/** Gold of the power-up blocks. */
const val POWER_UP_GOLD = 0xFFF5B81C.toInt()

/** [color] blended toward [other] by [amount] (0 = unchanged). */
fun mix(color: Int, other: Int, amount: Float): Int {
    fun channel(shift: Int): Int {
        val from = (color shr shift) and 0xFF
        val to = (other shr shift) and 0xFF
        return (from + (to - from) * amount).roundToInt() shl shift
    }
    return channel(24) or channel(16) or channel(8) or channel(0)
}

/** [color] with another opacity, 0 to 1. */
fun withAlpha(color: Int, alpha: Float): Int =
    (color and 0xFFFFFF) or ((alpha.coerceIn(0f, 1f) * 255).roundToInt() shl 24)

/** A mark on every colour, for players who can't tell the colours apart. */
val BlockColor.symbol: String
    get() = when (this) {
        BlockColor.CORAL -> "●"
        BlockColor.BLUE -> "■"
        BlockColor.PURPLE -> "▲"
        BlockColor.GREEN -> "◆"
        BlockColor.YELLOW -> "★"
        BlockColor.PINK -> "♥"
    }

/** Draws one glossy candy block. Slow (many gradients), so results are kept in bitmaps. */
fun drawBlock(canvas: Canvas, color: Int, size: Float, radius: Float, symbol: String? = null) {
    val rect = RectF(0f, 0f, size, size)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    // Body: light at the top, a deeper shade at the bottom
    paint.shader = LinearGradient(
        0f, 0f, 0f, size,
        intArrayOf(mix(color, Color.WHITE, 0.38f), color, mix(color, Color.BLACK, 0.22f)),
        floatArrayOf(0f, 0.48f, 1f), Shader.TileMode.CLAMP,
    )
    canvas.drawRoundRect(rect, radius, radius, paint)
    canvas.save()
    canvas.clipPath(Path().apply { addRoundRect(rect, radius, radius, Path.Direction.CW) })

    // Thickness: the block's side shows below its face
    val bevel = max(2f, (size * 0.1f).roundToInt().toFloat())
    val face = Path().apply { addRoundRect(RectF(0f, -size, size, size - bevel), radius, radius, Path.Direction.CW) }
    val side = Path().apply { addRect(rect, Path.Direction.CW) }
    side.op(face, Path.Op.DIFFERENCE)
    paint.shader = null
    paint.color = mix(color, Color.BLACK, 0.45f)
    canvas.drawPath(side, paint)

    // Rim light that fades out towards the bottom
    val line = max(1f, size * 0.045f)
    paint.style = Paint.Style.STROKE
    paint.strokeWidth = line
    paint.color = Color.WHITE
    paint.shader = LinearGradient(0f, 0f, 0f, size * 0.7f, withAlpha(Color.WHITE, 0.75f), withAlpha(Color.WHITE, 0f), Shader.TileMode.CLAMP)
    canvas.drawRoundRect(RectF(line / 2, line / 2, size - line / 2, size - line / 2), radius, radius, paint)
    paint.style = Paint.Style.FILL

    // Light shining through the candy from below, then gloss at the top left
    fun glow(x: Float, y: Float, flatten: Float, reach: Float, tint: Int, alpha: Float) {
        canvas.save()
        canvas.translate(size * x, size * y)
        canvas.scale(1f, flatten)
        paint.shader = RadialGradient(0f, 0f, size * reach, withAlpha(tint, alpha), withAlpha(tint, 0f), Shader.TileMode.CLAMP)
        canvas.drawCircle(0f, 0f, size * reach, paint)
        canvas.restore()
    }
    glow(0.62f, 0.74f, 0.6f, 0.42f, mix(color, Color.WHITE, 0.45f), 0.5f)
    glow(0.3f, 0.24f, 0.75f, 0.55f, Color.WHITE, 0.55f)
    paint.shader = null
    paint.color = withAlpha(Color.WHITE, 0.75f)
    canvas.drawOval(RectF(size * 0.17f, size * 0.13f, size * 0.39f, size * 0.28f), paint)
    canvas.restore()

    if (symbol != null) {
        paint.color = Color.WHITE
        // Arrows are drawn much smaller than the other marks in Android's font
        paint.textSize = size * if (symbol in "→↓") 0.85f else 0.55f
        paint.isFakeBoldText = symbol in "→↓"
        paint.textAlign = Paint.Align.CENTER
        paint.setShadowLayer(size * 0.05f, 0f, size * 0.03f, withAlpha(Color.BLACK, 0.45f))
        canvas.drawText(symbol, size / 2, size / 2 - (paint.ascent() + paint.descent()) / 2, paint)
    }
}

/** Everything the board draws often, drawn once for the current skin and cell size. */
class BlockArt(skin: Skin, colorBlind: Boolean, cell: Float, gridSize: Int, val radius: Float, val boardPadding: Float, dp: Float) {
    private val size = max(1, (cell - 3 * dp).roundToInt())

    val blocks: List<Bitmap> = BlockColor.entries.map { color ->
        block(skin.colors[color.ordinal], if (colorBlind) color.symbol else null)
    }
    val powerUps: List<Bitmap> = PowerUpType.entries.map { block(POWER_UP_GOLD, it.symbol) }

    /** The panel with all empty cells; its top-left corner is [boardPadding] outside the grid. */
    val board: Bitmap

    // Alpha-only bitmaps take the colour of the paint they are drawn with, so one image serves
    // every tint without creating colour filters while animating
    val glow: Bitmap = Bitmap.createBitmap(GLOW_SIZE, GLOW_SIZE, Bitmap.Config.ALPHA_8).also {
        val half = GLOW_SIZE / 2f
        val paint = Paint()
        paint.shader = RadialGradient(half, half, half, Color.WHITE, withAlpha(Color.WHITE, 0f), Shader.TileMode.CLAMP)
        Canvas(it).drawCircle(half, half, half, paint)
    }

    init {
        val side = (cell * gridSize + boardPadding * 2).roundToInt()
        board = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(board)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        val panel = RectF(dp, dp, side - dp, side - dp)
        paint.color = withAlpha(0x0E0C3A, 0.55f)
        canvas.drawRoundRect(panel, boardPadding + radius, boardPadding + radius, paint)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 2 * dp
        paint.color = withAlpha(Color.WHITE, 0.08f)
        canvas.drawRoundRect(panel, boardPadding + radius, boardPadding + radius, paint)
        paint.style = Paint.Style.FILL

        val inset = 1.5f * dp
        val faint = withAlpha(Color.WHITE, 0.06f)
        val shadow = Paint(Paint.ANTI_ALIAS_FLAG)
        for (row in 0 until gridSize) for (col in 0 until gridSize) {
            val left = boardPadding + col * cell + inset
            val top = boardPadding + row * cell + inset
            val rect = RectF(left, top, left + cell - 2 * inset, top + cell - 2 * inset)
            paint.color = (if ((row + col) % 2 == 0) skin.gridLight else skin.gridDark ?: skin.gridLight) ?: faint
            canvas.drawRoundRect(rect, radius, radius, paint)
            // A shadow from the top edge makes the cell look pressed in
            shadow.shader = LinearGradient(0f, top, 0f, top + cell * 0.3f, withAlpha(Color.BLACK, 0.32f), withAlpha(Color.BLACK, 0f), Shader.TileMode.CLAMP)
            canvas.drawRoundRect(rect, radius, radius, shadow)
        }
    }

    private fun block(color: Int, symbol: String?): Bitmap =
        Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888).also {
            drawBlock(Canvas(it), color, size.toFloat(), radius, symbol)
        }

    private companion object {
        const val GLOW_SIZE = 64
    }
}
