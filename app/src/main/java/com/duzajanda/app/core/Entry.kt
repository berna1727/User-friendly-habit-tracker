package com.duzajanda.app.core

import java.time.DateTimeException
import java.time.LocalDate
import java.time.LocalTime
import java.util.Locale

enum class Energy(val tag: String, val label: String) {
    LOW("#dusuk", "Düşük"), MEDIUM("#orta", "Orta"), HIGH("#yuksek", "Yüksek")
}

enum class Kind { OPEN, DONE, DROPPED, NOTE, OTHER }

/** Dosyadaki tek satır. [index] ve [raw] birlikte satırın kimliğidir. */
/** Başka güne ertelenebilen satırlar. */
val Kind.movable get() = this == Kind.OPEN || this == Kind.NOTE

data class Entry(
    val index: Int,
    val raw: String,
    val kind: Kind,
    /** Önek ve taşıma kimliği olmadan, etiketler dahil düzenlenebilir metin. */
    val body: String,
    val minutes: Int?,
    val energy: Energy?,
    val repeat: Repeat? = null,
) {
    /** Etiketler çıkarılmış, ekranda gösterilen metin. */
    val title: String = Syntax.stripTags(body).ifEmpty { body }

    /** Süre başlatmaya değmeyecek kadar küçük iş; yapıp işaretlemek yeterlidir. */
    val quick: Boolean get() = energy == Energy.LOW && minutes != null && minutes <= 5
}

data class NewLine(val date: LocalDate?, val line: String, val repeat: Repeat? = null)

object Syntax {
    private val TASK = Regex("""^- \[([ xX-])] (.*)$""")
    private val INPUT_TASK = Regex("""^-\s*\[([ xX]?)]\s*(.*)$""")
    private val MOVE_ID = Regex("""\s~[0-9a-f]{6}$""")
    private val MINUTES = Regex("""(?<!\S)@(\d{1,3})dk(?!\S)""", RegexOption.IGNORE_CASE)
    private val ENERGY = Regex("""(?<!\S)#(d[uüUÜ][sşSŞ][uüUÜ]k|orta|y[uüUÜ]ksek)(?!\S)""", RegexOption.IGNORE_CASE)
    private val TOMORROW = Regex("""(?<!\S)@[yY][aA][rR][ıiIİ][nN](?!\S)""")
    private val DATE = Regex("""(?<!\S)@(\d{1,2})\.(\d{1,2})(?!\S)""")
    private val REPEAT = Regex("""(?<!\S)@[hH][eE][rR]\s?([\p{L}]+)(?!\S)""")
    private val CLOCK = Regex("""^([01]?\d|2[0-3]):[0-5]\d(?!\d)""")
    private val SPACES = Regex("""\s+""")

    val DURATIONS = listOf(5, 15, 25, 45)

    fun parse(index: Int, raw: String): Entry {
        val clean = stripMoveId(raw)
        val task = TASK.find(clean)
        val kind = when {
            task != null -> when (task.groupValues[1]) {
                " " -> Kind.OPEN
                "-" -> Kind.DROPPED
                else -> Kind.DONE
            }
            clean.startsWith("* ") -> Kind.NOTE
            else -> Kind.OTHER
        }
        val body = when {
            task != null -> task.groupValues[2]
            kind == Kind.NOTE -> clean.drop(2)
            else -> clean
        }
        return Entry(index, raw, kind, body, minutesOf(body), energyOf(body), repeatOf(body))
    }

    /** Giriş satırını dosya satırına çevirir; yazılacak içerik yoksa null döner. */
    fun parseInput(input: String, today: LocalDate): NewLine? {
        val found = findDay(oneLine(input), today)
        val date = found?.first
        val text = oneLine(input).let { if (found == null) it else oneLine(it.removeRange(found.second)) }
        val task = INPUT_TASK.find(text)
        val isNote = text.startsWith("* ") || text == "*"
        val body = normalize(
            when {
                task != null -> task.groupValues[2]
                isNote -> text.drop(1)
                else -> text
            }
        )
        if (stripTags(body).isEmpty()) return null
        val prefix = when {
            task != null && task.groupValues[1].equals("x", true) -> "- [x] "
            task != null -> "- [ ] "
            isNote || clockOf(body) != null -> "* "
            else -> "- [ ] "
        }
        return NewLine(date, prefix + body, repeatOf(body))
    }

    fun withBody(entry: Entry, body: String): String? {
        val clean = normalize(body)
        if (stripTags(clean).isEmpty()) return null
        return prefix(entry.kind) + clean
    }

    fun withKind(entry: Entry, kind: Kind): String = prefix(kind) + entry.body

    private fun prefix(kind: Kind) = when (kind) {
        Kind.OPEN -> "- [ ] "
        Kind.DONE -> "- [x] "
        Kind.DROPPED -> "- [-] "
        Kind.NOTE -> "* "
        Kind.OTHER -> ""
    }

    fun stripMoveId(raw: String) = raw.replace(MOVE_ID, "")
    fun withMoveId(raw: String, id: String) = "${stripMoveId(raw)} ~$id"

    fun stripTags(body: String) = oneLine(replaceRepeat(body.replace(MINUTES, "").replace(ENERGY, "")) { "" })

    /** Metin (etiketler sayılmadan) saatle başlıyorsa o saat. */
    fun clockOf(body: String): LocalTime? = CLOCK.find(stripTags(body))?.let {
        val (hour, minute) = it.value.split(":").map(String::toInt)
        LocalTime.of(hour, minute)
    }

    fun minutesOf(text: String): Int? =
        MINUTES.find(text)?.groupValues?.get(1)?.toInt()?.takeIf { it > 0 }

    fun repeatOf(text: String): Repeat? = REPEAT.findAll(text).firstNotNullOfOrNull { Repeat.of(it.groupValues[1]) }

    /** "@herkes" gibi kural olmayan sözcüklere dokunmaz. */
    private fun replaceRepeat(text: String, value: (Repeat) -> String) =
        text.replace(REPEAT) { m -> Repeat.of(m.groupValues[1])?.let(value) ?: m.value }

    fun energyOf(text: String): Energy? = ENERGY.find(text)?.let { toEnergy(it.groupValues[1]) }

    fun dayOf(text: String, today: LocalDate): LocalDate? = findDay(text, today)?.first

    /** Yazıdaki gün ve ifadenin yeri; takvimde olmayan tarih gün sayılmaz, metin olarak kalır. */
    private fun findDay(text: String, today: LocalDate): Pair<LocalDate, IntRange>? {
        DATE.find(text)?.let { m ->
            nextDate(m.groupValues[1].toInt(), m.groupValues[2].toInt(), today)?.let { return it to m.range }
        }
        return TOMORROW.find(text)?.let { today.plusDays(1) to it.range }
    }

    /** Düğmeler: yok → 5 → 15 → 25 → 45 → yok. */
    fun cycleMinutes(text: String): String {
        val next = DURATIONS.firstOrNull { it > (minutesOf(text) ?: 0) }
        return replaceTag(text, MINUTES, next?.let { "@${it}dk" })
    }

    fun cycleEnergy(text: String): String {
        val next = Energy.entries.getOrNull((energyOf(text)?.ordinal ?: -1) + 1)
        return replaceTag(text, ENERGY, next?.tag)
    }

    /** Düğme: yok → yarın → sonraki günler → altı gün sonrası → yok. */
    fun cycleDay(text: String, today: LocalDate): String {
        val found = findDay(text, today)
        val next = (found?.first ?: today).plusDays(1).takeIf { it <= today.plusDays(6) }
        val tag = when (next) {
            null -> null
            today.plusDays(1) -> "@yarın"
            else -> "@%02d.%02d".format(Locale.ROOT, next.dayOfMonth, next.monthValue)
        }
        val rest = when {
            found == null -> text
            found.second.last == text.lastIndex -> text.removeRange(found.second).trimEnd()
            else -> text.removeRange(found.second)
        }
        val moved = withTag(rest, tag)
        // Haftalık tekrar seçiliyse seçilen güne uyar.
        if (repeatOf(moved)?.weekday == null) return moved
        return replaceRepeat(moved) { Repeat((next ?: today).dayOfWeek).tag }
    }

    /** Düğme: yok → her gün → haftanın seçili günü → yok. */
    fun cycleRepeat(text: String, today: LocalDate, page: LocalDate = today): String {
        val old = repeatOf(text)
        val next = when {
            old == null -> Repeat(null)
            old.weekday == null -> Repeat((dayOf(text, today) ?: page).dayOfWeek)
            else -> null
        }
        return withTag(replaceRepeat(text) { "" }, next?.tag)
    }

    /** İmleç metnin sonunda kalacağı için, yazmaya devam edilebilsin diye etiket başa eklenir. */
    private fun replaceTag(text: String, tag: Regex, value: String?) = withTag(text.replace(tag, ""), value)

    private fun withTag(text: String, value: String?): String {
        val rest = text.replace(Regex(" {2,}"), " ").trimStart()
        return if (value == null) rest else "$value $rest"
    }

    private fun normalize(body: String) =
        oneLine(replaceRepeat(stripMoveId(oneLine(body)).replace(ENERGY) { toEnergy(it.groupValues[1]).tag }) { it.tag })

    private fun toEnergy(word: String) = when (word.first().lowercaseChar()) {
        'd' -> Energy.LOW
        'o' -> Energy.MEDIUM
        else -> Energy.HIGH
    }

    private fun oneLine(s: String) = s.replace(SPACES, " ").trim()

    /** 29 Şubat gibi günler için geçerli ilk yılı bulur; hiç var olmayan günlerde null. */
    private fun nextDate(day: Int, month: Int, today: LocalDate): LocalDate? =
        (0..8).firstNotNullOfOrNull { offset ->
            try {
                LocalDate.of(today.year + offset, month, day).takeIf { it >= today }
            } catch (_: DateTimeException) {
                null
            }
        }
}
