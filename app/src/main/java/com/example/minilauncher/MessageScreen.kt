package com.example.minilauncher

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/*
 * The secondary screen with no rows: a centred title, a line of text and a
 * bulleted list set in from the sides as an options table is (OptionsMenu.kt)
 * and centred down the screen, and a hint bar. Every confirmation is one - B
 * BACK and A naming what it does (Remove Console below, Configuration and the
 * setup's instructions in SetupScreens.kt, the metadata reset in
 * MetadataScreen.kt). Its keys are all MainActivity.dispatchKeyEvent's, up and
 * down scrolling the body (ScrollingBody.kt) through the screen's own
 * ScrollState.
 */

/**
 * [text] goes under [items] where the list is the point (the cores to install)
 * and, with [textFirst], above them where it introduces the list (the files a
 * write replaces).
 */
@Composable
fun MessageScreen(
    title: String,
    text: String,
    hints: List<Pair<String, String>>,
    scroll: ScrollState,
    items: List<String> = emptyList(),
    leadingHints: List<Pair<String, String>> = emptyList(),
    textFirst: Boolean = false,
) {
    MenuScaffold(
        title = title,
        titleAlignment = Alignment.CenterHorizontally,
        footer = { HintBars(leading = leadingHints, trailing = hints) },
    ) {
        ScrollingBody(
            scroll,
            modifier = Modifier.padding(horizontal = MenuDimens.SecondaryInset),
            centred = true,
        ) {
            // A section gap between the two, on whichever side the list is;
            // the bullets carry their own row gap
            val gap = if (items.isEmpty()) 0.dp else MenuDimens.SectionGap
            if (textFirst) Note(text, Modifier.padding(bottom = gap))
            BulletList(items)
            if (!textFirst) Note(text, Modifier.padding(top = gap))
        }
    }
}

@Composable
private fun Note(text: String, modifier: Modifier) {
    MenuText(text, color = MenuColors.Content, fontSize = MenuTextSize.Caption, modifier = modifier)
}

/** The question A on a console's Remove Console row opens; [name] is the console's. */
@Composable
fun RemoveConsoleScreen(name: String, scroll: ScrollState) {
    MessageScreen(
        title = "Remove Console",
        text = "Remove $name from the home screen? ROM files are not affected.",
        hints = listOf("B" to "BACK", "A" to "REMOVE"),
        scroll = scroll,
    )
}

@ScreenPreviews
@Composable
private fun RemoveConsoleScreenPreview() {
    RemoveConsoleScreen(name = "Game Boy Advance", scroll = rememberScrollState())
}
