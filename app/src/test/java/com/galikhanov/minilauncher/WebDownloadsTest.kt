package com.galikhanov.minilauncher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WebDownloadsTest {

    @Test
    fun browserCopySuffixIsDropped() {
        assertEquals("Alleyway (World).zip", originalName("Alleyway (World) (1).zip"))
        assertEquals("Alleyway (World).zip", originalName("Alleyway (World) (12).zip"))
    }

    @Test
    fun romTagsAreKept() {
        assertEquals("Alleyway (World).zip", originalName("Alleyway (World).zip"))
        assertEquals("Game (Rev 2).gb", originalName("Game (Rev 2).gb"))
        assertEquals("Game (Disc 1).chd", originalName("Game (Disc 1).chd"))
        assertEquals("Mario Kart.zip", originalName("Mario Kart.zip"))
    }

    @Test
    fun nameWithoutExtensionLosesOnlyTheSuffix() {
        assertEquals("README", originalName("README (2)"))
    }

    @Test
    fun fitFollowsTheConsolesExtensions() {
        val none = { _: String -> false }
        assertEquals(DownloadFit.WrongType, downloadFit("Game.zip", setOf("chd", "cue"), emptySet(), none))
        assertEquals(DownloadFit.New, downloadFit("Game.ZIP", setOf("gb", "zip"), emptySet(), none))
        assertEquals(DownloadFit.WrongType, downloadFit("setup.exe", setOf("gb", "zip"), emptySet(), none))
        assertEquals(DownloadFit.WrongType, downloadFit("noextension", setOf("gb"), emptySet(), none))
    }

    @Test
    fun fitSeesTheRomFolder() {
        val folder = setOf("Alleyway (World).zip")
        val inFolder = { name: String -> name in folder }
        assertEquals(DownloadFit.SameName, downloadFit("Alleyway (World).zip", setOf("zip"), emptySet(), inFolder))
        assertEquals(DownloadFit.Copy, downloadFit("Alleyway (World) (1).zip", setOf("zip"), emptySet(), inFolder))
        assertEquals(DownloadFit.New, downloadFit("Tetris (World).zip", setOf("zip"), emptySet(), inFolder))
    }

    @Test
    fun copyOfAnotherDownloadIsACopy() {
        val none = { _: String -> false }
        val downloaded = setOf("Tetris (World).zip", "Tetris (World) (1).zip")
        assertEquals(DownloadFit.New, downloadFit("Tetris (World).zip", setOf("zip"), downloaded, none))
        assertEquals(DownloadFit.Copy, downloadFit("Tetris (World) (1).zip", setOf("zip"), downloaded, none))
    }

    @Test
    fun bareAddressGetsHttps() {
        assertEquals("https://example.com/roms", webSourceUrl(" example.com/roms "))
        assertEquals("http://example.com", webSourceUrl("http://example.com"))
        assertNull(webSourceUrl("  "))
    }

    @Test
    fun summaryLeavesOutZeroes() {
        assertNull(movedSummary(0, 0, "Game Boy"))
        assertEquals("Moved 1 file to Game Boy", movedSummary(1, 0, "Game Boy"))
        assertEquals(
            "Moved 2 files to Game Boy · 1 file could not be moved",
            movedSummary(2, 1, "Game Boy"),
        )
    }
}
