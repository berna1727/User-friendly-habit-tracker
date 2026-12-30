package com.duzajanda.app.core

import java.time.LocalDate
import java.time.LocalDateTime

/** Süre saniye sayarak değil, bitiş anı (epoch ms) saklanarak tutulur. */
data class FocusTimer(
    val task: ActiveTask,
    val title: String,
    val totalMs: Long,
    /** Çalışıyorsa bitiş anı; duraklatıldıysa null. */
    val endAt: Long?,
    val pausedMs: Long = 0,
    val warned: Boolean = false,
    /** İsteğe bağlı "ilk küçük adım". */
    val step: String? = null,
) {
    val running get() = endAt != null

    fun remaining(now: Long): Long = (endAt?.minus(now) ?: pausedMs).coerceIn(0, totalMs)
    fun finished(now: Long) = remaining(now) == 0L

    /** Bitişten ne kadar önce uyarılacağı; 5 dakikadan kısa sürelerde uyarı yok. */
    val warningLeadMs: Long?
        get() = if (totalMs < 5 * MINUTE) null else minOf(totalMs / 5, 10 * MINUTE)

    fun shouldWarn(now: Long): Boolean {
        val lead = warningLeadMs ?: return false
        return running && !warned && remaining(now) in 1..lead
    }

    fun pause(now: Long) = if (running) copy(endAt = null, pausedMs = remaining(now)) else this
    fun resume(now: Long) = if (running) this else copy(endAt = now + pausedMs)
    fun extend(now: Long, minutes: Int) =
        copy(totalMs = minutes * MINUTE, endAt = now + minutes * MINUTE, pausedMs = 0, warned = false)

    companion object {
        const val MINUTE = 60_000L
        const val DEFAULT_MINUTES = 25

        fun start(task: ActiveTask, title: String, minutes: Int, now: Long, step: String? = null) =
            FocusTimer(task, title, minutes * MINUTE, now + minutes * MINUTE, step = step)
    }
}

/** 04:00 sınırında 03:59 hâlâ önceki gündür. */
fun agendaDay(now: LocalDateTime, startHour: Int): LocalDate = now.minusHours(startHour.toLong()).toLocalDate()
