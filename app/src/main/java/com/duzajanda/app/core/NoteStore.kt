package com.duzajanda.app.core

import java.io.File
import java.io.IOException

/**
 * Notların o an hangi klasörde olduğunu yönetir. Seçilen klasöre ulaşılamazsa
 * yeni kayıtlar [localDir] içine yazılır, klasör dönünce ona aktarılır.
 */
class NoteStore(
    private val localDir: File,
    private val privateDir: File,
    chosen: Repository?,
    private val onLost: (Boolean) -> Unit,
) {
    private val local = Repository(localDir, privateDir)
    private var chosen: Repository? = chosen
    private var lost = false

    /** Uygulama dizininde kalan kayıtların seçilen klasöre aktarıldığı doğrulandı mı? */
    private var settled = false

    @Synchronized
    fun <T> use(block: (Repository) -> T): T {
        val target = chosen ?: return block(local)
        try {
            if (!lost || !settled) {
                if (!settled) adoptLocal(target)
                setLost(false)
                return block(target)
            }
        } catch (_: FolderUnavailable) {
            settled = true
            setLost(true)
        }
        return block(local)
    }

    /** Kayıp klasör bir sonraki işlemde yeniden denenir. */
    @Synchronized
    fun retry() {
        if (lost) settled = false
    }

    /** Notları [next] klasörüne kopyalar ve doğrular; hata olursa eski yerde kalınır. */
    @Synchronized
    fun moveTo(next: Repository, save: () -> Unit) {
        val old = chosen
        if (old != null && !lost) next.importFrom(old)
        next.importFrom(local)
        save()
        chosen = next
        settled = false
        use { }
    }

    private fun adoptLocal(target: Repository) {
        target.importFrom(local)
        archiveLocal()
        settled = true
    }

    /** Aktarılan dosyalar silinmez, bir daha okunmayacakları bir yere alınır. */
    private fun archiveLocal() {
        val names = local.fileNames()
        if (names.isEmpty()) return
        val archive = File(privateDir, "tasindi/${System.currentTimeMillis()}")
        if (!archive.mkdirs()) throw IOException("Arşiv klasörü oluşturulamadı")
        names.forEach {
            if (!File(localDir, it).renameTo(File(archive, it))) throw IOException("Arşivlenemedi: $it")
        }
    }

    private fun setLost(value: Boolean) {
        if (lost != value) {
            lost = value
            onLost(value)
        }
    }
}
