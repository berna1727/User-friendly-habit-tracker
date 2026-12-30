package com.duzajanda.app.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

class ReminderTest {
    @get:Rule val tmp = TemporaryFolder()
    private val zone = ZoneId.of("Europe/Istanbul")
    private val day = LocalDate.of(2026, 12, 30)

    private fun ms(hour: Int, minute: Int, date: LocalDate = day) =
        date.atTime(hour, minute).atZone(zone).toInstant().toEpochMilli()

    private fun parse(line: String) = Reminder.of(day, Syntax.parse(0, line))
    private val dentist = Reminder(day.atTime(14, 30), "14:30 dişçi")

    @Test fun `yalnizca saatle baslayan notlar`() {
        assertEquals(dentist, parse("* 14:30 dişçi"))
        assertEquals("9:05 ilaç", parse("* @5dk 9:05 ilaç")?.text)
        listOf("* dişçi 14:30", "- [ ] 14:30 dişçi", "* 25:00 olmaz", "* 14:3 olmaz", "* düz not").forEach { assertNull(it, parse(it)) }
    }

    @Test fun `etiket basta olsa da saatli yazi nottur`() {
        assertEquals("* @5dk 14:30 ara", Syntax.parseInput("@yarın @5dk 14:30 ara", day)?.line)
    }

    private var plans = emptyList<Planned>()

    /** Yöneticinin yaptığını yapar: listeyi günceller, zamanı gelenleri bir kez döndürür. */
    private fun tick(now: Long, found: List<Reminder> = listOf(dentist), lead: Int = 15, replan: Boolean = false): List<String> {
        plans = planReminders(plans, found, lead, now, zone, replan)
        val due = duePlans(plans, now, zone)
        plans = plans.map { if (it.ringMs <= now) it.copy(rung = true) else it }
        return due.map { it.reminder.text }
    }

    @Test fun `zamani gelince bir kez haber verilir`() {
        assertTrue(tick(ms(9, 0)).isEmpty())
        assertTrue("erken", tick(ms(14, 14)).isEmpty())
        assertEquals(listOf("14:30 dişçi"), tick(ms(14, 15)))
        assertTrue("ikinci kez değil", tick(ms(14, 16)).isEmpty())
        assertTrue("saatinde yeniden değil", tick(ms(14, 30)).isEmpty())
    }

    @Test fun `gec yazilan not tam saatinde haber verir`() {
        assertTrue("yazarken değil", tick(ms(14, 20)).isEmpty())
        assertTrue(tick(ms(14, 29)).isEmpty())
        assertEquals(listOf("14:30 dişçi"), tick(ms(14, 30)))
        plans = emptyList()
        assertTrue("geçmiş saat", tick(ms(14, 31)).isEmpty())
        assertTrue(tick(ms(14, 32)).isEmpty())
    }

    @Test fun `telefon kapaliyken kacan hatirlatma`() {
        tick(ms(13, 0))
        assertEquals(1, tick(ms(14, 25)).size)
        plans = emptyList(); tick(ms(13, 0))
        assertEquals("az gecikti", 1, tick(ms(14, 55)).size)
        plans = emptyList(); tick(ms(13, 0))
        assertTrue("çok geç", tick(ms(15, 1)).isEmpty())
    }

    @Test fun `sure ayari degisince`() {
        tick(ms(13, 45))
        assertTrue(tick(ms(13, 46), lead = 60, replan = true).isEmpty())
        assertEquals("60 dk öncesi geçti, saatinde", ms(14, 30), plans.single().ringMs)
        plans = emptyList(); tick(ms(14, 0)); tick(ms(14, 15))
        assertTrue("haber verilmiş olan yinelenmez", tick(ms(14, 26), lead = 5, replan = true).isEmpty())
        assertTrue(tick(ms(14, 30), lead = 5).isEmpty())
    }

    @Test fun `silinen not haber vermez ve gece yarisi`() {
        tick(ms(14, 0))
        assertTrue(tick(ms(14, 15), found = emptyList()).isEmpty())
        val newYear = Reminder(LocalDateTime.of(2027, 1, 1, 0, 10), "yılbaşı")
        tick(ms(15, 0), listOf(newYear))
        assertEquals(ms(23, 55, day.plusDays(1)), plans.single().ringMs)
    }

    @Test fun `dosyalardan gelecekteki saatler okunur`() {
        val dir = tmp.newFolder("ajanda")
        fun put(name: String, text: String) = File(dir, name).writeText(text)
        put("2026-12-29.txt", "* 10:00 dün\n")
        put("2026-12-30.txt", "- [ ] iş\n* 14:30 dişçi\n")
        put("2027-03-01.txt", "* 08:00 uçak\n")
        put("havuz.txt", "* 09:00 havuzda\n")
        put("2027-13-40.txt", "* 09:00 olmayan gün\n")
        put("notlar.txt", "* 09:00 başka dosya\n")
        assertEquals(listOf("14:30 dişçi", "08:00 uçak"), Repository(dir, tmp.root).reminders(day, null).sortedBy { it.at }.map { it.text })
    }
}
