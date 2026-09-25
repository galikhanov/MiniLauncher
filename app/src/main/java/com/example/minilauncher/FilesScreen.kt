package com.example.minilauncher

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

/*
 * The files a game is made of, as the game screen's Y opens it: a bulleted
 * list of full file names - one line for a cartridge, the playlist and every
 * disc behind it for a multi-disc game (DiscSets.kt). It has no rows; up and
 * down scroll it and B leaves, all MainActivity.dispatchKeyEvent's. Its
 * ScrollingBody and BulletList are the setup's too (SetupScreens.kt).
 */

@Composable
fun FilesScreen(files: List<String>, scroll: ScrollState) {
    MenuScaffold(
        title = "Files",
        footer = { HintBars(leading = emptyList(), trailing = listOf("B" to "BACK")) },
    ) {
        ScrollingBody(scroll) {
            BulletList(files)
        }
    }
}

/**
 * The body of a screen with no rows, scrolled by the host rather than by
 * anything in it: [scroll] belongs to the screen (MainActivity's
 * Screen.scroll), and up and down move it through [stepBody]. Nothing here
 * takes a key.
 */
@Composable
fun ScrollingBody(
    scroll: ScrollState,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(scroll)
            .padding(MenuDimens.PillInsets),
        content = content,
    )
}

/**
 * What one up or down press does to a [ScrollingBody]: a quarter of the
 * viewport, so a line read at the bottom is still on screen after the step.
 */
suspend fun ScrollState.stepBody(direction: Int) {
    animateScrollBy(direction * viewportSize / 4f)
}

/** A bulleted list of plain lines - file names, core titles - in a rowless screen's body. */
@Composable
fun BulletList(items: List<String>) {
    for (item in items) {
        // The bullet is its own text so a wrapped name hangs under its own
        // first line rather than under the bullet
        Row(modifier = Modifier.padding(bottom = MenuDimens.RowGap)) {
            MenuText("• ", color = MenuColors.ContentDisabled, fontSize = MenuTextSize.Caption)
            MenuText(item, color = MenuColors.ContentDisabled, fontSize = MenuTextSize.Caption)
        }
    }
}

@ScreenPreviews
@Composable
private fun FilesScreenPreview() {
    FilesScreen(
        files = listOf(
            "Metal Gear Solid (USA).m3u",
            "Metal Gear Solid (USA) (Disc 1) (Rev 1).chd",
            "Metal Gear Solid (USA) (Disc 2) (Rev 1).chd",
        ),
        scroll = rememberScrollState(),
    )
}
