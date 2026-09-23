package com.example.minilauncher

import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.onSizeChanged
import kotlinx.coroutines.launch

/*
 * The files a game is made of, as the game screen's Y opens it: a bulleted
 * list of full file names - one line for a cartridge, the playlist and every
 * disc behind it for a multi-disc game (DiscSets.kt). No row on it takes the
 * focus; B leaves, taken by MainActivity.dispatchKeyEvent. Its ScrollingBody
 * and BulletList are the setup's too (SetupScreens.kt).
 */

@Composable
fun FilesScreen(files: List<String>) {
    MenuScaffold(
        title = "Files",
        footer = { HintBars(leading = emptyList(), trailing = listOf("B" to "BACK")) },
    ) {
        ScrollingBody {
            BulletList(files)
        }
    }
}

/**
 * The body of a rowless screen. With no row to land on the D-pad would do
 * nothing, so the column takes the focus itself and scrolls a quarter of its
 * height per up/down press, a held key repeating. The keys are consumed
 * either way, so the focus search never runs on them.
 */
@Composable
fun ScrollingBody(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    val scrollState = rememberScrollState()
    val scope = rememberCoroutineScope()
    var viewportHeight by remember { mutableIntStateOf(0) }
    Column(
        modifier = modifier
            .fillMaxSize()
            .onSizeChanged { viewportHeight = it.height }
            .menuInitialFocus(true)
            .onKeyEvent { event ->
                val direction = when (event.key) {
                    Key.DirectionUp -> -1
                    Key.DirectionDown -> 1
                    else -> return@onKeyEvent false
                }
                if (event.type == KeyEventType.KeyDown) {
                    scope.launch { scrollState.animateScrollBy(direction * viewportHeight / 4f) }
                }
                true
            }
            .focusable()
            .verticalScroll(scrollState)
            .padding(MenuDimens.PillInsets),
        content = content,
    )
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
