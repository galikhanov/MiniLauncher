package com.galikhanov.minilauncher

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable

// Y opens RetroArch on a step only it can show: installing cores and shaders
// (doc §4.4), and the folders it keeps its files in
val OpenRetroArchHint = listOf("Y" to "OPEN RETROARCH")

/** [cores] as RetroArch's Core Downloader titles them, so the user finds the same words there. */
@Composable
fun CoresScreen(cores: List<String>, scroll: ScrollState) {
    MessageScreen(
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
    MessageScreen(
        title = "Shaders",
        scroll = scroll,
        text = "In RetroArch: Main Menu > Online Updater > Update GLSL Shaders.",
        leadingHints = OpenRetroArchHint,
        hints = listOf("B" to "BACK"),
    )
}

@Composable
fun ConfigurationScreen(files: List<String>, scroll: ScrollState) {
    MessageScreen(
        title = "Configuration",
        scroll = scroll,
        text = "Resets RetroArch to the recommended settings, replacing these files:",
        items = files,
        hints = listOf("B" to "BACK", "A" to "WRITE"),
        textFirst = true,
    )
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
