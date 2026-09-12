package com.example.minilauncher

import android.graphics.BitmapFactory
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import java.io.File

/*
 * The overlay's save-state slots and the resume state: where the launcher
 * has RetroArch keep its states, which file a slot is, and the picture of
 * the game RetroArch saves beside it. RetroArch reports nothing about a slot
 * back (doc §7.1), so the overlay tells an empty slot from a taken one by
 * looking for the file itself - which is why the config pins the folder
 * (MainActivity.RETROARCH_DIRS) and its layout (requiredConfig).
 */
object SaveStates {
    const val SLOT_COUNT = 8

    // RetroArch's own menu and hotkeys walk slots up from 0; ours start far
    // above, so a state made there is never mistaken for one of these
    const val SLOT_BASE = 500

    val DIR: String
        get() = "${MainActivity.LAUNCHER_DIR}/states"

    /**
     * `<core name>/<content name>.state<slot>` (doc §7.1): RetroArch files states
     * under the core that made them, and only that core can load them. The
     * core name is [Core.name], not [Core.file].
     */
    fun slotFile(coreName: String, romPath: String, slot: Int): File =
        stateFile(coreName, romPath, "${SLOT_BASE + slot}")

    /**
     * The resume state, `<content name>.state.auto`: RetroArch's own auto-save,
     * written on every exit with `savestate_auto_save` set and loaded at content
     * start with `savestate_auto_load` - the one name it loads at start, and the
     * one way in, since the launch intent cannot name a slot (doc §7.1). Present
     * means the game can be resumed, from wherever its last session ended.
     */
    fun resumeFile(coreName: String, romPath: String): File =
        stateFile(coreName, romPath, ".auto")

    private fun stateFile(coreName: String, romPath: String, suffix: String): File =
        File(DIR, "$coreName/${File(romPath).nameWithoutExtension}.state$suffix")

    /**
     * The frame RetroArch was showing when the slot was saved, `<state file>.png` -
     * written by `savestate_thumbnail_enable` (doc §7.1). Absent for a state saved
     * before the key was set, or one RetroArch failed to picture.
     */
    fun thumbnailFile(coreName: String, romPath: String, slot: Int): File =
        File(slotFile(coreName, romPath, slot).path + ".png")

    /**
     * Decodes a thumbnail no wider than [maxWidth] pixels, or null when there is
     * none. Blocking - call it off the main thread. The frame is the core's own
     * output for a software core (240x160 for a GBA), but a hardware core's is
     * the whole viewport, hence the bound.
     */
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
