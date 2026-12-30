package com.duzajanda.app.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.time.DayOfWeek
import java.time.LocalDate

class RepeatTest {
    @get:Rule val tmp = TemporaryFolder()
    /** Çarşamba. */
    private val today = LocalDate.of(2026, 12, 30)
    private lateinit var dir: File
    private lateinit var repo: Repository

    @Before fun setUp() {
        dir = tmp.newFolder("ajanda")
        repo = Repository(dir, tmp.root)
    }

    private fun text(name: String) = File(dir, name).takeIf { it.exists() }?.readText().orEmpty()
    private fun bodies(date: LocalDate) = repo.day(date).map { it.body }

    @Test fun `etiket cozulur`() {
        listOf("@hergün", "@hergun", "@HERGÜN", "@her gün").forEach { assertEquals(it, Repeat(null), Syntax.repeatOf("ilaç $it")) }
        listOf("@hersalı", "@hersali", "@HERSALI", "@Her Salı").forEach { assertEquals(it, Repeat(DayOfWeek.TUESDAY), Syntax.repeatOf("$it çöp")) }
        assertEquals(Repeat(DayOfWeek.SATURDAY), Syntax.repeatOf("@hercumartesi temizlik"))
        listOf("her gün ilaç", "@herkes gelsin", "@hergünkü", "a@hergün").forEach { assertNull(it, Syntax.repeatOf(it)) }
        assertEquals("ilaç", Syntax.parse(0, "- [ ] @hergün ilaç").title)
        assertEquals("@herkes gelsin", Syntax.parse(0, "- [ ] @herkes gelsin").title)
        assertEquals("- [ ] ilaç @hergün", Syntax.parseInput("ilaç @HER GUN", today)?.line)
        assertEquals("* @hergün 9:00 ilaç", Syntax.parseInput("@hergün 9:00 ilaç", today)?.line)
        assertNull("yalnızca etiket", Syntax.parseInput("@hergün", today))
    }

    @Test fun `dugme ve secili gun`() {
        val daily = Syntax.cycleRepeat("çöp", today)
        assertEquals("@hergün çöp", daily)
        val weekly = Syntax.cycleRepeat(daily, today)
        assertEquals("@herçarşamba çöp", weekly)
        assertEquals("çöp", Syntax.cycleRepeat(weekly, today))
        // Gün düğmesi haftalık tekrarın gününü de taşır.
        assertEquals("@yarın @herperşembe çöp", Syntax.cycleDay(weekly, today))
        assertEquals("@hercuma @01.01 çöp", Syntax.cycleRepeat("@hergün @01.01 çöp", today))
        assertEquals("@yarın @hergün çöp", Syntax.cycleDay(daily, today))
    }

    @Test fun `her gun bir kez yazilir`() {
        repo.addRepeat("- [ ] ilaç @hergün", today)
        repo.addRepeat("- [ ] çöp @herperşembe", null)
        repo.writeRepeats(today)
        assertEquals("ikinci kez yazılmaz", listOf("ilaç @hergün"), bodies(today))
        repo.replace(today, repo.day(today)[0], "- [x] ilaç @hergün")
        repo.writeRepeats(today)
        assertEquals("biten yeniden açılmaz", "- [x] ilaç @hergün\n", text("$today.txt"))
        repo.writeRepeats(today.plusDays(1))
        assertEquals(listOf("ilaç @hergün", "çöp @herperşembe"), bodies(today.plusDays(1)))
        assertEquals("- [ ] ilaç @hergün\n- [ ] çöp @herperşembe\n", text("tekrar.txt"))
    }

    @Test fun `yapilmayan tekrar havuza yigilmaz`() {
        repo.addRepeat("- [ ] ilaç @hergün", today)
        repo.append(today, "- [ ] kargo")
        repo.sweep(today.plusDays(3), null)
        assertEquals(listOf("kargo"), repo.pool().map { it.body })
        assertEquals(listOf("ilaç @hergün"), bodies(today))
    }

    @Test fun `ekleme geri alinir ve durdurulur`() {
        val undo = repo.addRepeat("- [ ] ilaç @hergün", today)
        assertTrue(repo.undo(undo))
        assertTrue(repo.repeats().isEmpty() && repo.day(today).isEmpty())
        repo.addRepeat("- [ ] ilaç @hergün", today)
        repo.stopRepeat("ilaç @hergün")
        repo.writeRepeats(today.plusDays(1))
        assertTrue(repo.day(today.plusDays(1)).isEmpty())
        assertEquals("bugünkü satır kalır", listOf("ilaç @hergün"), bodies(today))
        assertNull(repo.stopRepeat("ilaç @hergün"))
    }

    @Test fun `duzenlerken etiket yazmak kurali degistirir`() {
        repo.append(today, "- [ ] çöp")
        val undo = repo.replace(today, repo.day(today)[0], "- [ ] çöp @hergün")!!
        assertEquals(listOf("çöp @hergün"), repo.repeats().map { it.body })
        repo.replace(today, repo.day(today)[0], "- [ ] çöp @hercuma")
        assertEquals(listOf("çöp @hercuma"), repo.repeats().map { it.body })
        assertFalse("dosya değişti", repo.undo(undo))
    }

    @Test fun `tekrarin hatirlatmasi sayfa yazilmadan bilinir`() {
        repo.addRepeat("* 09:00 ilaç @hergün", today)
        val all = repo.reminders(today, written = today)
        assertEquals(8, all.size)
        assertEquals(today.atTime(9, 0), all.minOf { it.at })
        repo.replace(today, repo.day(today)[0], null)
        assertEquals("bugün silindi", today.plusDays(1).atTime(9, 0), repo.reminders(today, written = today).minOf { it.at })
    }

    @Test fun `kurallar yeni klasore tasinir`() {
        repo.addRepeat("- [ ] ilaç @hergün", null)
        val next = Repository(tmp.newFolder("yeni"), tmp.newFolder("ozel"))
        next.importFrom(repo); next.importFrom(repo)
        assertEquals(listOf("ilaç @hergün"), next.repeats().map { it.body })
    }
}
