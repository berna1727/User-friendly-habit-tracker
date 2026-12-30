package com.duzajanda.app.core

import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.security.MessageDigest
import java.security.SecureRandom
import java.time.LocalDate

data class FileChange(val name: String, val before: List<String>, val after: List<String>)

/** Bir işlemi geri almak için dosyaların önceki ve sonraki hâli. */
data class Undo(val changes: List<FileChange>)

/** Son süpürme. O gün zaten geçmişte olan ve sonra değişmeyen dosyalar yeniden okunmaz. */
data class SweepMark(val day: LocalDate, val at: Long)

/** Odaklanılan görev; süpürme bu satıra dokunmaz. */
/** Bir görev ve durduğu sayfanın günü; o gün görevin son günüdür. */
data class Dated(val date: LocalDate, val entry: Entry)

data class ActiveTask(val date: LocalDate, val raw: String)

/**
 * Tüm `.txt` okuma/yazmaları buradan ve tek kilit altında yapılır.
 * Dosyalar arası taşımalar işlem kaydıyla yarıda kalsa da tamamlanır.
 */
class Repository(private val folder: TextFolder, privateDir: File) {
    constructor(dir: File, privateDir: File) : this(LocalFolder(dir), privateDir)

    private val lock = Any()
    private val journal = File(privateDir, "move_journal.txt")
    private val backups = File(privateDir, "backup")
    private val random = SecureRandom()

    /** Yalnızca testlerde taşımayı belirli bir adımda kesmek için. */
    internal var checkpoint: (String) -> Unit = {}

    fun day(date: LocalDate): List<Entry> = entries(dayFile(date))
    /** [today] sonrasından o haftanın pazarına kadar, gün sırasıyla açık görevler ve saatli notlar. */
    fun restOfWeek(today: LocalDate): List<Dated> = locked {
        (1L..7L - today.dayOfWeek.value).map(today::plusDays).flatMap { date ->
            read(dayFile(date)).mapIndexed { i, s -> Syntax.parse(i, s) }
                .filter { it.kind == Kind.OPEN || it.kind == Kind.NOTE && Syntax.clockOf(it.body) != null }
                .map { Dated(date, it) }
        }
    }

    /**
     * [from] ve sonrasındaki saatli notlar. Sayfası henüz yazılmamış günlerin tekrarları da
     * eklenir; [written] tekrarların en son yazıldığı gündür.
     */
    fun reminders(from: LocalDate, written: LocalDate?): List<Reminder> = locked {
        val pages = dataFiles().keys.mapNotNull { runCatching { LocalDate.parse(it.removeSuffix(".txt")) }.getOrNull() }
            .filter { it >= from }.flatMap { date -> day(date).mapNotNull { Reminder.of(date, it) } }
        val rules = repeats()
        val coming = (0 until REPEAT_DAYS).map(from::plusDays).filter { written == null || it > written }
            .flatMap { date -> rules.filter { it.repeat!!.matches(date) }.mapNotNull { Reminder.of(date, it) } }
        (pages + coming).distinct()
    }

    fun pool(): List<Entry> = entries(POOL).filter { it.kind == Kind.OPEN }

    private fun entries(name: String) = locked {
        read(name).mapIndexed { i, s -> Syntax.parse(i, s) }.filter { it.raw.isNotBlank() }
    }

    fun append(date: LocalDate, line: String): Undo = locked {
        tracked(dayFile(date)) { write(dayFile(date), read(dayFile(date)) + line) }
    }

    // --- Tekrarlar: kurallar `tekrar.txt` içinde durur, her gün sayfaya birer satır olarak yazılır. ---

    fun repeats(): List<Entry> = entries(REPEATS).filter { it.repeat != null }

    /** Kuralı ekler; [today] verilirse o günün satırını da hemen yazar. */
    fun addRepeat(line: String, today: LocalDate?): Undo = locked {
        tracked(*listOfNotNull(REPEATS, today?.let(::dayFile)).toTypedArray()) {
            addRule(line)
            if (today != null) write(dayFile(today), read(dayFile(today)) + line)
        }
    }

    private fun addRule(line: String) {
        val rule = Syntax.parse(0, line).let { if (it.kind == Kind.DONE) Syntax.withKind(it, Kind.OPEN) else line }
        val rules = read(REPEATS)
        if (rule !in rules) write(REPEATS, rules + rule)
    }

    /** [body] metinli kuralı kaldırır; sayfalardaki satırlar yerinde kalır. */
    fun stopRepeat(body: String): Undo? = locked {
        val rule = repeats().firstOrNull { it.body == body } ?: return@locked null
        replaceIn(REPEATS, rule, null)
    }

    /** [today] için kuralların satırlarını yazar; sayfada zaten olan yinelenmez. */
    fun writeRepeats(today: LocalDate) = locked {
        val present = day(today).map { it.body }
        val missing = repeats().filter { it.repeat!!.matches(today) && it.body !in present }.map { Syntax.stripMoveId(it.raw) }
        if (missing.isNotEmpty()) write(dayFile(today), read(dayFile(today)) + missing)
    }

    /**
     * Satırı değiştirir; [newLine] null ise siler. Satır artık yoksa null döner.
     * Yeni bir tekrar etiketi yazıldıysa kural da eklenir, eski kuralın yerini alır.
     */
    fun replace(date: LocalDate, entry: Entry, newLine: String?): Undo? {
        val repeat = newLine?.let { Syntax.parse(0, it).repeat }
        if (repeat == null || repeat == entry.repeat) return replaceIn(dayFile(date), entry, newLine)
        return locked {
            val lines = read(dayFile(date))
            val i = locate(lines, entry.index, entry.raw)
            if (i < 0) return@locked null
            tracked(dayFile(date), REPEATS) {
                write(dayFile(date), lines.toMutableList().apply { set(i, newLine) })
                stopRepeat(entry.body)
                addRule(newLine)
            }
        }
    }

    fun drop(entry: Entry): Undo? = replaceIn(POOL, entry, Syntax.withKind(entry, Kind.DROPPED))

    private fun replaceIn(name: String, entry: Entry, newLine: String?): Undo? = locked {
        val lines = read(name)
        val i = locate(lines, entry.index, entry.raw)
        if (i < 0) return@locked null
        tracked(name) {
            write(name, lines.toMutableList().apply { if (newLine == null) removeAt(i) else set(i, newLine) })
        }
    }

    fun completeTask(task: ActiveTask): Undo? = locked {
        val entry = day(task.date).firstOrNull { it.raw == task.raw && it.kind == Kind.OPEN }
            ?: return@locked null
        replace(task.date, entry, Syntax.withKind(entry, Kind.DONE))
    }

    /**
     * Satırı [to] gününe, null ise havuza taşır. [line], taşımadan önce yapılan düzenlemedir;
     * geri alınca ikisi birden eski hâline döner. Satır artık yoksa null döner.
     */
    fun moveLine(from: LocalDate, entry: Entry, line: String, to: LocalDate?): Undo? = locked {
        val source = dayFile(from)
        val target = to?.let(::dayFile) ?: POOL
        val lines = read(source)
        val i = locate(lines, entry.index, entry.raw)
        if (i < 0 || source == target) return@locked null
        tracked(source, target) {
            if (line != lines[i]) write(source, lines.toMutableList().apply { set(i, line) })
            move(source, target, listOf(i))
        }
    }

    fun takeToDay(entry: Entry, date: LocalDate): Undo? = locked {
        val i = locate(read(POOL), entry.index, entry.raw)
        if (i < 0) return@locked null
        tracked(dayFile(date), POOL) { move(POOL, dayFile(date), listOf(i)) }
    }

    /** [today] öncesindeki tüm günlerin açık görevlerini havuza taşır. */
    fun sweep(today: LocalDate, active: ActiveTask?, last: SweepMark? = null): Undo? = locked {
        val plan = pastDays(today, last).associate { date ->
            // Yapılmayan tekrarlar havuza yığılmaz; bugünün satırı zaten yeniden gelir.
            val open = day(date).filter { it.kind == Kind.OPEN && it.repeat == null }
            val keep = open.firstOrNull { active?.date == date && it.raw == active.raw }
            dayFile(date) to open.filter { it !== keep }.map { it.index }
        }.filterValues { it.isNotEmpty() }
        if (plan.isEmpty()) return@locked null
        tracked(*(plan.keys + POOL).toTypedArray()) {
            plan.forEach { (name, lines) -> move(name, POOL, lines) }
        }
    }

    /** Dosyalar o zamandan beri değiştiyse hiçbir şey yazmaz ve false döner. */
    fun undo(undo: Undo): Boolean = locked {
        if (undo.changes.any { read(it.name) != it.after }) return@locked false
        // Önce satır kazanan dosya yazılır: yarıda kesilirse kayıp değil, en fazla çift kayıt olur.
        undo.changes.sortedByDescending { it.before.size - it.after.size }
            .forEach { write(it.name, it.before) }
        true
    }

    fun rawText(date: LocalDate): String = locked { readable(dayFile(date)).joinToString("\n") }

    /**
     * Saf Metin düzenlemesini kaydeder. Dosya [base] okunduktan sonra değiştiyse
     * o değişiklikler (eklenen/çıkarılan satırlar) kullanıcının metnine uygulanır.
     */
    fun saveRaw(date: LocalDate, base: String, text: String): String = locked {
        val name = dayFile(date)
        val disk = readable(name)
        val merged = Lines.rebase(Lines.split(base), Lines.split(text), disk)
        if (merged != disk) write(name, merged)
        merged.joinToString("\n")
    }

    private fun readable(name: String) = read(name).map(Syntax::stripMoveId)

    fun fileNames(): List<String> = locked { dataFiles().keys.sorted() }

    /**
     * [source] içindeki satırları buraya ekler; burada zaten olanlar yinelenmez.
     * Yarıda kesilip yeniden çalıştırılması güvenlidir.
     */
    fun importFrom(source: Repository) = locked {
        source.fileNames().forEach { name ->
            val existing = read(name)
            val incoming = source.locked { source.readable(name) }
            val missing = Lines.minus(incoming, existing.map(Syntax::stripMoveId))
                .filter { existing.isEmpty() || it.isNotBlank() }
            if (missing.isNotEmpty()) write(name, existing + missing)
        }
    }

    private fun dataFiles() = folder.files().filterKeys { it == POOL || it == REPEATS || DAY_NAME.matches(it) }

    private fun pastDays(today: LocalDate, last: SweepMark?): List<LocalDate> =
        dataFiles().mapNotNull { (name, modified) ->
            val date = runCatching { LocalDate.parse(name.removeSuffix(".txt")) }.getOrNull()
            val seen = date != null && last != null && date < last.day && modified in 1 until last.at - DAY_MS
            if (seen) null else date
        }.filter { it < today }.sorted()

    private fun locate(lines: List<String>, index: Int, raw: String) =
        if (lines.getOrNull(index) == raw) index else lines.indexOf(raw)

    // --- Güvenli taşıma ---

    private fun move(source: String, target: String, indices: List<Int>) {
        val lines = read(source)
        val rows = indices.map { "$it\t${Syntax.withMoveId(lines[it], newId())}" }
        atomicWrite(journal, (listOf(source, target, hash(lines)) + rows).joinToString("\n"))
        checkpoint("journal")
        finishMove()
    }

    private fun finishMove() {
        if (!journal.exists()) return
        val record = journal.readText().split("\n")
        val (source, target, sourceHash) = record
        checkName(source)
        checkName(target)
        val rows = record.drop(3).map { it.substringBefore('\t').toInt() to it.substringAfter('\t') }

        val existing = read(target)
        val missing = rows.map { it.second }.filter { row -> existing.none { it.endsWith(idOf(row)) } }
        if (missing.isNotEmpty()) write(target, existing + missing)
        checkpoint("target")
        val written = read(target)
        if (rows.any { (_, row) -> written.none { it.endsWith(idOf(row)) } }) throw IOException("Taşıma doğrulanamadı")

        // Özet tutmuyorsa kaynak önceki denemede zaten temizlenmiştir.
        val lines = read(source)
        if (hash(lines) == sourceHash) {
            val gone = rows.map { it.first }.toSet()
            write(source, lines.filterIndexed { i, _ -> i !in gone })
        }
        checkpoint("source")
        Files.delete(journal.toPath())
    }

    private fun idOf(line: String) = line.takeLast(8)
    private fun newId() = "%06x".format(random.nextInt(0x1000000))
    private fun hash(lines: List<String>) = MessageDigest.getInstance("SHA-256")
        .digest(lines.joinToString("\n").toByteArray()).joinToString("") { "%02x".format(it) }

    // --- Dosya erişimi ---

    private fun <T> locked(block: () -> T): T = synchronized(lock) {
        folder.begin()
        finishMove()
        block()
    }

    private fun tracked(vararg names: String, block: () -> Unit): Undo {
        val before = names.map { read(it) }
        block()
        return Undo(names.mapIndexed { i, n -> FileChange(n, before[i], read(n)) })
    }

    private fun read(name: String): List<String> {
        checkName(name)
        return Lines.split(folder.read(name).orEmpty())
    }

    private fun write(name: String, lines: List<String>) {
        checkName(name)
        folder.read(name)?.let { atomicWrite(File(backups, name), it) }
        folder.write(name, Lines.join(lines))
    }

    private fun checkName(name: String) =
        require(name == POOL || name == REPEATS || DAY_NAME.matches(name)) { "Geçersiz dosya adı" }

    companion object {
        const val POOL = "havuz.txt"
        const val REPEATS = "tekrar.txt"

        /** Tekrarların hatırlatması bu kadar gün öncesinden bilinir. */
        private const val REPEAT_DAYS = 8L
        private const val DAY_MS = 86_400_000L
        private val DAY_NAME = Regex("""\d{4}-\d{2}-\d{2}\.txt""")
        fun dayFile(date: LocalDate) = "$date.txt"

        fun atomicWrite(target: File, text: String) {
            Files.createDirectories(target.parentFile!!.toPath())
            val temp = File(target.parentFile, "${target.name}.tmp")
            FileOutputStream(temp).use {
                it.write(text.toByteArray())
                it.fd.sync()
            }
            Files.move(temp.toPath(), target.toPath(), ATOMIC_MOVE, REPLACE_EXISTING)
        }
    }
}
