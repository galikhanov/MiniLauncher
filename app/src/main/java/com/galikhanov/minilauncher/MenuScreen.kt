package com.galikhanov.minilauncher

import android.view.KeyEvent
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

/** Every screen's chrome: title and battery, a body, and a footer placed with [BoxScope.align]. */
@Composable
fun MenuScaffold(
    title: String,
    modifier: Modifier = Modifier,
    titleAlignment: Alignment.Horizontal = Alignment.Start,
    footer: @Composable BoxScope.() -> Unit = {},
    body: @Composable BoxScope.() -> Unit,
) {
    MenuScaffold(
        header = {
            MenuText(
                title,
                color = MenuColors.Content,
                modifier = Modifier.pill(MenuColors.PillSolid),
                singleLine = true,
            )
        },
        modifier = modifier,
        titleAlignment = titleAlignment,
        footer = footer,
        body = body,
    )
}

/** The same chrome with the title row's content given whole, such as [MenuTabs]. */
@Composable
fun MenuScaffold(
    header: @Composable ColumnScope.() -> Unit,
    modifier: Modifier = Modifier,
    titleAlignment: Alignment.Horizontal = Alignment.Start,
    footer: @Composable BoxScope.() -> Unit = {},
    body: @Composable BoxScope.() -> Unit,
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(MenuDimens.ScreenPadding)
    ) {
        // Min intrinsic height lets the battery's pill fill to the taller title's
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Min)
                .padding(bottom = MenuDimens.SectionGap),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // Keeps a centred title centred on the screen rather than beside the battery
            if (titleAlignment == Alignment.CenterHorizontally) {
                Spacer(Modifier.width(MenuDimens.BatteryIconSize.width + MenuDimens.PillInsetH * 2))
            }
            Column(modifier = Modifier.weight(1f), horizontalAlignment = titleAlignment, content = header)
            Box(
                modifier = Modifier.fillMaxHeight().pill(MenuColors.PillSolid),
                contentAlignment = Alignment.Center,
            ) {
                BatteryIcon()
            }
        }
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            content = body,
        )
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = MenuDimens.SectionGap),
            content = footer,
        )
    }
}

@Composable
fun MenuTabs(tabs: List<String>, selected: Int) {
    // A pill per tab, so the first tab's text lines up with the rows below
    Row {
        tabs.forEachIndexed { index, label ->
            MenuText(
                label,
                color = if (index == selected) MenuColors.Content else MenuColors.ContentDisabled,
                modifier = Modifier
                    .semantics {
                        role = Role.Tab
                        this.selected = index == selected
                    }
                    .pill(MenuColors.PillSolid),
                singleLine = true,
            )
        }
    }
}

/**
 * The launcher's list screens and the overlay. [leadingHints] sit apart at the
 * footer's left end, so the hints that stay do not shift when one comes and goes.
 */
@Composable
fun MenuScreen(
    title: String,
    entries: List<MenuEntry>,
    hints: List<Pair<String, String>>,
    modifier: Modifier = Modifier,
    leadingHints: List<Pair<String, String>> = emptyList(),
    emptyText: String = "Empty",
    selection: Selection = remember { Selection() },
) {
    MenuScaffold(
        title = title,
        modifier = modifier,
        footer = { HintBars(leadingHints, hints) },
    ) {
        if (entries.isEmpty()) {
            MenuText(
                emptyText,
                color = MenuColors.Content,
                modifier = Modifier.padding(MenuDimens.PillInsets),
            )
        } else {
            MenuList(entries, selection = selection)
        }
    }
}

val ResumeHint = "X" to "RESUME"

/** Presses a gamepad button, by its key code, on the window's key reader. */
val LocalButtonPress = staticCompositionLocalOf<(Int) -> Unit> { {} }

private val HintKeyCodes = mapOf(
    "A" to KeyEvent.KEYCODE_BUTTON_A,
    "B" to KeyEvent.KEYCODE_BUTTON_B,
    "X" to KeyEvent.KEYCODE_BUTTON_X,
    "Y" to KeyEvent.KEYCODE_BUTTON_Y,
    "SELECT" to KeyEvent.KEYCODE_BUTTON_SELECT,
)

@Composable
fun BoxScope.HintBars(leading: List<Pair<String, String>>, trailing: List<Pair<String, String>>) {
    if (leading.isNotEmpty()) HintBar(leading, modifier = Modifier.align(Alignment.CenterStart))
    if (trailing.isNotEmpty()) HintBar(trailing, modifier = Modifier.align(Alignment.CenterEnd))
}

@Composable
fun HintBar(hints: List<Pair<String, String>>, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier
            .padding(horizontal = MenuDimens.HintBarOffset)
            .background(MenuColors.PillSolid, PillShape),
    ) {
        hints.forEachIndexed { index, (key, label) ->
            // The bar's insets and the gaps are the hints' own, so the whole bar is a tap target
            Row(
                modifier = Modifier
                    .hintTap(HintKeyCodes.getValue(key))
                    .padding(vertical = MenuDimens.PillInsetV)
                    .padding(
                        start = if (index == 0) MenuDimens.HintBarInsetH else MenuDimens.HintGroupGap / 2,
                        end = if (index == hints.lastIndex) MenuDimens.HintBarInsetH else MenuDimens.HintGroupGap / 2,
                    ),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                HintKey(key)
                Spacer(Modifier.width(MenuDimens.HintKeyGap))
                MenuText(label, color = MenuColors.Content, fontSize = MenuTextSize.Hint, singleLine = true)
            }
        }
    }
}

/** A tap presses the hint's button. Not clickable(), as [menuRowTap] is not. */
@Composable
private fun Modifier.hintTap(button: Int): Modifier {
    val press = LocalButtonPress.current
    return this
        .semantics(mergeDescendants = true) {
            role = Role.Button
            onClick {
                press(button)
                true
            }
        }
        .pointerInput(button, press) { detectTapGestures { press(button) } }
}

// A one-letter button gets a circle; a named one (SELECT) would burst it, so
// it gets a pill with the word set smaller
@Composable
private fun HintKey(label: String) {
    val named = label.length > 1
    val size = MenuDimens.HintKeySize
    Box(
        modifier = Modifier
            .height(size)
            .then(if (named) Modifier else Modifier.width(size))
            .background(MenuColors.PillSelected, if (named) PillShape else CircleShape)
            .padding(horizontal = if (named) MenuDimens.HintKeyWordInset else 0.dp),
        contentAlignment = Alignment.Center,
    ) {
        MenuText(
            label,
            color = MenuColors.ContentInverted,
            fontSize = if (named) MenuTextSize.KeyWord else MenuTextSize.KeyLetter,
        )
    }
}

@ScreenPreviews
@Composable
private fun HomeScreenPreview() {
    MenuScreen(
        title = "MiniLauncher",
        entries = listOf(
            MenuEntry("Recently Played"),
            MenuEntry("Game Boy Advance"),
            MenuEntry("Sega Genesis"),
            MenuEntry("Apps"),
        ),
        hints = listOf("A" to "OPEN"),
        leadingHints = listOf("SELECT" to "OPTIONS"),
    )
}

@ScreenPreviews
@Composable
private fun GameListPreview() {
    MenuScreen(
        title = "Game Boy Advance",
        entries = (1..20).map {
            val label = if (it == 9)
                "Game With a Very Long Name That Cannot Possibly Fit on One Line (USA) (En,Fr,De)"
            else
                "Game Title $it"
            MenuEntry(label)
        },
        hints = listOf("B" to "BACK", "A" to "OPEN"),
        leadingHints = listOf(ResumeHint),
    )
}
