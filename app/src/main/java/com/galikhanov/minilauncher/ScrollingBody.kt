package com.galikhanov.minilauncher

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
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp

/**
 * The body of a screen with no rows. The host scrolls [scroll] with [stepBody]; nothing here takes a key.
 * Without [arrows] the caller puts [scrollArrows] on a wider box, so they centre on the screen.
 */
@Composable
fun ScrollingBody(
    scroll: ScrollState,
    modifier: Modifier = Modifier,
    centred: Boolean = false,
    arrows: Boolean = true,
    content: @Composable ColumnScope.() -> Unit,
) {
    val arrowsModifier = if (arrows) Modifier.scrollArrows(scroll) else Modifier
    if (!centred) {
        Column(
            modifier = modifier
                .fillMaxSize()
                .then(arrowsModifier)
                .verticalScroll(scroll)
                .padding(MenuDimens.PillInsets),
            content = content,
        )
        return
    }
    // Inside verticalScroll the column has no height limit, so fillMaxSize
    // cannot give the arrangement room to centre in; the viewport's height can
    BoxWithConstraints(modifier = modifier.fillMaxSize().then(arrowsModifier)) {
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

// Outside the body, clear of a line cut at its edge. That can reach into the
// title's or the hints' row, which is accepted. Read in draw alone: a scroll
// step repaints them without recomposing.
fun Modifier.scrollArrows(scroll: ScrollState): Modifier = drawWithContent {
    drawContent()
    val offset = MenuDimens.ScrollArrowGap.toPx() + MenuDimens.ScrollArrowStroke.toPx() / 2 +
        MenuDimens.ScrollArrow.height.toPx() / 2
    if (scroll.canScrollBackward) drawArrow(centreY = -offset, up = true)
    if (scroll.canScrollForward) drawArrow(centreY = size.height + offset, up = false)
}

private fun DrawScope.drawArrow(centreY: Float, up: Boolean) {
    val arrow = MenuDimens.ScrollArrow.toSize()
    val left = (size.width - arrow.width) / 2
    val tip = if (up) -arrow.height / 2 else arrow.height / 2
    val path = Path().apply {
        moveTo(left, centreY - tip)
        lineTo(left + arrow.width / 2, centreY + tip)
        lineTo(left + arrow.width, centreY - tip)
    }
    val stroke = Stroke(width = MenuDimens.ScrollArrowStroke.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
    drawPath(path, MenuColors.Content, style = stroke)
}

/** A quarter of the viewport per press, so a line read at the bottom is still on screen after the step. */
suspend fun ScrollState.stepBody(direction: Int) {
    animateScrollBy(direction * viewportSize / 4f)
}

@Composable
fun Heading(text: String, modifier: Modifier = Modifier) {
    MenuText(text, color = MenuColors.Content, modifier = modifier.padding(bottom = MenuDimens.RowGap))
}

@Composable
fun Paragraph(text: String, gapBelow: Dp = MenuDimens.SectionGap) {
    MenuText(
        text,
        color = MenuColors.Content,
        fontSize = MenuTextSize.Caption,
        modifier = Modifier.padding(bottom = gapBelow),
    )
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
