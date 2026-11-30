package com.galikhanov.minilauncher

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity

/*
 * Navigation is an index, not focus: the host (MainActivity.dispatchKeyEvent,
 * OverlayService.onKey) reads every key and moves Selection.index, and every
 * row paints from it. Nothing here is focusable or takes a key.
 */

/**
 * One row. A menu list shows the label, and a filled or empty circle for
 * [checked]; an options table also shows [value] in place of the circle, and
 * [description] under the table while the row is highlighted. A row not [enabled] is grey and the
 * highlight steps over it.
 */
open class MenuEntry(
    val label: String,
    val value: String? = null,
    val checked: Boolean? = null,
    val description: String = "",
    val enabled: Boolean = true,
    val onSelect: () -> Unit = {},
)

/** Kept by the screen rather than remembered in its list, which a screen swap disposes. */
class Selection {
    var index by mutableIntStateOf(0)
        private set

    // Plain fields: written on dispose or before a scroll, each read once
    var firstVisible = 0
    var toTop = false

    /** Onto [index], or the nearest [enabled] row after it, else before it. */
    fun moveTo(index: Int, count: Int, enabled: (Int) -> Boolean = { true }): Boolean {
        if (count == 0) return false
        val wanted = index.coerceIn(0, count - 1)
        val target = (wanted until count).firstOrNull(enabled) ?: (wanted downTo 0).firstOrNull(enabled) ?: return false
        val moved = target != this.index
        this.index = target
        return moved
    }

    fun step(delta: Int, count: Int, enabled: (Int) -> Boolean = { true }) {
        var next = index + delta
        while (next in 0 until count && !enabled(next)) next += delta
        if (next in 0 until count) index = next
    }

    /** Moves as [moveTo] does, and scrolls the row to the top of the viewport. */
    fun jumpTo(index: Int, count: Int, enabled: (Int) -> Boolean = { true }) {
        toTop = moveTo(index, count, enabled)
    }

    /** Opens a screen not shown yet on [index], scrolled to it. */
    fun openOn(index: Int) {
        this.index = index.coerceAtLeast(0)
        firstVisible = this.index
    }
}

/**
 * The row a letter jump from [from] lands on in [labels], which are in title
 * order: the first row of the next first letter, or with [delta] -1 of the
 * previous one. Case is ignored, as the list's order ignores it; a digit or a
 * sign counts as a letter of its own.
 */
fun letterJump(labels: List<String>, from: Int, delta: Int): Int {
    fun letter(index: Int) = labels[index].firstOrNull()?.uppercaseChar()
    if (from !in labels.indices) return from
    var start = from
    while (start > 0 && letter(start - 1) == letter(from)) start--
    if (delta < 0) {
        if (start == 0) return 0
        var previous = start - 1
        while (previous > 0 && letter(previous - 1) == letter(start - 1)) previous--
        return previous
    }
    var next = from + 1
    while (next < labels.size && letter(next) == letter(from)) next++
    return if (next < labels.size) next else from
}

@Composable
fun MenuList(
    entries: List<MenuEntry>,
    modifier: Modifier = Modifier,
    selection: Selection = remember { Selection() },
) {
    MenuBody(entries.size, modifier, selection = selection) { index ->
        Box(
            Modifier
                .fillMaxWidth()
                .menuRowTap(index == selection.index, entries[index].enabled) {
                    selection.moveTo(index, entries.size)
                    entries[index].onSelect()
                }
                .menuRowGap(),
        ) {
            val entry = entries[index]
            val checked = entry.checked
            if (checked == null) {
                PillLabel(entry.label, selected = index == selection.index, enabled = entry.enabled)
            } else {
                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    // The label gives way to the mark, which a long file name would push off the row
                    Box(modifier = Modifier.weight(1f)) {
                        PillLabel(entry.label, selected = index == selection.index, enabled = entry.enabled)
                    }
                    CheckMark(checked, modifier = Modifier.padding(MenuDimens.PillInsets), enabled = entry.enabled)
                }
            }
        }
    }
}

/**
 * The scrolling body of every screen with rows. A short list is as tall as its
 * rows, so what is laid out under it starts right after them, unless it is
 * [centred] in the viewport. The list opens where [selection] was left and
 * keeps the highlighted row in view.
 */
@Composable
fun MenuBody(
    count: Int,
    modifier: Modifier = Modifier,
    centred: Boolean = false,
    selection: Selection = remember { Selection() },
    row: @Composable (index: Int) -> Unit,
) {
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = selection.firstVisible)
    DisposableEffect(selection) {
        onDispose { selection.firstVisible = listState.firstVisibleItemIndex }
    }
    val rowHeight = MenuDimens.RowHeight
    val rowPx = with(LocalDensity.current) { rowHeight.roundToPx() }
    // Read here, not only in the rows, so the scroll below runs in the frame
    // that moves the highlight
    val selected = selection.index
    // requestScrollToItem from a SideEffect lands in this frame's remeasure. A
    // suspending scrollToItem lands a frame later, and the row would blink out
    // at every step of a held key.
    SideEffect {
        val rows = listState.layoutInfo.viewportSize.height / rowPx
        if (rows > 0) {
            val first = listState.firstVisibleItemIndex
            val target =
                if (selection.toTop) selected
                else first.coerceIn(maxOf(0, selected - rows + 1), selected)
            if (target != first) listState.requestScrollToItem(target)
        }
        selection.toTop = false
    }
    // Cut to whole rows, so no row is drawn in part at either edge; the
    // remainder stays empty, split above and below when centred
    Layout(
        modifier = modifier,
        content = {
            LazyColumn(
                state = listState,
                verticalArrangement = if (centred) Arrangement.Center else Arrangement.Top,
            ) {
                items(count) { index -> Box(Modifier.height(rowHeight)) { row(index) } }
            }
        },
    ) { measurables, constraints ->
        val listHeight = constraints.maxHeight - constraints.maxHeight % rowPx
        val list = measurables.single().measure(
            constraints.copy(minHeight = if (centred) listHeight else 0, maxHeight = listHeight)
        )
        val height = if (centred) constraints.maxHeight else list.height
        layout(maxOf(list.width, constraints.minWidth), height) {
            list.place(0, (height - list.height) / 2)
        }
    }
}
