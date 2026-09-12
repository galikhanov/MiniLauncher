package com.example.minilauncher

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.tooling.preview.Preview
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/*
 * One game, as the game list's A opens it: what the metadata store knows -
 * year, developer, publisher, genre - with the box art to its right. Nothing
 * on it is focusable; A and START launch the game, X resumes it where the
 * overlay's Quit left it, and B leaves, all taken by
 * MainActivity.dispatchKeyEvent. The box art is read from disk here rather
 * than handed in decoded, so the screen swap does not wait on a file.
 */

/**
 * [details] are label/value pairs, in the order shown; a game nothing is known
 * about shows just its title. [resumable] adds the X hint at the footer's left
 * end - the key itself is the activity's to take.
 */
@Composable
fun GameScreen(
    title: String,
    boxArt: File?,
    details: List<Pair<String, String>>,
    resumable: Boolean = false,
) {
    MenuScaffold(
        title = title,
        footer = {
            HintBars(
                leading = listOfNotNull(ResumeHint.takeIf { resumable }),
                trailing = listOf("B" to "BACK", "A" to "PLAY"),
            )
        },
    ) {
        Row(modifier = Modifier.fillMaxSize()) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(MenuDimens.PillInsets),
            ) {
                for ((label, value) in details) {
                    MenuText(label, color = MenuColors.ContentDisabled, fontSize = MenuTextSize.Caption)
                    MenuText(value, color = MenuColors.Content, modifier = Modifier.padding(bottom = MenuDimens.SectionGap))
                }
            }
            val art = boxArt?.let { loadBitmap(it) }
            if (art != null) {
                Spacer(modifier = Modifier.width(MenuDimens.SectionGap))
                Image(
                    bitmap = art,
                    contentDescription = null,
                    contentScale = ContentScale.Fit,
                    alignment = Alignment.TopEnd,
                    modifier = Modifier
                        .fillMaxWidth(BoxArtWidth)
                        .fillMaxHeight()
                        .padding(MenuDimens.PillInsets),
                )
            }
        }
    }
}

// The box art's share of the body width. Of the whole width, although the art
// comes second in the row: a Row measures its weighted children last, so the
// details column takes what the art leaves
private const val BoxArtWidth = 0.4f

// Null until decoded, and null for good if the file is missing or not an image
@Composable
private fun loadBitmap(file: File): ImageBitmap? {
    val bitmap by produceState<ImageBitmap?>(initialValue = null, key1 = file) {
        value = withContext(Dispatchers.IO) { BitmapFactory.decodeFile(file.path)?.asImageBitmap() }
    }
    return bitmap
}

@Preview(widthDp = 640, heightDp = 480, showBackground = true, backgroundColor = 0xFF000000)
@Composable
private fun GameScreenPreview() {
    GameScreen(
        title = "Legend of Zelda, The - A Link to the Past",
        boxArt = null,
        details = listOf(
            "Year" to "1992",
            "Developer" to "Nintendo",
            "Publisher" to "Nintendo",
            "Genre" to "Action / Adventure",
        ),
        resumable = true,
    )
}

@Preview(widthDp = 640, heightDp = 480, showBackground = true, backgroundColor = 0xFF000000)
@Composable
private fun GameScreenWithoutMetadataPreview() {
    GameScreen(
        title = "homebrew-demo",
        boxArt = null,
        details = emptyList(),
    )
}
