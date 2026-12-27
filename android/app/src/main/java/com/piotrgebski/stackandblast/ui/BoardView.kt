package com.piotrgebski.stackandblast.ui

import android.graphics.Typeface
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFontFamilyResolver
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import com.piotrgebski.stackandblast.data.Skin
import com.piotrgebski.stackandblast.game.BoardScene

/**
 * Shows a [BoardScene] and passes touches to it.
 *
 * @param top height in pixels that is covered by the HUD
 */
@Composable
fun BoardView(scene: BoardScene, skin: Skin, colorBlind: Boolean, top: Float, description: String, modifier: Modifier = Modifier) {
    val resources = LocalResources.current
    val density = LocalDensity.current
    val reduceMotion = LocalReduceMotion.current
    // The scene draws with Android's own canvas, which needs the font in its Android form
    val typeface = LocalFontFamilyResolver.current.resolve(Rounded, FontWeight.Black).value as Typeface
    SideEffect {
        scene.reduceMotion = reduceMotion
        scene.setUp(resources, typeface, density.density)
        scene.setLook(skin, colorBlind)
    }

    // Reading this while drawing makes every new frame redraw the canvas, and only the canvas
    var frame by remember { mutableLongStateOf(0L) }
    LaunchedEffect(scene) {
        while (true) {
            scene.awaitWork()
            withFrameNanos {
                scene.advance(it)
                frame = it
            }
        }
    }
    Canvas(
        modifier
            .semantics { contentDescription = description }
            .pointerInput(scene) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    var last = down.position
                    scene.touchDown(last.x, last.y)
                    while (true) {
                        // Only the finger that picked the piece up moves it
                        val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id }
                        if (change == null || change.isConsumed) {
                            scene.cancelDrag()
                            break
                        }
                        last = change.position
                        change.consume()
                        if (!change.pressed) {
                            scene.touchUp(last.x, last.y)
                            break
                        }
                        scene.touchMove(last.x, last.y)
                    }
                }
            },
    ) {
        frame
        scene.resize(size.width, size.height, top)
        drawIntoCanvas { scene.draw(it.nativeCanvas) }
    }
}
