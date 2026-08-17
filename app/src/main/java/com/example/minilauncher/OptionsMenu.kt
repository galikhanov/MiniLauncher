package com.example.minilauncher

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.layout
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

/*
 * MinUI-style options screen: the same chrome and pill rows as the launcher
 * menus, but the rows sit as a label/value table centred down the screen, and
 * the bottom line explains the focused option instead of listing button hints.
 * It serves the Options screen, a console's own settings and the console
 * catalogue alike (MainActivity.kt) - the catalogue being a screenful of action
 * rows whose names say enough, so it leaves that bottom line empty.
 *
 * The body is MenuList.kt's, so a list too long for the screen scrolls the same
 * way a game list does; a short one gathers around the middle of the screen.
 * Navigation is that same shared focus model - the focused row is the
 * highlighted one. Rows here take D-pad left/right as well, stepping through
 * the option's values; A steps forward too, via the row's clickable, unless the
 * row names an [OptionEntry.onSelect] - which is what A runs instead, on the
 * action rows and on a row whose value is set somewhere else entirely.
 */

/**
 * One row of the options screen. Label and value share a line at the menu font
 * size, so the label has to stay short - anything long belongs in the
 * description. A value need not: see [OptionValue].
 */
data class OptionEntry(
    val label: String,
    /**
     * Help text shown at the bottom of the screen while this row is focused.
     * Empty on a screen whose rows speak for themselves - the line still holds
     * its space, so the table above it sits where it does on every other screen.
     */
    val description: String = "",
    /** null for a row that carries no value of its own (an action row). */
    val value: String? = null,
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

// The gap a value keeps from its label. The value column is what the row has
// left after the two of them, so it is the screen and the option's own name
// that decide how much room a value gets, not a number chosen here - and since
// values end on the row's right edge, they line up down the screen however much
// of it each row hands them.
private val OptionLabelValueGutter = 24.dp

// How long a value that does not fit its column holds still at each end of its
// walk, and how long the walk itself takes. The walk is a fixed duration rather
// than a fixed speed: how far it has to go is known only once the text is
// measured, and reading that during composition would cost a frame on a screen
// that swaps in one (MenuStyle.MenuText).
private const val ValueScrollHoldMillis = 1000
private const val ValueScrollMillis = 1500

// The table spans the screen rather than sizing itself to its widest row, so
// its edges - and with them the value column - stay put whatever options the
// caller passes; this inset is what keeps the rows off the screen's own
// padding. It sits on the row and not on the list around it, so the list is
// still measured at the width every other screen's is and shares the cached
// row height (MenuList.kt).
private val OptionTableInset = 80.dp

@Composable
fun OptionsScreen(title: String, options: List<OptionEntry>) {
    // Tracked by index, not by entry: the caller rebuilds the list whenever a
    // value changes, so the entry objects are not stable across recomposition.
    // Nothing is focused until the first D-pad press (see MenuList.kt), hence
    // the description starts on the first option rather than blank.
    var describedIndex by remember { mutableIntStateOf(0) }
    MenuScaffold(
        title = title,
        titleAlignment = Alignment.CenterHorizontally,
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
                // the table above it - only to the screen's padding
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = MenuDimens.PillInsetH),
            )
        },
    ) {
        MenuBody(options.size, centred = true) { index ->
            OptionRow(options[index], onFocused = { describedIndex = index })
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
            .padding(horizontal = OptionTableInset)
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
            .menuClickable(option.enabled) {
                val select = option.onSelect
                if (select != null) select() else if (option.value != null) option.onCycle(1)
            },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PillLabel(option.label, focused = focused, enabled = option.enabled)
        Spacer(modifier = Modifier.width(OptionLabelValueGutter))
        if (option.value != null) {
            // Weighted, so the value column is the rest of the row: the label
            // is measured first and takes what it needs, the value gets the
            // remainder and ends on the row's right edge
            OptionValue(
                option.value,
                scrolling = focused,
                modifier = Modifier
                    .weight(1f)
                    .padding(MenuDimens.PillInsets),
            )
        }
    }
}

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
private fun OptionValue(text: String, scrolling: Boolean, modifier: Modifier = Modifier) {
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
        color = MenuColors.Content,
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
                label = "Add Console",
                description = "Put another system on the home screen.",
            ),
        ),
    )
}

// The console catalogue: valueless rows with no description line, and the
// systems already on the home screen are the disabled ones. Long enough here to
// overflow the screen, which is what the centred arrangement gives way to.
@Preview(widthDp = 640, heightDp = 480, showBackground = true, backgroundColor = 0xFF000000)
@Composable
private fun ConsolePickerPreview() {
    OptionsScreen(
        title = "Add Console",
        options = listOf(
            "Famicom Disk System" to true,
            "Game & Watch" to true,
            "Game Boy" to false,
            "Game Boy Advance" to false,
            "Game Boy Color" to true,
            "GameCube" to true,
            "Game Gear" to true,
            "Intellivision" to true,
        ).map { (name, available) ->
            OptionEntry(label = name, enabled = available, onSelect = {})
        },
    )
}

// Previewed with the longest core id an N64 row can be set to and a ROM folder
// deep enough to overrun its column, so how close a real value comes to running
// out of room - and what happens past it - is visible without a device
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
                label = "Shader",
                description = "Filter the picture is drawn through. " +
                    "CRT Rich is that same tube drawn carefully, and costs more to draw.",
                value = "CRT Rich",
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
