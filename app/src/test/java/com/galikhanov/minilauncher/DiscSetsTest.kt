package com.galikhanov.minilauncher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class DiscSetsTest {

    @get:Rule
    val folder = TemporaryFolder()

    private fun file(name: String, content: String): File =
        folder.newFile(name).also { it.writeText(content) }

    @Test
    fun playlistMembersAreItsEntriesByBareName() {
        val m3u = file(
            "Metal Gear Solid (USA).m3u",
            "\uFEFF#EXTM3U\r\n" +
                "Metal Gear Solid (USA)/Metal Gear Solid (USA) (Disc 1) (Rev 1).chd\r\n" +
                "\r\n" +
                "sub\\Metal Gear Solid (USA) (Disc 2) (Rev 1).chd|Disc 2\r\n"
        )
        assertEquals(
            listOf("Metal Gear Solid (USA) (Disc 1) (Rev 1).chd", "Metal Gear Solid (USA) (Disc 2) (Rev 1).chd"),
            discSetMembers(m3u)
        )
    }

    @Test
    fun cueMembersAreItsFileLines() {
        val cue = file(
            "Game (USA).cue",
            """
            FILE "Game (USA) (Track 1).bin" BINARY
              TRACK 01 MODE2/2352
                INDEX 01 00:00:00
            FILE "Game (USA) (Track 2).bin" BINARY
              TRACK 02 AUDIO
                INDEX 00 00:00:00
            FILE track3.bin BINARY
            """.trimIndent()
        )
        assertEquals(
            listOf("Game (USA) (Track 1).bin", "Game (USA) (Track 2).bin", "track3.bin"),
            discSetMembers(cue)
        )
    }

    @Test
    fun gameFilesWalksASetIntoItsMembersMembers() {
        file("Game (USA).m3u", "Game (USA) (Disc 1).cue\nGame (USA) (Disc 2).cue\n")
        file("Game (USA) (Disc 1).cue", "FILE \"Game (USA) (Disc 1).bin\" BINARY\n")
        // Disc 2's cue is missing: listed as the playlist counts on it, with nothing under it
        assertEquals(
            listOf("Game (USA).m3u", "Game (USA) (Disc 1).cue", "Game (USA) (Disc 1).bin", "Game (USA) (Disc 2).cue"),
            gameFiles(File(folder.root, "Game (USA).m3u"))
        )
        assertEquals(listOf("Game (USA).gba"), gameFiles(File(folder.root, "Game (USA).gba")))
    }

    @Test
    fun onlyPlaylistsAndCueSheetsAreSets() {
        assertTrue(isDiscSet(File("a.M3U")))
        assertTrue(isDiscSet(File("a.cue")))
        assertFalse(isDiscSet(File("a.chd")))
        assertEquals(emptyList<String>(), discSetMembers(File(folder.root, "missing.m3u")))
    }
}
