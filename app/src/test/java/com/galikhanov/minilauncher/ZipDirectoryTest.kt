package com.galikhanov.minilauncher

import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.FileInputStream
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class ZipDirectoryTest {

    @get:Rule
    val folder = TemporaryFolder()

    private fun crc(bytes: ByteArray) = CRC32().apply { update(bytes) }.value

    @Test
    fun listsEveryEntryWithItsCrc() {
        val rom = ByteArray(100_000) { (it * 7).toByte() }
        val note = "Downloaded from somewhere".toByteArray()
        val zip = folder.newFile("Game (USA).zip")
        ZipOutputStream(zip.outputStream()).use { out ->
            out.setComment("a comment the end record has to be found past")
            out.putNextEntry(ZipEntry("Game (USA).gba"))
            out.write(rom)
            out.putNextEntry(ZipEntry("docs/"))
            out.putNextEntry(ZipEntry("docs/Read me.txt"))
            out.write(note)
        }

        val entries = FileInputStream(zip).use { zipEntries(it.channel) }

        assertEquals(
            listOf(
                ZipEntryInfo("Game (USA).gba", crc(rom)),
                ZipEntryInfo("docs/", 0),
                ZipEntryInfo("docs/Read me.txt", crc(note)),
            ),
            entries,
        )
    }

    @Test
    fun aFileThatIsNotAZipHasNoEntries() {
        val file = folder.newFile("Game (USA).gba").apply { writeBytes(ByteArray(4096) { 1 }) }
        assertEquals(emptyList<ZipEntryInfo>(), FileInputStream(file).use { zipEntries(it.channel) })
        val tiny = folder.newFile("tiny.zip").apply { writeBytes(byteArrayOf(1, 2, 3)) }
        assertEquals(emptyList<ZipEntryInfo>(), FileInputStream(tiny).use { zipEntries(it.channel) })
    }
}
