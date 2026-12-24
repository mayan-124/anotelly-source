package app.anotelly.android

import android.content.ContentResolver
import android.net.Uri
import android.provider.DocumentsContract as Documents
import app.anotelly.core.storage.ArchiveFolder

internal class TreeArchiveFolder(private val resolver: ContentResolver, private val tree: Uri) : ArchiveFolder {
    private val parent = Documents.buildDocumentUriUsingTree(tree, Documents.getTreeDocumentId(tree))
    private fun document(handle: String): Uri {
        val uri = Uri.parse(handle)
        require(uri.authority == tree.authority && Documents.getTreeDocumentId(uri) == Documents.getTreeDocumentId(tree))
        return uri
    }
    override fun create(name: String) = checkNotNull(Documents.createDocument(resolver, parent, "application/zip", name)).toString()
    override fun open(handle: String) = checkNotNull(resolver.openInputStream(document(handle)))
    override fun output(handle: String) = checkNotNull(resolver.openOutputStream(document(handle), "w"))
    override fun remove(handle: String) { check(Documents.deleteDocument(resolver, document(handle))) }
}
