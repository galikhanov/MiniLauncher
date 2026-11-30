package com.galikhanov.minilauncher

import android.net.Uri
import android.os.Environment
import android.provider.DocumentsContract
import java.io.File

/*
 * The folder picker answers with a content:// tree uri, which nothing
 * downstream can use: the scan is File.listFiles() and RetroArch's ROM extra is
 * a path. So it becomes a path at once and only the path is kept; reading the
 * folder later is All Files Access's job (doc §8).
 */
// Internal storage and SD cards. Any other provider's tree (Downloads, Drive) has no path.
private const val EXTERNAL_STORAGE_AUTHORITY = "com.android.externalstorage.documents"

/** Null when [tree] names no directory that can be opened by path. */
fun romFolderPath(tree: Uri): String? {
    if (tree.authority != EXTERNAL_STORAGE_AUTHORITY) return null
    // "<volume>:<relative/path>"; a picked volume root carries no colon part
    val documentId = DocumentsContract.getTreeDocumentId(tree)
    val volume = documentId.substringBefore(':')
    val relative = documentId.substringAfter(':', "")
    val root = volumeRoot(volume)
    val path = if (relative.isEmpty()) root else "$root/$relative"
    return path.takeIf { File(it).isDirectory }
}

private fun volumeRoot(volume: String): String =
    // A removable volume's document id is its uuid, which is also where the platform mounts it
    if (volume.equals("primary", ignoreCase = true)) {
        Environment.getExternalStorageDirectory().path
    } else {
        "/storage/$volume"
    }
