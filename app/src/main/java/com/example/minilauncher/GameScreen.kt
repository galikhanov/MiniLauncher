package com.example.minilauncher

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/*
 * One game, as the game list's A opens it: its title heading what the
 * metadata store knows - year, developer, publisher, genre - with the box art
 * to the right. The title is a row of the content rather than the screen's
 * title, since a game's full name wraps where the title row would fade it,
 * and the title row is left empty so the body starts where it does on every
 * other screen. Nothing on it is focusable; A and START launch the game, X
 * resumes it where the overlay's Quit left it, and B leaves, all taken by
 * MainActivity.dispatchKeyEvent. The box art is read from disk here rather
 * than handed in decoded, so the screen swap does not wait on a file - and
 * its column is laid out from the first frame whenever there is a file to
 * read, so the title does not rewrap when the picture lands.
 */

/**
 * [details] are label/value pairs, in the order shown, a null label being a
 * value shown on its own; a game nothing is known about shows just its title.
 * [resumable] adds the X hint at the footer's left end - the key itself is
 * the activity's to take.
 */
@Composable
fun GameScreen(
    title: String,
    boxArt: File?,
    details: List<Pair<String?, String>>,
    resumable: Boolean = false,
) {
    GameScreen(title, hasArt = boxArt != null, art = boxArt?.let { loadBitmap(it) }, details, resumable)
}

/** [hasArt] reserves the box art column; [art] is what fills it once decoded. */
@Composable
private fun GameScreen(
    title: String,
    hasArt: Boolean,
    art: ImageBitmap?,
    details: List<Pair<String?, String>>,
    resumable: Boolean,
) {
    MenuScaffold(
        title = "",
        footer = {
            HintBars(
                leading = listOfNotNull(ResumeHint.takeIf { resumable }),
                trailing = listOf("B" to "BACK", "A" to "PLAY"),
            )
        },
    ) {
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val artWidth = minOf(maxWidth * BoxArtWidth, MenuDimens.BoxArtMaxWidth)
            Row(modifier = Modifier.fillMaxSize()) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .verticalScroll(rememberScrollState())
                        .padding(MenuDimens.PillInsets),
                ) {
                    for ((label, value) in listOf(null to title) + details) {
                        if (label != null) {
                            MenuText(label, color = MenuColors.ContentDisabled, fontSize = MenuTextSize.Caption)
                        }
                        MenuText(value, color = MenuColors.Content, modifier = Modifier.padding(bottom = MenuDimens.SectionGap))
                    }
                }
                if (hasArt) {
                    Spacer(modifier = Modifier.width(MenuDimens.SectionGap))
                    Box(
                        modifier = Modifier
                            .width(artWidth)
                            .fillMaxHeight()
                            .padding(MenuDimens.PillInsets),
                        contentAlignment = Alignment.TopEnd,
                    ) {
                        if (art != null) {
                            Image(
                                bitmap = art,
                                contentDescription = null,
                                contentScale = ContentScale.Fit,
                                alignment = Alignment.TopEnd,
                                modifier = Modifier
                                    .heightIn(max = MenuDimens.BoxArtMaxHeight)
                                    .fillMaxSize(),
                            )
                        }
                    }
                }
            }
        }
    }
}

// The box art's share of the body width, up to MenuDimens.BoxArtMaxWidth. Of
// the whole width, although the art comes second in the row: a Row measures
// its weighted children last, so the details column takes what the art leaves
private const val BoxArtWidth = 0.4f

// Null until decoded, and null for good if the file is missing or not an image
@Composable
private fun loadBitmap(file: File): ImageBitmap? {
    val bitmap by produceState<ImageBitmap?>(initialValue = null, key1 = file) {
        value = withContext(Dispatchers.IO) { BitmapFactory.decodeFile(file.path)?.asImageBitmap() }
    }
    return bitmap
}

@ScreenPreviews
@Composable
private fun GameScreenPreview() {
    GameScreen(
        title = "Legend of Zelda, The - A Link to the Past",
        hasArt = true,
        art = remember { placeholderBoxArt() },
        details = listOf(
            null to "1992",
            "Developer" to "Nintendo",
            "Publisher" to "Nintendo",
            "Genre" to "Action / Adventure",
        ),
        resumable = true,
    )
}

@ScreenPreviews
@Composable
private fun GameScreenWithoutMetadataPreview() {
    GameScreen(
        title = "homebrew-demo",
        hasArt = false,
        art = null,
        details = emptyList(),
        resumable = false,
    )
}

// A portrait cover in two flat colours, standing in for a box the preview has
// no file to read
private fun placeholderBoxArt(): ImageBitmap {
    val image = ImageBitmap(300, 420)
    val canvas = Canvas(image)
    canvas.drawRect(Rect(0f, 0f, 300f, 420f), Paint().apply { color = Color(0xFF2E4A7A) })
    canvas.drawRect(Rect(24f, 24f, 276f, 396f), Paint().apply { color = Color(0xFF8FB0DC) })
    return image
}
