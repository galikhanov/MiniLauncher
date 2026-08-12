package com.example.minilauncher

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/*
 * MinUI-style options screen: the same black background and pill rows as the
 * launcher menus, but the rows sit centred on the screen as a label/value
 * table, and the bottom line explains the focused option instead of listing
 * button hints.
 *
 * Navigation is the shared focus model (see MenuList.kt) - the focused row is
 * the highlighted one. Rows here take D-pad left/right as well, stepping
 * through the option's values; A steps forward too, via the row's clickable.
 */

/**
 * One row of the options screen. Label and value share a line at the menu
 * font size, so both stay short - anything long belongs in the description.
 */
data class OptionEntry(
    val label: String,
    /** Help text shown at the bottom of the screen while this row is focused. */
    val description: String,
    /** null for a row that carries no value of its own (an action or a placeholder). */
    val value: String? = null,
    /** Steps the value by +1/-1 positions; unused on valueless rows. */
    val onCycle: (delta: Int) -> Unit = {},
)

private val DescriptionFontSize = 18.sp

// The value column is a fixed width so the centred table keeps the same size
// as values of different lengths cycle through it - otherwise the whole block,
// labels included, shifts sideways on every press. Sized by eye with room to
// spare rather than measured off the values: there are few options, and one
// that outgrows the column fades out at the end instead of pushing anything.
private val OptionValueWidth = 180.dp

@Composable
fun OptionsScreen(title: String, options: List<OptionEntry>) {
    // Tracked by index, not by entry: the caller rebuilds the list whenever a
    // value changes, so the entry objects are not stable across recomposition.
    // Nothing is focused until the first D-pad press (see MenuList.kt), hence
    // the description starts on the first option rather than blank.
    var describedIndex by remember { mutableIntStateOf(0) }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .padding(20.dp)
    ) {
        // Same padding as the pill rows so the texts left-align, as on the
        // launcher screens
        OverlayText(
            title,
            color = Color.White,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 3.dp),
        )
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentAlignment = Alignment.Center,
        ) {
            // IntrinsicSize.Max sizes the table to its widest row, so every
            // value ends on a common right edge while the block stays centred
            Column(modifier = Modifier.width(IntrinsicSize.Max)) {
                options.forEachIndexed { index, option ->
                    OptionRow(option, onFocused = { describedIndex = index })
                }
            }
        }
        OverlayText(
            options.getOrNull(describedIndex)?.description.orEmpty(),
            color = Color.White,
            fontSize = DescriptionFontSize,
            textAlign = TextAlign.Center,
            // Two lines are always reserved: a one-line description would
            // otherwise let the centred table jump as focus moves
            minLines = 2,
            // A screen-wide footer, deliberately not tied to the width of the
            // centred table above it - only to the screen's own padding
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 14.dp, top = 12.dp, end = 14.dp),
        )
    }
}

// Focus is the selection, so the focused row's label wears the inverted pill
// (MenuList.kt's MenuRow, with a value column added). clickable() makes the
// row focusable for D-pad focus search and activates on DPAD_CENTER/ENTER.
@Composable
private fun OptionRow(option: OptionEntry, onFocused: () -> Unit, modifier: Modifier = Modifier) {
    var focused by remember { mutableStateOf(false) }
    Row(
        modifier = modifier
            .padding(top = 4.dp)
            .fillMaxWidth()
            .onFocusChanged {
                focused = it.isFocused
                if (it.isFocused) onFocused()
            }
            // Above the clickable: key events are dispatched down the focused
            // node's chain. Left/right are consumed so the focus search does
            // not wander sideways out of the row.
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
            // indication = null: the default ripple draws a gray focus state
            // layer over the row; the inverted pill IS our focus indication
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
            ) { if (option.value != null) option.onCycle(1) },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        OverlayText(
            option.label,
            color = if (focused) Color.Black else Color.White,
            modifier = Modifier
                .clip(PillShape)
                .background(if (focused) Color.White else Color.Transparent)
                .padding(horizontal = 14.dp, vertical = 3.dp),
            singleLine = true,
        )
        // Weighted, so short rows push their value out to the table's right
        // edge; the minimum keeps label and value apart on the widest row
        Spacer(
            modifier = Modifier
                .weight(1f)
                .widthIn(min = 24.dp)
        )
        if (option.value != null) {
            // Centred in its fixed column: a shorter value then loses space
            // evenly on both sides instead of leaving the row looking
            // lopsided against the centred table
            OverlayText(
                option.value,
                color = Color.White,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .width(OptionValueWidth)
                    .padding(horizontal = 14.dp, vertical = 3.dp),
                singleLine = true,
            )
        }
    }
}

@Preview(widthDp = 640, heightDp = 480)
@Composable
private fun OptionsScreenPreview() {
    OptionsScreen(
        title = "Options",
        options = listOf(
            OptionEntry(
                label = "RetroArch",
                description = "RetroArch build that games are launched into.",
                value = "AArch64",
            ),
            OptionEntry(
                label = "Add Console",
                description = "Register another console: ROM folder, core and file extensions.",
            ),
        ),
    )
}
