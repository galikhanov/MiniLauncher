@file:OptIn(ExperimentalFoundationApi::class)

package com.example.minilauncher

import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.snap
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density

/*
 * The scrolling menu body shared by every MinUI-style screen (launcher home,
 * game list, in-game overlay, and - through MenuBody - the options screens in
 * OptionsMenu.kt).
 *
 * Navigation is Compose's stock focus behaviour: rows are focusable, the
 * D-pad moves focus, the focused row is the highlighted one, and LazyColumn
 * brings the focused row into view (composing rows beyond the viewport as
 * needed). Gamepad buttons arrive via Android's fallback keymap: an unhandled
 * BUTTON_A is re-dispatched as DPAD_CENTER, which the row takes on the key down
 * (MenuStyle.menuClickable); BUTTON_B becomes BACK, handled by the host (key
 * interception in MainActivity and in OverlayService).
 *
 * A window gaining focus lands the default focus on the first row (the
 * launcher at start, the overlay on open); a screen swapped in within a
 * focused window has nothing focused until the first D-pad press. Both are
 * stock behaviour, left alone - there is no selection state of our own to
 * keep or restore.
 */

/**
 * One activatable row of a menu screen. A row with [enabled] false is dimmed and
 * drops out of the focus search entirely, so the D-pad steps over it.
 * [onFocused] reports the row gaining and losing the highlight, for a screen
 * that shows something beside the highlighted row (the overlay's slot panel).
 * [onStart] is the row's second action, on the START button - a game list
 * launches the game from it while A opens the game's screen - and [onX] its
 * third, on X, which a game with a resume state resumes from.
 */
data class MenuEntry(
    val label: String,
    val enabled: Boolean = true,
    val onFocused: (Boolean) -> Unit = {},
    val onStart: (() -> Unit)? = null,
    val onX: (() -> Unit)? = null,
    val onSelect: () -> Unit,
)

private enum class MenuListSlot { Probe, List }

/**
 * Cached height of one menu row, for the viewport rounding in [MenuList]. The
 * height only depends on the width, the density and the font scale, but the
 * measure block below reruns on every scroll step and every focus move.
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

// Instant bring-into-view: a D-pad step lands like MinUI instead of running
// the default spring animation (which also lags behind key repeats and starts
// with the highlight momentarily off-screen)
private val InstantBringIntoView = object : BringIntoViewSpec {
    override val scrollAnimationSpec: AnimationSpec<Float> = snap()
}

@Composable
fun MenuList(entries: List<MenuEntry>, modifier: Modifier = Modifier) {
    MenuBody(entries.size, modifier) { index ->
        val entry = entries[index]
        MenuRow(
            entry.label,
            entry.enabled,
            onFocused = entry.onFocused,
            onStart = entry.onStart,
            onX = entry.onX,
            onClick = entry.onSelect,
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
 */
@Composable
fun MenuBody(
    count: Int,
    modifier: Modifier = Modifier,
    centred: Boolean = false,
    row: @Composable (index: Int) -> Unit,
) {
    val rowHeights = LocalMenuRowHeight.current
    SubcomposeLayout(modifier) { constraints ->
        val rowHeight = rowHeights.get(constraints.maxWidth, this) {
            subcompose(MenuListSlot.Probe) { MenuRow("Ag", onClick = {}) }
                .first()
                .measure(
                    constraints.copy(minWidth = 0, minHeight = 0, maxHeight = Constraints.Infinity)
                )
                .height
        }
        val listHeight =
            if (rowHeight > 0) constraints.maxHeight - constraints.maxHeight % rowHeight
            else constraints.maxHeight
        val list = subcompose(MenuListSlot.List) {
            CompositionLocalProvider(LocalBringIntoViewSpec provides InstantBringIntoView) {
                LazyColumn(
                    verticalArrangement =
                        if (centred) Arrangement.Center else Arrangement.Top
                ) {
                    items(count) { index -> row(index) }
                }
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
    onFocused: (Boolean) -> Unit = {},
    onStart: (() -> Unit)? = null,
    onX: (() -> Unit)? = null,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var focused by remember { mutableStateOf(false) }
    // The focusable spans the row rather than the pill: the D-pad search
    // weighs the horizontal offset between centres against the vertical
    // distance, and with a 4dp gap between rows a short name between two
    // long ones would lose to the row beyond it. Equal widths make every
    // centre the same, so the nearest row always wins.
    Box(
        modifier
            .fillMaxWidth()
            .menuRowFocus {
                focused = it
                onFocused(it)
            }
            // START and X reach the focused row as themselves (a fallback
            // keymap only applies to a key nothing handled); taken on the
            // down like A (MenuStyle.menuClickable)
            .onPreviewKeyEvent { event ->
                val action = when (event.key) {
                    Key.ButtonStart -> onStart
                    Key.ButtonX -> onX
                    else -> null
                }
                if (action == null || !enabled) return@onPreviewKeyEvent false
                if (event.type == KeyEventType.KeyDown && event.nativeKeyEvent.repeatCount == 0) {
                    action()
                }
                true
            }
            .menuClickable(enabled, onClick)
            .menuRowGap(),
    ) {
        PillLabel(label, focused = focused, enabled = enabled)
    }
}
