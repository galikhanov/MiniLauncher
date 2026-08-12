package com.example.minilauncher

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit

/*
 * Global launcher options - the values behind the Options screen (SELECT on
 * the launcher home screen, see OptionsMenu.kt).
 *
 * Each option is Compose state as well as a SharedPreferences entry: reading
 * it inside composition makes the row redraw when it changes, writing it
 * persists the choice for the next launch.
 */
class LauncherOptions(context: Context) {

    companion object {
        private const val PREFS_NAME = "launcher_options"
        private const val KEY_RETROARCH_PKG = "retroarch_pkg"

        // The RetroArch builds we can launch into, keyed by the label the
        // options row shows - the package names themselves are too long for a
        // menu row, so the row's description names the selected one instead.
        // Libretro's own suffix convention: no suffix = universal build,
        // ra32 = 32-bit, aarch64 = 64-bit (the Play Store's "RetroArch Plus"
        // listing). Same three the Daijishō launcher offers.
        // Every package here must also be in the manifest's <queries> block -
        // one missing from there looks "not installed" to us even when it is
        // (Android 11+ visibility).
        val RETROARCH_BUILDS = mapOf(
            "Universal" to "com.retroarch",
            "AArch32" to "com.retroarch.ra32",
            "AArch64" to "com.retroarch.aarch64",
        )

        // Not the first entry: the 64-bit build is the one this design was
        // verified against (doc §1) and the one the target device runs
        private const val DEFAULT_RETROARCH_PKG = "com.retroarch.aarch64"
    }

    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    /** Package the launch intent targets (doc §4). */
    var retroarchPkg: String by mutableStateOf(
        // A stored value that is no longer one of the offered ones (renamed
        // package, downgraded app) falls back to the default
        prefs.getString(KEY_RETROARCH_PKG, null)
            ?.takeIf { it in RETROARCH_BUILDS.values }
            ?: DEFAULT_RETROARCH_PKG
    )
        private set

    /** ABI label of the selected build - what the options row displays. */
    val retroarchAbi: String
        get() = RETROARCH_BUILDS.entries.first { it.value == retroarchPkg }.key

    /** Steps an option to its next/previous value, wrapping at both ends. */
    fun cycleRetroarchPkg(delta: Int) {
        retroarchPkg = RETROARCH_BUILDS.values.toList().cycledFrom(retroarchPkg, delta)
        prefs.edit { putString(KEY_RETROARCH_PKG, retroarchPkg) }
    }
}

private fun List<String>.cycledFrom(current: String, delta: Int): String {
    val next = indexOf(current) + delta
    return this[((next % size) + size) % size]
}
