package com.duzajanda.app

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import com.duzajanda.app.core.FolderUnavailable
import com.duzajanda.app.core.TextFolder
import java.io.FileNotFoundException
import java.io.IOException

/** Kullanıcının seçtiği klasör. Yalnızca izin verilen ağacın en üst düzeyindeki dosyalara bakar. */
class SafFolder(context: Context, private val tree: Uri) : TextFolder {
    private data class Doc(val uri: Uri, val modified: Long)

    private val resolver = context.contentResolver
    private val root = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
    private var cache: MutableMap<String, Doc>? = null

    override fun begin() {
        cache = null
    }

    override fun files() = docs().mapValues { it.value.modified }

    override fun read(name: String): String? {
        val doc = docs()[name] ?: return null
        return guard {
            resolver.openInputStream(doc.uri)?.use { it.readBytes().toString(Charsets.UTF_8) }
                ?: throw IOException("Dosya açılamadı")
        }
    }

    override fun write(name: String, text: String) {
        val doc = docs()[name] ?: create(name)
        guard {
            val out = resolver.openOutputStream(doc.uri, "wt") ?: throw IOException("Dosya açılamadı")
            out.use { it.write(text.toByteArray()) }
        }
    }

    fun displayName(): String? = try {
        guard {
            resolver.query(root, arrayOf(Document.COLUMN_DISPLAY_NAME), null, null, null)?.use {
                if (it.moveToFirst()) it.getString(0) else null
            }
        }
    } catch (_: IOException) {
        null
    }

    private fun create(name: String): Doc {
        val uri = guard {
            try {
                DocumentsContract.createDocument(resolver, root, "text/plain", name)
            } catch (e: FileNotFoundException) {
                throw FolderUnavailable(e)
            }
        } ?: throw IOException("Dosya oluşturulamadı")
        cache = null
        // Bazı sağlayıcılar adı değiştirebilir; o dosyayı bir daha bulamazdık.
        return docs()[name] ?: throw IOException("Dosya adı korunmadı: $uri")
    }

    private fun docs(): MutableMap<String, Doc> = cache ?: load().also { cache = it }

    private fun load(): MutableMap<String, Doc> = guard {
        try {
            // Silinmiş klasörün içeriği boş görünebildiği için önce klasörün kendisi sorulur.
            val exists = resolver.query(root, arrayOf(Document.COLUMN_DOCUMENT_ID), null, null, null)
                ?.use { it.moveToFirst() } ?: false
            if (!exists) throw FolderUnavailable()
            val children = DocumentsContract.buildChildDocumentsUriUsingTree(
                tree, DocumentsContract.getTreeDocumentId(tree)
            )
            val columns = arrayOf(
                Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME,
                Document.COLUMN_MIME_TYPE, Document.COLUMN_LAST_MODIFIED,
            )
            val found = mutableMapOf<String, Doc>()
            val cursor = resolver.query(children, columns, null, null, null) ?: throw FolderUnavailable()
            cursor.use {
                while (it.moveToNext()) {
                    val name = it.getString(1) ?: continue
                    if (it.getString(2) == Document.MIME_TYPE_DIR) continue
                    val uri = DocumentsContract.buildDocumentUriUsingTree(tree, it.getString(0))
                    found[name] = Doc(uri, if (it.isNull(3)) 0 else it.getLong(3))
                }
            }
            found
        } catch (e: FileNotFoundException) {
            throw FolderUnavailable(e)
        }
    }

    /** Sağlayıcılar izin kaybını ve silinmiş klasörü farklı çalışma zamanı hatalarıyla bildirir. */
    private fun <T> guard(block: () -> T): T = try {
        block()
    } catch (e: SecurityException) {
        throw FolderUnavailable(e)
    } catch (e: IllegalArgumentException) {
        throw FolderUnavailable(e)
    } catch (e: IllegalStateException) {
        throw FolderUnavailable(e)
    } catch (e: UnsupportedOperationException) {
        throw FolderUnavailable(e)
    }
}
