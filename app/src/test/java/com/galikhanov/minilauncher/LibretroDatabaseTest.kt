package com.galikhanov.minilauncher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.CRC32

class LibretroDatabaseTest {

    // A two-record database written by hand in the forms libretro's writer
    // uses: fixmap, fixstr, str8, bin8 for the hash, uint16 for the year
    private fun database(): ByteArray {
        val out = ByteArrayOutputStream()
        out.write("RARCHDB".toByteArray()); out.write(0)
        out.write(ByteArray(8)) // index offset, unused by the reader
        // record 1: every key the reader takes, and among them keys a real
        // database carries that it skips (releasemonth, users, esrb_rating,
        // franchise, description)
        out.write(0x8b)
        fixstr(out, "name"); str8(out, "Legend of Zelda, The - A Link to the Past (USA)")
        fixstr(out, "rom_name"); str8(out, "Legend of Zelda, The - A Link to the Past (USA).sfc")
        fixstr(out, "crc"); out.write(0xc4); out.write(4); out.write(byteArrayOf(0x77, 0x7a.toByte(), 0x4c.toByte(), 0x99.toByte()))
        fixstr(out, "releaseyear"); out.write(0xcd); out.write(0x07); out.write(0xc0) // 1984
        fixstr(out, "developer"); fixstr(out, "Nintendo")
        fixstr(out, "region"); fixstr(out, "USA")
        fixstr(out, "releasemonth"); out.write(4) // positive fixint
        fixstr(out, "users"); out.write(1)
        fixstr(out, "esrb_rating"); fixstr(out, "E")
        fixstr(out, "franchise"); fixstr(out, "The Legend of Zelda")
        fixstr(out, "description"); str8(out, "Link sets out to rescue Princess Zelda.")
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
        assertEquals("USA", zelda.region)
        val tetris = records[1]
        assertEquals("Tetris (World)", tetris.name)
        assertEquals("00112233", tetris.crc)
        assertNull(tetris.releaseYear)
        assertNull(tetris.region)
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
    fun thumbnailFileNameFollowsLibretroSubstitution() {
        assertEquals(
            "Mario _ Luigi - Superstar Saga (USA).png",
            thumbnailFileName("Mario & Luigi - Superstar Saga (USA)")
        )
        assertEquals("Q_bert (USA).png", thumbnailFileName("Q*bert (USA)"))
        assertEquals("Tetris (World).png", thumbnailFileName("Tetris (World)"))
    }

    private fun record(name: String, romName: String?, crc: String? = null, developer: String? = null) =
        LibretroRecord(name, romName, crc, null, null, developer, null, null)

    @Test
    fun boxArtNamesTryTheRomNameAfterTheName() {
        assertEquals(
            listOf("Old Towers (World) (v1.2)", "Old Towers (World) (v1.2) (Aftermarket) (Unl)"),
            boxArtNames(record("Old Towers (World) (v1.2)", "Old Towers (World) (v1.2) (Aftermarket) (Unl).md"))
        )
        assertEquals(listOf("Tetris (World)"), boxArtNames(record("Tetris (World)", "Tetris (World).gb")))
        assertEquals(listOf("Tetris (World)"), boxArtNames(record("Tetris (World)", null)))
    }

    @Test
    fun aMatchKeepsItsOwnDumpsRomName() {
        val rom = File.createTempFile("rom", ".nes").apply { deleteOnExit(); writeBytes(byteArrayOf(1, 2, 3)) }
        val crc = "%08x".format(CRC32().apply { update(byteArrayOf(1, 2, 3)) }.value)
        val index = DatabaseIndex(
            listOf(
                record("Nova the Squirrel", "Nova the Squirrel (2018-06-03)(NovaSquirrel)[Build 1074].nes", "00000000", "NovaSquirrel"),
                record("Nova the Squirrel", "Nova the Squirrel (2019-04-30)(NovaSquirrel)[Build 1405].nes", crc),
            )
        )
        val hit = index.find(rom, setOf("nes"))!!
        assertEquals("Nova the Squirrel (2019-04-30)(NovaSquirrel)[Build 1405].nes", hit.romName)
        // The merged details still come from whichever dump has them
        assertEquals("NovaSquirrel", hit.developer)

        val byName = File(rom.parentFile, "Nova the Squirrel (2019-04-30)(NovaSquirrel)[Build 1405].nes")
            .apply { deleteOnExit(); writeBytes(byteArrayOf(9)) }
        assertEquals(byName.name, index.find(byName, setOf("nes"))!!.romName)
    }

    @Test
    fun thumbnailReposReplaceSpaces() {
        assertEquals("Nintendo_-_Game_Boy", MetadataScraper.thumbnailRepo("Nintendo - Game Boy"))
        assertEquals("Sega_-_Mega-CD_-_Sega_CD", MetadataScraper.thumbnailRepo("Sega - Mega-CD - Sega CD"))
        assertEquals("Philips_-_Videopac", MetadataScraper.thumbnailRepo("Philips - Videopac+"))
    }

    @Test
    fun urlsEncodeSpacesAsPercent20() {
        assertEquals(
            "https://raw.githubusercontent.com/libretro/libretro-database/master/rdb/Nintendo%20-%20Game%20Boy%20Advance.rdb",
            MetadataScraper.databaseUrl("Nintendo - Game Boy Advance")
        )
        assertEquals(
            "https://raw.githubusercontent.com/libretro-thumbnails/Nintendo_-_Game_Boy_Advance/HEAD/Named_Boxarts/Mario%20_%20Luigi%20-%20Superstar%20Saga%20%28USA%29.png",
            MetadataScraper.boxArtUrl("Nintendo - Game Boy Advance", "Mario & Luigi - Superstar Saga (USA)")
        )
    }
}
