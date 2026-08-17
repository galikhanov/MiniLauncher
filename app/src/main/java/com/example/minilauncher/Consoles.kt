package com.example.minilauncher

import android.content.Context
import androidx.compose.runtime.mutableStateListOf
import androidx.core.content.edit
import org.json.JSONArray
import org.json.JSONObject

/*
 * The consoles the user has added - the launcher home screen's list, and the
 * values behind the console form (OptionsMenu.kt renders both).
 *
 * A console is a ConsoleType from the generated catalogue (ConsoleTypes.kt)
 * plus the choices that catalogue cannot make: which RetroArch build to launch
 * into, which of the type's cores to run, how that core's picture is fitted to
 * the screen, and where its games are kept. The list is Compose state as well
 * as a SharedPreferences entry:
 * reading it inside composition makes the home screen redraw when a console is
 * added or removed, writing it persists the list for the next launch.
 */

/**
 * How a game's picture is fitted to the screen, carrying the RetroArch video
 * keys the mode means (doc §8).
 *
 * Every mode names every key, even where the value is the inactive one: a key
 * left out is not a key left alone, it is one handed to the RetroArch build's
 * own default - and those differ by platform and move between versions.
 *
 * Not `video_crop_overscan`: that trims the overscan region out of the core's
 * own output - a picture-quality choice per system, not a way to scale past the
 * screen edge. [Overscan] here is RetroArch's integer *overscale*.
 */
enum class Scaling(val label: String, val help: String, val config: Map<String, String>) {
    Fit(
        "Fit",
        "Fit grows it as large as it goes, keeping its shape.",
        videoKeys(forceAspect = true, integer = false),
    ),
    Fill(
        "Fill",
        "Fill stretches it to the whole screen, shape and all.",
        videoKeys(forceAspect = false, integer = false),
    ),
    Integer(
        "Integer",
        "Integer scales by whole pixels, stopping short of the edges.",
        videoKeys(forceAspect = true, integer = true),
    ),
    Overscan(
        "Overscan",
        "Overscan scales by whole pixels too, one step past them.",
        videoKeys(forceAspect = true, integer = true, overscale = true),
    ),
}

// ASPECT_RATIO_CORE, the source shape the core reports (enum aspect_ratio in
// gfx/video_defines.h). Written on every launch, so "keeping its shape" means
// the core's own and not whichever ratio the config file was left holding.
private const val ASPECT_RATIO_CORE = 22

// video_scale_integer_scaling: rounds the integer factor down, so the picture
// falls short of one screen edge, or up, so it overflows and crops.
private const val SCALE_INTEGER_UNDERSCALE = 0
private const val SCALE_INTEGER_OVERSCALE = 1

// Top-level rather than in a companion: enum entries are constructed before the
// companion object exists.
private fun videoKeys(forceAspect: Boolean, integer: Boolean, overscale: Boolean = false) =
    mapOf(
        // The switch that makes Fill fill: with it off the viewport is the whole
        // window and the picture stretches to it. It also has to be on for
        // integer scaling to scale both axes together.
        "video_force_aspect" to forceAspect.toString(),
        "aspect_ratio_index" to ASPECT_RATIO_CORE.toString(),
        "video_scale_integer" to integer.toString(),
        "video_scale_integer_scaling" to
            (if (overscale) SCALE_INTEGER_OVERSCALE else SCALE_INTEGER_UNDERSCALE).toString(),
    )

/**
 * The filter a game's picture is drawn through, as one of the presets RetroArch
 * itself ships (doc §8.1).
 *
 * [preset] is a path inside RetroArch's bundled GLSL tree. It is not written
 * into the config - `video_shader` is ignored at load (doc §8.1) - it names the
 * preset `ShaderPresets` rewrites into the folder RetroArch's automatic lookup
 * searches. What the config carries is the pair of switches around that, by the
 * same name-every-key rule as [Scaling]: `video_shader_enable` is *on* in
 * RetroArch's own default config, so a [None] that left it out would not be off.
 */
enum class Shader(val label: String, val help: String, val preset: String?) {
    None("None", "None draws the core's own picture, unfiltered.", null),
    Sharp(
        "Sharp",
        "Sharp keeps pixels square at sizes that do not divide evenly.",
        "interpolation/sharp-bilinear.glslp",
    ),
    Scanlines(
        "Scanlines",
        "Scanlines darkens every other line and leaves the rest alone.",
        "scanlines/scanline.glslp",
    ),
    Crt("CRT", "CRT is a tube's scanlines and glow, drawn cheaply.", "crt/zfast-crt.glslp"),
    CrtRich(
        "CRT Rich",
        "CRT Rich is that same tube drawn carefully, and costs more to draw.",
        "crt/crt-easymode.glslp",
    ),
    LcdGrid(
        "LCD Grid",
        "LCD Grid is the gaps between a handheld screen's pixels.",
        "handheld/zfast-lcd.glslp",
    ),
    DotMatrix(
        "Dot Matrix",
        "Dot Matrix sets every pixel apart as its own dot.",
        "handheld/dot.glslp",
    ),
    ;

    fun config(): Map<String, String> = mapOf(
        "video_shader_enable" to (preset != null).toString(),
        // On, because the automatic lookup is the pass that finds the preset
        // ShaderPresets leaves beside the config - there is no other way in.
        // Off for None, so no stray preset can load.
        "auto_shaders_enable" to (preset != null).toString(),
    )
}

/**
 * One configured console. [typeId] is the catalogue key and doubles as the
 * identity of the entry - a console can be added once, and adding it again
 * edits it.
 */
data class Console(
    val typeId: String,
    val retroarchPkg: String,
    val core: String,
    val scaling: Scaling,
    val shader: Shader,
    /**
     * Folder scanned for this console's games, empty until one is picked -
     * there is no folder that is right by default, so a new console has none.
     */
    val romsDir: String,
) {
    /** Null once a regenerated catalogue no longer carries the stored type. */
    val type: ConsoleType?
        get() = consoleType(typeId)
}

class ConsoleStore(context: Context) {

    companion object {
        private const val KEY_CONSOLES = "consoles"

        private const val FIELD_TYPE = "type"
        private const val FIELD_PKG = "pkg"
        private const val FIELD_CORE = "core"
        private const val FIELD_SCALING = "scaling"
        private const val FIELD_SHADER = "shader"
        private const val FIELD_ROMS_DIR = "roms"

        // The RetroArch builds we can launch into, keyed by the label the
        // console form shows - the package names themselves are too long for a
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
        const val DEFAULT_RETROARCH_PKG = "com.retroarch.aarch64"

        // The one mode that shows the whole picture in its own shape on any
        // screen; the other three each give something up to gain something
        val DEFAULT_SCALING = Scaling.Fit

        // The console form is where a look is picked; a console that has just
        // been added gets the core's picture as the core draws it
        val DEFAULT_SHADER = Shader.None

        /** ABI label of a build - what the form's RetroArch row displays. */
        fun retroarchAbi(pkg: String): String =
            RETROARCH_BUILDS.entries.first { it.value == pkg }.key
    }

    private val prefs = context.getSharedPreferences(LAUNCHER_PREFS, Context.MODE_PRIVATE)

    /** Added consoles, in the order they show on the home screen. */
    val consoles = mutableStateListOf<Console>().apply { addAll(load()) }

    fun find(typeId: String): Console? = consoles.find { it.typeId == typeId }

    /** Adds a console, or replaces the one already registered for its type. */
    fun save(console: Console) {
        val existing = consoles.indexOfFirst { it.typeId == console.typeId }
        if (existing >= 0) consoles[existing] = console else consoles.add(console)
        persist()
    }

    fun remove(typeId: String) {
        consoles.removeAll { it.typeId == typeId }
        persist()
    }

    private fun load(): List<Console> {
        val stored = prefs.getString(KEY_CONSOLES, null) ?: return emptyList()
        val array = try {
            JSONArray(stored)
        } catch (e: org.json.JSONException) {
            return emptyList()
        }
        return (0 until array.length()).mapNotNull { i ->
            val entry = array.optJSONObject(i) ?: return@mapNotNull null
            val typeId = entry.optString(FIELD_TYPE)
            val type = consoleType(typeId) ?: return@mapNotNull null
            Console(
                typeId = typeId,
                // A build or core that is no longer offered (renamed package,
                // regenerated catalogue) falls back rather than dropping the
                // console: the user keeps the entry and can re-pick in the form
                retroarchPkg = entry.optString(FIELD_PKG)
                    .takeIf { it in RETROARCH_BUILDS.values } ?: DEFAULT_RETROARCH_PKG,
                core = entry.optString(FIELD_CORE)
                    .takeIf { type.core(it) != null } ?: type.cores.first().file,
                scaling = Scaling.entries.find { it.name == entry.optString(FIELD_SCALING) }
                    ?: DEFAULT_SCALING,
                shader = Shader.entries.find { it.name == entry.optString(FIELD_SHADER) }
                    ?: DEFAULT_SHADER,
                // Empty on an entry written before the field existed, which is
                // the same state as a console whose folder is yet to be picked
                romsDir = entry.optString(FIELD_ROMS_DIR),
            )
        }
    }

    private fun persist() {
        val array = JSONArray()
        for (console in consoles) {
            array.put(
                JSONObject()
                    .put(FIELD_TYPE, console.typeId)
                    .put(FIELD_PKG, console.retroarchPkg)
                    .put(FIELD_CORE, console.core)
                    .put(FIELD_SCALING, console.scaling.name)
                    .put(FIELD_SHADER, console.shader.name)
                    .put(FIELD_ROMS_DIR, console.romsDir)
            )
        }
        prefs.edit { putString(KEY_CONSOLES, array.toString()) }
    }
}

/** Steps a value to its next/previous position in [this], wrapping at both ends. */
fun <T> List<T>.cycledFrom(current: T, delta: Int): T {
    val next = indexOf(current) + delta
    return this[((next % size) + size) % size]
}
