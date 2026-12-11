package com.galikhanov.minilauncher

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

// Each step points to the screen that does it, whose own descriptions and hints say how.
// README.md's Setup copies these steps: change both together.
private val SetupSteps = listOf(
    "Grant Permissions" to "Go to Options > Permissions and set every item.",
    "Add Your Consoles" to "Go to Options > Consoles, add the consoles you play and set a ROM Folder for each.",
    "Install RetroArch" to "Go to Options > Setup RetroArch > RetroArch.",
    "Give Access to RetroArch's Folder" to "Go to Options > Setup RetroArch > Folder. The first time, it asks you to open RetroArch once.",
    "Install Cores" to "Go to Options > Setup RetroArch > Cores.",
    "Install Shaders (Optional)" to "Go to Options > Setup RetroArch > Shaders.",
    "Recommended Configuration (Optional)" to "Go to Options > Setup RetroArch > Configuration.",
)

// RetroArchLaunch.requiredConfig, by hand. A value that depends on the device
// or an option is a <placeholder>.
private val ReadMeSettings = listOf(
    "In-game menu" to listOf(
        "network_cmd_enable = \"true\"",
        "network_cmd_port = \"<port>\"",
        "ai_service_enable = \"true\"",
        "ai_service_url = \"http://localhost:<port>/\"",
        "ai_service_mode = \"0\"",
        "input_ai_service = \"nul\"",
        "input_ai_service_btn = \"<key code>\"",
    ),
    "Quitting" to listOf(
        "config_save_on_exit = \"false\"",
        "confirm_quit = \"false\"",
    ),
    "Saving, loading and resuming" to listOf(
        "rgui_config_directory = \"<RetroArch>/MiniLauncher/config\"",
        "savefile_directory = \"<RetroArch>/MiniLauncher/saves\"",
        "savestate_directory = \"<RetroArch>/MiniLauncher/states\"",
        "sort_savestates_enable = \"true\"",
        "sort_savestates_by_content_enable = \"false\"",
        "savestate_thumbnail_enable = \"true\"",
        "savestate_auto_save = \"true\"",
        "savestate_auto_load = \"<true on resume>\"",
    ),
)

/** Setup in the order it is done, then what MiniLauncher sets in RetroArch on every launch. */
@Composable
fun ReadMeScreen(scroll: ScrollState) {
    MenuScaffold(
        title = "Read Me",
        footer = { HintBars(leading = emptyList(), trailing = listOf("B" to "BACK")) },
    ) {
        ScrollingBody(scroll) {
            SetupSteps.forEachIndexed { index, (title, text) ->
                Heading("${index + 1}. $title")
                Paragraph(text)
            }
            Heading("For Reference: RetroArch Settings", Modifier.padding(top = MenuDimens.SectionGap * 2))
            Paragraph(
                "Nothing to do here. MiniLauncher starts RetroArch with a settings file of its own, " +
                    "MiniLauncher/retroarch.cfg in RetroArch's own folder. Set RetroArch up however you like and save it with Main Menu > " +
                    "Configuration File > Save Current Configuration. Only the settings below are not yours to " +
                    "change: MiniLauncher sets them every time a game starts."
            )
            for ((title, keys) in ReadMeSettings) {
                Paragraph(title, Modifier.padding(bottom = MenuDimens.RowGap))
                Keys(keys)
            }
        }
    }
}

@Composable
private fun Heading(text: String, modifier: Modifier = Modifier) {
    MenuText(text, color = MenuColors.Content, modifier = modifier.padding(bottom = MenuDimens.RowGap))
}

@Composable
private fun Paragraph(text: String, modifier: Modifier = Modifier.padding(bottom = MenuDimens.SectionGap)) {
    MenuText(text, color = MenuColors.Content, fontSize = MenuTextSize.Caption, modifier = modifier)
}

@Composable
private fun Keys(keys: List<String>) {
    MenuText(
        keys.joinToString("\n"),
        color = MenuColors.ContentDisabled,
        fontSize = MenuTextSize.Caption,
        modifier = Modifier.padding(bottom = MenuDimens.SectionGap),
    )
}

@ScreenPreviews
@Composable
private fun ReadMeScreenPreview() {
    ReadMeScreen(scroll = rememberScrollState())
}
