package com.example.minilauncher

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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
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

/*
 * MinUI-style options screen: the same chrome and pill rows as the launcher
 * menus, but the rows sit as a label/value table centred down the screen, and
 * the bottom line explains the highlighted option instead of listing button
 * hints. It serves the Options screen, a console's own settings and the console
 * catalogue alike (MainActivity.kt) - the catalogue being a screenful of action
 * rows whose names say enough, so it leaves that bottom line empty, and whose
 * value column is a mark: a filled circle on a system already added, an empty
 * one on the rest.
 *
 * The body is MenuList.kt's, so a list too long for the screen scrolls the same
 * way a game list does; a short one gathers around the middle of the screen,
 * and the highlight is that same index. What a row's keys do is [keys] below,
 * which the host runs: left and right step the option's values, and A steps
 * forward too unless the row names an [OptionEntry.onSelect] - which is what A
 * runs instead, on the action rows and on a row whose value is set somewhere
 * else entirely.
 */

/**
 * One row of the options screen. Label and value share a line at the menu font
 * size, so the label has to stay short - anything long belongs in the
 * description. A value need not: see [OptionValue].
 */
data class OptionEntry(
    val label: String,
    /**
     * Help text shown at the bottom of the screen while this row is highlighted.
     * Empty on a screen whose rows speak for themselves - the line still holds
     * its space, so the table above it sits where it does on every other screen.
     */
    val description: String = "",
    /** null for a row that carries no value of its own (an action row). */
    val value: String? = null,
    /**
     * A mark in the value column instead of a value: a filled circle when
     * true, an empty one when false. A state the row reports rather than one
     * left and right step, so it takes neither; null for no mark.
     */
    val checked: Boolean? = null,
    /** Steps the value by +1/-1 positions; unused on valueless rows. */
    val onCycle: (delta: Int) -> Unit = {},
    /**
     * What A runs in place of stepping: an action row's whole purpose, and how
     * a row whose value is no list to walk through - the ROM folder, which a
     * system picker sets - opens the thing that does set it.
     */
    val onSelect: (() -> Unit)? = null,
    /** As [MenuEntry.enabled]: dimmed, and stepped over by the D-pad. */
    val enabled: Boolean = true,
)

// The gap a value keeps from its label. There is no value column width: the
// label takes what it needs and the value the rest, ending on the row's right
// edge, which is what lines the values up down the screen.
private val OptionLabelValueGutter = 24.dp

// How long a value that does not fit its column holds still at each end of its
// walk, and how long the walk itself takes. The walk is a fixed duration rather
// than a fixed speed: how far it has to go is known only once the text is
// measured, and reading that during composition would cost a frame on a screen
// that swaps in one (MenuStyle.MenuText).
private const val ValueScrollHoldMillis = 1000
private const val ValueScrollMillis = 1500

// Applied per row, not on the list around them: the list has to be measured
// at the same width as every other screen's to share the cached row height
// (MenuList.kt).
private val OptionTableInset = 80.dp

@Composable
fun OptionsScreen(
    title: String,
    options: List<OptionEntry>,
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
                // Two lines are always reserved: a one-line description would
                // otherwise let the centred table jump as the highlight moves
                minLines = 2,
                // A screen-wide footer, deliberately not tied to the width of
                // the table above it - only to the screen's padding
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = MenuDimens.PillInsetH),
            )
        },
    ) {
        MenuBody(
            options.size,
            centred = true,
            selection = selection,
        ) { index ->
            OptionRow(
                options[index],
                selected = index == selection.index,
                onTap = { selection.moveTo(index, options.size) { options[it].enabled } },
            )
        }
    }
}

@Composable
private fun OptionRow(
    option: OptionEntry,
    selected: Boolean,
    onTap: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = OptionTableInset)
            .menuRowTap(option.enabled, selected) {
                onTap()
                option.keys().onActivate()
            }
            .menuRowGap(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PillLabel(option.label, selected = selected, enabled = option.enabled)
        Spacer(modifier = Modifier.width(OptionLabelValueGutter))
        if (option.value != null) {
            // Weighted, so the value column is the rest of the row: the label
            // is measured first and takes what it needs, the value gets the
            // remainder and ends on the row's right edge
            OptionValue(
                option.value,
                scrolling = selected,
                enabled = option.enabled,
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

/**
 * The value column's mark ([OptionEntry.checked]): a circle the size of a
 * capital letter, filled or outlined. A Canvas drawing rather than the ● and ○
 * glyphs, which the menu font would hand to a system fallback font of another
 * size.
 */
@Composable
private fun CheckMark(checked: Boolean, modifier: Modifier = Modifier) {
    val size = MenuDimens.CheckMarkSize
    Canvas(
        modifier = modifier
            .size(size)
            .semantics { toggleableState = ToggleableState(checked) }
    ) {
        val stroke = this.size.minDimension * CheckMarkStroke
        if (checked) {
            drawCircle(MenuColors.Content)
        } else {
            drawCircle(MenuColors.Content, radius = (this.size.minDimension - stroke) / 2, style = Stroke(stroke))
        }
    }
}

// The outline's width, as a share of the circle's diameter
private const val CheckMarkStroke = 0.14f

/**
 * What the host runs for this row (MainActivity.dispatchKeyEvent). A steps the
 * value forward, unless the row names something else for it to do - an action
 * row, or one whose value is set somewhere the row cannot walk to; left and
 * right step a value where there is one, and a valueless row - a marked one
 * included - takes neither.
 */
fun OptionEntry.keys(): RowKeys = RowKeys(
    onActivate = {
        val select = onSelect
        if (select != null) select() else if (value != null) onCycle(1)
    },
    onStep = if (value != null) onCycle else null,
)

/** How much of a value is hidden past the end of its column, in pixels. */
private class ValueOverflow {
    var px = 0
}

/**
 * The value, ending on the column's right edge. One too long for the column is
 * walked to its far end and back for as long as its row is [scrolling], since
 * the head of two libretro core ids can be the same all the way to where the
 * column stops. Both edges fade over whatever is still hidden that way.
 */
@Composable
private fun OptionValue(text: String, scrolling: Boolean, enabled: Boolean, modifier: Modifier = Modifier) {
    // Plain field rather than snapshot state: it is written from a measure
    // block, where a snapshot write would invalidate the layout that produced
    // it. Both readers run after that measure - the effect below once its wait
    // is up, the mask at draw time.
    val overflow = remember(text) { ValueOverflow() }
    val shift = remember { Animatable(0f) }
    LaunchedEffect(text, scrolling) {
        shift.snapTo(0f)
        if (!scrolling) return@LaunchedEffect
        delay(ValueScrollHoldMillis.toLong())
        // A value that fits is left without an animation at all, rather than
        // one that resolves to no movement: the layout block below reads this
        // animation, so a running one costs a measure pass every frame.
        if (overflow.px == 0) return@LaunchedEffect
        // Spelled out rather than an infiniteRepeatable with RepeatMode.Reverse:
        // that spec's delay sits at the start of every iteration, and a reversed
        // iteration plays that delay last - so both holds land on the head of
        // the value and the tail is never held at all.
        while (true) {
            shift.animateTo(1f, tween(ValueScrollMillis, easing = LinearEasing))
            delay(ValueScrollHoldMillis.toLong())
            shift.animateTo(0f, tween(ValueScrollMillis, easing = LinearEasing))
            delay(ValueScrollHoldMillis.toLong())
        }
    }
    MenuText(
        text,
        color = if (enabled) MenuColors.Content else MenuColors.ContentDisabled,
        modifier = modifier
            // Offscreen whatever the text measures, unlike MenuText's own fade:
            // the mask comes and goes with the scroll, and an options screen
            // holds a handful of values rather than a screenful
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
            // Measured unbounded so the whole value is there to be walked
            // through; the column's own width is what the layer above clips to
            .layout { measurable, constraints ->
                val placeable = measurable.measure(
                    constraints.copy(minWidth = 0, maxWidth = Constraints.Infinity)
                )
                val width = constraints.maxWidth
                overflow.px = (placeable.width - width).coerceAtLeast(0)
                layout(width, placeable.height) {
                    // A value that fits ends on the column's right edge; one
                    // that does not starts flush left, where the walk begins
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
            OptionEntry(
                label = "Menu Button",
                description = "Gamepad button that opens the in-game menu.",
                value = "Back",
            ),
            OptionEntry(
                label = "Consoles",
                description = "Add a system to the home screen, or change one already there.",
            ),
        ),
    )
}

// The console catalogue: no description line, and the systems already on the
// home screen marked. Long enough to overflow the screen.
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
        ).map { (name, added) ->
            OptionEntry(label = name, checked = added, onSelect = {})
        },
    )
}

// The longest core id an N64 row can show, and a ROM folder deep enough to
// overrun its column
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
                label = "ROM Folder",
                description = "Folder scanned for Nintendo 64 games. " +
                    "A opens the system folder picker.",
                value = "/storage/emulated/0/ROMs/Nintendo 64",
                onSelect = {},
            ),
            OptionEntry(
                label = "Remove Console",
                description = "Drops this console from the home screen. ROM files are left alone.",
            ),
        ),
    )
}
