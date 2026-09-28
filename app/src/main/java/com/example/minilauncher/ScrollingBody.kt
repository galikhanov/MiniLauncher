package com.example.minilauncher

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

/*
 * The body of the screens with no rows - the game screen's tabs, the setup's
 * instructions (SetupScreens.kt): a column the host scrolls, and the bulleted
 * list most of them show in it. Up and down are MainActivity.dispatchKeyEvent's,
 * which moves the screen's own ScrollState through stepBody.
 */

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
