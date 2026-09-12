package com.example.minilauncher

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp

/*
 * The overlay's save-slot panel, MinUI-style: a white frame holding the
 * slot's preview (for now only the words Empty/Taken Slot) over a row of
 * dots, one per slot, the selected one filled. Shown beside the menu while
 * Save or Load is the highlighted row. Purely a picture of the state -
 * left/right are handled by GameOverlayService, which owns the selected
 * index, and A is the row's own activation; nothing here is focusable.
 */

@Composable
fun SlotPicker(
    taken: Boolean,
    selected: Int,
    count: Int,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .background(MenuColors.PillFocused, SlotPickerShape)
            .padding(MenuDimens.SlotFrameInset),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(SlotPreviewAspect)
                .background(MenuColors.PillSolid, SlotPreviewShape),
            contentAlignment = Alignment.Center,
        ) {
            MenuText(if (taken) "Taken Slot" else "Empty Slot", color = MenuColors.Content)
        }
        Row(
            modifier = Modifier.padding(top = MenuDimens.SlotFrameInset),
            horizontalArrangement = Arrangement.spacedBy(MenuDimens.SlotDotGap),
        ) {
            repeat(count) { slot ->
                Box(
                    Modifier
                        .size(MenuDimens.SlotDot)
                        .alpha(if (slot == selected) 1f else SlotDotIdleAlpha)
                        .background(MenuColors.ContentInverted, CircleShape)
                )
            }
        }
    }
}

/** The panel's share of the screen width; the menu keeps the rest. */
const val SlotPickerWidth = 0.6f

private val SlotPickerShape = RoundedCornerShape(12.dp)
private val SlotPreviewShape = RoundedCornerShape(6.dp)

// The handheld screens the previews will come from are 4:3
private const val SlotPreviewAspect = 4f / 3f
private const val SlotDotIdleAlpha = 0.25f

@Preview(widthDp = 640, heightDp = 480, showBackground = true, backgroundColor = 0xFF8B9A6D)
@Composable
private fun SlotPickerPreview() {
    Box(modifier = Modifier.fillMaxSize().background(MenuColors.Scrim)) {
        MenuScreen(
            title = "Adventure Island",
            entries = listOf(
                MenuEntry("Continue") {},
                MenuEntry("Save") {},
                MenuEntry("Load") {},
                MenuEntry("Quit") {},
            ),
            hints = listOf("B" to "BACK", "A" to "OKAY"),
        )
        SlotPicker(
            taken = false,
            selected = 2,
            count = 8,
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .padding(MenuDimens.ScreenPadding)
                .fillMaxWidth(SlotPickerWidth),
        )
    }
}
