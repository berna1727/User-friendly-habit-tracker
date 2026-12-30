package com.duzajanda.app

import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.duzajanda.app.core.ActiveTask
import com.duzajanda.app.core.Dated
import com.duzajanda.app.core.Energy
import com.duzajanda.app.core.Entry
import com.duzajanda.app.core.FocusTimer
import com.duzajanda.app.core.FolderUnavailable
import com.duzajanda.app.core.Kind
import com.duzajanda.app.core.NewLine
import com.duzajanda.app.core.NoteStore
import com.duzajanda.app.core.Reminder
import com.duzajanda.app.core.Repeat
import com.duzajanda.app.core.Repository
import com.duzajanda.app.core.SweepMark
import com.duzajanda.app.core.Syntax
import com.duzajanda.app.core.Undo
import com.duzajanda.app.core.agendaDay
import com.duzajanda.app.core.pickOne
import java.io.IOException
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

enum class Screen { DAY, POOL, SETTINGS }

data class Message(val text: String, val undo: Undo? = null)

/** Ekran durumunu tutar; dosya işlerini sırayla arka planda yürütür. */
class AppController(
    private val settings: SettingsStore,
    private val timer: TimerManager,
    private val folderAt: (Uri) -> Repository,
    /** Notlar değiştikten sonra hatırlatmaları ve ana ekran aracını günceller. */
    private val changed: () -> Unit,
    openStore: (onLost: (Boolean) -> Unit) -> NoteStore,
) {
    /** Seçilen klasöre şu an ulaşılamıyor; yeni kayıtlar uygulamanın içinde bekliyor. */
    var folderLost by mutableStateOf(false); private set
    private val store = openStore { folderLost = it }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val mutex = Mutex()

    var today by mutableStateOf(currentDay()); private set
    var date by mutableStateOf(today); private set

    /** Gidilen gün; [date] ancak o günün satırları okununca, onlarla birlikte değişir. */
    private var goal = today
    private var current by mutableStateOf(Screen.DAY)
    var screen: Screen
        get() = current
        set(value) {
            // Önceki ekrana ait bilgi yeni ekrana taşınmaz; geri alma seçeneği durur.
            if (value != current && message?.undo == null) message = null
            suggestion = null
            current = value
        }
    var entries by mutableStateOf(emptyList<Entry>()); private set
    /** Yarından pazara kadar olan açık görevler; yalnızca bugünün sayfasında gösterilir. */
    var week by mutableStateOf(emptyList<Dated>()); private set
    var pool by mutableStateOf(emptyList<Entry>()); private set
    /** Tekrarlayan işlerin kuralları. */
    var repeats by mutableStateOf(emptyList<Entry>()); private set

    /** Ana ekran aracındaki + düğmesinden gelindi; giriş alanı yazmaya hazır açılır. */
    var entryWanted by mutableStateOf(false)
    /** Kalıcı değildir: uygulama her açılışta tüm görevleri gösterir. */
    var filter by mutableStateOf<Energy?>(null); private set

    /** "Bana bir tane seç" sonucu. */
    var suggestion by mutableStateOf<Entry?>(null); private set

    var message by mutableStateOf<Message?>(null); private set

    /** Başla'ya basılmış, süre henüz seçilmemiş görev. */
    var choosing by mutableStateOf<Dated?>(null)

    /** Saf Metin düzenleyicisinin içeriği; null ise henüz yüklenmedi. */
    var rawText by mutableStateOf<String?>(null); private set
    private var rawBase = ""
    private var rawDate = date
    private var rawSave: Job? = null

    private fun currentDay() = agendaDay(LocalDateTime.now(), settings.value.dayStartHour)

    /** Uygulama öne geldiğinde ve açıkken dakikada bir çağrılır. */
    fun refresh() = queue {
        store.retry()
        val now = currentDay()
        if (now != today) {
            if (goal == today) goal = now
            today = now
        }
        val undo = io { dailyBlocking() }
        if (undo != null) message = Message("Önceki günlerden kalanlar havuzda.", undo)
    }

    /** Günde bir kez: kalanlar havuza taşınır, tekrarlayan işler bugüne yazılır. */
    fun dailyBlocking(): Undo? {
        val undo = sweepBlocking(force = false)
        writeRepeats()
        return undo
    }

    @Synchronized
    private fun writeRepeats() {
        val day = currentDay()
        if (settings.value.lastRepeat == day) return
        store.use { it.writeRepeats(day) }
        // Kurallar seçilen klasörde durur; ona ulaşılamadıysa gün yazılmış sayılmaz.
        if (!folderLost) settings.update { it.copy(lastRepeat = day) }
    }

    /** Günde bir kez çalışır; [force] odak kapandıktan sonra geride kalan görev içindir. */
    @Synchronized
    fun sweepBlocking(force: Boolean): Undo? {
        val day = currentDay()
        if (!force && settings.value.lastSweep == day) return null
        val s = settings.value
        val last = if (force) null else s.lastSweep?.let { SweepMark(it, s.lastSweepAt) }
        val now = System.currentTimeMillis()
        val undo = store.use { it.sweep(day, timer.current?.task, last) }
        settings.update { it.copy(lastSweep = day, lastSweepAt = now) }
        return undo
    }

    fun show(day: LocalDate) = queue {
        goal = day
        screen = Screen.DAY
    }

    /**
     * Yazılacak içerik yoksa false döner. Giriş alanı beklemeden boşaltılabilsin diye
     * kayıt başarısız olursa [onFailed] çağrılır.
     */
    fun add(input: String, page: LocalDate = maxOf(date, today), onFailed: () -> Unit): Boolean {
        val line = Syntax.parseInput(input, today) ?: return false
        if (line.repeat != null) {
            addRepeat(line, line.repeat, onFailed)
            return true
        }
        val time = Syntax.clockOf(line.line.removePrefix("* "))
        val target = line.date ?: page.let { day ->
            // Gece 23'te yazılan "01:30", takvimde yarının saatidir.
            val tonight = time != null && day == today && time.hour < settings.value.dayStartHour &&
                today.plusDays(1).atTime(time) > LocalDateTime.now()
            if (tonight) day.plusDays(1) else day
        }
        val silent = time != null && settings.value.remindBefore >= 0 && settings.value.askedNotifications &&
            !timer.notificationsAllowed && target.atTime(time) > LocalDateTime.now()
        queue {
            val undo = try {
                io { store.use { it.append(target, line.line) } }
            } catch (e: IOException) {
                onFailed()
                throw e
            }
            val text = listOfNotNull(
                if (target == date) null else "${label(target)} sayfasına eklendi.",
                if (silent) "Bildirimler kapalı olduğu için hatırlatma gelmeyecek." else null,
            ).joinToString(" ")
            message = if (text.isEmpty()) null else Message(text, undo)
        }
        return true
    }

    private fun addRepeat(line: NewLine, repeat: Repeat, onFailed: () -> Unit) = queue {
        val page = today.takeIf { repeat.matches(it) && (line.date == null || line.date == it) }
        val undo = try {
            io { store.use { it.addRepeat(line.line, page) } }
        } catch (e: IOException) {
            onFailed()
            throw e
        }
        message = Message("${repeat.label} kendiliğinden eklenecek.", undo)
    }

    fun stopRepeat(entry: Entry) = queue {
        val undo = io { store.use { it.stopRepeat(entry.body) } }
        message = Message("Artık kendiliğinden eklenmeyecek.", undo)
    }

    /** Ana ekran aracından: bugünün sayfasını yazmaya hazır açar. */
    fun startEntry() {
        choosing = null
        if (settings.value.rawMode) setRawMode(false)
        show(currentDay())
        entryWanted = true
    }

    /** Ana ekran aracının listesi: önce yapılacaklar ve saatli notlar, sonra bitenler. Arka planda çağrılır. */
    fun widgetRows(): Pair<LocalDate, List<Entry>> {
        val day = currentDay()
        val list = store.use { it.day(day) }.filter {
            it.kind == Kind.OPEN || it.kind == Kind.DONE || Reminder.of(day, it) != null
        }
        return day to list.sortedBy { it.kind == Kind.DONE }
    }

    /** Ana ekran aracından işaretleme; arka planda çağrılır. */
    fun toggleBlocking(day: LocalDate, index: Int, raw: String) {
        val entry = Syntax.parse(index, raw)
        store.use { it.replace(day, entry, Syntax.withKind(entry, if (entry.kind == Kind.OPEN) Kind.DONE else Kind.OPEN)) }
        refresh()
    }

    /** Hatırlatılacak bir not yazıldı ama bildirim izni henüz hiç sorulmadı. */
    fun shouldAskNotifications(input: String): Boolean {
        val line = Syntax.parseInput(input, today)?.line ?: return false
        return line.startsWith("* ") && Syntax.clockOf(line.drop(2)) != null && settings.value.remindBefore >= 0 &&
            !settings.value.askedNotifications && !timer.notificationsAllowed
    }

    /** Dosyaları okur; arka planda çağrılır. */
    fun reminders(from: LocalDate): Pair<List<Reminder>, Boolean> {
        store.retry()
        val found = store.use { it.reminders(from, settings.value.lastRepeat) }
        return found to !folderLost
    }

    fun toggle(entry: Entry, day: LocalDate = date) {
        val done = entry.kind == Kind.OPEN
        change(day, entry, Syntax.withKind(entry, if (done) Kind.DONE else Kind.OPEN), if (done) "Tamamlandı." else "Yeniden açıldı.")
    }

    fun edit(entry: Entry, body: String, day: LocalDate = date) {
        val line = Syntax.withBody(entry, body) ?: return
        if (line != Syntax.stripMoveId(entry.raw)) change(day, entry, line, "Değiştirildi.")
    }

    /** Saatsiz notu işaretlenebilir göreve çevirir; düzenleme alanında yazılan da kaydedilir. */
    fun toTask(entry: Entry, body: String, day: LocalDate) {
        val line = Syntax.withBody(entry, body) ?: return
        change(day, entry, Syntax.withKind(Syntax.parse(entry.index, line), Kind.OPEN), "Göreve çevrildi.")
    }

    /** Satırı [to] gününe, null ise havuza taşır; düzenleme alanında yazılan da kaydedilir. */
    fun move(entry: Entry, body: String, day: LocalDate, to: LocalDate?) = queue {
        val line = Syntax.withBody(entry, body) ?: entry.raw
        val undo = io { store.use { it.moveLine(day, entry, line, to) } }
        report(undo, if (to == null) "Havuza gönderildi." else "Yarına ertelendi.")
    }

    fun delete(entry: Entry, day: LocalDate = date) = change(day, entry, null, "Silindi.")

    private fun change(day: LocalDate, entry: Entry, line: String?, text: String) = queue {
        report(io { store.use { it.replace(day, entry, line) } }, text)
    }

    fun takeToday(entry: Entry) = queue { report(io { store.use { it.takeToDay(entry, today) } }, "Bugüne alındı.") }
    fun drop(entry: Entry) = queue { report(io { store.use { it.drop(entry) } }, "Bırakıldı.") }

    fun filterBy(energy: Energy?) {
        filter = energy
        if (energy != null && suggestion?.energy != energy) suggestion = null
        // Eski önerinin mesajı kalkar; geri alma seçeneği durur.
        if (message?.undo == null) message = null
    }

    /** Tek görev görünümünden havuz listesine döner. */
    fun closeSuggestion() {
        suggestion = null
        if (message?.undo == null) message = null
    }

    fun suggest() {
        val previous = suggestion
        suggestion = pickOne(pool, filter, previous)
        message = when {
            suggestion == null && filter == null -> Message("Havuzda şu an bir şey yok.")
            suggestion == null -> Message("Bu enerjiye uyan bir şey yok. Başka bir düzey seçebilirsin.")
            suggestion == previous -> Message("Şu an uyan tek görev bu.")
            else -> null
        }
    }

    /** Odaktan çıkmadan bugünün listesine ekler; balona yazmakla aynıdır. */
    fun capture(text: String, onFailed: () -> Unit) = add(text, today, onFailed)

    fun say(text: String) {
        message = Message(text)
    }

    fun chooseFolder(uri: Uri, nameOf: () -> String?) = queue {
        message = null
        io {
            val name = nameOf()
            store.moveTo(folderAt(uri)) {
                // Yeni klasördeki eski günler de baştan taransın.
                settings.update { it.copy(folder = uri.toString(), folderName = name, lastSweep = null, lastRepeat = null) }
            }
        }
        val swept = io { dailyBlocking() }
        // Burada "Geri al" sunulmaz; klasör seçimini geri alacakmış gibi anlaşılırdı.
        message = Message(
            if (swept == null) "Notların artık seçtiğin klasörde."
            else "Notların artık seçtiğin klasörde. Önceki günlerden kalanlar havuzda.",
        )
    }

    fun undo(undo: Undo) = queue {
        val ok = io { store.use { it.undo(undo) } }
        message = if (ok) null else Message("Sayfa bu arada değiştiği için geri alınamadı.")
    }

    private fun report(undo: Undo?, text: String) {
        message = if (undo != null) Message(text, undo) else Message("Bu satır artık burada değil.")
    }

    // --- Odak ---

    fun startFocus(task: Dated, minutes: Int, step: String) {
        val entry = task.entry
        timer.set(FocusTimer.start(ActiveTask(task.date, entry.raw), entry.title, minutes, System.currentTimeMillis(), step.trim().ifEmpty { null }))
        choosing = null
        message = null
    }

    fun pauseFocus() = timer.current?.let { timer.set(it.pause(System.currentTimeMillis())) }
    fun resumeFocus() = timer.current?.let { timer.set(it.resume(System.currentTimeMillis())) }
    fun extendFocus() = timer.current?.let { timer.set(it.extend(System.currentTimeMillis(), 5)) }

    fun endFocus(done: Boolean) = queue {
        val task = timer.current?.task ?: return@queue
        val undo = if (done) io { store.use { it.completeTask(task) } } else null
        timer.set(null)
        if (done) report(undo, "Tamamlandı.")
        if (task.date < today) {
            val swept = io { sweepBlocking(force = true) }
            if (swept != null) message = Message("Önceki günlerden kalanlar havuzda.", swept)
        }
    }

    // --- Saf Metin ---

    fun setRawMode(on: Boolean) = queue {
        flushRaw()
        settings.update { it.copy(rawMode = on) }
        message = null
        screen = Screen.DAY
    }

    fun editRaw(text: String) {
        rawText = text
        rawSave?.cancel()
        rawSave = scope.launch {
            delay(600)
            queue { }
        }
    }

    /** Uygulama arka plana geçerken bekleyen yazmayı tamamlar. */
    fun flush() = queue { }

    private suspend fun flushRaw() {
        val text = rawText ?: return
        if (text == rawBase) return
        val base = rawBase
        val day = rawDate
        val saved = io { store.use { it.saveRaw(day, base, text) } }
        if (rawText == text && saved != text.trimEnd('\n')) {
            rawText = saved
            rawBase = saved
        } else {
            // Kullanıcı bu arada yazdıysa temel onun sürümü kalır; araya giren satırlar sonraki kayıtta birleşir.
            rawBase = text
        }
    }

    private suspend fun reload() {
        val day = goal
        val dayEntries = io { store.use { it.day(day) } }
        val rest = if (day == today) io { store.use { it.restOfWeek(day) } } else emptyList()
        // Üçü aynı anda: yeni tarih eski listeyle bir an bile yan yana gelmez.
        date = day
        entries = dayEntries
        week = rest
        pool = io { store.use { it.pool() } }
        repeats = io { store.use { it.repeats() } }
        suggestion = suggestion?.let { old -> pool.firstOrNull { it.raw == old.raw } }
        if (!settings.value.rawMode) {
            rawText = null
        } else if (rawText == null || rawDate != day || rawText == rawBase) {
            val disk = io { store.use { it.rawText(day) } }
            // Yalnızca sondaki boş satırlar farklıysa imleç yerinde kalsın.
            if (rawText == null || rawDate != day || disk != rawBase.trimEnd('\n')) {
                rawText = disk
                rawBase = disk
            }
            rawDate = day
        }
    }

    // Adı "run" olamaz: eşyordam içinde Kotlin'in kendi run fonksiyonu çağrılır ve hiçbir şey kaydedilmez.
    private fun queue(block: suspend () -> Unit): Unit {
        scope.launch {
            mutex.withLock {
                try {
                    flushRaw()
                    block()
                    reload()
                    io { changed() }
                } catch (_: FolderUnavailable) {
                    message = Message("Bu klasör kullanılamıyor. Notların eski yerinde duruyor.")
                } catch (_: IOException) {
                    message = Message("Dosyaya yazılamadı. Telefonda boş yer kalmamış olabilir.")
                }
            }
        }
    }

    private suspend fun <T> io(block: () -> T): T = withContext(Dispatchers.IO) { block() }

    /** Sayfa başlığı; bugünde de tarih yazar, çünkü "Bugün" zaten üstte seçili görünür. */
    fun title(day: LocalDate): String = if (day == today) day.format(LONG) else label(day)

    /** Ana ekran aracının başlığı. */
    fun longDate(): String = currentDay().format(LONG)

    /** Kısa gün adı; bir haftadan uzaktaki günlerde karışmasın diye tarih yazar. */
    fun weekday(day: LocalDate): String = when {
        day == today -> "Bugün"
        day == today.plusDays(1) -> "Yarın"
        day <= today.plusDays(6) -> day.format(WEEKDAY)
        else -> day.format(SHORT)
    }

    fun label(day: LocalDate): String = when (day) {
        today -> "Bugün"
        today.plusDays(1) -> "Yarın, ${day.format(SHORT)}"
        today.minusDays(1) -> "Dün, ${day.format(SHORT)}"
        else -> day.format(LONG)
    }

    private companion object {
        val TR: java.util.Locale = java.util.Locale.forLanguageTag("tr")
        val WEEKDAY: DateTimeFormatter = DateTimeFormatter.ofPattern("EEEE", TR)
        val SHORT: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMMM", TR)
        val LONG: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMMM EEEE", TR)
    }
}
