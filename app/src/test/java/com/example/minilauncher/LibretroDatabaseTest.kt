package com.example.minilauncher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.ByteArrayOutputStream

class LibretroDatabaseTest {

    // A two-record database written by hand in the forms libretro's writer
    // uses: fixmap, fixstr, str8, bin8 for the hash, uint16 for the year
    private fun database(): ByteArray {
        val out = ByteArrayOutputStream()
        out.write("RARCHDB".toByteArray()); out.write(0)
        out.write(ByteArray(8)) // index offset, unused by the reader
        // record 1: name, rom_name, crc, releaseyear, developer
        out.write(0x85)
        fixstr(out, "name"); str8(out, "Legend of Zelda, The - A Link to the Past (USA)")
        fixstr(out, "rom_name"); str8(out, "Legend of Zelda, The - A Link to the Past (USA).sfc")
        fixstr(out, "crc"); out.write(0xc4); out.write(4); out.write(byteArrayOf(0x77, 0x7a.toByte(), 0x4c.toByte(), 0x99.toByte()))
        fixstr(out, "releaseyear"); out.write(0xcd); out.write(0x07); out.write(0xc0) // 1984
        fixstr(out, "developer"); fixstr(out, "Nintendo")
        // record 2: name and crc only
        out.write(0x82)
        fixstr(out, "name"); fixstr(out, "Tetris (World)")
        fixstr(out, "crc"); out.write(0xc4); out.write(4); out.write(byteArrayOf(0x00, 0x11, 0x22, 0x33))
        out.write(0xc0) // nil ends the records
        out.write(byteArrayOf(0x01, 0x02)) // whatever the index holds is not read
        return out.toByteArray()
    }

    private fun fixstr(out: ByteArrayOutputStream, s: String) {
        val bytes = s.toByteArray()
        out.write(0xa0 or bytes.size); out.write(bytes)
    }

    private fun str8(out: ByteArrayOutputStream, s: String) {
        val bytes = s.toByteArray()
        out.write(0xd9); out.write(bytes.size); out.write(bytes)
    }

    @Test
    fun readsEveryRecordUpToTheNil() {
        val records = LibretroDatabase.read(database())
        assertEquals(2, records.size)
        val zelda = records[0]
        assertEquals("Legend of Zelda, The - A Link to the Past (USA)", zelda.name)
        assertEquals("Legend of Zelda, The - A Link to the Past (USA).sfc", zelda.romName)
        assertEquals("777a4c99", zelda.crc)
        assertEquals(1984, zelda.releaseYear)
        assertEquals("Nintendo", zelda.developer)
        assertNull(zelda.publisher)
        val tetris = records[1]
        assertEquals("Tetris (World)", tetris.name)
        assertEquals("00112233", tetris.crc)
        assertNull(tetris.releaseYear)
    }

    @Test(expected = IllegalArgumentException::class)
    fun refusesAFileWithoutTheMagic() {
        LibretroDatabase.read("not a database at all, really".toByteArray())
    }

    @Test
    fun displayTitleDropsTheTrailingTags() {
        assertEquals(
            "Legend of Zelda, The - A Link to the Past",
            displayTitle("Legend of Zelda, The - A Link to the Past (USA)")
        )
        assertEquals("Tetris", displayTitle("Tetris (World) (Rev 1) [b]"))
        assertEquals("Advance Wars", displayTitle("Advance Wars (USA) (Virtual Console)"))
        // Only the trailing groups go; a bracket inside the title stays
        assertEquals("Q*bert (Game) Deluxe", displayTitle("Q*bert (Game) Deluxe (USA)"))
        assertEquals("(USA)", displayTitle("(USA)"))
    }

    @Test
    fun displayTitleKeepsTheDiscTag() {
        assertEquals("Metal Gear Solid (Disc 1)", displayTitle("Metal Gear Solid (USA) (Disc 1) (Rev 1)"))
        assertEquals("Final Fantasy VII (Disc 3)", displayTitle("Final Fantasy VII (USA) (Disc 3)"))
        assertEquals("Resident Evil", displayTitle("Resident Evil (USA)"))
    }

    @Test
    fun discSetNameDropsTheDiscTagAlone() {
        assertEquals("Metal Gear Solid (USA) (Rev 1)", discSetName("Metal Gear Solid (USA) (Disc 1) (Rev 1)"))
        assertEquals("Metal Gear Solid", displayTitle(discSetName("Metal Gear Solid (USA) (Disc 1) (Rev 1)")))
        assertEquals("Resident Evil (USA)", discSetName("Resident Evil (USA)"))
    }

    @Test
    fun regionIsTheTagMadeOfRegionNames() {
        assertEquals("USA", region("Legend of Zelda, The - A Link to the Past (USA)"))
        assertEquals("USA, Europe", region("Tetris (USA, Europe) (Rev 1)"))
        assertEquals("World", region("Tetris (World)"))
        assertEquals("Japan", region("Final Fantasy VII (Japan) (Disc 1) (En,Ja)"))
        // A language list, a revision or a TOSEC year is not a region
        assertNull(region("Game (En,Fr,De)"))
        assertNull(region("Game (1988)(Publisher)"))
        assertNull(region("Game"))
        // Only the trailing groups count, so a bracket inside the title is not one
        assertNull(region("Escape from (USA) Land"))
    }

    @Test
    fun thumbnailFileNameFollowsLibretroSubstitution() {
        assertEquals(
            "Mario _ Luigi - Superstar Saga (USA).png",
            thumbnailFileName("Mario & Luigi - Superstar Saga (USA)")
        )
        assertEquals("Q_bert (USA).png", thumbnailFileName("Q*bert (USA)"))
        assertEquals("Tetris (World).png", thumbnailFileName("Tetris (World)"))
    }

    @Test
    fun urlsEncodeSpacesAsPercent20() {
        assertEquals(
            "https://raw.githubusercontent.com/libretro/libretro-database/master/rdb/Nintendo%20-%20Game%20Boy%20Advance.rdb",
            MetadataScraper.databaseUrl("Nintendo - Game Boy Advance")
        )
        assertEquals(
            "https://thumbnails.libretro.com/Nintendo%20-%20Game%20Boy%20Advance/Named_Boxarts/Mario%20_%20Luigi%20-%20Superstar%20Saga%20%28USA%29.png",
            MetadataScraper.boxArtUrl("Nintendo - Game Boy Advance", "Mario & Luigi - Superstar Saga (USA)")
        )
    }
}
