package com.example.minilauncher

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap

/*
 * The in-game overlay as it is drawn: the game's title over the menu rows,
 * the B/A hints at the footer's right end, and the slot panel (SlotPicker.kt)
 * beside the rows while Save or Load is the highlighted one. A picture of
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
        MenuList(entries)
        if (slots != null) {
            SlotPicker(
                taken = slots.taken,
                image = slots.image,
                aspect = slots.aspect,
                selected = slots.selected,
                count = SaveStates.SLOT_COUNT,
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .fillMaxWidth(SlotPickerWidth),
            )
        }
    }
}

private val previewEntries = listOf(
    MenuEntry("Continue") {},
    MenuEntry("Save") {},
    MenuEntry("Load") {},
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
