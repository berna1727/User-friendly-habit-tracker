package com.duzajanda.app.core

import java.time.DayOfWeek
import java.time.LocalDate

/** Tekrar kuralı; [weekday] null ise her gün, değilse haftanın o günü. */
data class Repeat(val weekday: DayOfWeek?) {
    /** Dosyaya yazılan etiket. */
    val tag: String get() = "@her" + (weekday?.let { NAMES[it.ordinal] } ?: "gün")

    val label: String get() = "Her " + (weekday?.let { NAMES[it.ordinal] } ?: "gün")

    fun matches(date: LocalDate) = weekday == null || date.dayOfWeek == weekday

    companion object {
        val NAMES = listOf("pazartesi", "salı", "çarşamba", "perşembe", "cuma", "cumartesi", "pazar")

        /** Türkçe karaktersiz ve büyük harfli yazımlar da geçerlidir. */
        fun of(word: String): Repeat? {
            val plain = plain(word)
            if (plain == "gun") return Repeat(null)
            val i = NAMES.indexOfFirst { plain(it) == plain }
            return if (i < 0) null else Repeat(DayOfWeek.of(i + 1))
        }

        private fun plain(word: String) = word.map {
            when (it) {
                'ü', 'Ü' -> 'u'
                'ı', 'I', 'İ' -> 'i'
                'ç', 'Ç' -> 'c'
                'ş', 'Ş' -> 's'
                else -> it.lowercaseChar()
            }
        }.joinToString("")
    }
}
