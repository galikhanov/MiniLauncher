package com.example.minilauncher

import androidx.compose.foundation.layout.Column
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
 * disc behind it for a multi-disc game (DiscSets.kt). Nothing on it is
 * focusable; B leaves, taken by MainActivity.dispatchKeyEvent. Its BulletList
 * is the setup's too (SetupScreens.kt).
 */

@Composable
fun FilesScreen(files: List<String>) {
    MenuScaffold(
        title = "Files",
        footer = { HintBars(leading = emptyList(), trailing = listOf("B" to "BACK")) },
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(MenuDimens.PillInsets),
        ) {
            BulletList(files)
        }
    }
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
        )
    )
}
