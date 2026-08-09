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
 * MinUI-style launcher home screen: black background, title top-left, menu
 * below it, A hint bottom-right. Built from the same pieces as OverlayMenu.
 */
@Composable
fun MainMenu(
    entries: List<MenuEntry>,
    selectedIndex: Int,
    onEntryClick: (Int) -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .padding(20.dp)
    ) {
        Column(modifier = Modifier.align(Alignment.TopStart)) {
            // Same padding as the pill rows below so the texts left-align
            OverlayText(
                "MiniLauncher",
                color = Color.White,
                modifier = Modifier
                    .padding(bottom = 12.dp)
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
        HintBar("A" to "OPEN", modifier = Modifier.align(Alignment.BottomEnd))
    }
}

@Preview(widthDp = 640, heightDp = 480)
@Composable
private fun MainMenuPreview() {
    MainMenu(
        entries = listOf(
            MenuEntry("Launch RetroArch") {},
            MenuEntry("Grant Overlay Permission") {},
            MenuEntry("Check Status") {},
        ),
        selectedIndex = 0,
        onEntryClick = {},
    )
}
