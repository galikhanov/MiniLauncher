package com.example.minilauncher

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap

/*
 * The in-game overlay as it is drawn: the game's title over two columns - the
 * menu rows on the left, and on the right the slot panel (SlotPicker.kt)
 * while Save or Load is the highlighted row - and the B/A hints at the
 * footer's right end. A body too narrow for two columns (a phone held
 * upright) stacks them instead, the panel under the rows. A picture of
 * OverlayService's state - the service owns the entries, decides when
 * the panel is up and which slot it shows, and takes the keys; the scrim
 * over the game is on its window's root view, not painted here.
 */

/** What the slot panel shows for the selected slot, see [SlotPicker]. */
class SlotPanel(
    val taken: Boolean,
    val image: ImageBitmap?,
    val aspect: Float,
    val selected: Int,
)

@Composable
fun OverlayScreen(
    title: String,
    entries: List<MenuEntry>,
    slots: SlotPanel?,
    selection: Selection = remember { Selection() },
) {
    MenuScaffold(
        title = title,
        footer = {
            HintBar(
                listOf("B" to "BACK", "A" to "OKAY"),
                modifier = Modifier.align(Alignment.CenterEnd),
            )
        },
    ) {
        // The panel's column is there whether or not the panel is: the rows
        // would otherwise reflow into its space and back with every step of
        // the highlight between Continue and Save
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            if (maxWidth >= MenuDimens.OverlayColumnsMinWidth) {
                Row(modifier = Modifier.fillMaxSize()) {
                    MenuList(
                        entries,
                        modifier = Modifier.weight(1f - SlotPickerWidth),
                        selection = selection,
                    )
                    Box(
                        modifier = Modifier
                            .weight(SlotPickerWidth)
                            .fillMaxHeight()
                            .padding(start = MenuDimens.SectionGap),
                        contentAlignment = Alignment.Center,
                    ) {
                        slots?.let { SlotPanelPicker(it) }
                    }
                }
            } else {
                // Each block is as tall as its content: the rows take theirs,
                // the panel what is left up to its cap, not a forced half
                Column(modifier = Modifier.fillMaxSize()) {
                    MenuList(entries, selection = selection)
                    Box(
                        modifier = Modifier
                            .weight(1f, fill = false)
                            .fillMaxWidth()
                            .padding(top = MenuDimens.SectionGap),
                        contentAlignment = Alignment.Center,
                    ) {
                        slots?.let { SlotPanelPicker(it) }
                    }
                }
            }
        }
    }
}

@Composable
private fun SlotPanelPicker(slots: SlotPanel) {
    SlotPicker(
        taken = slots.taken,
        image = slots.image,
        aspect = slots.aspect,
        selected = slots.selected,
        count = SaveStates.SLOT_COUNT,
    )
}

private val previewEntries = listOf(
    MenuEntry("Continue") {},
    MenuEntry("Save") {},
    MenuEntry("Load") {},
    MenuEntry("Settings") {},
    MenuEntry("Quit") {},
)

// The scrim is the window root's, so the previews paint it themselves
@OverlayPreviews
@Composable
private fun OverlayScreenPreview() {
    Box(modifier = Modifier.fillMaxSize().background(MenuColors.Scrim)) {
        OverlayScreen(title = "Adventure Island", entries = previewEntries, slots = null)
    }
}

@OverlayPreviews
@Composable
private fun OverlayScreenWithSlotsPreview() {
    Box(modifier = Modifier.fillMaxSize().background(MenuColors.Scrim)) {
        OverlayScreen(
            title = "Adventure Island",
            entries = previewEntries,
            slots = SlotPanel(taken = false, image = null, aspect = SlotPreviewAspect, selected = 2),
        )
    }
}
