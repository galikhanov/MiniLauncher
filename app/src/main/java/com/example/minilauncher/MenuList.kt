package com.example.minilauncher

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density

/*
 * The scrolling menu body shared by every MinUI-style screen (launcher home,
 * game list, in-game overlay, and - through MenuBody - the options screens in
 * OptionsMenu.kt).
 *
 * The highlighted row is [Selection.index], and the host - MainActivity for
 * the launcher, OverlayService for the overlay - is the one place that reads a
 * key and decides what it means: the D-pad moves the index, and the other keys
 * run the highlighted row's [RowKeys]. Nothing here is focusable or takes a
 * key, and every row paints from that one index, including one the lazy list
 * composes again (scrolled back into view, or precomposed by the prefetcher).
 * [MenuBody] keeps the highlighted row inside the viewport, in the frame that
 * paints it - see its SideEffect.
 */

/**
 * One activatable row of a menu screen. A row with [enabled] false is dimmed and
 * skipped by the D-pad. [onSelected] fires when the highlight lands on the row,
 * for a screen that shows something beside it (the game list's resume hint).
 * [onX] is the row's second action, on X, which a game with a resume state
 * resumes from while A opens the game's screen.
 */
data class MenuEntry(
    val label: String,
    val enabled: Boolean = true,
    val onSelected: () -> Unit = {},
    val onX: (() -> Unit)? = null,
    val onSelect: () -> Unit,
)

/** What the host runs for this row (MainActivity.dispatchKeyEvent, OverlayService.onKey). */
fun MenuEntry.keys(): RowKeys =
    RowKeys(onActivate = onSelect, onX = onX)

/**
 * Which row of a screen is highlighted, and where its list was scrolled. Kept
 * by the screen rather than remembered inside the list, because a screen swap
 * disposes the list and everything remembered in it (MainActivity's key()); a
 * screen that has never been shown starts on its first row.
 *
 * [index] is snapshot state - it is what the rows paint from - while
 * [firstVisible] is a plain field, written from a dispose callback and read
 * once when the list is built.
 */
class Selection {
    var index by mutableIntStateOf(0)
        private set

    var firstVisible = 0

    /**
     * Set by [jumpTo] and cleared by [MenuBody]'s next scroll, which then
     * brings the highlighted row to the top of the viewport instead of only
     * just inside it. A plain field, read once in a SideEffect.
     */
    var toTop = false

    /**
     * Puts the highlight on [index] if it can go there, else on the nearest
     * [enabled] row after it, else before it. Answers whether it moved, so a
     * host can tell a press that did nothing from one that did.
     */
    fun moveTo(index: Int, count: Int, enabled: (Int) -> Boolean): Boolean {
        if (count == 0) return false
        val wanted = index.coerceIn(0, count - 1)
        val landed = (wanted until count).firstOrNull(enabled)
            ?: (wanted downTo 0).firstOrNull(enabled)
            ?: return false
        val moved = landed != this.index
        this.index = landed
        return moved
    }

    /**
     * Steps [delta] rows, stopping at the ends rather than wrapping and
     * stepping over the disabled rows on the way.
     */
    fun step(delta: Int, count: Int, enabled: (Int) -> Boolean): Boolean {
        var next = index + delta
        while (next in 0 until count && !enabled(next)) next += delta
        if (next !in 0 until count) return false
        return moveTo(next, count, enabled)
    }

    /**
     * Moves the highlight as [moveTo] does, and scrolls the row it lands on to
     * the top of the viewport: a jump to a letter shows the rows after it.
     */
    fun jumpTo(index: Int, count: Int, enabled: (Int) -> Boolean): Boolean {
        val moved = moveTo(index, count, enabled)
        toTop = moved
        return moved
    }

    /**
     * Opens a screen not yet shown on [index] rather than on its first row,
     * scrolled to it as well: the list follows the highlight only once it has
     * been measured, so a row past the first screenful would open unseen.
     * [settle] then keeps it inside the rows.
     */
    fun openOn(index: Int) {
        this.index = index.coerceAtLeast(0)
        firstVisible = this.index
    }

    /**
     * Where the highlight starts when the screen is shown: the row it was left
     * on, or the nearest enabled one when that row has since been disabled or
     * dropped (a removed console's row, on home).
     */
    fun settle(count: Int, enabled: (Int) -> Boolean) {
        moveTo(index, count, enabled)
    }
}

/**
 * The row a letter jump from [from] lands on in [labels], which are in title
 * order: with [delta] 1 the first row of the next first letter, with -1 the
 * first row of the one before the letter [from] is under. The ends hold - the
 * first row for a jump back from the first letter, [from] itself for one on
 * from the last. A letter's case is ignored, as the list's order ignores it;
 * a digit or a sign is a letter of its own.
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

private enum class MenuListSlot { Probe, List }

/**
 * How many whole rows the viewport holds, which is what the scroll in
 * [MenuBody] measures against. A plain field for the same reason
 * [MenuRowHeight] is: it is written from inside a measure block, where a
 * snapshot write would invalidate the layout that produced it.
 */
private class RowViewport {
    var rows = 0
}

/**
 * Cached height of one menu row, for the viewport rounding in [MenuBody]. The
 * height only depends on the width, the density and the font scale, but the
 * measure block below reruns on every scroll step and every move of the
 * highlight.
 *
 * Plain fields rather than snapshot state: this is written from inside a
 * measure block, where a snapshot write would invalidate the layout that
 * produced it.
 */
class MenuRowHeight {
    private var width = -1
    private var density = 0f
    private var fontScale = 0f
    private var height = 0

    fun get(width: Int, density: Density, measure: () -> Int): Int {
        if (width != this.width ||
            density.density != this.density ||
            density.fontScale != this.fontScale
        ) {
            height = measure()
            this.width = width
            this.density = density.density
            this.fontScale = density.fontScale
        }
        return height
    }
}

/** Provided outside MainActivity's key(current), so a screen swap reuses the measurement. */
val LocalMenuRowHeight = staticCompositionLocalOf { MenuRowHeight() }

@Composable
fun MenuList(
    entries: List<MenuEntry>,
    modifier: Modifier = Modifier,
    selection: Selection = remember { Selection() },
) {
    MenuBody(entries.size, modifier, selection = selection) { index ->
        val entry = entries[index]
        MenuRow(
            entry.label,
            entry.enabled,
            selected = index == selection.index,
            onTap = { selection.moveTo(index, entries.size) { entries[it].enabled } },
            onActivate = entry.onSelect,
        )
    }
}

/**
 * The scrolling body on its own, for a screen whose rows are not [MenuEntry]
 * rows - the options screens draw a label/value table through it. A list
 * that does not fill the viewport is only as tall as its rows, so what is
 * laid out under it (the overlay's stacked slot panel) starts right after
 * them; [centred] instead holds the whole viewport and gathers the rows
 * around the middle of it. A list that overflows scrolls either way.
 *
 * The viewport is rounded down to a whole number of rows (row height measured
 * off a throwaway probe row), so scrolling lands on row boundaries and never
 * leaves a row clipped mid-glyph at either edge; the leftover fraction of a
 * row stays empty. Touch flings can still stop between boundaries - accepted.
 *
 * The list opens scrolled to where [selection] says it was left, and follows
 * the highlight from then on, in the same frame that paints it - see the
 * SideEffect below for why that matters.
 */
@Composable
fun MenuBody(
    count: Int,
    modifier: Modifier = Modifier,
    centred: Boolean = false,
    selection: Selection = remember { Selection() },
    row: @Composable (index: Int) -> Unit,
) {
    val rowHeights = LocalMenuRowHeight.current
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = selection.firstVisible)
    val viewport = remember { RowViewport() }
    DisposableEffect(selection) {
        onDispose { selection.firstVisible = listState.firstVisibleItemIndex }
    }
    // Read here, not only in the rows, so this composable recomposes when the
    // highlight moves - which is what gets the scroll below into the same
    // frame that paints the new row.
    val selected = selection.index
    // Keeps the highlighted row inside the viewport. The scroll must land in
    // the frame that paints the row, or the row is briefly neither drawn where
    // it was nor drawn where it is going, which reads as a blink at every step
    // of a held key - hence requestScrollToItem, which the next remeasure
    // applies, from a SideEffect, which runs before that remeasure. A
    // suspending scrollToItem would land a frame or more later.
    //
    // The scroll is measured from what the list actually shows rather than
    // from anything remembered, so a touch scroll is where it starts, and only
    // the distance that brings the row back inside is taken - a step down the
    // list moves it one row rather than recentring it.
    SideEffect {
        val rows = viewport.rows
        if (rows > 0) {
            val first = listState.firstVisibleItemIndex
            val target =
                if (selection.toTop) selected
                else first.coerceIn(maxOf(0, selected - rows + 1), selected)
            if (target != first) listState.requestScrollToItem(target)
        }
        selection.toTop = false
    }
    SubcomposeLayout(modifier) { constraints ->
        val rowHeight = rowHeights.get(constraints.maxWidth, this) {
            subcompose(MenuListSlot.Probe) { MenuRow("Ag", selected = false) }
                .first()
                .measure(
                    constraints.copy(minWidth = 0, minHeight = 0, maxHeight = Constraints.Infinity)
                )
                .height
        }
        val listHeight =
            if (rowHeight > 0) constraints.maxHeight - constraints.maxHeight % rowHeight
            else constraints.maxHeight
        viewport.rows = if (rowHeight > 0) listHeight / rowHeight else 0
        val list = subcompose(MenuListSlot.List) {
            LazyColumn(
                state = listState,
                verticalArrangement = if (centred) Arrangement.Center else Arrangement.Top
            ) {
                items(count) { index -> row(index) }
            }
        }.first().measure(
            constraints.copy(minHeight = if (centred) listHeight else 0, maxHeight = listHeight)
        )
        layout(
            maxOf(list.width, constraints.minWidth),
            if (centred) constraints.maxHeight else list.height,
        ) {
            // A centred list splits the rounded-off fraction of a row between
            // top and bottom, so its middle really is the viewport's
            list.place(0, if (centred) (constraints.maxHeight - listHeight) / 2 else 0)
        }
    }
}

@Composable
private fun MenuRow(
    label: String,
    enabled: Boolean = true,
    selected: Boolean,
    onTap: () -> Unit = {},
    onActivate: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    // Full width for the tap target and so every row reports the same size to
    // accessibility, the pill being only as wide as its text
    Box(
        modifier
            .fillMaxWidth()
            .menuRowTap(enabled, selected) {
                onTap()
                onActivate()
            }
            .menuRowGap(),
    ) {
        PillLabel(label, selected = selected, enabled = enabled)
    }
}
