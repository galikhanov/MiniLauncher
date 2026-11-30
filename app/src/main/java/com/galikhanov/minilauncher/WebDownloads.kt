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
 * so the files are found afterwards in MediaStore.Downloads and moved into
 * the ROM folder. What Chrome does there was checked on the Retroid: see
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
}

fun nowSeconds(): Long = System.currentTimeMillis() / 1000

/** What a sweep did, for the toast; every count may be zero. */
data class WebSweep(
    val moved: Int = 0,
    val alreadyThere: Int = 0,
    val notRoms: Int = 0,
    val downloading: Int = 0,
    val failed: Int = 0,
) {
    operator fun plus(other: WebSweep) = WebSweep(
        moved + other.moved,
        alreadyThere + other.alreadyThere,
        notRoms + other.notRoms,
        downloading + other.downloading,
        failed + other.failed,
    )

    fun summary(consoleName: String): String? = listOfNotNull(
        moved.takeIf { it > 0 }?.let { "Moved ${files(it)} to $consoleName" },
        alreadyThere.takeIf { it > 0 }?.let { "${files(it)} already there, left in Download" },
        notRoms.takeIf { it > 0 }?.let { "${files(it)} not for $consoleName, left in Download" },
        downloading.takeIf { it > 0 }?.let { "${files(it)} still downloading, moved next time" },
        failed.takeIf { it > 0 }?.let { "${files(it)} could not be moved" },
    ).joinToString(" · ").ifEmpty { null }

    private fun files(count: Int) = if (count == 1) "1 file" else "$count files"
}

/** The console's own extensions, and .zip for every console. */
fun isRomDownload(fileName: String, extensions: Set<String>): Boolean {
    val extension = fileName.substringAfterLast('.', "").lowercase()
    return extension == "zip" || extension in extensions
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

/**
 * Moves the downloads made while [visit] was open into [console]'s ROM folder.
 * Blocks: a move onto another volume is a copy. Downloads still running are
 * counted and left for a later sweep of the same visit.
 */
fun sweepDownloads(context: Context, visit: WebVisit, console: Console): WebSweep {
    val closedAt = visit.closedAt ?: return WebSweep()
    val romsDir = File(console.romsDir)
    if (!romsDir.isDirectory) return WebSweep()
    var sweep = WebSweep()
    for (download in downloads(context.contentResolver, visit.openedAt, closedAt)) {
        sweep += when {
            download.pending -> WebSweep(downloading = 1)
            // A file already moved keeps its row, under its new path
            !download.relativePath.startsWith("${Environment.DIRECTORY_DOWNLOADS}/") -> WebSweep()
            !isRomDownload(download.file.name, console.type.extensions) -> WebSweep(notRoms = 1)
            File(romsDir, download.file.name).exists() || File(romsDir, originalName(download.file.name)).exists() ->
                WebSweep(alreadyThere = 1)
            move(download.file, File(romsDir, download.file.name)) -> WebSweep(moved = 1)
            else -> WebSweep(failed = 1)
        }
    }
    return sweep
}

private class Download(val file: File, val relativePath: String, val pending: Boolean)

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
        MediaStore.MediaColumns.DATA,
        MediaStore.MediaColumns.RELATIVE_PATH,
        MediaStore.MediaColumns.IS_PENDING,
    )
    val uri = MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL)
    return resolver.query(uri, columns, args, null)?.use { cursor ->
        buildList {
            while (cursor.moveToNext()) {
                val path = cursor.getString(0) ?: continue
                add(Download(File(path), cursor.getString(1).orEmpty(), cursor.getInt(2) != 0))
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
