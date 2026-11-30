package com.galikhanov.minilauncher

import android.graphics.BitmapFactory
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import java.io.File

/*
 * RetroArch reports nothing about a slot back (doc §7.1), so a slot is taken
 * when its file exists - which is why the config pins the folder and its layout.
 */
object SaveStates {
    const val SLOT_COUNT = 8

    // RetroArch's own menu and hotkeys use slots up from 0
    const val SLOT_BASE = 500

    val DIR: String
        get() = "$LAUNCHER_DIR/states"

    /** `<Core.name>/<content name>.state<slot>`: only the core that made a state can load it (doc §7.1). */
    fun slotFile(coreName: String, romPath: String, slot: Int): File =
        stateFile(coreName, romPath, "${SLOT_BASE + slot}")

    /**
     * RetroArch's auto-save, the one state it loads at content start: the
     * launch intent cannot name a slot (doc §7.1).
     */
    fun resumeFile(coreName: String, romPath: String): File =
        stateFile(coreName, romPath, ".auto")

    private fun stateFile(coreName: String, romPath: String, suffix: String): File =
        File(DIR, "$coreName/${File(romPath).nameWithoutExtension}.state$suffix")

    /** Written by `savestate_thumbnail_enable`; absent for a state saved before it was set. */
    fun thumbnailFile(coreName: String, romPath: String, slot: Int): File =
        File(slotFile(coreName, romPath, slot).path + ".png")

    /** Blocks. A hardware core's thumbnail is the whole viewport, hence [maxWidth]. */
    fun loadThumbnail(file: File, maxWidth: Int): ImageBitmap? {
        if (!file.exists()) return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, bounds)
        if (bounds.outWidth <= 0) return null
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= maxWidth) sample *= 2
        val options = BitmapFactory.Options().apply { inSampleSize = sample }
        return BitmapFactory.decodeFile(file.path, options)?.asImageBitmap()
    }
}
