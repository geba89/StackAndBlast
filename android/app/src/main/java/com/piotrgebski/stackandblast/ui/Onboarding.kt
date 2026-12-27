package com.piotrgebski.stackandblast.ui

import androidx.compose.animation.Crossfade
import androidx.compose.foundation.background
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
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.piotrgebski.stackandblast.R
import com.piotrgebski.stackandblast.data.Skins
import com.piotrgebski.stackandblast.model.GameConstants
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** One page: a small board that plays its [frames] in a loop, and what it shows. */
private class Slide(val title: Int, val text: Int, vararg val frames: List<String>)

private val slides = listOf(
    Slide(
        R.string.intro_place, R.string.intro_place_text,
        listOf(".....", ".....", ".....", ".PP..", "..P.."), listOf(".....", ".PP..", "..P..", ".....", "....."),
    ),
    Slide(
        R.string.intro_match, R.string.intro_match_text,
        listOf("....G", ".BBB.", ".BB..", "Y....", "...CC"), listOf("....G", ".BBBB", ".BBBB", "Y.BB.", "...CC"), listOf("....G", ".....", ".....", "Y....", "...CC"),
    ),
    Slide(
        R.string.intro_chain, R.string.intro_chain_text,
        listOf(".....", "GG.GG", "..G..", "CCCCC", "....."), listOf(".....", "GGGGG", ".....", ".....", "....."), listOf(".....", ".....", ".....", ".....", "....."),
    ),
    Slide(
        R.string.intro_bomb, R.string.intro_bomb_text,
        listOf("KGYBC", "PCBYG", "BYKPB", "GPCKY", "CBGYP"), listOf("K...C", "P...G", "B...B", "GPCKY", "CBGYP"),
    ),
)

/** The first launch: four pages about the rules. Afterwards PLAY starts the interactive tutorial. */
@Composable
fun Onboarding(onDone: () -> Unit) {
    val pager = rememberPagerState { slides.size }
    val scope = rememberCoroutineScope()
    Box(Modifier.fillMaxSize()) {
        CandyBackground()
        Column(Modifier.fillMaxSize().safeDrawingPadding().padding(vertical = 20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            HorizontalPager(pager, Modifier.weight(1f)) { index ->
                val slide = slides[index]
                Column(
                    Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 28.dp),
                    Arrangement.spacedBy(18.dp, Alignment.CenterVertically), Alignment.CenterHorizontally,
                ) {
                    Demo(slide, isPlaying = pager.currentPage == index)
                    GameText(stringResource(slide.title), 28.sp, Modifier.semantics { heading() }, align = TextAlign.Center)
                    GameText(
                        stringResource(slide.text, GameConstants.initialMinGroupSize(GameConstants.DEFAULT_GRID_SIZE)), 17.sp,
                        Modifier.widthIn(max = 440.dp), weight = FontWeight.Bold, align = TextAlign.Center,
                    )
                }
            }
            Row(Modifier.padding(16.dp), Arrangement.spacedBy(8.dp)) {
                repeat(slides.size) {
                    Box(Modifier.size(9.dp).background(if (it == pager.currentPage) Gold else Color.White.copy(alpha = 0.3f), CircleShape))
                }
            }
            val isLast = pager.currentPage == slides.lastIndex
            WideButton(
                stringResource(if (isLast) R.string.lets_play else R.string.next), null, ButtonColors.Green,
                Modifier.widthIn(max = 420.dp).fillMaxWidth().padding(horizontal = 28.dp), 56.dp, 20.sp,
            ) { if (isLast) onDone() else scope.launch { pager.animateScrollToPage(pager.currentPage + 1) } }
        }
    }
}

@Composable
private fun Demo(slide: Slide, isPlaying: Boolean) {
    var frame by remember { mutableIntStateOf(0) }
    LaunchedEffect(isPlaying) {
        frame = 0
        while (isPlaying) {
            delay(1_300)
            frame = (frame + 1) % slide.frames.size
        }
    }
    Crossfade(frame, Modifier.candyCard(24.dp).padding(10.dp).clearAndSetSemantics { }, label = "demo") { index ->
        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            for (row in slide.frames[index]) Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                for (cell in row) when (cell) {
                    '.' -> Box(Modifier.size(42.dp).background(Color.White.copy(alpha = 0.06f), RoundedCornerShape(9.dp)))
                    else -> CandyBlock(Skins.all[0].colors["CBPGYK".indexOf(cell)], 42.dp)
                }
            }
        }
    }
}
