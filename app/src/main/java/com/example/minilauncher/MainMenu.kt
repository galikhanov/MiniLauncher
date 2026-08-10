package com.example.minilauncher

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp

/*
 * MinUI-style launcher screen: black background, title top-left, menu below
 * it, button hints bottom-right. Title and hint bar stay fixed; the MenuList
 * between them scrolls (see MenuList.kt for the focus-driven navigation
 * model). Used for every level of the launcher menu (home, per-console game
 * list).
 */
@Composable
fun LauncherScreen(
    title: String,
    entries: List<MenuEntry>,
    hints: List<Pair<String, String>>,
    emptyText: String = "Empty",
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .padding(20.dp)
    ) {
        // Same padding as the pill rows below so the texts left-align
        OverlayText(
            title,
            color = Color.White,
            modifier = Modifier
                .padding(bottom = 12.dp)
                .padding(horizontal = 14.dp, vertical = 3.dp),
        )
        if (entries.isEmpty()) {
            Box(modifier = Modifier.weight(1f)) {
                OverlayText(
                    emptyText,
                    color = Color.White,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 3.dp),
                )
            }
        } else {
            MenuList(
                entries = entries,
                modifier = Modifier.weight(1f),
            )
        }
        HintBar(
            *hints.toTypedArray(),
            modifier = Modifier
                .align(Alignment.End)
                .padding(top = 12.dp),
        )
    }
}

@Preview(widthDp = 640, heightDp = 480)
@Composable
private fun HomeScreenPreview() {
    LauncherScreen(
        title = "MiniLauncher",
        entries = listOf(
            MenuEntry("GBA") {},
            MenuEntry("Grant Overlay Permission") {},
            MenuEntry("Check Status") {},
        ),
        hints = listOf("A" to "OPEN"),
    )
}

@Preview(widthDp = 640, heightDp = 480)
@Composable
private fun GameListPreview() {
    LauncherScreen(
        title = "GBA",
        entries = (1..20).map {
            val label = if (it == 9)
                "Game With a Very Long Name That Cannot Possibly Fit on One Line (USA) (En,Fr,De)"
            else
                "Game Title $it"
            MenuEntry(label) {}
        },
        hints = listOf("B" to "BACK", "A" to "PLAY"),
    )
}
