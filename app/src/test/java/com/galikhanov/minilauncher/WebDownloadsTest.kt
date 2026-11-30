package com.galikhanov.minilauncher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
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
    fun zipCountsForEveryConsole() {
        assertTrue(isRomDownload("Game.ZIP", setOf("chd", "iso")))
        assertTrue(isRomDownload("Game.gb", setOf("gb", "zip")))
        assertFalse(isRomDownload("setup.exe", setOf("gb", "zip")))
        assertFalse(isRomDownload("noextension", setOf("gb")))
    }

    @Test
    fun bareAddressGetsHttps() {
        assertEquals("https://example.com/roms", webSourceUrl(" example.com/roms "))
        assertEquals("http://example.com", webSourceUrl("http://example.com"))
        assertNull(webSourceUrl("  "))
    }

    @Test
    fun summaryLeavesOutZeroes() {
        assertNull(WebSweep().summary("Game Boy"))
        assertEquals(
            "Moved 2 files to Game Boy · 1 file still downloading, moved next time",
            WebSweep(moved = 2, downloading = 1).summary("Game Boy"),
        )
    }
}
