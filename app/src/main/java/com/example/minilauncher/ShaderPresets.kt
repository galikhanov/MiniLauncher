package com.example.minilauncher

import android.util.Log
import java.io.File

/*
 * The shader preset the launcher leaves for RetroArch to find (doc §8.1).
 *
 * `video_shader` in the config is ignored at load, so a shader cannot simply be
 * named. What does work is RetroArch's *automatic* preset lookup: with
 * `auto_shaders_enable` on it reads a core-wide preset from
 * `<core>/<core>.glslp` **beside the config file it was launched with** - which
 * is a folder we own, since that config is ours. So the setting is still applied
 * before launch, by writing one file. Not `video_shader_dir`: that is the shader
 * *browser's* folder, and a preset left there is not found (verified). The
 * giveaway is that RetroArch creates those core-named folders next to our config
 * by itself.
 *
 * The file is a one-line `#reference` to a preset in RetroArch's own tree, so
 * nothing here parses GLSL, copies a shader out, or ships one. Two things about
 * that line are load-bearing:
 *
 * - It must point at a **preset**, not at the `.glsl` the preset names. A
 *   reference to the shader source loads nothing (verified).
 * - `#reference` is resolved on this path but *not* by `SET_SHADER` (verified),
 *   so the same file cannot be reused to change a shader mid-game.
 *
 * `<core>` is RetroArch's own name for the core, "mGBA" where the file is
 * `mgba` - which is why the catalogue carries both (ConsoleTypes.Core).
 */
object ShaderPresets {

    private const val TAG = "ShaderPresets"

    /** Where RetroArch keeps the GLSL presets it extracts from its own APK. */
    private const val SHADER_TREE = "shaders/shaders_glsl"

    /**
     * Writes the core-wide preset for [preset] - a path inside the bundled GLSL
     * tree, e.g. `crt/crt-aperture.glslp` - into [configDir], the folder
     * holding the generated config, and returns the file. Null when there is
     * nothing to write: [preset] null for Shader.None, or RetroArch not
     * installed.
     *
     * Any preset already there for this core is removed either way, so a console
     * set back to None stops being filtered instead of leaving one to be found.
     * Only this core's file is touched - another core's preset is that core's
     * business, and the launch that runs it rewrites it. The config itself lives
     * in this same folder, which is the other reason not to clear it wholesale.
     */
    fun write(configDir: String, dataDir: String?, core: Core?, preset: String?): File? {
        if (core == null) return null
        val file = File(configDir, "${core.name}/${core.name}.glslp")
        return try {
            file.delete()
            if (preset == null || dataDir == null) return null
            file.parentFile?.mkdirs()
            file.writeText("#reference \"$dataDir/$SHADER_TREE/$preset\"\n")
            file
        } catch (e: Exception) {
            // A shader is a preference, not a launch requirement: the game still
            // starts, just unfiltered
            Log.e(TAG, "could not write preset for ${core.file}", e)
            null
        }
    }
}
