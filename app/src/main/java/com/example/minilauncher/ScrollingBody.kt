package com.example.minilauncher

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

/** The body of a screen with no rows. The host scrolls [scroll] with [stepBody]; nothing here takes a key. */
@Composable
fun ScrollingBody(
    scroll: ScrollState,
    modifier: Modifier = Modifier,
    centred: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    if (!centred) {
        Column(
            modifier = modifier
                .fillMaxSize()
                .verticalScroll(scroll)
                .padding(MenuDimens.PillInsets),
            content = content,
        )
        return
    }
    // Inside verticalScroll the column has no height limit, so fillMaxSize
    // cannot give the arrangement room to centre in; the viewport's height can
    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .verticalScroll(scroll)
                .heightIn(min = maxHeight)
                .padding(MenuDimens.PillInsets),
            verticalArrangement = Arrangement.Center,
            content = content,
        )
    }
}

/** A quarter of the viewport per press, so a line read at the bottom is still on screen after the step. */
suspend fun ScrollState.stepBody(direction: Int) {
    animateScrollBy(direction * viewportSize / 4f)
}

@Composable
fun BulletList(items: List<String>) {
    for (item in items) {
        // The bullet is its own text, so a wrapped line hangs under its first line
        Row(modifier = Modifier.padding(bottom = MenuDimens.RowGap)) {
            MenuText("• ", color = MenuColors.ContentDisabled, fontSize = MenuTextSize.Caption)
            MenuText(item, color = MenuColors.ContentDisabled, fontSize = MenuTextSize.Caption)
        }
    }
}
