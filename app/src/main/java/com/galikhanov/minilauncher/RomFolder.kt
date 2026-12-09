package com.galikhanov.minilauncher

import android.content.ContentResolver
import android.database.Cursor
import android.net.Uri
import android.os.Environment
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import java.io.IOException

/*
 * A console's ROM folder is the content:// tree the user picked, read through
 * the grant on it, so the launcher needs no storage permission for it. Only
 * folders of the external storage provider (internal storage and SD cards)
 * are taken: their document ids are "<volume>:<relative/path>", which gives
 * the folder a path to show and the console a stable identity, and RetroArch
 * is handed each ROM as a document under the tree (romDocumentUri).
 */
const val EXTERNAL_STORAGE_AUTHORITY = "com.android.externalstorage.documents"

class RomFolder(private val resolver: ContentResolver, private val tree: Uri) {

    private val id = DocumentsContract.getTreeDocumentId(tree)

    /**
     * The folder's modification time, which moves whenever a file in it is
     * added, removed or renamed. Null when the folder cannot be read: its
     * grant was dropped, or its card taken out.
     */
    fun modified(): Long? =
        query(DocumentsContract.buildDocumentUriUsingTree(tree, id), Document.COLUMN_LAST_MODIFIED) { cursor ->
            if (cursor.moveToFirst() && !cursor.isNull(0)) cursor.getLong(0) else null
        }

    /** The names of the files in the folder, not of its folders; null when it cannot be read. */
    fun fileNames(): List<String>? =
        query(
            DocumentsContract.buildChildDocumentsUriUsingTree(tree, id),
            Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE,
        ) { cursor ->
            buildList {
                while (cursor.moveToNext()) {
                    if (cursor.getString(1) != Document.MIME_TYPE_DIR) add(cursor.getString(0))
                }
            }
        }

    /** Null for a file that cannot be read. */
    fun readLines(name: String): List<String>? = orNullIfUnreadable {
        resolver.openInputStream(romDocumentUri(tree, name))?.bufferedReader()?.use { it.readLines() }
    }

    /** Null for a file that cannot be read. */
    fun open(name: String): ParcelFileDescriptor? = orNullIfUnreadable {
        resolver.openFileDescriptor(romDocumentUri(tree, name), "r")
    }

    // The tree's own folder, when it cannot be found, comes back as no cursor
    private fun <T> query(uri: Uri, vararg columns: String, read: (Cursor) -> T): T? = orNullIfUnreadable {
        resolver.query(uri, arrayOf(*columns), null, null, null)?.use(read)
    }
}

/**
 * [read]'s result, or null when the provider refuses it: the grant was dropped,
 * the card taken out, or the document is gone, which below a tree's own folder
 * the provider reports as IllegalArgumentException (RetroArchStorage.uri).
 */
inline fun <T> orNullIfUnreadable(read: () -> T?): T? =
    try {
        read()
    } catch (e: IOException) {
        null
    } catch (e: SecurityException) {
        null
    } catch (e: IllegalArgumentException) {
        null
    }

/**
 * The path of a folder of internal storage or an SD card: what is shown for a
 * ROM folder, and what RetroArch is given for its own folder. Null for another
 * provider's tree.
 */
fun storagePath(tree: Uri): String? {
    if (tree.authority != EXTERNAL_STORAGE_AUTHORITY) return null
    // "<volume>:<relative/path>"; a picked volume root carries no colon part
    val documentId = DocumentsContract.getTreeDocumentId(tree)
    val volume = documentId.substringBefore(':')
    val relative = documentId.substringAfter(':', "")
    val root = volumeRoot(volume)
    return if (relative.isEmpty()) root else "$root/$relative"
}

/**
 * The picker's start for a console that has [tree]. The folder's document, not
 * the tree: the picker ignores a tree uri and opens wherever it was last used.
 */
fun romFolderStart(tree: Uri): Uri =
    DocumentsContract.buildDocumentUri(tree.authority, DocumentsContract.getTreeDocumentId(tree))

private fun volumeRoot(volume: String): String =
    // A removable volume's document id is its uuid, which is also where the platform mounts it
    if (volume.equals("primary", ignoreCase = true)) {
        Environment.getExternalStorageDirectory().path
    } else {
        "/storage/$volume"
    }

/**
 * [relativePath] under [tree] as a document reached through that tree, which
 * is what RetroArch takes as a ROM from a launcher that grants it the tree
 * (RetroArch PR #18805). Through the tree, not as a bare document: RetroArch
 * names the content, and so its states, after the path under the tree.
 */
fun romDocumentUri(tree: Uri, relativePath: String): Uri =
    DocumentsContract.buildDocumentUriUsingTree(tree, childDocumentId(DocumentsContract.getTreeDocumentId(tree), relativePath))

// The same "<volume>:<relative/path>" ids; a volume root's ends in the colon
fun childDocumentId(folderId: String, relativePath: String): String =
    if (folderId.endsWith(':')) "$folderId$relativePath" else "$folderId/$relativePath"
