package com.example.minilauncher

import java.io.File

/*
 * The overlay's save-state slots: where the launcher has RetroArch keep its
 * states and which file a slot is. RetroArch reports nothing about a slot
 * back (doc §7.1), so the overlay tells an empty slot from a taken one by
 * looking for the file itself - which is why the config pins the folder
 * (MainActivity.RETROARCH_DIRS) and its flat layout (requiredConfig).
 */
object SaveStates {
    const val SLOT_COUNT = 8

    // RetroArch's own menu and hotkeys walk slots up from 0; ours start far
    // above, so a state made there is never mistaken for one of these
    const val SLOT_BASE = 500

    val DIR: String
        get() = "${MainActivity.LAUNCHER_DIR}/states"

    /** RetroArch names a state after the content: `<name>.state<slot>` (doc §7.1). */
    fun slotFile(romPath: String, slot: Int): File =
        File(DIR, "${File(romPath).nameWithoutExtension}.state${SLOT_BASE + slot}")
}
