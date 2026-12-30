package com.duzajanda.app.core

import kotlin.random.Random

/** Enerji filtresinin sonucu; etiketsiz görevler gizlenmez, ayrı bölümde gösterilir. */
data class Filtered(val main: List<Entry>, val untagged: List<Entry>)

fun filterByEnergy(entries: List<Entry>, energy: Energy?): Filtered {
    if (energy == null) return Filtered(entries, emptyList())
    fun isTask(e: Entry) = e.kind == Kind.OPEN || e.kind == Kind.DONE
    return Filtered(
        entries.filter { !isTask(it) || it.energy == energy },
        entries.filter { isTask(it) && it.energy == null },
    )
}

/** Havuzdan tek görev önerir; başka seçenek varsa [previous] yeniden gelmez. */
fun pickOne(pool: List<Entry>, energy: Energy?, previous: Entry?, random: Random = Random): Entry? {
    val fitting = pool.filter { energy == null || it.energy == energy }
    return (fitting.filter { it.raw != previous?.raw }.ifEmpty { fitting }).randomOrNull(random)
}
