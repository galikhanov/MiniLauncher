@file:OptIn(ExperimentalFoundationApi::class)

package com.example.minilauncher

import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.snap
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.unit.Constraints

/*
 * The scrolling menu body shared by every MinUI-style screen (launcher home,
 * game list, in-game overlay).
 *
 * Navigation is Compose's stock focus behaviour: rows are focusable, the
 * D-pad moves focus, the focused row is the highlighted one, and LazyColumn
 * brings the focused row into view (composing rows beyond the viewport as
 * needed). Gamepad buttons arrive via Android's fallback keymap: an unhandled
 * BUTTON_A is re-dispatched as DPAD_CENTER (activating the focused row's
 * clickable); BUTTON_B becomes BACK, handled by the host (BackHandler in
 * MainActivity, key interception in GameOverlayService).
 *
 * Nothing is focused until the first D-pad press - deliberately: no
 * preselected row, and no state to restore after window focus loss.
 */

/** One activatable row of a menu screen. */
data class MenuEntry(val label: String, val onSelect: () -> Unit)

private enum class MenuListSlot { Probe, List }

// Instant bring-into-view: a D-pad step lands like MinUI instead of running
// the default spring animation (which also lags behind key repeats and starts
// with the highlight momentarily off-screen)
private val InstantBringIntoView = object : BringIntoViewSpec {
    override val scrollAnimationSpec: AnimationSpec<Float> = snap()
}

// The viewport is rounded down to a whole number of rows (row height measured
// off a throwaway probe row), so scrolling lands on row boundaries and never
// leaves a row clipped mid-glyph at either edge; the leftover fraction of a
// row stays empty. Touch flings can still stop between boundaries - accepted.
@Composable
fun MenuList(
    entries: List<MenuEntry>,
    modifier: Modifier = Modifier,
) {
    SubcomposeLayout(modifier) { constraints ->
        val rowHeight = subcompose(MenuListSlot.Probe) { MenuRow("Ag", onClick = {}) }
            .first()
            .measure(constraints.copy(minWidth = 0, minHeight = 0, maxHeight = Constraints.Infinity))
            .height
        val listHeight =
            if (rowHeight > 0) constraints.maxHeight - constraints.maxHeight % rowHeight
            else constraints.maxHeight
        val list = subcompose(MenuListSlot.List) {
            CompositionLocalProvider(LocalBringIntoViewSpec provides InstantBringIntoView) {
                LazyColumn {
                    items(entries) { entry ->
                        MenuRow(entry.label, onClick = entry.onSelect)
                    }
                }
            }
        }.first().measure(constraints.copy(minHeight = listHeight, maxHeight = listHeight))
        layout(maxOf(list.width, constraints.minWidth), constraints.maxHeight) {
            list.place(0, 0)
        }
    }
}

@Composable
private fun MenuRow(label: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    var focused by remember { mutableStateOf(false) }
    PillLabel(
        label,
        focused = focused,
        modifier = modifier
            .menuRowFocus { focused = it }
            .menuClickable(onClick),
    )
}
