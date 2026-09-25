package com.example.minilauncher

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/*
 * The setup steps that are neither an options table nor a list (the Setup
 * screen and Permissions are tables; MainActivity builds their rows): the
 * core and shader instructions, and the confirmation the Configuration step
 * asks for before it writes. The Remove Console confirmation shares their
 * shape, so it lives here too. Each is the Files
 * screen's kind - a title, a bulleted list and a line of text, a hint bar -
 * with no rows; its keys are all MainActivity.dispatchKeyEvent's, up and down
 * scrolling the body (FilesScreen.kt) through the screen's own ScrollState. Y on the first two
 * opens RetroArch's own menu, where the installing happens (doc §4.4).
 */

private val OpenRetroArchHint = listOf("Y" to "RETROARCH")

/** [cores] as RetroArch's Core Downloader titles them, so the user finds the same words there. */
@Composable
fun CoresScreen(cores: List<String>, scroll: ScrollState) {
    InstructionScreen(
        title = "Cores",
        scroll = scroll,
        items = cores,
        text = if (cores.isEmpty()) "No consoles added."
        else "In RetroArch: Main Menu > Online Updater > Core Downloader, then install each core above.",
        leadingHints = OpenRetroArchHint,
        hints = listOf("B" to "BACK"),
    )
}

@Composable
fun ShadersScreen(scroll: ScrollState) {
    InstructionScreen(
        title = "Shaders",
        scroll = scroll,
        items = emptyList(),
        text = "In RetroArch: Main Menu > Online Updater > Update GLSL Shaders.",
        leadingHints = OpenRetroArchHint,
        hints = listOf("B" to "BACK"),
    )
}

/**
 * [files] are what A would write, as the Configuration step names them - paths
 * under the launcher's folder.
 */
@Composable
fun ConfigurationScreen(files: List<String>, scroll: ScrollState) {
    InstructionScreen(
        title = "Configuration",
        scroll = scroll,
        text = "Resets RetroArch to the recommended settings, replacing these files under MiniLauncher:",
        items = files,
        hints = listOf("B" to "CANCEL", "A" to "WRITE"),
        textFirst = true,
    )
}

/** The question A on a console's Remove Console row opens; [name] is the console's. */
@Composable
fun RemoveConsoleScreen(name: String, scroll: ScrollState) {
    InstructionScreen(
        title = "Remove Console",
        scroll = scroll,
        text = "Remove $name from the home screen? Its ROM files are left alone.",
        items = emptyList(),
        hints = listOf("B" to "KEEP", "A" to "REMOVE"),
    )
}

// The text goes under the list where the list is the point (the cores to
// install) and above it where it introduces the list (the files a write
// replaces)
@Composable
private fun InstructionScreen(
    title: String,
    scroll: ScrollState,
    items: List<String>,
    text: String,
    hints: List<Pair<String, String>>,
    leadingHints: List<Pair<String, String>> = emptyList(),
    textFirst: Boolean = false,
) {
    MenuScaffold(
        title = title,
        footer = { HintBars(leading = leadingHints, trailing = hints) },
    ) {
        ScrollingBody(scroll) {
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

@ScreenPreviews
@Composable
private fun CoresScreenPreview() {
    CoresScreen(
        cores = listOf(
            "Nintendo - Game Boy / Color (Gambatte)",
            "Nintendo - Game Boy Advance (mGBA)",
            "Sega - MS/GG/MD/CD (Genesis Plus GX)",
        ),
        scroll = rememberScrollState(),
    )
}

@ScreenPreviews
@Composable
private fun ShadersScreenPreview() {
    ShadersScreen(scroll = rememberScrollState())
}

@ScreenPreviews
@Composable
private fun ConfigurationScreenPreview() {
    ConfigurationScreen(
        files = listOf(
            "retroarch.cfg",
            "config/mGBA/mGBA.cfg",
            "config/mGBA/mGBA.glslp",
            "config/Snes9x/Snes9x.opt",
        ),
        scroll = rememberScrollState(),
    )
}

@ScreenPreviews
@Composable
private fun RemoveConsoleScreenPreview() {
    RemoveConsoleScreen(name = "Game Boy Advance", scroll = rememberScrollState())
}
