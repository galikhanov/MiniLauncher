package com.example.minilauncher

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp

/*
 * MinUI-style options screen: the same chrome and pill rows as the launcher
 * menus, but the rows sit centred on the screen as a label/value table, and
 * the bottom line explains the focused option instead of listing button hints.
 * It serves the Options screen and a console's own settings alike
 * (MainActivity.kt).
 *
 * Navigation is the shared focus model (see MenuList.kt) - the focused row is
 * the highlighted one. Rows here take D-pad left/right as well, stepping
 * through the option's values; A steps forward too, via the row's clickable,
 * except on an action row, where it runs the row's [OptionEntry.onSelect].
 */

/**
 * One row of the options screen. Label and value share a line at the menu
 * font size, so both stay short - anything long belongs in the description.
 */
data class OptionEntry(
    val label: String,
    /** Help text shown at the bottom of the screen while this row is focused. */
    val description: String,
    /** null for a row that carries no value of its own (an action row). */
    val value: String? = null,
    /** Steps the value by +1/-1 positions; unused on valueless rows. */
    val onCycle: (delta: Int) -> Unit = {},
    /** What A does on an action row - the rows that have no value to step. */
    val onSelect: (() -> Unit)? = null,
)

// The value column is a fixed width so the centred table keeps the same size
// as values of different lengths cycle through it - otherwise the whole block,
// labels included, shifts sideways on every press. It is deliberately not sized
// off the values: plenty of libretro core ids outrun it and fade out at the end,
// which loses real information - mupen64plus_next_gles2 and _gles3 clip to the
// same thing. Widening this one number is not the fix; long values need one
// answer across every menu, the game list included.
private val OptionValueWidth = 180.dp

private val OptionLabelValueGutter = 24.dp

@Composable
fun OptionsScreen(title: String, options: List<OptionEntry>) {
    // Tracked by index, not by entry: the caller rebuilds the list whenever a
    // value changes, so the entry objects are not stable across recomposition.
    // Nothing is focused until the first D-pad press (see MenuList.kt), hence
    // the description starts on the first option rather than blank.
    var describedIndex by remember { mutableIntStateOf(0) }
    MenuScaffold(
        title = title,
        footer = {
            MenuText(
                options.getOrNull(describedIndex)?.description.orEmpty(),
                color = MenuColors.Content,
                fontSize = MenuTextSize.Caption,
                textAlign = TextAlign.Center,
                // Two lines are always reserved: a one-line description would
                // otherwise let the centred table jump as focus moves
                minLines = 2,
                // A screen-wide footer, deliberately not tied to the width of
                // the centred table above it - only to the screen's padding
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = MenuDimens.PillInsetH),
            )
        },
    ) {
        // IntrinsicSize.Max sizes the table to its widest row, so every value
        // ends on a common right edge while the block stays centred
        Column(
            modifier = Modifier
                .width(IntrinsicSize.Max)
                .align(Alignment.Center)
        ) {
            options.forEachIndexed { index, option ->
                OptionRow(option, onFocused = { describedIndex = index })
            }
        }
    }
}

// The focus target is the whole row, not the pill-shaped label inside it, so a
// press anywhere along the row cycles the value.
@Composable
private fun OptionRow(option: OptionEntry, onFocused: () -> Unit, modifier: Modifier = Modifier) {
    var focused by remember { mutableStateOf(false) }
    Row(
        modifier = modifier
            .menuRowFocus {
                focused = it
                if (it) onFocused()
            }
            .fillMaxWidth()
            // Consumed so the focus search does not wander sideways out of the row
            .onKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown || option.value == null) {
                    return@onKeyEvent false
                }
                when (event.key) {
                    Key.DirectionLeft -> option.onCycle(-1)
                    Key.DirectionRight -> option.onCycle(1)
                    else -> return@onKeyEvent false
                }
                true
            }
            .menuClickable {
                val select = option.onSelect
                if (select != null) select() else if (option.value != null) option.onCycle(1)
            },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PillLabel(option.label, focused = focused)
        // Weighted, so short rows push their value out to the table's right
        // edge; the minimum keeps label and value apart on the widest row
        Spacer(
            modifier = Modifier
                .weight(1f)
                .widthIn(min = OptionLabelValueGutter)
        )
        if (option.value != null) {
            // Centred in its fixed column: a shorter value then loses space
            // evenly on both sides instead of leaving the row looking
            // lopsided against the centred table
            MenuText(
                option.value,
                color = MenuColors.Content,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .width(OptionValueWidth)
                    .padding(MenuDimens.PillInsets),
                singleLine = true,
            )
        }
    }
}

@Preview(widthDp = 640, heightDp = 480, showBackground = true, backgroundColor = 0xFF000000)
@Composable
private fun OptionsScreenPreview() {
    OptionsScreen(
        title = "Options",
        options = listOf(
            OptionEntry(
                label = "Menu Button",
                description = "Gamepad button that opens the in-game menu.",
                value = "Back",
            ),
            OptionEntry(
                label = "Add Console",
                description = "Put another system on the home screen.",
            ),
        ),
    )
}

// Deliberately previewed with a core id that clips, so the open question about
// long values stays visible rather than needing a real device to notice
@Preview(widthDp = 640, heightDp = 480, showBackground = true, backgroundColor = 0xFF000000)
@Composable
private fun ConsoleOptionsPreview() {
    OptionsScreen(
        title = "Nintendo 64",
        options = listOf(
            OptionEntry(
                label = "RetroArch",
                description = "RetroArch build that games are launched into.",
                value = "AArch64",
            ),
            OptionEntry(
                label = "Core",
                description = "Emulator core RetroArch loads for this console.",
                value = "mupen64plus_next_gles3",
            ),
            OptionEntry(
                label = "Scaling",
                description = "How the picture is fitted to the screen. " +
                    "Overscan scales by whole pixels too, one step past them.",
                value = "Overscan",
            ),
            OptionEntry(
                label = "Remove Console",
                description = "Drops this console from the home screen. ROM files are left alone.",
            ),
        ),
    )
}
