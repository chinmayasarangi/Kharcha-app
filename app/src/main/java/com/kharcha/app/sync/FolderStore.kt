package com.kharcha.app.sync

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import java.io.FileNotFoundException
import java.io.IOException

/**
 * Keeps the sync files in a folder the user picked with Android's folder picker. Any folder works; the useful one is a
 * Google Drive folder shared with a partner, because then each person can use their own Google account.
 */
class FolderStore(private val context: Context, private val tree: Uri) : RemoteStore {
    private val resolver = context.contentResolver
    private val rootDocId = DocumentsContract.getTreeDocumentId(tree)
    private fun docUri(id: String) = DocumentsContract.buildDocumentUriUsingTree(tree, id)

    override suspend fun list(): List<RemoteFile> {
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, rootDocId)
        val out = ArrayList<RemoteFile>()
        val cols = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_LAST_MODIFIED, DocumentsContract.Document.COLUMN_SIZE,
        )
        try {
            resolver.query(children, cols, null, null, null)?.use { c ->
                while (c.moveToNext()) {
                    out += RemoteFile(c.getString(0), c.getString(1) ?: "", "${c.getLong(2)}:${c.getLong(3)}")
                }
            }
        } catch (e: SecurityException) {
            throw FolderAccessException("Lost access to the sync folder. Choose it again.")
        } catch (e: IllegalArgumentException) {
            throw FolderAccessException("The sync folder is no longer available. Choose it again.")
        }
        return out
    }

    override suspend fun download(id: String): String =
        resolver.openInputStream(docUri(id))?.use { it.readBytes().decodeToString() } ?: throw IOException("Cannot read $id")

    override suspend fun upload(existingId: String?, name: String, content: String) {
        val target = if (existingId != null) docUri(existingId) else
            DocumentsContract.createDocument(resolver, docUri(rootDocId), "application/json", name)
                ?: throw IOException("Cannot create $name in the sync folder")
        try {
            // "wt" truncates, so a shorter file never leaves old bytes behind.
            resolver.openOutputStream(target, "wt")?.use { it.write(content.toByteArray()) }
                ?: throw IOException("Cannot write $name")
        } catch (e: FileNotFoundException) {
            throw IOException("Cannot write $name: ${e.message}")
        }
    }

    companion object {
        /** Display name of the picked folder, for the status line. */
        fun displayName(context: Context, tree: Uri): String? = runCatching {
            val doc = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
            context.contentResolver.query(doc, arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME), null, null, null)
                ?.use { if (it.moveToFirst()) it.getString(0) else null }
        }.getOrNull()
    }
}

/** The folder can't be used any more; the user has to pick it again. */
class FolderAccessException(message: String) : Exception(message)
