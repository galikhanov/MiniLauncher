package com.galikhanov.minilauncher

import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import java.io.File
import java.io.IOException

/*
 * The launcher's folder inside RetroArch's folder: its config, saves and
 * states. RetroArch's folder is whichever the user picked, by default its
 * media folder (Android/media/<package> on internal storage), which RetroArch
 * creates at its first start and works in on plain paths with no storage
 * permission at all. The retroarch.com build with All Files Access uses
 * RetroArch at the top of internal storage instead. The config cannot live
 * anywhere RetroArch reaches only through a content:// grant: its config
 * writer opens the file with fopen.
 *
 * The launcher reaches the folder through the user's grant on it in the system
 * picker, from the external storage provider, as it does a ROM folder. Paths
 * here are the absolute ones RetroArch is given; each becomes a document id
 * under the tree (doc §8).
 */
class RetroArchStorage(private val resolver: ContentResolver, private val tree: Uri) {

    private val treeId = DocumentsContract.getTreeDocumentId(tree)
    val root: String = requireNotNull(storagePath(tree)) { "$tree is not a folder of storage" }

    val dir: String = "$root/MiniLauncher"

    /** False once the folder is gone, as when RetroArch's data is cleared; the grant on its path stays. */
    fun present(): Boolean = exists(root)

    fun isMediaFolder(): Boolean = root == mediaFolder().path

    fun exists(path: String): Boolean {
        val uri = uri(path)
        return orNullIfUnreadable {
            resolver.query(uri, arrayOf(Document.COLUMN_DOCUMENT_ID), null, null, null)?.use { it.moveToFirst() }
        } ?: false
    }

    /** Empty for a folder that does not exist. */
    fun childNames(folder: String): Set<String> {
        val uri = DocumentsContract.buildChildDocumentsUriUsingTree(tree, documentId(folder))
        return orNullIfUnreadable {
            resolver.query(uri, arrayOf(Document.COLUMN_DISPLAY_NAME), null, null, null)?.use { cursor ->
                buildSet { while (cursor.moveToNext()) add(cursor.getString(0)) }
            }
        } ?: emptySet()
    }

    /** Null for a file that does not exist. */
    fun readLines(path: String): List<String>? {
        if (!exists(path)) return null
        val stream = resolver.openInputStream(uri(path)) ?: throw IOException("Cannot read $path")
        return stream.bufferedReader().use { it.readLines() }
    }

    fun writeText(path: String, text: String) {
        val parent = path.substringBeforeLast('/')
        mkdirs(parent)
        if (!exists(path)) create(parent, "application/octet-stream", path.substringAfterLast('/'))
        // "wt": a shorter text must not leave the old one's tail behind
        val stream = resolver.openOutputStream(uri(path), "wt") ?: throw IOException("Cannot write $path")
        stream.bufferedWriter().use { it.write(text) }
    }

    fun mkdirs(path: String) {
        require(path.startsWith("$root/")) { "$path is outside $root" }
        var folder = root
        for (name in path.removePrefix("$root/").split('/')) {
            val next = "$folder/$name"
            if (!exists(next)) create(folder, Document.MIME_TYPE_DIR, name)
            folder = next
        }
    }

    fun open(path: String): ParcelFileDescriptor? {
        val uri = uri(path)
        return orNullIfUnreadable { resolver.openFileDescriptor(uri, "r") }
    }

    private fun create(folder: String, mimeType: String, name: String) {
        DocumentsContract.createDocument(resolver, uri(folder), mimeType, name)
            ?: throw IOException("Cannot create $folder/$name")
    }

    // A document that does not exist comes back from the provider as no cursor
    // when it is the tree's own folder, and as IllegalArgumentException below
    // it: the provider fails to check that it is in the tree. Hence the guards
    // above, with the uri built outside them so that a path outside the tree
    // still throws.
    private fun uri(path: String): Uri = DocumentsContract.buildDocumentUriUsingTree(tree, documentId(path))

    // The tree's id is "<volume>:<relative/path>" for the path [root]
    private fun documentId(path: String): String {
        if (path == root) return treeId
        require(path.startsWith("$root/")) { "$path is outside $root" }
        return childDocumentId(treeId, path.removePrefix("$root/"))
    }

    companion object {
        // The first of RetroArch's media folders, on internal storage, is the
        // one it tests and writes to (its log: "Testing permissions for
        // /storage/emulated/0/Android/media/<package>")
        const val FOLDER_PATH = "Android/media/${RetroArchLaunch.PACKAGE}"

        private const val FOLDER_ID = "primary:$FOLDER_PATH"

        // Where the retroarch.com build keeps its files when it holds All Files Access (doc §8)
        private const val TOP_FOLDER_PATH = "RetroArch"

        private const val STORAGE_TOP_ID = "primary:"

        /**
         * False before RetroArch's first start, which creates the folder, and
         * again once its data is cleared. Read by path with no grant: an app
         * sees every folder of shared storage, if not the files in it.
         */
        fun created(): Boolean = mediaFolder().isDirectory

        private fun mediaFolder(): File = File(Environment.getExternalStorageDirectory(), FOLDER_PATH)

        /** The picker's start, which it opens only once the folder exists. */
        fun pickerStart(): Uri = DocumentsContract.buildDocumentUri(EXTERNAL_STORAGE_AUTHORITY, FOLDER_ID)

        /** The picker's start when there is no media folder: RetroArch at the top of storage, if there is one. */
        fun otherPickerStart(): Uri {
            val top = File(Environment.getExternalStorageDirectory(), TOP_FOLDER_PATH)
            val id = if (top.isDirectory) "primary:$TOP_FOLDER_PATH" else STORAGE_TOP_ID
            return DocumentsContract.buildDocumentUri(EXTERNAL_STORAGE_AUTHORITY, id)
        }

        /** Null until the user has granted a folder. */
        fun find(context: Context): RetroArchStorage? {
            val tree = OptionsStore(context).retroArchFolder ?: return null
            if (storagePath(tree) == null) return null
            context.contentResolver.persistedUriPermissions
                .firstOrNull { it.uri == tree && it.isReadPermission && it.isWritePermission } ?: return null
            return RetroArchStorage(context.contentResolver, tree)
        }

        fun keep(context: Context, tree: Uri) {
            context.contentResolver.takePersistableUriPermission(
                tree,
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
            )
            OptionsStore(context).retroArchFolder = tree
        }
    }
}
