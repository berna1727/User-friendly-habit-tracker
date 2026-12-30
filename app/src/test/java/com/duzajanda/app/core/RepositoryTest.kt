package com.duzajanda.app.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.time.LocalDate

class RepositoryTest {
    @get:Rule val tmp = TemporaryFolder()
    private val today = LocalDate.of(2026, 12, 23)
    private lateinit var dir: File
    private lateinit var repo: Repository

    private class Crash : RuntimeException()

    @Before fun setUp() {
        dir = tmp.newFolder("ajanda")
        repo = open()
    }

    private fun open() = Repository(dir, tmp.root)
    private fun put(date: LocalDate, text: String) = File(dir, "$date.txt").writeText(text)
    private fun poolTitles(r: Repository = repo) = r.pool().map { it.body }
    private fun dayBodies(date: LocalDate, r: Repository = repo) = r.day(date).map { it.body }

    @Test fun `ekle duzenle sil`() {
        repo.append(today, "- [ ] a")
        repo.append(today, "- [ ] b")
        val a = repo.day(today)[0]
        repo.replace(today, a, "- [x] a")
        assertEquals("- [x] a\n- [ ] b\n", File(dir, "$today.txt").readText())
        repo.replace(today, repo.day(today)[1], null)
        assertEquals(listOf("a"), dayBodies(today))
        assertNull("eski satır artık yok", repo.replace(today, a, "z"))
    }

    @Test fun `haftanin kalani pazara kadar acik gorevler ve saatli notlar`() {
        // 23.12.2026 çarşamba, 27.12.2026 pazar.
        put(today, "- [ ] bugün\n")
        put(today.plusDays(4), "- [ ] pazar\n* 14:30 dişçi\n")
        put(today.plusDays(1), "* not\n- [x] biten\n- [ ] yarın\n")
        put(today.plusDays(5), "- [ ] gelecek pazartesi\n")
        val week = repo.restOfWeek(today)
        assertEquals(listOf("yarın", "pazar", "14:30 dişçi"), week.map { it.entry.body })
        assertEquals(listOf(today.plusDays(1), today.plusDays(4), today.plusDays(4)), week.map { it.date })
        // Satır numarası dosyadakiyle aynı olmalı ki doğru satır işaretlensin.
        repo.replace(week[0].date, week[0].entry, "- [x] yarın")
        assertEquals(listOf("pazar", "14:30 dişçi"), repo.restOfWeek(today).map { it.entry.body })
        assertTrue("pazar günü liste boş", repo.restOfWeek(today.plusDays(4)).isEmpty())
    }

    @Test fun `uc gunluk aradan sonra hepsi supurulur`() {
        (1L..3L).forEach { put(today.minusDays(it), "- [ ] g$it\n- [x] bitti$it\n* not$it\n") }
        put(today, "- [ ] bugün\n")
        put(today.plusDays(1), "- [ ] yarın\n")
        repo.sweep(today, null)
        assertEquals(setOf("g1", "g2", "g3"), poolTitles().toSet())
        assertEquals(3, poolTitles().size)
        assertEquals(listOf("bitti1", "not1"), dayBodies(today.minusDays(1)))
        assertEquals(listOf("bugün"), dayBodies(today))
        assertEquals(listOf("yarın"), dayBodies(today.plusDays(1)))
        assertNull("ikinci süpürme iş yapmaz", repo.sweep(today, null))
    }

    @Test fun `odaktaki gorev yerinde kalir`() {
        val y = today.minusDays(1)
        put(y, "- [ ] odak\n- [ ] diğer\n- [ ] odak\n")
        repo.sweep(today, ActiveTask(y, "- [ ] odak"))
        assertEquals(listOf("odak"), dayBodies(y))
        assertEquals(listOf("diğer", "odak"), poolTitles())
    }

    @Test fun `supurme her adimda kesilse de kayip ve cift yok`() {
        listOf("journal", "target", "source").forEach { step ->
            dir.listFiles()!!.forEach { it.delete() }
            // Aynı metinli satırlar özellikle var.
            put(today.minusDays(1), "- [ ] su\n- [ ] su\n- [x] ok\n")
            put(today.minusDays(2), "- [ ] eski\n")
            val dying = open().apply { checkpoint = { if (it == step) throw Crash() } }
            try { dying.sweep(today, null); fail() } catch (_: Crash) {}
            val fresh = open()
            fresh.sweep(today, null)
            assertEquals(step, listOf("eski", "su", "su"), poolTitles(fresh).sorted())
            assertEquals(step, listOf("ok"), dayBodies(today.minusDays(1), fresh))
            assertFalse(File(tmp.root, "move_journal.txt").exists())
        }
    }

    @Test fun `havuzdan alma kesilse de ayni metinli digeri kalir`() {
        listOf("journal", "target", "source").forEach { step ->
            dir.listFiles()!!.forEach { it.delete() }
            File(dir, "havuz.txt").writeText("- [ ] su\n- [ ] su\n")
            val dying = open().apply { checkpoint = { if (it == step) throw Crash() } }
            try { dying.takeToDay(dying.pool()[0], today); fail() } catch (_: Crash) {}
            val fresh = open()
            assertEquals(step, listOf("su"), dayBodies(today, fresh))
            assertEquals(step, listOf("su"), poolTitles(fresh))
        }
    }

    @Test fun `gidis donus kimlik biriktirmez`() {
        put(today.minusDays(1), "- [ ] a @5dk\n")
        repo.sweep(today, null)
        repo.takeToDay(repo.pool()[0], today)
        repo.sweep(today.plusDays(1), null)
        assertEquals("a @5dk", repo.pool()[0].body)
        assertTrue(File(dir, "havuz.txt").readText().matches(Regex("""- \[ ] a @5dk ~[0-9a-f]{6}\n""")))
    }

    @Test fun `birakilan madde dosyada kalir`() {
        File(dir, "havuz.txt").writeText("- [ ] a\n")
        repo.drop(repo.pool()[0])
        assertTrue(repo.pool().isEmpty())
        assertEquals("- [-] a\n", File(dir, "havuz.txt").readText())
    }

    @Test fun `geri al eski hale dondurur degismisse dokunmaz`() {
        put(today.minusDays(1), "- [ ] a\n")
        val undo = repo.sweep(today, null)!!
        assertTrue(repo.undo(undo))
        assertEquals(listOf("a"), dayBodies(today.minusDays(1)))
        assertTrue(repo.pool().isEmpty())
        val add = repo.append(today, "- [ ] x")
        repo.append(today, "- [ ] y")
        assertFalse(repo.undo(add))
        assertEquals(listOf("x", "y"), dayBodies(today))
    }

    @Test fun `tamamla`() {
        repo.append(today, "- [ ] a")
        assertNotNull(repo.completeTask(ActiveTask(today, "- [ ] a")))
        assertEquals(Kind.DONE, repo.day(today)[0].kind)
        assertNull(repo.completeTask(ActiveTask(today, "- [ ] a")))
    }

    @Test fun `saf metin araya giren degisikligi ezmez`() {
        put(today, "- [ ] a\n- [ ] b\n")
        val base = repo.rawText(today)
        repo.append(today, "- [ ] yeni")
        repo.replace(today, repo.day(today)[0], null)
        val saved = repo.saveRaw(today, base, "$base\n# elle")
        assertEquals("- [ ] b\n# elle\n- [ ] yeni", saved)
        assertEquals(saved, repo.rawText(today))
    }

    @Test fun `bos satirlar ve taninmayan satirlar korunur`() {
        put(today, "# başlık\n\n- [ ] a\n")
        repo.append(today, "- [ ] b")
        assertEquals("# başlık\n\n- [ ] a\n- [ ] b\n", File(dir, "$today.txt").readText())
    }

    @Test fun `erteleme ve havuza gonderme duzenlemeyi de tasir`() {
        put(today, "- [ ] a\n- [ ] rapor\n* 14:30 dişçi\n")
        val tomorrow = today.plusDays(1)
        val undo = repo.moveLine(today, repo.day(today)[1], "- [ ] rapor @25dk", tomorrow)!!
        assertEquals(listOf("a", "14:30 dişçi"), dayBodies(today))
        assertEquals(listOf("rapor @25dk"), dayBodies(tomorrow))
        assertTrue(repo.undo(undo))
        assertEquals("- [ ] a\n- [ ] rapor\n* 14:30 dişçi\n", File(dir, "$today.txt").readText())
        assertTrue(dayBodies(tomorrow).isEmpty())

        val old = repo.day(today)[0]
        repo.moveLine(today, old, old.raw, null)
        assertEquals(listOf("a"), poolTitles())
        assertNull("satır artık yok", repo.moveLine(today, old, old.raw, null))
        assertEquals(listOf("a"), poolTitles())
    }
}
