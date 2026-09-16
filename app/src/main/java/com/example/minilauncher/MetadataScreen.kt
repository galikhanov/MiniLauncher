package com.example.minilauncher

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign

/*
 * Options > Download Metadata: a screen with nothing to focus, just what the
 * download would cover and, once it runs, how far it has got. A starts it,
 * Y starts it over every game, and B cancels it - all taken by
 * MainActivity.dispatchKeyEvent, since there is no row for the focus system
 * to hand a key to. The numbers are MetadataScraper's; this only lays them
 * out.
 */

@Composable
fun MetadataScreen(
    stats: MetadataScraper.Stats,
    progress: MetadataScraper.Progress?,
    error: String?,
) {
    val running = progress != null
    MenuScaffold(
        title = "Metadata",
        titleAlignment = Alignment.CenterHorizontally,
        footer = {
            HintBars(
                leading = if (running) emptyList() else listOf("Y" to "RESCAN"),
                trailing = if (running) listOf("B" to "CANCEL") else listOf("B" to "BACK", "A" to "START"),
            )
        },
    ) {
        Column(
            modifier = Modifier
                .align(Alignment.Center)
                .fillMaxWidth()
                .padding(horizontal = MenuDimens.PillInsetH),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (progress != null) {
                Line("Downloading ${progress.done}/${progress.total}")
                Line(progress.console ?: "", caption = true)
            } else {
                Line("${plural(stats.games, "game")} in ${plural(stats.consoles, "console")}")
                Line("${stats.withMetadata} with metadata")
                if (stats.unscrapeable > 0) {
                    Line("${stats.unscrapeable} on consoles libretro has no data for", caption = true)
                }
                // Holds its line either way, so the block above does not jump
                // between a run that failed and one that did not
                Line(error.orEmpty(), caption = true)
            }
        }
    }
}

@Composable
private fun Line(text: String, caption: Boolean = false) {
    MenuText(
        text,
        color = MenuColors.Content,
        fontSize = if (caption) MenuTextSize.Caption else MenuTextSize.Menu,
        textAlign = TextAlign.Center,
        modifier = Modifier.padding(MenuDimens.PillInsets),
    )
}

private fun plural(count: Int, noun: String) = "$count $noun${if (count == 1) "" else "s"}"

@ScreenPreviews
@Composable
private fun MetadataScreenPreview() {
    MetadataScreen(
        stats = MetadataScraper.Stats(games = 145, consoles = 3, withMetadata = 35, unscrapeable = 12),
        progress = null,
        error = null,
    )
}

@ScreenPreviews
@Composable
private fun MetadataScreenRunningPreview() {
    MetadataScreen(
        stats = MetadataScraper.Stats(games = 145, consoles = 3, withMetadata = 35, unscrapeable = 0),
        progress = MetadataScraper.Progress(done = 36, total = 145, console = "Game Boy Advance"),
        error = null,
    )
}
