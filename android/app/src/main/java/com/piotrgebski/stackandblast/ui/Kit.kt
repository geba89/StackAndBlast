package com.piotrgebski.stackandblast.ui

import android.graphics.Bitmap
import android.provider.Settings.Global
import androidx.annotation.StringRes
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.piotrgebski.stackandblast.R
import com.piotrgebski.stackandblast.data.PlayerLevel
import com.piotrgebski.stackandblast.data.Skins
import com.piotrgebski.stackandblast.game.drawBlock
import com.piotrgebski.stackandblast.model.BlockColor
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

// The "Candy Pop" look: colours and building blocks shared by every screen.

val Ink = Color(0xFF0E0C3A)
val Gold = Color(0xFFFFE27A)
val Crown = Color(0xFFFFD76A)
val Flame = Color(0xFFFF9A3C)
val Mint = Color(0xFF5BE38F)

/** Dark brown for text on gold. */
val Cocoa = Color(0xFF6B3A00)

/** Secondary text on the purple background. */
val Muted = Color.White.copy(alpha = 0.72f)
private val Top = Color(0xFF4A2AA6)
private val Middle = Color(0xFF2E2B8F)
private val Bottom = Color(0xFF1B2470)

/** The background of cards that lie over the game. */
val CardBrush = Brush.verticalGradient(listOf(Top, Middle, Bottom))

@OptIn(ExperimentalTextApi::class)
private fun nunito(weight: FontWeight) =
    Font(R.font.nunito, weight, variationSettings = FontVariation.Settings(FontVariation.weight(weight.weight)))

/** Nunito, a rounded font (SIL Open Font License, see assets/nunito_ofl.txt). */
val Rounded = FontFamily(nunito(FontWeight.SemiBold), nunito(FontWeight.Bold), nunito(FontWeight.ExtraBold), nunito(FontWeight.Black))

/** Whether the player switched animations off in Android's settings. */
val LocalReduceMotion = staticCompositionLocalOf { false }

@Composable
fun rememberReduceMotion(): Boolean {
    val resolver = LocalContext.current.contentResolver
    return remember(resolver) { Global.getFloat(resolver, Global.ANIMATOR_DURATION_SCALE, 1f) == 0f }
}

/** Limits very large text where the layout has a fixed height (HUD, menu, cards). Text still grows by 30%. */
@Composable
fun LimitedFontScale(content: @Composable () -> Unit) {
    val density = LocalDensity.current
    CompositionLocalProvider(LocalDensity provides Density(density.density, minOf(density.fontScale, 1.3f)), content = content)
}

/** Text in the game's font. With [fit] it shrinks to stay on its lines instead of being cut off. */
@Composable
fun GameText(
    text: String, size: TextUnit, modifier: Modifier = Modifier, color: Color = Color.White,
    weight: FontWeight = FontWeight.Black, align: TextAlign = TextAlign.Start, maxLines: Int = Int.MAX_VALUE, fit: Boolean = false,
) {
    BasicText(
        text, modifier,
        TextStyle(color = color, fontSize = size, fontWeight = weight, fontFamily = Rounded, textAlign = align),
        maxLines = maxLines, overflow = TextOverflow.Ellipsis,
        autoSize = if (fit) TextAutoSize.StepBased(minOf(9f, size.value).sp, size, 0.5.sp) else null,
    )
}

/** Purple to navy, with soft pink and blue glows and a few sparkles. */
@Composable
fun CandyBackground() {
    val sparkles = remember {
        listOf(
            0.10f to 0.14f, 0.82f to 0.10f, 0.30f to 0.34f, 0.90f to 0.42f, 0.15f to 0.62f,
            0.62f to 0.70f, 0.40f to 0.88f, 0.86f to 0.80f, 0.55f to 0.20f, 0.05f to 0.90f,
        )
    }
    Canvas(Modifier.fillMaxSize()) {
        drawRect(CardBrush)
        val reach = size.minDimension * 0.95f
        for ((x, y, color) in listOf(Triple(0.12f, 0.08f, Color(0x4DFF5FA8)), Triple(0.95f, 0.88f, Color(0x4D2F9BFF)))) {
            drawRect(Brush.radialGradient(listOf(color, color.copy(alpha = 0f)), Offset(size.width * x, size.height * y), reach))
        }
        for ((x, y) in sparkles) drawCircle(Color.White.copy(alpha = 0.35f), 1.4.dp.toPx(), Offset(size.width * x, size.height * y))
    }
}

/** Colours of a chunky button: its face, and the darker edge below it. */
class ButtonColors(val top: Color, val bottom: Color, val edge: Color) {
    companion object {
        val Green = ButtonColors(Color(0xFF5BE38F), Color(0xFF1FBF6B), Color(0xFF128A4B))
        val Blue = ButtonColors(Color(0xFF5DB6FF), Color(0xFF2F86F0), Color(0xFF1C5DB0))
        val Orange = ButtonColors(Color(0xFFFF8A6B), Color(0xFFFF5A3C), Color(0xFFB83A22))
        val Purple = ButtonColors(Color(0xFF8E6CFF), Color(0xFF5A3DE0), Color(0xFF3B24A8))
        val GoldBar = ButtonColors(Color(0xFFFFE27A), Color(0xFFFFB21C), Color(0xFFB86E00))
        val Glass = ButtonColors(Color.White.copy(alpha = 0.22f), Color.White.copy(alpha = 0.10f), Ink.copy(alpha = 0.55f))
    }
}

/** A thick candy button that is pushed down while pressed. */
@Composable
fun ChunkyButton(
    onClick: () -> Unit, colors: ButtonColors, modifier: Modifier = Modifier, corner: Dp = 20.dp, depth: Dp = 5.dp,
    enabled: Boolean = true, label: String? = null, content: @Composable BoxScope.() -> Unit,
) {
    val interactions = remember { MutableInteractionSource() }
    val pressed by interactions.collectIsPressedAsState()
    val sink by animateDpAsState(if (pressed) depth * 0.7f else 0.dp, tween(80), label = "press")
    Box(
        modifier
            .alpha(if (enabled) 1f else 0.5f)
            // No ripple: the button itself moves
            .clickable(interactions, indication = null, enabled = enabled, role = Role.Button, onClick = onClick)
            .then(if (label != null) Modifier.clearAndSetSemantics { contentDescription = label } else Modifier)
            .drawBehind {
                val radius = CornerRadius(corner.toPx())
                val face = Size(size.width, size.height - depth.toPx())
                drawRoundRect(colors.edge, Offset(0f, depth.toPx()), face, radius)
                val offset = Offset(0f, sink.toPx())
                drawRoundRect(Brush.verticalGradient(listOf(colors.top, colors.bottom), offset.y, offset.y + face.height), offset, face, radius)
                val line = 2.dp.toPx()
                drawRoundRect(
                    Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.5f), Color.Transparent), offset.y, offset.y + face.height / 2),
                    offset + Offset(line / 2, line / 2), Size(face.width - line, face.height - line), radius, style = Stroke(line),
                )
            }
            .padding(bottom = depth)
            .graphicsLayer { translationY = sink.toPx() },
        contentAlignment = Alignment.Center, content = content,
    )
}

/** A full-width chunky button with an icon and a title. */
@Composable
fun WideButton(
    title: String, icon: ImageVector?, colors: ButtonColors, modifier: Modifier = Modifier, height: Dp = 52.dp,
    size: TextUnit = 17.sp, textColor: Color = Color.White, onClick: () -> Unit,
) {
    ChunkyButton(onClick, colors, modifier.fillMaxWidth(), corner = 18.dp) {
        Row(
            Modifier.heightIn(min = height).padding(horizontal = 12.dp, vertical = 4.dp),
            Arrangement.spacedBy(8.dp), Alignment.CenterVertically,
        ) {
            if (icon != null) Icon(icon, null, Modifier.size((size.value * 1.35f).dp), textColor)
            GameText(title, size, color = textColor, maxLines = 1, fit = true)
        }
    }
}

/** Round glass button with only an icon; [label] is what TalkBack reads. */
@Composable
fun IconButton(icon: ImageVector, label: String, modifier: Modifier = Modifier, size: Dp = 44.dp, onClick: () -> Unit) {
    // Android asks for touch targets of 48 dp; the visible button may be smaller
    ChunkyButton(onClick, ButtonColors.Glass, modifier, corner = size / 2, depth = 3.dp, label = label) {
        Box(Modifier.size(size), Alignment.Center) { Icon(icon, null, Modifier.size(size * 0.52f), Color.White) }
    }
}

/** A dark see-through capsule. */
@Composable
fun Chip(modifier: Modifier = Modifier, height: Dp = 34.dp, content: @Composable RowScope.() -> Unit) {
    Row(
        modifier.heightIn(min = height).background(Ink.copy(alpha = 0.45f), CircleShape)
            .border(1.dp, Color.White.copy(alpha = 0.12f), CircleShape).padding(horizontal = 12.dp),
        Arrangement.spacedBy(6.dp), Alignment.CenterVertically, content,
    )
}

/** A dark see-through card. */
fun Modifier.candyCard(corner: Dp = 20.dp, border: Color = Color.White.copy(alpha = 0.10f), strength: Float = 0.5f): Modifier =
    background(Ink.copy(alpha = strength), RoundedCornerShape(corner)).border(1.5.dp, border, RoundedCornerShape(corner))

/** The sign for XP: a violet disc with a gold star. */
@Composable
fun XpIcon(size: Dp) {
    Box(
        Modifier.size(size).background(Brush.verticalGradient(listOf(Color(0xFFA78BFF), Color(0xFF5A3DE0))), CircleShape)
            .border((size * 0.07f), Color(0xFFD6C9FF), CircleShape),
        Alignment.Center,
    ) { Icon(Icons.Rounded.Star, null, Modifier.size(size * 0.72f), Gold) }
}

/** A reward: "+50 XP". "XP" is the same in every language. */
@Composable
fun Xp(amount: Int, size: TextUnit = 17.sp, color: Color = Gold) {
    Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
        XpIcon((size.value * 1.15f).dp)
        GameText("+$amount XP", size, color = color, maxLines = 1)
    }
}

/** The player's level with the way to the next one, for the menu and the game. */
@Composable
fun LevelChip(level: PlayerLevel, modifier: Modifier = Modifier) {
    val spoken = stringResource(R.string.level, level.level)
    Chip(modifier.clearAndSetSemantics { contentDescription = spoken }) {
        XpIcon(20.dp)
        Column(Modifier.width(30.dp), Arrangement.spacedBy(2.dp), Alignment.CenterHorizontally) {
            GameText("${level.level}", 15.sp, color = Gold, maxLines = 1)
            LevelBar(level, 4.dp)
        }
    }
}

/** How far the player is through the current level. */
@Composable
fun LevelBar(level: PlayerLevel, height: Dp = 8.dp) {
    val share by animateFloatAsState(level.done.toFloat() / level.needed, tween(800), label = "level")
    Box(Modifier.fillMaxWidth().height(height).background(Color.White.copy(alpha = 0.18f), CircleShape)) {
        Box(Modifier.fillMaxHeight().fillMaxWidth(share).background(Gold, CircleShape))
    }
}

/** Level, bar and "120 XP to level 5", for the result of a game and the skins page. */
@Composable
fun LevelProgress(level: PlayerLevel, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth().semantics(mergeDescendants = true) { }, Arrangement.spacedBy(5.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            GameText(stringResource(R.string.level, level.level), 15.sp, Modifier.weight(1f), color = Gold, maxLines = 1, align = TextAlign.Start)
            GameText(stringResource(R.string.level_next, level.needed - level.done, level.level + 1), 13.sp, color = Muted, weight = FontWeight.Bold, maxLines = 1)
        }
        LevelBar(level)
    }
}

/** A small gold label such as "1/3" or "NEW". */
@Composable
fun Badge(text: String) = GameText(
    text, 12.sp, Modifier.background(Gold, RoundedCornerShape(9.dp)).padding(horizontal = 7.dp, vertical = 2.dp), Cocoa, maxLines = 1,
)

/** One candy block, drawn exactly like those on the board. */
@Composable
fun CandyBlock(color: Int, size: Dp, modifier: Modifier = Modifier, symbol: String? = null) {
    val pixels = with(LocalDensity.current) { size.toPx() }
    val image = remember(color, pixels, symbol) {
        Bitmap.createBitmap(pixels.toInt().coerceAtLeast(1), pixels.toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888).also {
            drawBlock(android.graphics.Canvas(it), color, it.width.toFloat(), it.width * 0.22f, symbol)
        }.asImageBitmap()
    }
    Canvas(modifier.size(size)) { drawImage(image) }
}

/** A value that swings between 0 and 1, or stays at 0.5 without animations. */
@Composable
private fun swing(millis: Int): () -> Float {
    if (LocalReduceMotion.current) return { 0.5f }
    val value = rememberInfiniteTransition(label = "swing")
        .animateFloat(0f, 1f, infiniteRepeatable(tween(millis), RepeatMode.Reverse), label = "swing")
    return { value.value }
}

/** Blocks drifting at the edges of the menu. */
@Composable
fun FloatingBlocks() {
    val blocks = remember {
        listOf(
            floatArrayOf(2f, 0.02f, 0.20f, 44f, -18f), floatArrayOf(1f, 0.97f, 0.17f, 44f, 14f),
            floatArrayOf(4f, 0.93f, 0.47f, 32f, -10f), floatArrayOf(3f, 0.06f, 0.50f, 28f, 22f), floatArrayOf(5f, 0.03f, 0.68f, 36f, 12f),
        )
    }
    val float = swing(2600)
    BoxWithConstraints(Modifier.fillMaxSize().clearAndSetSemantics { }) {
        for ((color, x, y, size, tilt) in blocks) {
            CandyBlock(
                Skins.all[0].colors[color.toInt()], size.dp,
                Modifier.offset(maxWidth * x - (size / 2).dp, maxHeight * y).graphicsLayer {
                    translationY = (float() - 0.5f) * 14.dp.toPx()
                    rotationZ = tilt + (float() - 0.5f) * 8
                },
            )
        }
    }
}

/** Text with a colour gradient, a dark outline and a chunky shadow, for scores and titles. */
@Composable
fun OutlinedTitle(
    text: String, size: TextUnit, modifier: Modifier = Modifier,
    fill: List<Color> = listOf(Color(0xFFFFF3A8), Color(0xFFFFC53D), Color(0xFFFF7A1A)),
    outline: Color = Color(0xFF7A2A00), drop: Color = Color(0xFF5A1E00),
) {
    BoxWithConstraints(modifier.semantics { contentDescription = text; heading() }, Alignment.Center) {
        val measurer = rememberTextMeasurer()
        val density = LocalDensity.current
        val style = TextStyle(fontSize = size, fontWeight = FontWeight.Black, fontFamily = Rounded)
        val limit = constraints.maxWidth
        val layout = remember(text, size, limit, density) {
            val full = measurer.measure(text, style, maxLines = 1, softWrap = false)
            val room = limit - with(density) { size.toPx() } * 0.2f
            // Long translations are scaled down to fit
            if (full.size.width <= room) full
            else measurer.measure(text, style.copy(fontSize = size * (room / full.size.width)), maxLines = 1, softWrap = false)
        }
        val margin = with(density) { (layout.layoutInput.style.fontSize.toPx() * 0.1f).toDp() }
        val measured = with(density) { androidx.compose.ui.unit.DpSize(layout.size.width.toDp(), layout.size.height.toDp()) }
        Canvas(Modifier.size(measured.width + margin * 2, measured.height)) {
            val origin = Offset(margin.toPx(), 0f)
            val unit = layout.layoutInput.style.fontSize.toPx()
            val line = Stroke(unit * 0.09f, join = androidx.compose.ui.graphics.StrokeJoin.Round)
            drawText(layout, drop, origin + Offset(0f, unit * 0.07f), drawStyle = line)
            drawText(layout, outline, origin, drawStyle = line)
            // Without an explicit Fill, Compose keeps the outline's style
            drawText(layout, Brush.verticalGradient(fill, size.toPx() * 0.25f, layout.size.height * 0.85f), origin, drawStyle = Fill)
        }
    }
}

/** "STACK & BLAST!" with a row of blocks on top and a slowly turning sunburst behind. */
@Composable
fun Logo(modifier: Modifier = Modifier) {
    val name = stringResource(R.string.logo_spoken)
    BoxWithConstraints(modifier.clearAndSetSemantics { contentDescription = name; heading() }, Alignment.Center) {
        // Designed 380 wide and 230 high; scales to the space there is
        val unit = minOf(maxWidth.value / 380, maxHeight.value / 230, 1.3f)
        val float = swing(2200)
        val turn = if (LocalReduceMotion.current) null else rememberInfiniteTransition(label = "burst")
            .animateFloat(0f, 360f, infiniteRepeatable(tween(60_000, easing = LinearEasing)), label = "burst")
        Canvas(Modifier.size((300 * unit).dp)) {
            rotate(turn?.value ?: 0f) {
                val radius = size.width / 2
                for (ray in 0 until 18) {
                    val start = ray * 2 * PI / 18
                    val end = start + PI / 18
                    val path = Path().apply {
                        moveTo(center.x, center.y)
                        lineTo(center.x + (cos(start) * radius).toFloat(), center.y + (sin(start) * radius).toFloat())
                        lineTo(center.x + (cos(end) * radius).toFloat(), center.y + (sin(end) * radius).toFloat())
                        close()
                    }
                    drawPath(path, Brush.radialGradient(0.15f to Color.White.copy(alpha = 0.12f), 1f to Color.Transparent, center = center, radius = radius))
                }
            }
        }
        // The size of a logo isn't text for reading, so it ignores the font scale
        val density = LocalDensity.current
        CompositionLocalProvider(LocalDensity provides Density(density.density, 1f)) {
            Column(Modifier.graphicsLayer { translationY = (float() - 0.5f) * 6.dp.toPx() }, horizontalAlignment = Alignment.CenterHorizontally) {
                Row(horizontalArrangement = Arrangement.spacedBy((8 * unit).dp)) {
                    val row = listOf(BlockColor.CORAL to -12f, BlockColor.YELLOW to 6f, BlockColor.BLUE to -4f, BlockColor.GREEN to 10f, BlockColor.PINK to -8f)
                    row.forEachIndexed { index, (color, tilt) ->
                        CandyBlock(
                            Skins.all[0].colors[color.ordinal], (30 * unit).dp,
                            Modifier.graphicsLayer {
                                rotationZ = tilt
                                translationY = (if (index % 2 == 1) 8 else 0) * unit * density.density
                            },
                        )
                    }
                }
                val white = listOf(Color.White, Color(0xFFE4DEFF))
                OutlinedTitle("STACK &", (54 * unit).sp, Modifier.offset(y = (6 * unit).dp), white, Color(0xFF2A1B7A), Color(0xFF1A1060))
                OutlinedTitle("BLAST!", (84 * unit).sp, Modifier.offset(y = (-14 * unit).dp))
            }
        }
    }
}

/** Frame of the full-screen pages (settings, stats, …): title bar with a back button, then scrolling content. */
@Composable
fun Page(@StringRes title: Int, onBack: () -> Unit, trailing: @Composable () -> Unit = {}, content: @Composable () -> Unit) {
    Box(Modifier.fillMaxSize()) {
        CandyBackground()
        Column(Modifier.fillMaxSize().safeDrawingPadding(), horizontalAlignment = Alignment.CenterHorizontally) {
            Row(
                Modifier.widthIn(max = 640.dp).fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp),
                Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
            ) {
                IconButton(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.back), onClick = onBack)
                GameText(stringResource(title), 24.sp, Modifier.weight(1f).semantics { heading() }, maxLines = 1, fit = true)
                trailing()
            }
            content()
        }
    }
}

/** Scrolling column for the content of a [Page]. */
@Composable
fun PageColumn(content: @Composable () -> Unit) {
    Column(
        Modifier.widthIn(max = 640.dp).fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
        Arrangement.spacedBy(12.dp),
    ) {
        content()
        Spacer(Modifier.width(1.dp))
    }
}

