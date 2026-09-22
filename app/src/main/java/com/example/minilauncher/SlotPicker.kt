package com.example.minilauncher

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp

/*
 * The overlay's save-slot panel, MinUI-style: a white frame holding the
 * slot's preview - the game as it was when the slot was saved, or the words
 * Empty/Taken Slot when there is no picture - over a row of dots, one per
 * slot, the selected one filled. The box takes the shape the caller gives
 * it: the picture's own, so it fills the box exactly, and for a slot without
 * one whatever shape the other slots' pictures have, so the box holds still
 * while stepping across them. The panel is as large as its room and
 * MenuDimens' caps allow in both directions, so a wide, short screen bounds
 * it by height and a narrow one by width. Shown beside the menu while Save
 * or Load is the highlighted row. Purely a picture of the state - left/right are
 * handled by OverlayService, which owns the selected index and decodes
 * the pictures, and A is the row's own activation; nothing here is
 * focusable.
 */

@Composable
fun SlotPicker(
    taken: Boolean,
    image: ImageBitmap?,
    aspect: Float,
    selected: Int,
    count: Int,
    modifier: Modifier = Modifier,
) = BoxWithConstraints(modifier) {
    val inset = MenuDimens.SlotFrameInset
    // What the frame adds to the box's height: the inset above and below it,
    // and the dots with their own inset
    val chrome = inset * 3 + MenuDimens.SlotDot
    val width = minOf(
        maxWidth,
        MenuDimens.SlotPanelMaxWidth,
        (minOf(maxHeight, MenuDimens.SlotPanelMaxHeight) - chrome) * aspect + inset * 2,
    )
    Column(
        modifier = Modifier
            .width(width)
            .background(MenuColors.PillSelected, SlotPickerShape)
            .padding(inset),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(aspect)
                .clip(SlotPreviewShape)
                .background(MenuColors.PillSolid),
            contentAlignment = Alignment.Center,
        ) {
            if (image != null) {
                // Nearest-neighbour keeps the pixels, which the box shows a
                // few times larger than they were drawn
                Image(
                    bitmap = image,
                    contentDescription = null,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.FillBounds,
                    filterQuality = FilterQuality.None,
                )
            } else {
                MenuText(if (taken) "Taken Slot" else "Empty Slot", color = MenuColors.Content)
            }
        }
        Row(
            modifier = Modifier.padding(top = inset),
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

/** The panel's column's share of the overlay body's width; the menu's column takes the rest. */
const val SlotPickerWidth = 0.6f

private val SlotPickerShape = RoundedCornerShape(12.dp)
private val SlotPreviewShape = RoundedCornerShape(6.dp)

/** The box's shape when no slot has a picture to take it from. */
const val SlotPreviewAspect = 4f / 3f
private const val SlotDotIdleAlpha = 0.25f

@Preview(widthDp = 640, heightDp = 480, showBackground = true, backgroundColor = 0xFF8B9A6D)
@Composable
private fun SlotPickerPreview() {
    Box(modifier = Modifier.fillMaxSize().background(MenuColors.Scrim)) {
        SlotPicker(
            taken = false,
            image = null,
            aspect = SlotPreviewAspect,
            selected = 2,
            count = 8,
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .padding(MenuDimens.ScreenPadding),
        )
    }
}
