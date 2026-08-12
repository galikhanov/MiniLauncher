package com.example.minilauncher

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/*
 * MinUI-style in-game menu: full-screen dim over the game, title on a black
 * pill top-left, menu below it (shared MenuList, focus-driven - see
 * MenuList.kt), button hints bottom-right. Hosted by GameOverlayService in a
 * TYPE_APPLICATION_OVERLAY window (doc/retroarch-overlay-launcher.md §6.4);
 * the service intercepts B/BACK itself to close the overlay.
 */

private val OverlayFont = FontFamily(Font(R.font.mplus_rounded1c_extrabold))
private val OverlayFontSize = 26.sp
private val ScrimColor = Color(0xB3000000)
internal val PillShape = RoundedCornerShape(percent = 50)

@Composable
fun OverlayMenu(entries: List<MenuEntry>) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(ScrimColor)
            .padding(20.dp)
    ) {
        OverlayText(
            "MiniLauncher Overlay (Option A)",
            color = Color.White,
            modifier = Modifier
                .padding(bottom = 12.dp)
                .background(Color.Black, PillShape)
                .padding(horizontal = 14.dp, vertical = 3.dp),
        )
        MenuList(
            entries = entries,
            modifier = Modifier.weight(1f),
        )
        HintBar(
            "B" to "BACK", "A" to "OKAY",
            modifier = Modifier
                .align(Alignment.End)
                .padding(top = 12.dp),
        )
    }
}

// Legend only - the presses themselves are handled by focus navigation (and
// the service's B/BACK interception)
@Composable
fun HintBar(vararg hints: Pair<String, String>, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier
            .background(Color.Black, PillShape)
            .padding(start = 6.dp, top = 3.dp, end = 14.dp, bottom = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        hints.forEachIndexed { index, (key, label) ->
            if (index > 0) Spacer(Modifier.width(16.dp))
            HintKey(key)
            Spacer(Modifier.width(7.dp))
            OverlayText(label, color = Color.White)
        }
    }
}

// A face button (A, B) is a circle around its single letter; a named button
// (SELECT) would burst that circle, so it gets a pill with the word set much
// smaller instead.
@Composable
private fun HintKey(label: String) {
    val named = label.length > 1
    Box(
        modifier = Modifier
            .height(30.dp)
            .then(if (named) Modifier else Modifier.width(30.dp))
            .background(Color.White, if (named) PillShape else CircleShape)
            .padding(horizontal = if (named) 8.dp else 0.dp),
        contentAlignment = Alignment.Center,
    ) {
        OverlayText(label, color = Color.Black, fontSize = if (named) 13.sp else 22.sp)
    }
}

@Composable
fun OverlayText(
    text: String,
    color: Color,
    modifier: Modifier = Modifier,
    fontSize: TextUnit = OverlayFontSize,
    singleLine: Boolean = false,
    textAlign: TextAlign? = null,
    minLines: Int = 1,
) {
    // MinUI-style truncation: a name that doesn't fit is clipped to one line
    // and fades out at the end (no wrap, no ellipsis). The mask is applied
    // only once layout has reported the text really overflows.
    var clipped by remember(text) { mutableStateOf(false) }
    BasicText(
        text = text,
        modifier = if (singleLine) modifier.fadeClippedEnd(clipped) else modifier,
        style = TextStyle(
            color = color,
            fontSize = fontSize,
            fontFamily = OverlayFont,
            textAlign = textAlign ?: TextAlign.Unspecified,
        ),
        minLines = minLines,
        maxLines = if (singleLine) 1 else Int.MAX_VALUE,
        // softWrap off so the clipped line runs to the edge (into the fade)
        // instead of ending early at the last word boundary that would fit
        softWrap = !singleLine,
        onTextLayout = { if (singleLine) clipped = it.hasVisualOverflow },
    )
}

private val ClipFadeWidth = 24.dp

// DstIn keeps the text's pixels where the mask is opaque and erases them
// where it is transparent; Offscreen compositing scopes the mask to this
// node's own drawing, so the pill background behind the text stays solid.
private fun Modifier.fadeClippedEnd(clipped: Boolean): Modifier =
    if (!clipped) this
    else this
        .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
        .drawWithContent {
            drawContent()
            drawRect(
                brush = Brush.horizontalGradient(
                    0f to Color.Black,
                    1f to Color.Transparent,
                    startX = size.width - ClipFadeWidth.toPx(),
                    endX = size.width,
                ),
                blendMode = BlendMode.DstIn,
            )
        }

// Background approximates the greenish Game Boy screen the overlay dims
@Preview(widthDp = 640, heightDp = 480, showBackground = true, backgroundColor = 0xFF8B9A6D)
@Composable
private fun OverlayMenuPreview() {
    OverlayMenu(
        entries = listOf(
            MenuEntry("Resume") {},
            MenuEntry("Save State (slot 1)") {},
            MenuEntry("Load State (slot 1)") {},
            MenuEntry("Close Game") {},
        ),
    )
}
