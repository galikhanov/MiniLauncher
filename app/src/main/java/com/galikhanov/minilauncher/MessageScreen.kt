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

/** Before RetroArch's first start, which creates its media folder. */
@Composable
fun StartRetroArchScreen(scroll: ScrollState) {
    MessageScreen(
        title = "RetroArch Folder",
        text = "Open RetroArch once, then come back. " +
            "This creates the media folder where MiniLauncher keeps its saves, states and configuration.",
        hints = listOf("B" to "BACK", "A" to "OPEN RETROARCH"),
        scroll = scroll,
    )
}

/** Before the system's folder picker, opened on RetroArch's media [folder]. */
@Composable
fun RetroArchFolderScreen(folder: String, scroll: ScrollState) {
    MessageScreen(
        title = "RetroArch Folder",
        text = "Allow MiniLauncher to keep its saves, states and configuration in $folder.",
        hints = listOf("B" to "BACK", "A" to "CONTINUE"),
        scroll = scroll,
    )
}

/** Before the system's folder picker, when RetroArch has no media [folder]: it may keep its files elsewhere. */
@Composable
fun RetroArchOtherFolderScreen(folder: String, scroll: ScrollState) {
    MessageScreen(
        title = "RetroArch Folder",
        text = "Allow MiniLauncher to keep its saves, states and configuration in RetroArch's folder. " +
            "That is usually $folder, or RetroArch at the top of internal storage. " +
            "RetroArch's Settings > Directory lists the folders inside it.",
        leadingHints = OpenRetroArchHint,
        hints = listOf("B" to "BACK", "A" to "CONTINUE"),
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

@ScreenPreviews
@Composable
private fun StartRetroArchScreenPreview() {
    StartRetroArchScreen(scroll = rememberScrollState())
}

@ScreenPreviews
@Composable
private fun RetroArchFolderScreenPreview() {
    RetroArchFolderScreen(folder = "Android/media/com.retroarch.aarch64", scroll = rememberScrollState())
}

@ScreenPreviews
@Composable
private fun RetroArchOtherFolderScreenPreview() {
    RetroArchOtherFolderScreen(folder = "Android/media/com.retroarch.aarch64", scroll = rememberScrollState())
}
