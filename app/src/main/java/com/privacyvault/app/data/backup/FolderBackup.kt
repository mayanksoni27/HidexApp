package com.privacyvault.app.data.backup

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.IOException

/**
 * Saves a finished backup file into a folder the user picked once (Storage Access Framework tree).
 * The folder can be anywhere the system picker offers: internal storage, SD card, or a cloud app's synced folder.
 */
object FolderBackup {

    /** True while Hidex still holds the read + write permission for [tree]. */
    fun hasAccess(context: Context, tree: Uri): Boolean =
        context.contentResolver.persistedUriPermissions.any { it.uri == tree && it.isReadPermission && it.isWritePermission }

    /** Short, human readable description of the folder, e.g. "Internal storage/Documents/Hidex". */
    fun label(tree: Uri): String = try {
        val id = DocumentsContract.getTreeDocumentId(tree)
        val volume = id.substringBefore(':')
        val path = id.substringAfter(':', "")
        val root = if (volume == "primary") "Internal storage" else "SD card / external storage"
        if (path.isEmpty()) root else "$root/$path"
    } catch (e: Exception) {
        tree.lastPathSegment ?: "Selected folder"
    }

    suspend fun save(context: Context, tree: Uri, file: File, name: String) = withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        val parent = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        val doc = DocumentsContract.createDocument(resolver, parent, "application/octet-stream", name)
            ?: throw IOException("This folder does not accept new files. Choose another folder.")
        try {
            val out = resolver.openOutputStream(doc, "w") ?: throw IOException("Cannot write to the chosen folder")
            FileInputStream(file).use { input -> out.use { input.copyTo(it, 256 * 1024) } }
        } catch (e: Exception) {
            try { DocumentsContract.deleteDocument(resolver, doc) } catch (ignored: Exception) { }
            throw if (e is IOException) e else IOException(e.message ?: "Could not save to the folder", e)
        }
    }
}
