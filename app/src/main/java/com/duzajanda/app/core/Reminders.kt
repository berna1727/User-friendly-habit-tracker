package com.duzajanda.app.core

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

/** Saatle başlayan bir not ve takvimdeki zamanı. */
data class Reminder(val at: LocalDateTime, val text: String) {
    fun atMs(zone: ZoneId): Long = at.atZone(zone).toInstant().toEpochMilli()

    companion object {
        const val MINUTE = 60_000L

        /** Kesin alarm izni yoksa sistem 10 dakikayı aşan gecikme yapabilir; alarm bu kadar gecikse de haber verilir; daha eski saatler geçmiş sayılır. */
        const val GRACE = 30 * MINUTE

        fun of(date: LocalDate, entry: Entry): Reminder? {
            if (entry.kind != Kind.NOTE) return null
            return Syntax.clockOf(entry.body)?.let { Reminder(date.atTime(it), entry.title) }
        }
    }
}

/** Bir hatırlatmanın ne zaman haber vereceği ve verip vermediği. */
data class Planned(val reminder: Reminder, val ringMs: Long, val rung: Boolean)

/**
 * [previous] listesini dosyalardan okunan [found] ile günceller. Yeni görülen bir notta
 * haber verme anı geçmişse, saat henüz gelmediyse tam saatinde haber verilir.
 * [replan], süre ayarı veya saat dilimi değiştiğinde tüm anları yeniden hesaplatır.
 */
fun planReminders(
    previous: List<Planned>, found: List<Reminder>, lead: Int, now: Long, zone: ZoneId, replan: Boolean,
): List<Planned> {
    val old = previous.associateBy { it.reminder }
    return found.distinct().map { reminder ->
        val known = old[reminder]
        if (known != null && (known.rung || !replan)) return@map known
        val at = reminder.atMs(zone)
        val early = at - lead * Reminder.MINUTE
        Planned(reminder, if (early > now) early else at, rung = at <= now)
    }
}

/** Şimdi gösterilecekler. */
fun duePlans(plans: List<Planned>, now: Long, zone: ZoneId): List<Planned> =
    plans.filter { !it.rung && it.ringMs <= now && it.reminder.atMs(zone) > now - Reminder.GRACE }
