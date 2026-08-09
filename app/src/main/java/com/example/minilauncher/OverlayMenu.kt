package com.example.minilauncher

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/*
 * MinUI-style in-game menu: full-screen dim over the game, title on a black
 * pill top-left, menu below it with the selected row inverted on a white
 * pill, button hints bottom-right. Hosted by GameOverlayService in a
 * TYPE_APPLICATION_OVERLAY window (doc/retroarch-overlay-launcher.md §6.4).
 */

private val OverlayFont = FontFamily(Font(R.font.mplus_rounded1c_extrabold))
private val OverlayFontSize = 26.sp
private val ScrimColor = Color(0xB3000000)
private val PillShape = RoundedCornerShape(percent = 50)

@Composable
fun OverlayMenu(
    entries: List<MenuEntry>,
    selectedIndex: Int,
    onEntryClick: (Int) -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(ScrimColor)
            .padding(20.dp)
    ) {
        Column(modifier = Modifier.align(Alignment.TopStart)) {
            OverlayText(
                "MiniLauncher Overlay (Option A)",
                color = Color.White,
                modifier = Modifier
                    .padding(bottom = 12.dp)
                    .background(Color.Black, PillShape)
                    .padding(horizontal = 14.dp, vertical = 3.dp),
            )
            entries.forEachIndexed { index, entry ->
                MenuItem(
                    entry.label,
                    selected = index == selectedIndex,
                    onClick = { onEntryClick(index) },
                )
            }
        }
        HintBar("B" to "BACK", "A" to "OKAY", modifier = Modifier.align(Alignment.BottomEnd))
    }
}

@Composable
fun MenuItem(label: String, selected: Boolean = false, onClick: () -> Unit) {
    OverlayText(
        label,
        color = if (selected) Color.Black else Color.White,
        modifier = Modifier
            .padding(top = 4.dp)
            .clip(PillShape)
            .background(if (selected) Color.White else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 3.dp),
    )
}

// Legend only - the presses themselves are handled by MenuSelection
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

@Composable
private fun HintKey(letter: String) {
    Box(
        modifier = Modifier
            .size(30.dp)
            .background(Color.White, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        OverlayText(letter, color = Color.Black, fontSize = 22.sp)
    }
}

@Composable
fun OverlayText(
    text: String,
    color: Color,
    modifier: Modifier = Modifier,
    fontSize: TextUnit = OverlayFontSize,
) {
    BasicText(
        text = text,
        modifier = modifier,
        style = TextStyle(
            color = color,
            fontSize = fontSize,
            fontFamily = OverlayFont,
        ),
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
        selectedIndex = 0,
        onEntryClick = {},
    )
}
