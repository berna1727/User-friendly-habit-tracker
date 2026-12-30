package com.duzajanda.app.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime

class SyntaxTest {
    private val today = LocalDate.of(2026, 12, 23)
    private fun input(s: String) = Syntax.parseInput(s, today)

    @Test fun `oneksiz metin gorev olur`() =
        assertEquals(NewLine(null, "- [ ] Süt al"), input("  Süt   al "))

    @Test fun `saatle baslayan metin capa olur`() {
        assertEquals("* 14:30 diş hekimi", input("14:30 diş hekimi")?.line)
        assertEquals(NewLine(today.plusDays(1), "* 9:15 toplantı"), input("@yarın 9:15 toplantı"))
        assertEquals("- [ ] 25:30 garip", input("25:30 garip")?.line)
    }

    @Test fun `yarin yalnizca isaretle taninir`() {
        listOf("@yarın", "@yarin", "@YARIN", "@Yarın").forEach {
            assertEquals(NewLine(today.plusDays(1), "- [ ] ara"), input("ara $it"))
        }
        assertEquals(NewLine(null, "- [ ] yarın için sunum hazırla"), input("yarın için sunum hazırla"))
    }

    @Test fun `gun ay cozulur gecmisse gelecek yila gider`() {
        assertEquals(LocalDate.of(2026, 12, 25), input("x @25.12")?.date)
        assertEquals(LocalDate.of(2027, 1, 5), input("x @5.1")?.date)
        assertEquals(today, input("x @23.12")?.date)
        assertEquals(LocalDate.of(2028, 2, 29), input("x @29.02")?.date)
    }

    @Test fun `gecersiz ifade metinde kalir`() {
        assertEquals(NewLine(null, "- [ ] x @99.99"), input("x @99.99"))
        assertEquals(NewLine(null, "- [ ] x @31.02"), input("x @31.02"))
    }

    @Test fun `enerji turkce ve buyuk harfle taninir`() {
        assertEquals("- [ ] x #yuksek", input("x #yüksek")?.line)
        assertEquals("- [ ] x #dusuk", input("x #DÜŞÜK")?.line)
    }

    @Test fun `bos veya yalniz etiket kaydedilmez`() =
        listOf("", "  ", "*", "- [ ]", "@yarın", "@25dk #orta").forEach { assertNull(it, input(it)) }

    @Test fun `elle yazilan sozdizimi korunur`() {
        assertEquals("- [ ] a", input("- [ ] a")?.line)
        assertEquals("- [x] a", input("-[X] a")?.line)
        assertEquals("* düşünce", input("* düşünce")?.line)
        assertEquals("- [ ] a b", input("a\nb")?.line)
    }

    @Test fun `satir ayristirilir`() {
        val e = Syntax.parse(0, "- [ ] Özet çıkar @25dk #yuksek ~a1b2c3")
        assertEquals(Kind.OPEN, e.kind)
        assertEquals("Özet çıkar", e.title)
        assertEquals(25, e.minutes)
        assertEquals(Energy.HIGH, e.energy)
        assertEquals(Kind.OTHER, Syntax.parse(0, "# başlık").kind)
        assertEquals(Kind.DROPPED, Syntax.parse(0, "- [-] x").kind)
    }

    @Test fun `dugmeler etiketi degistirir ve sonunda kaldirir`() {
        var t = "oku"
        val seen = (1..5).map { t = Syntax.cycleMinutes(t); Syntax.minutesOf(t) }
        assertEquals(listOf(5, 15, 25, 45, null), seen)
        assertEquals("oku", t)
        repeat(4) { t = Syntax.cycleEnergy(t) }
        assertEquals("oku", t)
    }

    @Test fun `gun siniri`() {
        assertEquals(today, agendaDay(LocalDateTime.of(2026, 12, 24, 3, 59), 4))
        assertEquals(today.plusDays(1), agendaDay(LocalDateTime.of(2026, 12, 24, 4, 0), 4))
    }

    @Test fun `gun dugmesi alti gunu dolasir`() {
        // 30.12.2026 çarşamba: yıl sınırını da geçer.
        val now = LocalDate.of(2026, 12, 30)
        val seen = generateSequence("su al") { Syntax.cycleDay(it, now) }.drop(1).take(7).toList()
        assertEquals(
            listOf("@yarın su al", "@01.01 su al", "@02.01 su al", "@03.01 su al", "@04.01 su al", "@05.01 su al", "su al"),
            seen,
        )
        assertEquals(LocalDate.of(2027, 1, 5), Syntax.parseInput(seen[5], now)?.date)
        assertEquals("elle yazılan tarih değişir", "@03.01 su al", Syntax.cycleDay("su al @02.01", now))
        assertEquals("uzak tarih kalkar", "su al", Syntax.cycleDay("su al @20.02", now))
        assertEquals("olmayan tarih metindir", "@yarın sürüm @45.13", Syntax.cycleDay("sürüm @45.13", now))
        assertEquals(NewLine(now.plusDays(1), "- [ ] sürüm @45.13"), Syntax.parseInput("@yarın sürüm @45.13", now))
    }

    @Test fun `kisa ve dusuk enerjili is`() {
        fun quick(body: String) = Syntax.parse(0, "- [ ] $body").quick
        assertEquals(listOf(true, true), listOf("çay @2dk #dusuk", "çay @5dk #dusuk").map(::quick))
        listOf("çay @15dk #dusuk", "çay #dusuk", "çay @2dk", "çay @2dk #orta").forEach { assertEquals(it, false, quick(it)) }
    }
}
