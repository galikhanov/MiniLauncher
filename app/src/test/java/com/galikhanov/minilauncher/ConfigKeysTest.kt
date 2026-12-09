package com.galikhanov.minilauncher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * The rule the launcher's config strategy rests on (doc §8): RetroArch takes
 * the *first* occurrence of a duplicate key, so our block at the end of the
 * file only wins while it is the only occurrence - everything else in the
 * file, which is RetroArch's own save, has to survive untouched.
 */
class ConfigKeysTest {

    @get:Rule
    val folder = TemporaryFolder()

    private val marker = "# MiniLauncher"

    // What a launch does to the config, on a plain file
    private fun writeConfigKeys(file: File, keys: Map<String, String>, marker: String) =
        file.writeText(RetroArchLaunch.withConfigKeys(file.takeIf { it.exists() }?.readLines(), keys, marker))

    private fun occurrences(lines: List<String>, key: String) =
        lines.count { it.substringBefore('=').trim() == key }

    @Test
    fun ourKeyAppearsOnceEvenWhenRetroArchAlreadySavedIt() {
        val file = folder.newFile("retroarch.cfg")
        file.writeText(
            """
            audio_enable = "true"
            network_cmd_enable = "false"
            network_cmd_port = "55355"
            video_driver = "gl"
            """.trimIndent() + "\n"
        )

        writeConfigKeys(
            file,
            mapOf("network_cmd_enable" to "true", "network_cmd_port" to "53715"),
            marker,
        )

        val lines = file.readLines()
        assertEquals(1, occurrences(lines, "network_cmd_enable"))
        assertEquals(1, occurrences(lines, "network_cmd_port"))
        assertEquals("""network_cmd_enable = "true"""", lines.first { it.startsWith("network_cmd_enable") })
        assertEquals("""network_cmd_port = "53715"""", lines.first { it.startsWith("network_cmd_port") })
    }

    @Test
    fun everythingRetroArchSavedIsKept() {
        val file = folder.newFile("retroarch.cfg")
        file.writeText("audio_enable = \"true\"\r\nvideo_driver = \"gl\"\r\nnetwork_cmd_enable = \"false\"\r\n")

        writeConfigKeys(file, mapOf("network_cmd_enable" to "true"), marker)

        val lines = file.readLines()
        assertTrue("""audio_enable = "true"""" in lines.map { it.trim() })
        assertTrue("""video_driver = "gl"""" in lines.map { it.trim() })
    }

    // A key of ours that another key starts with must not take that other key
    // with it: the match is the whole name before the '=', not a prefix
    @Test
    fun aKeyThatOnlyStartsWithOursIsLeftAlone() {
        val file = folder.newFile("retroarch.cfg")
        file.writeText("savestate_auto_save = \"false\"\nsavestate_auto_save_interval = \"30\"\n")

        writeConfigKeys(file, mapOf("savestate_auto_save" to "true"), marker)

        val lines = file.readLines()
        assertTrue("""savestate_auto_save_interval = "30"""" in lines)
        assertEquals(1, occurrences(lines, "savestate_auto_save"))
        assertEquals("""savestate_auto_save = "true"""", lines.first { it.startsWith("savestate_auto_save ") })
    }

    // Rewriting the same file twice is what every launch does; the second
    // pass must not leave the first pass's block behind
    @Test
    fun rewritingDoesNotAccumulateBlocks() {
        val file = folder.newFile("retroarch.cfg")
        val keys = mapOf("savestate_auto_load" to "false")

        writeConfigKeys(file, keys, marker)
        writeConfigKeys(file, mapOf("savestate_auto_load" to "true"), marker)

        val lines = file.readLines()
        assertEquals(1, occurrences(lines, "savestate_auto_load"))
        assertEquals(1, lines.count { it == marker })
        assertEquals("""savestate_auto_load = "true"""", lines.last())
    }

    @Test
    fun aMissingFileIsCreatedWithOurBlockAlone() {
        val file = File(folder.root, "retroarch.cfg")

        writeConfigKeys(file, mapOf("confirm_quit" to "false"), marker)

        assertEquals(listOf(marker, """confirm_quit = "false""""), file.readLines())
    }
}
