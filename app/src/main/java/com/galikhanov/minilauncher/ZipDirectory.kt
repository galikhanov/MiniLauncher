package com.galikhanov.minilauncher

import java.io.EOFException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel

/*
 * A zip's entries as its central directory lists them. Read here rather than
 * through java.util.zip.ZipFile, which opens only a path: a ROM is reached
 * through a documents provider's descriptor, and the app may not open the
 * file that descriptor points at by any path (not even its /proc/self/fd link).
 */

data class ZipEntryInfo(val name: String, val crc: Long)

/** Empty for what is not a zip; zip64 archives, which no ROM needs, are not read. */
fun zipEntries(channel: FileChannel): List<ZipEntryInfo> {
    val size = channel.size()
    // The end record is 22 bytes and the last thing in the file, after a comment of up to 64 KiB
    val tailSize = minOf(size, END_RECORD_SIZE + 0xffffL).toInt()
    if (tailSize < END_RECORD_SIZE) return emptyList()
    val tail = read(channel, size - tailSize, tailSize)
    val end = (tailSize - END_RECORD_SIZE downTo 0).firstOrNull { tail.getInt(it) == END_RECORD } ?: return emptyList()
    val count = tail.getShort(end + 10).toInt() and 0xffff
    val directorySize = tail.getInt(end + 12).toLong() and 0xffffffffL
    val directoryOffset = tail.getInt(end + 16).toLong() and 0xffffffffL
    if (directoryOffset + directorySize > size) return emptyList()
    val directory = read(channel, directoryOffset, directorySize.toInt())
    val entries = ArrayList<ZipEntryInfo>(count)
    var at = 0
    repeat(count) {
        if (at + ENTRY_HEADER_SIZE > directory.limit() || directory.getInt(at) != ENTRY_HEADER) return entries
        val nameLength = directory.getShort(at + 28).toInt() and 0xffff
        val extraLength = directory.getShort(at + 30).toInt() and 0xffff
        val commentLength = directory.getShort(at + 32).toInt() and 0xffff
        if (at + ENTRY_HEADER_SIZE + nameLength > directory.limit()) return entries
        val name = String(directory.array(), at + ENTRY_HEADER_SIZE, nameLength, Charsets.UTF_8)
        entries += ZipEntryInfo(name, directory.getInt(at + 16).toLong() and 0xffffffffL)
        at += ENTRY_HEADER_SIZE + nameLength + extraLength + commentLength
    }
    return entries
}

private fun read(channel: FileChannel, offset: Long, length: Int): ByteBuffer {
    val buffer = ByteBuffer.allocate(length).order(ByteOrder.LITTLE_ENDIAN)
    while (buffer.hasRemaining()) {
        if (channel.read(buffer, offset + buffer.position()) < 0) throw EOFException()
    }
    return buffer.also { it.flip() }
}

private const val END_RECORD = 0x06054b50
private const val END_RECORD_SIZE = 22
private const val ENTRY_HEADER = 0x02014b50
private const val ENTRY_HEADER_SIZE = 46
