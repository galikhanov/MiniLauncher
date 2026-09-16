package com.example.minilauncher

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/*
 * MinUI-style screens: title top-left with the battery at the right end of
 * its row, a body that fills what is left, button hints along the bottom.
 * MenuScreen serves every launcher level (home, per-console game list) and
 * the in-game overlay hosted by OverlayService alike; MenuScaffold is the
 * chrome on its own, for screens whose body is not a menu (OptionsMenu.kt,
 * GameScreen.kt, MetadataScreen.kt).
 */

/**
 * [footer] arrives already offset from the body; place it with [BoxScope.align].
 * [titleAlignment] is Start for a list screen, whose title heads the rows below
 * it, and Center for one whose body is centred too (OptionsMenu.kt).
 */
@Composable
fun MenuScaffold(
    title: String,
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
        // Min intrinsic height so the battery's pill can fill to the title's:
        // the title is the taller, and the icon is shorter than a text line
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Min)
                .padding(bottom = MenuDimens.SectionGap),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // A centred title is centred on the screen, not on the room left
            // beside the battery: as much is kept free on its other side
            if (titleAlignment == Alignment.CenterHorizontally) {
                Spacer(Modifier.width(MenuDimens.BatteryIconSize.width + MenuDimens.PillInsetH * 2))
            }
            // The pills are drawn on every screen, not just the overlay: against
            // the launcher's black background they are invisible, and over a
            // game they are what keeps the title and the battery readable.
            Column(modifier = Modifier.weight(1f)) {
                MenuText(
                    title,
                    color = MenuColors.Content,
                    modifier = Modifier
                        .align(titleAlignment)
                        .pill(MenuColors.PillSolid),
                    singleLine = true,
                )
            }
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

/**
 * [hints] sit at the footer's right end, as on every screen; [leadingHints] at
 * its left, on their own - a hint that comes and goes with the highlighted row
 * (the game list's X), so the ones that stay do not shift when it does, or one
 * for the screen rather than a row (home's SELECT).
 */
@Composable
fun MenuScreen(
    title: String,
    entries: List<MenuEntry>,
    hints: List<Pair<String, String>>,
    modifier: Modifier = Modifier,
    leadingHints: List<Pair<String, String>> = emptyList(),
    emptyText: String = "Empty",
    position: MenuPosition = remember { MenuPosition() },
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
            MenuList(entries, position = position)
        }
    }
}

/** The X hint a game with a resume state gets, on its list row and its own screen alike. */
val ResumeHint = "X" to "RESUME"

/** The footer's two bars, [leading] at the left end and [trailing] at the right; an empty list draws nothing. */
@Composable
fun BoxScope.HintBars(leading: List<Pair<String, String>>, trailing: List<Pair<String, String>>) {
    if (leading.isNotEmpty()) HintBar(leading, modifier = Modifier.align(Alignment.CenterStart))
    if (trailing.isNotEmpty()) HintBar(trailing, modifier = Modifier.align(Alignment.CenterEnd))
}

// Legend only - the presses themselves are handled by focus navigation (and
// the service's B/BACK interception)
@Composable
fun HintBar(hints: List<Pair<String, String>>, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier
            .padding(horizontal = MenuDimens.HintBarOffset)
            .background(MenuColors.PillSolid, PillShape)
            .padding(MenuDimens.HintBarInsets),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        hints.forEachIndexed { index, (key, label) ->
            if (index > 0) Spacer(Modifier.width(MenuDimens.HintGroupGap))
            HintKey(key)
            Spacer(Modifier.width(MenuDimens.HintKeyGap))
            // A hint never wraps: a bar too wide for the screen runs off its
            // edge rather than folding a word in two
            MenuText(label, color = MenuColors.Content, fontSize = MenuTextSize.Hint, singleLine = true)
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

@ScreenPreviews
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
            MenuEntry(label) {}
        },
        hints = listOf("B" to "BACK", "A" to "OPEN"),
        leadingHints = listOf(ResumeHint),
    )
}

