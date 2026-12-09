package com.galikhanov.minilauncher

import android.graphics.BitmapFactory
import android.net.Uri
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap

/*
 * RetroArch reports nothing about a slot back (doc §7.1), so a slot is taken
 * when its file exists - which is why the config pins the folder and its layout.
 */
object SaveStates {
    const val SLOT_COUNT = 8

    // RetroArch's own menu and hotkeys use slots up from 0
    const val SLOT_BASE = 500

    fun dir(storage: RetroArchStorage): String = "${storage.dir}/states"

    /** Only the core that made a state can load it (doc §7.1). */
    fun coreDir(storage: RetroArchStorage, coreName: String): String = "${dir(storage)}/$coreName"

    /**
     * The names RetroArch may file the states of [rom], the document it was
     * given for [fileName], under: its percent-encoded document id, or the
     * plain file name a build that decodes it would use (doc §4).
     */
    fun contentNames(fileName: String, rom: Uri): List<String> = listOfNotNull(
        rom.encodedPath?.substringAfterLast('/')?.substringBeforeLast('.'),
        fileName.substringBeforeLast('.'),
    ).distinct()

    /** Slot [slot]'s state among [files], a core folder's names; null for an empty slot. */
    fun slotFile(files: Set<String>, contentNames: List<String>, slot: Int): String? =
        contentNames.map { "$it.state${SLOT_BASE + slot}" }.firstOrNull { it in files }

    /**
     * Whether [files] hold RetroArch's auto-save, the one state it loads at
     * content start: the launch intent cannot name a slot (doc §7.1).
     */
    fun hasResume(files: Set<String>, contentNames: List<String>): Boolean =
        contentNames.any { "$it.state.auto" in files }

    /** Blocks. A hardware core's thumbnail is the whole viewport, hence [maxWidth]. */
    fun loadThumbnail(storage: RetroArchStorage, path: String, maxWidth: Int): ImageBitmap? =
        storage.open(path)?.use { file ->
            // decodeFileDescriptor leaves the descriptor's position where it was,
            // so the bounds pass and the decode read the same file
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFileDescriptor(file.fileDescriptor, null, bounds)
            if (bounds.outWidth <= 0) return null
            var sample = 1
            while (bounds.outWidth / (sample * 2) >= maxWidth) sample *= 2
            val options = BitmapFactory.Options().apply { inSampleSize = sample }
            BitmapFactory.decodeFileDescriptor(file.fileDescriptor, null, options)?.asImageBitmap()
        }
}
