package com.galikhanov.minilauncher

import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import java.io.File
import java.io.IOException

/*
 * A console's web source opens in the browser rather than in a WebView: a
 * WebView only hands over a link to fetch again, and a second request fails
 * on sites that reach the file through a captcha, a form or a one-time link.
 * The browser downloads into its own Download folder, which no app can change,
 * so the files are found afterwards in MediaStore.Downloads, listed for the
 * user to pick from, and moved into the ROM folder. What Chrome does there was checked on the Retroid: see
 * AGENTS.md, "Web source".
 */

/** Adds https:// to a bare address; null for a blank one, which clears the web source. */
fun webSourceUrl(input: String): String? {
    val url = input.trim()
    if (url.isEmpty()) return null
    return if ("://" in url) url else "https://$url"
}

// The Custom Tabs protocol's own extra: with it the browser opens the page as a
// tab over the launcher, which closing returns from; a browser without Custom
// Tabs ignores it and opens the page as usual. Taken by hand rather than from
// androidx.browser, which adds nothing else used here.
private const val EXTRA_CUSTOM_TABS_SESSION = "android.support.customtabs.extra.SESSION"

fun webSourceIntent(url: String): Intent =
    Intent(Intent.ACTION_VIEW, Uri.parse(url))
        .putExtras(Bundle().apply { putBinder(EXTRA_CUSTOM_TABS_SESSION, null) })

/** One opening of a console's web source, in MediaStore's DATE_ADDED seconds. */
class WebVisit(val consoleId: String, val openedAt: Long) {
    var closedAt: Long? = null

    /** MediaStore ids of the downloads already put to the user, never listed again. */
    val reviewed = mutableSetOf<Long>()
}

fun nowSeconds(): Long = System.currentTimeMillis() / 1000

/** How a finished download stands against a console's ROM folder. */
enum class DownloadFit { New, Copy, SameName, WrongType }

/**
 * Only [New] starts ticked. [Copy] is a browser's " (N)" copy of a name the
 * folder has, or of one in [downloaded], the same visit's other downloads;
 * [SameName], moved, replaces the folder's file. A file without
 * one of the console's extensions is [WrongType]: moved, it would sit in the
 * folder unlisted. An archive counts only where the console lists it.
 */
fun downloadFit(
    fileName: String,
    extensions: Set<String>,
    downloaded: Set<String>,
    inRomFolder: (String) -> Boolean,
): DownloadFit {
    val original = originalName(fileName)
    return when {
        fileName.substringAfterLast('.', "").lowercase() !in extensions -> DownloadFit.WrongType
        inRomFolder(fileName) -> DownloadFit.SameName
        original != fileName && (original in downloaded || inRomFolder(original)) -> DownloadFit.Copy
        else -> DownloadFit.New
    }
}

// A browser saves a second download of a name already in Download as
// "name (1).ext"; the bare number in brackets is never part of a ROM's name,
// whose tags carry words: (World), (Rev 2), (Disc 1)
private val DUPLICATE_SUFFIX = Regex(""" \(\d+\)$""")

/** The name a download is a copy of: [fileName] less a browser's " (N)". */
fun originalName(fileName: String): String {
    val dot = fileName.lastIndexOf('.')
    val (base, extension) = if (dot > 0) fileName.substring(0, dot) to fileName.substring(dot) else fileName to ""
    return base.replace(DUPLICATE_SUFFIX, "") + extension
}

/** A download still in Download. [fit] is null while the browser is still writing it. */
class WebDownload(val id: Long, val name: String, val file: File, val fit: DownloadFit?)

/**
 * The downloads made while [visit] was open that are still in Download and
 * not yet [WebVisit.reviewed], by name. Blocks: a MediaStore query and a stat
 * per file.
 */
fun webDownloads(context: Context, visit: WebVisit, console: Console): List<WebDownload> {
    val closedAt = visit.closedAt ?: return emptyList()
    val romsDir = File(console.romsDir)
    if (!romsDir.isDirectory) return emptyList()
    // A file already moved keeps its row, under its new path
    val inDownload = downloads(context.contentResolver, visit.openedAt, closedAt)
        .filter { it.relativePath.startsWith("${Environment.DIRECTORY_DOWNLOADS}/") }
    val names = inDownload.mapTo(HashSet()) { it.name }
    return inDownload
        .filter { it.id !in visit.reviewed }
        .map { download ->
            val fit = if (download.pending) null
            else downloadFit(download.name, console.type.extensions, names) { File(romsDir, it).exists() }
            WebDownload(download.id, download.name, download.file, fit)
        }
        .sortedBy { it.name.lowercase() }
}

/** Moves [files] into [console]'s ROM folder; the number moved. Blocks: a move onto another volume is a copy. */
fun moveDownloads(files: List<File>, console: Console): Int =
    files.count { move(it, File(console.romsDir, it.name)) }

fun movedSummary(moved: Int, failed: Int, consoleName: String): String? = listOfNotNull(
    moved.takeIf { it > 0 }?.let { "Moved ${fileCount(it)} to $consoleName" },
    failed.takeIf { it > 0 }?.let { "${fileCount(it)} could not be moved" },
).joinToString(" · ").ifEmpty { null }

fun fileCount(count: Int) = if (count == 1) "1 file" else "$count files"

private class Download(val id: Long, val name: String, val file: File, val relativePath: String, val pending: Boolean)

private fun downloads(resolver: ContentResolver, from: Long, to: Long): List<Download> {
    val args = Bundle().apply {
        putString(
            ContentResolver.QUERY_ARG_SQL_SELECTION,
            "${MediaStore.MediaColumns.DATE_ADDED} BETWEEN ? AND ?",
        )
        putStringArray(ContentResolver.QUERY_ARG_SQL_SELECTION_ARGS, arrayOf(from.toString(), to.toString()))
        // Another app's download still running is seen with All Files Access
        putInt(MediaStore.QUERY_ARG_MATCH_PENDING, MediaStore.MATCH_INCLUDE)
    }
    val columns = arrayOf(
        MediaStore.MediaColumns._ID,
        MediaStore.MediaColumns.DISPLAY_NAME,
        MediaStore.MediaColumns.DATA,
        MediaStore.MediaColumns.RELATIVE_PATH,
        MediaStore.MediaColumns.IS_PENDING,
    )
    val uri = MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL)
    return resolver.query(uri, columns, args, null)?.use { cursor ->
        buildList {
            while (cursor.moveToNext()) {
                val path = cursor.getString(2) ?: continue
                val file = File(path)
                // A running download's file has a temporary name; the row has the final one
                val name = cursor.getString(1) ?: file.name
                add(Download(cursor.getLong(0), name, file, cursor.getString(3).orEmpty(), cursor.getInt(4) != 0))
            }
        }
    }.orEmpty()
}

// A rename within a volume, else a copy under a hidden name, which the game
// list skips until it is renamed into place
private fun move(from: File, to: File): Boolean {
    if (from.renameTo(to)) return true
    val partial = File(to.parentFile, ".${to.name}.part")
    return try {
        from.inputStream().use { input -> partial.outputStream().use { input.copyTo(it) } }
        if (!partial.renameTo(to)) throw IOException("rename failed")
        from.delete()
        true
    } catch (e: IOException) {
        partial.delete()
        false
    }
}
