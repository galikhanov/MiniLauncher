package com.galikhanov.minilauncher

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/** Every confirmation and instruction: a line of [text] under the bulleted [items], or above them with [textFirst]. */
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

@Composable
fun RemoveConsoleScreen(name: String, scroll: ScrollState) {
    MessageScreen(
        title = "Remove Console",
        text = "Remove $name from the home screen? ROM files are not affected.",
        hints = listOf("B" to "BACK", "A" to "REMOVE"),
        scroll = scroll,
    )
}

@Composable
fun DeleteAppScreen(label: String, scroll: ScrollState) {
    MessageScreen(
        title = "Delete App",
        text = "Delete $label? The app and all its data are removed. Android asks once more.",
        hints = listOf("B" to "BACK", "A" to "DELETE"),
        scroll = scroll,
    )
}

@ScreenPreviews
@Composable
private fun RemoveConsoleScreenPreview() {
    RemoveConsoleScreen(name = "Game Boy Advance", scroll = rememberScrollState())
}

@ScreenPreviews
@Composable
private fun DeleteAppScreenPreview() {
    DeleteAppScreen(label = "Stardew Valley", scroll = rememberScrollState())
}
