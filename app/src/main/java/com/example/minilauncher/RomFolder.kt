package com.example.minilauncher

import android.net.Uri
import android.os.Environment
import android.provider.DocumentsContract
import java.io.File

/*
 * The system folder picker's answer, turned into a filesystem path.
 *
 * A console's ROM folder is picked with ACTION_OPEN_DOCUMENT_TREE, which hands
 * back a content:// tree uri - and nothing downstream can use one: the scan is
 * File.listFiles() and RetroArch's ROM extra is a path (doc §4). So the uri is
 * translated the moment it is picked and only the path is kept. No persistable
 * uri permission is taken with it; reading the folder later is what All Files
 * Access is for (doc §8), and SAF stops at this file.
 */

// The provider behind "Internal storage" and a mounted SD card. A tree from any
// other (Downloads, Drive, another app's) has no file for us to hand RetroArch.
private const val EXTERNAL_STORAGE_AUTHORITY = "com.android.externalstorage.documents"

/** Null when [tree] names no directory this device can open by path. */
fun romFolderPath(tree: Uri): String? {
    if (tree.authority != EXTERNAL_STORAGE_AUTHORITY) return null
    // "<volume>:<relative/path>"; a picked volume root carries no colon part
    val documentId = DocumentsContract.getTreeDocumentId(tree)
    val volume = documentId.substringBefore(':')
    val relative = documentId.substringAfter(':', "")
    val root = volumeRoot(volume)
    val path = if (relative.isEmpty()) root else "$root/$relative"
    // Also what catches a volume this device does not mount where we look
    return path.takeIf { File(it).isDirectory }
}

private fun volumeRoot(volume: String): String =
    // Derived rather than hardcoded: the primary volume differs per Android
    // user profile. Every other volume is removable, named in the document id
    // by its uuid, which is also where the platform mounts it.
    if (volume.equals("primary", ignoreCase = true)) {
        Environment.getExternalStorageDirectory().path
    } else {
        "/storage/$volume"
    }
