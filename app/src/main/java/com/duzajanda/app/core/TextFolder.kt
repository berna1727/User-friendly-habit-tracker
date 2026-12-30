package com.duzajanda.app.core

import java.io.File
import java.io.IOException

/** Klasöre şu an ulaşılamıyor: izin kalkmış, klasör silinmiş veya taşınmış olabilir. */
class FolderUnavailable(cause: Throwable? = null) : IOException("Klasöre erişilemiyor", cause)

/** Notların durduğu yer. Dosya adlarını [Repository] doğrular. */
interface TextFolder {
    /** Her işlemden önce çağrılır: yarım kalan yazmayı tamamlar, önbelleği tazeler. */
    fun begin() {}

    /** Dosya adı → son değişiklik zamanı (epoch ms; bilinmiyorsa 0). */
    fun files(): Map<String, Long>
    fun read(name: String): String?
    fun write(name: String, text: String)
}

/** Uygulamanın kendi dizini; yazma tek adımda gerçekleşir. */
class LocalFolder(private val dir: File) : TextFolder {
    override fun files() = dir.listFiles().orEmpty().filter { it.isFile }.associate { it.name to it.lastModified() }
    override fun read(name: String) = File(dir, name).takeIf { it.exists() }?.readText()
    override fun write(name: String, text: String) = Repository.atomicWrite(File(dir, name), text)
}

/**
 * Tek adımda yazamayan klasörler için: yeni içerik önce [pending] dosyasına alınır.
 * Yazma yarıda kesilirse bir sonraki işlemde tamamlanır.
 */
class JournaledFolder(private val inner: TextFolder, private val pending: File) : TextFolder {
    override fun files() = inner.files()
    override fun read(name: String) = inner.read(name)

    override fun begin() {
        inner.begin()
        if (!pending.exists()) return
        val (name, size, rest) = pending.readText().split("\n", limit = 3)
        val before = rest.take(size.toInt())
        val after = rest.drop(size.toInt())
        val current = inner.read(name).orEmpty()
        when {
            current == after -> {}
            // Hiç başlamamış veya yarıda kesilmiş.
            current == before || after.startsWith(current) -> put(name, after)
            // Bu arada dışarıdan düzenlenmiş: yalnızca bizim değişikliğimiz uygulanır.
            else -> put(name, Lines.join(Lines.rebase(Lines.split(before), Lines.split(after), Lines.split(current))))
        }
        pending.delete()
    }

    override fun write(name: String, text: String) {
        val before = inner.read(name).orEmpty()
        Repository.atomicWrite(pending, "$name\n${before.length}\n$before$text")
        try {
            put(name, text)
        } catch (e: FolderUnavailable) {
            throw e
        } catch (e: IOException) {
            // Hiçbir şey yazılmadıysa kayıt silinir; yoksa işlem sonradan kendiliğinden gerçekleşirdi.
            if (inner.read(name).orEmpty() == before) pending.delete()
            throw e
        }
        pending.delete()
    }

    private fun put(name: String, text: String) {
        inner.write(name, text)
        if (inner.read(name) != text) throw IOException("Yazma doğrulanamadı")
    }
}

object Lines {
    fun split(text: String): List<String> =
        text.removePrefix("\uFEFF").replace("\r\n", "\n").trimEnd('\n')
            .let { if (it.isEmpty()) emptyList() else it.split("\n") }

    fun join(lines: List<String>) = lines.joinToString("") { "$it\n" }

    /** Tekrarları sayarak çıkarma: iki "su" satırından biri çıkarsa öbürü kalır. */
    fun minus(a: List<String>, b: List<String>): List<String> = a.toMutableList().apply { b.forEach { remove(it) } }

    /** [base] → [mine] değişikliğini, bu arada değişmiş [theirs] üzerine uygular. */
    fun rebase(base: List<String>, mine: List<String>, theirs: List<String>): List<String> {
        if (theirs == base) return mine
        return minus(mine, minus(base, theirs)) + minus(theirs, base)
    }
}
