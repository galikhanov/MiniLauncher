package com.galikhanov.minilauncher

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

class SlotPanel(
    val taken: Boolean,
    val image: ImageBitmap?,
    val aspect: Float,
    val selected: Int,
)

/** The in-game menu, with the slot panel beside it, or under it on a narrow screen. */
@Composable
fun OverlayScreen(
    title: String,
    entries: List<MenuEntry>,
    slots: SlotPanel?,
    selection: Selection = remember { Selection() },
) {
    MenuScaffold(
        title = title,
        footer = { HintBars(leading = emptyList(), trailing = listOf("B" to "BACK", "A" to "OKAY")) },
    ) {
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            if (maxWidth >= MenuDimens.OverlayColumnsMinWidth) {
                Row(modifier = Modifier.fillMaxSize()) {
                    MenuList(
                        entries,
                        modifier = Modifier.weight(1f - SlotPickerWidth),
                        selection = selection,
                    )
                    // Laid out with or without the panel, so the rows do not
                    // reflow as the highlight moves on and off Save and Load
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
    MenuEntry("Continue"),
    MenuEntry("Save"),
    MenuEntry("Load"),
    MenuEntry("Settings"),
    MenuEntry("Quit"),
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
