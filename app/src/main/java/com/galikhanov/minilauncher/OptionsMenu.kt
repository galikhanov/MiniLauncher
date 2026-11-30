package com.galikhanov.minilauncher

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

/** The label/value table every settings screen is, with the highlighted row's description at the foot. */
@Composable
fun OptionsScreen(
    title: String,
    options: List<MenuEntry>,
    selection: Selection = remember { Selection() },
) {
    MenuScaffold(
        title = title,
        titleAlignment = Alignment.CenterHorizontally,
        footer = {
            MenuText(
                options.getOrNull(selection.index)?.description.orEmpty(),
                color = MenuColors.Content,
                fontSize = MenuTextSize.Caption,
                textAlign = TextAlign.Center,
                // Two lines always, so the centred table does not jump with the highlight
                minLines = 2,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = MenuDimens.PillInsetH),
            )
        },
    ) {
        MenuBody(options.size, centred = true, selection = selection) { index ->
            OptionRow(
                options[index],
                selected = index == selection.index,
                onTap = { selection.moveTo(index, options.size) },
            )
        }
    }
}

private val OptionLabelValueGutter = 24.dp

@Composable
private fun OptionRow(option: MenuEntry, selected: Boolean, onTap: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = MenuDimens.SecondaryInset)
            .menuRowTap(selected, option.enabled) {
                onTap()
                option.onSelect()
            }
            .menuRowGap(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PillLabel(option.label, selected = selected, enabled = option.enabled)
        Spacer(modifier = Modifier.width(OptionLabelValueGutter))
        if (option.value != null) {
            OptionValue(
                option.value,
                color = if (option.enabled) MenuColors.Content else MenuColors.ContentDisabled,
                scrolling = selected,
                modifier = Modifier
                    .weight(1f)
                    .padding(MenuDimens.PillInsets),
            )
        } else if (option.checked != null) {
            Spacer(modifier = Modifier.weight(1f))
            CheckMark(option.checked, modifier = Modifier.padding(MenuDimens.PillInsets))
        }
    }
}

// Drawn rather than the ● and ○ glyphs, which the menu font lacks: the system
// fallback font would draw them at another size
@Composable
fun CheckMark(checked: Boolean, modifier: Modifier = Modifier, enabled: Boolean = true) {
    val color = if (enabled) MenuColors.Content else MenuColors.ContentDisabled
    Canvas(
        modifier = modifier
            .size(MenuDimens.CheckMarkSize)
            .semantics { toggleableState = ToggleableState(checked) }
    ) {
        val stroke = size.minDimension * 0.14f
        if (checked) {
            drawCircle(color)
        } else {
            drawCircle(color, radius = (size.minDimension - stroke) / 2, style = Stroke(stroke))
        }
    }
}

private class ValueOverflow {
    var px = 0
}

private const val ValueScrollHoldMillis = 1000L
private const val ValueScrollMillis = 1500

/**
 * A value ending on the column's right edge. One too long for the column is
 * walked to its far end and back while its row is highlighted, both edges
 * fading over what is hidden: two core ids can be the same up to where the
 * column stops (mupen64plus_next_gles2, _gles3).
 */
@Composable
private fun OptionValue(text: String, color: Color, scrolling: Boolean, modifier: Modifier = Modifier) {
    // A plain field: it is written from the measure block, where a snapshot
    // write would invalidate the layout that produced it
    val overflow = remember(text) { ValueOverflow() }
    val shift = remember { Animatable(0f) }
    LaunchedEffect(text, scrolling) {
        shift.snapTo(0f)
        if (!scrolling) return@LaunchedEffect
        delay(ValueScrollHoldMillis)
        // A running animation costs a measure pass every frame
        if (overflow.px == 0) return@LaunchedEffect
        // Not infiniteRepeatable(RepeatMode.Reverse): its delay plays at the
        // start of each iteration, so the tail would never be held
        while (true) {
            shift.animateTo(1f, tween(ValueScrollMillis, easing = LinearEasing))
            delay(ValueScrollHoldMillis)
            shift.animateTo(0f, tween(ValueScrollMillis, easing = LinearEasing))
            delay(ValueScrollHoldMillis)
        }
    }
    MenuText(
        text,
        color = color,
        modifier = modifier
            .graphicsLayer {
                compositingStrategy = CompositingStrategy.Offscreen
                clip = true
            }
            .drawWithContent {
                drawContent()
                val hidden = overflow.px.toFloat()
                if (hidden <= 0f) return@drawWithContent
                val fade = MenuTextSize.Menu.toPx()
                val behind = shift.value * hidden
                if (behind > 0f) {
                    drawRect(
                        brush = Brush.horizontalGradient(
                            0f to Color.Transparent,
                            1f to Color.Black,
                            startX = 0f,
                            endX = minOf(fade, behind),
                        ),
                        blendMode = BlendMode.DstIn,
                    )
                }
                if (behind < hidden) {
                    drawRect(
                        brush = Brush.horizontalGradient(
                            0f to Color.Black,
                            1f to Color.Transparent,
                            startX = size.width - minOf(fade, hidden - behind),
                            endX = size.width,
                        ),
                        blendMode = BlendMode.DstIn,
                    )
                }
            }
            .layout { measurable, constraints ->
                val placeable = measurable.measure(
                    constraints.copy(minWidth = 0, maxWidth = Constraints.Infinity)
                )
                val width = constraints.maxWidth
                overflow.px = (placeable.width - width).coerceAtLeast(0)
                layout(width, placeable.height) {
                    val x =
                        if (overflow.px > 0) -(shift.value * overflow.px).roundToInt()
                        else width - placeable.width
                    placeable.place(x, 0)
                }
            },
        singleLine = true,
    )
}

@Preview(widthDp = 640, heightDp = 480, showBackground = true, backgroundColor = 0xFF000000)
@Composable
private fun OptionsScreenPreview() {
    OptionsScreen(
        title = "Options",
        options = listOf(
            MenuEntry(
                label = "Menu Button",
                description = "Gamepad button that opens the in-game menu.",
                value = "Back",
            ),
            MenuEntry(
                label = "Consoles",
                description = "Add consoles to the home screen and change their settings.",
            ),
        ),
    )
}

@Preview(widthDp = 640, heightDp = 480, showBackground = true, backgroundColor = 0xFF000000)
@Composable
private fun ConsolesPreview() {
    OptionsScreen(
        title = "Consoles",
        options = listOf(
            "Famicom Disk System" to false,
            "Game & Watch" to false,
            "Game Boy" to true,
            "Game Boy Advance" to true,
            "Game Boy Color" to false,
            "GameCube" to false,
            "Game Gear" to false,
            "Intellivision" to false,
        ).map { (name, added) -> MenuEntry(label = name, checked = added) },
    )
}

@Preview(widthDp = 640, heightDp = 480, showBackground = true, backgroundColor = 0xFF000000)
@Composable
private fun ConsoleOptionsPreview() {
    OptionsScreen(
        title = "Nintendo 64",
        options = listOf(
            MenuEntry(
                label = "RetroArch",
                description = "RetroArch build that games are launched into.",
                value = "AArch64",
            ),
            MenuEntry(
                label = "Core",
                description = "Emulator core RetroArch loads for this console.",
                value = "mupen64plus_next_gles3",
            ),
            MenuEntry(
                label = "ROM Folder",
                description = "Folder scanned for Nintendo 64 games.",
                value = "/storage/emulated/0/ROMs/Nintendo 64",
            ),
            MenuEntry(
                label = "Remove Console",
                description = "Drops Nintendo 64 from the home screen.",
            ),
        ),
    )
}
