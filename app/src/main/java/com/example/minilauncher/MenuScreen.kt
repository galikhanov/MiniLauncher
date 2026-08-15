package com.example.minilauncher

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp

/*
 * MinUI-style screens: title top-left, a body that fills what's left, button
 * hints bottom-right. MenuScreen serves every launcher level (home,
 * per-console game list) and the in-game overlay hosted by GameOverlayService
 * (doc/retroarch-overlay-launcher.md §6.4) alike; MenuScaffold is the chrome
 * on its own, for screens whose body is not a menu (OptionsMenu.kt).
 */

/** [footer] arrives already offset from the body; place it with [BoxScope.align]. */
@Composable
fun MenuScaffold(
    title: String,
    modifier: Modifier = Modifier,
    footer: @Composable BoxScope.() -> Unit = {},
    body: @Composable BoxScope.() -> Unit,
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(MenuDimens.ScreenPadding)
    ) {
        // The pill is drawn on every screen, not just the overlay: against the
        // launcher's black background it is invisible, and over a game it is
        // what keeps the title readable.
        MenuText(
            title,
            color = MenuColors.Content,
            modifier = Modifier
                .padding(bottom = MenuDimens.SectionGap)
                .pill(MenuColors.PillSolid),
        )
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
fun MenuScreen(
    title: String,
    entries: List<MenuEntry>,
    hints: List<Pair<String, String>>,
    modifier: Modifier = Modifier,
    emptyText: String = "Empty",
) {
    MenuScaffold(
        title = title,
        modifier = modifier,
        footer = { HintBar(hints, modifier = Modifier.align(Alignment.CenterEnd)) },
    ) {
        if (entries.isEmpty()) {
            MenuText(
                emptyText,
                color = MenuColors.Content,
                modifier = Modifier.padding(MenuDimens.PillInsets),
            )
        } else {
            MenuList(entries)
        }
    }
}

// Legend only - the presses themselves are handled by focus navigation (and
// the service's B/BACK interception)
@Composable
fun HintBar(hints: List<Pair<String, String>>, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier
            .background(MenuColors.PillSolid, PillShape)
            .padding(MenuDimens.HintBarInsets),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        hints.forEachIndexed { index, (key, label) ->
            if (index > 0) Spacer(Modifier.width(MenuDimens.HintGroupGap))
            HintKey(key)
            Spacer(Modifier.width(MenuDimens.HintKeyGap))
            MenuText(label, color = MenuColors.Content)
        }
    }
}

// A face button (A, B) is a circle around its single letter; a named button
// (SELECT) would burst that circle, so it gets a pill with the word set much
// smaller instead.
@Composable
private fun HintKey(label: String) {
    val named = label.length > 1
    val size = MenuDimens.HintKeySize
    Box(
        modifier = Modifier
            .height(size)
            .then(if (named) Modifier else Modifier.width(size))
            .background(MenuColors.PillFocused, if (named) PillShape else CircleShape)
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

// Previews set a background because the screens themselves do not paint one.
@Preview(widthDp = 640, heightDp = 480, showBackground = true, backgroundColor = 0xFF000000)
@Composable
private fun HomeScreenPreview() {
    MenuScreen(
        title = "MiniLauncher",
        entries = listOf(
            MenuEntry("Game Boy Advance") {},
            MenuEntry("Sega Genesis") {},
            MenuEntry("Grant Overlay Permission") {},
            MenuEntry("Check Status") {},
        ),
        hints = listOf("SELECT" to "OPTIONS", "A" to "OPEN"),
    )
}

// The console picker: the systems already on the home screen are the disabled rows
@Preview(widthDp = 640, heightDp = 480, showBackground = true, backgroundColor = 0xFF000000)
@Composable
private fun ConsolePickerPreview() {
    MenuScreen(
        title = "Add Console",
        entries = listOf(
            MenuEntry("Famicom Disk System") {},
            MenuEntry("Game & Watch") {},
            MenuEntry("Game Boy", enabled = false) {},
            MenuEntry("Game Boy Advance", enabled = false) {},
            MenuEntry("Game Boy Color") {},
            MenuEntry("GameCube") {},
        ),
        hints = listOf("B" to "BACK", "A" to "ADD"),
    )
}

@Preview(widthDp = 640, heightDp = 480, showBackground = true, backgroundColor = 0xFF000000)
@Composable
private fun GameListPreview() {
    MenuScreen(
        title = "Game Boy Advance",
        entries = (1..20).map {
            val label = if (it == 9)
                "Game With a Very Long Name That Cannot Possibly Fit on One Line (USA) (En,Fr,De)"
            else
                "Game Title $it"
            MenuEntry(label) {}
        },
        hints = listOf("B" to "BACK", "SELECT" to "OPTIONS", "A" to "PLAY"),
    )
}

// Background approximates the greenish Game Boy screen the overlay dims
@Preview(widthDp = 640, heightDp = 480, showBackground = true, backgroundColor = 0xFF8B9A6D)
@Composable
private fun OverlayScreenPreview() {
    Box(modifier = Modifier.fillMaxSize().background(MenuColors.Scrim)) {
        MenuScreen(
            title = "MiniLauncher Overlay (Option A)",
            entries = listOf(
                MenuEntry("Resume") {},
                MenuEntry("Save State (slot 1)") {},
                MenuEntry("Load State (slot 1)") {},
                MenuEntry("Close Game") {},
            ),
            hints = listOf("B" to "BACK", "A" to "OKAY"),
        )
    }
}
