package com.example.minilauncher

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign

/*
 * The screens Options > Metadata leads to; Metadata itself is an options table
 * (MainActivity.metadataEntries). The download is a screen of its own for as
 * long as it runs: a spinner and how far it has got, centred, and B to
 * cancel - after which, or once it is done, the table is back with its new
 * count. One that fails
 * stays up with the reason until B. The reset is a confirmation. All keys are
 * MainActivity.dispatchKeyEvent's; the numbers are MetadataScraper's.
 */

/**
 * No [progress] and no [error] is a download still waiting on the job before
 * it (MetadataScraper.start). A download that ends without an error is not
 * shown for long: the host swaps the screen out.
 */
@Composable
fun MetadataDownloadScreen(progress: MetadataScraper.Progress?, error: String?) {
    MenuScaffold(
        // Empty rather than left out: the title row keeps the battery, and the
        // body starts where it does on every other screen
        title = "",
        titleAlignment = Alignment.CenterHorizontally,
        footer = {
            HintBars(
                leading = emptyList(),
                trailing = listOf("B" to if (error == null) "CANCEL" else "BACK"),
            )
        },
    ) {
        Column(
            modifier = Modifier
                .align(Alignment.Center)
                .fillMaxWidth()
                .padding(horizontal = MenuDimens.SecondaryInset),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (error == null) {
                Loader(modifier = Modifier.padding(bottom = MenuDimens.SectionGap))
            }
            when {
                error != null -> {
                    Line("Download stopped")
                    Line(error, caption = true)
                }
                progress != null -> {
                    Line("Downloading ${progress.done}/${progress.total}")
                    Line(progress.console.orEmpty(), caption = true)
                }
                else -> {
                    Line("Downloading")
                    // Holds its line, so the text does not jump once the
                    // numbers arrive
                    Line("", caption = true)
                }
            }
        }
    }
}

/**
 * A quarter arc going round a dim ring, so the screen shows it is alive while
 * a game's lookup or a whole database download holds the numbers still.
 */
@Composable
private fun Loader(modifier: Modifier = Modifier) {
    val turn by rememberInfiniteTransition(label = "loader").animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(LoaderTurnMillis, easing = LinearEasing), RepeatMode.Restart),
        label = "turn",
    )
    Canvas(
        modifier = modifier
            .size(MenuDimens.LoaderSize)
            .semantics { progressBarRangeInfo = ProgressBarRangeInfo.Indeterminate }
            // Turned in the layer, where the angle is read, rather than in the
            // draw block: every frame is then a layer update, with no redraw
            // and no recomposition
            .graphicsLayer { rotationZ = turn },
    ) {
        val stroke = size.minDimension * LoaderStroke
        val style = Stroke(stroke, cap = StrokeCap.Round)
        val inset = stroke / 2
        val arcSize = Size(size.width - stroke, size.height - stroke)
        val topLeft = Offset(inset, inset)
        drawArc(MenuColors.ContentDisabled, 0f, 360f, useCenter = false, topLeft = topLeft, size = arcSize, style = style)
        drawArc(MenuColors.Content, -90f, 90f, useCenter = false, topLeft = topLeft, size = arcSize, style = style)
    }
}

private const val LoaderTurnMillis = 900

// The ring's width, as a share of its diameter
private const val LoaderStroke = 0.12f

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

/** The question A on Metadata's Reset row opens. */
@Composable
fun ResetMetadataScreen(scroll: ScrollState) {
    MessageScreen(
        title = "Reset Metadata",
        text = "Remove all metadata? Titles, box art and databases for every console will be removed. " +
            "The next download looks every game up again.",
        hints = listOf("B" to "BACK", "A" to "REMOVE"),
        scroll = scroll,
    )
}

@ScreenPreviews
@Composable
private fun MetadataDownloadScreenPreview() {
    MetadataDownloadScreen(
        progress = MetadataScraper.Progress(done = 36, total = 145, console = "Game Boy Advance"),
        error = null,
    )
}

@ScreenPreviews
@Composable
private fun MetadataDownloadScreenFailedPreview() {
    MetadataDownloadScreen(progress = null, error = "No connection")
}

@ScreenPreviews
@Composable
private fun ResetMetadataScreenPreview() {
    ResetMetadataScreen(scroll = rememberScrollState())
}
