package com.duzajanda.app.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.time.LocalDate

/** Seçilen klasör gibi davranır: yazma yarıda kesilebilir, klasör kaybolabilir. */
private class FakeFolder : TextFolder {
    val data = mutableMapOf<String, String>()
    val modified = mutableMapOf<String, Long>()
    var available = true
    val reads = mutableListOf<String>()

    /** Kaçıncı yazmanın kesileceği (0 = sıradaki) ve o ana kadar yazılan karakter. */
    var crashAt = -1
    var crashChars = 0
    var failNext = false

    class Crash : RuntimeException()

    private fun check() { if (!available) throw FolderUnavailable() }
    override fun files(): Map<String, Long> { check(); return data.keys.associateWith { modified[it] ?: 0 } }
    override fun read(name: String): String? { check(); reads += name; return data[name] }
    override fun write(name: String, text: String) {
        check()
        if (failNext) { failNext = false; throw IOException("dolu") }
        if (crashAt == 0) { crashAt = -1; data[name] = text.take(crashChars); throw Crash() }
        if (crashAt > 0) crashAt--
        data[name] = text
    }
}

class FolderTest {
    @get:Rule val tmp = TemporaryFolder()
    private val today = LocalDate.of(2026, 12, 23)
    private val yesterday = today.minusDays(1)
    private val page = "$today.txt"
    private lateinit var saf: FakeFolder
    private lateinit var localDir: File
    private var lost = false

    @Before fun setUp() {
        saf = FakeFolder()
        localDir = tmp.newFolder("ajanda")
    }

    private fun repo() = Repository(JournaledFolder(saf, File(tmp.root, "saf/pending")), File(tmp.root, "saf"))
    private fun store(chosen: Repository? = repo()) = NoteStore(localDir, tmp.root, chosen) { lost = it }
    private fun local(name: String = page) = File(localDir, name).takeIf { it.exists() }?.readText()

    @Test fun `klasore yazma her noktada kesilse de tamamlanir`() {
        val full = "- [ ] a\n- [ ] yeni\n"
        (0..full.length).forEach { cut ->
            saf.data[page] = "- [ ] a\n"
            saf.crashAt = 0
            saf.crashChars = cut
            try { repo().append(today, "- [ ] yeni"); fail() } catch (_: FakeFolder.Crash) {}
            assertEquals("kesilme: $cut", listOf("a", "yeni"), repo().day(today).map { it.body })
        }
    }

    @Test fun `supurme klasorde herhangi bir yazmada kesilse de kayip ve cift yok`() {
        listOf(0, 1, 2, 3).forEach { nth ->
            listOf(0, 5, 14).forEach { chars ->
                saf.data.clear()
                saf.data["$yesterday.txt"] = "- [ ] su\n- [ ] su\n- [x] ok\n"
                saf.data["${today.minusDays(2)}.txt"] = "- [ ] eski\n"
                saf.crashAt = nth
                saf.crashChars = chars
                try { repo().sweep(today, null); fail() } catch (_: FakeFolder.Crash) {}
                val fresh = repo()
                fresh.sweep(today, null)
                assertEquals("$nth/$chars", listOf("eski", "su", "su"), fresh.pool().map { it.body }.sorted())
                assertEquals("$nth/$chars", listOf("ok"), fresh.day(yesterday).map { it.body })
            }
        }
    }

    @Test fun `kesintiden sonra disarida duzenlenen dosya ezilmez`() {
        saf.data[page] = "- [ ] a\n- [ ] b\n"
        saf.crashAt = 0
        try { repo().append(today, "- [ ] yeni"); fail() } catch (_: FakeFolder.Crash) {}
        saf.data[page] = "- [ ] b\n- [ ] disaridan\n"
        assertEquals(setOf("b", "disaridan", "yeni"), repo().day(today).map { it.body }.toSet())
    }

    @Test fun `basarisiz yazma sonradan kendiliginden gerceklesmez`() {
        saf.failNext = true
        val r = repo()
        try { r.append(today, "- [ ] a"); fail() } catch (_: IOException) {}
        assertTrue(r.day(today).isEmpty())
    }

    @Test fun `klasor secilince notlar tasinir var olanlar korunur`() {
        val s = store(null)
        s.use { it.append(today, "- [ ] a"); it.append(today, "- [ ] ortak") }
        saf.data[page] = "- [ ] ortak\n- [ ] orada\n"
        var saved = false
        s.moveTo(repo()) { saved = true }
        assertTrue(saved)
        assertEquals("- [ ] ortak\n- [ ] orada\n- [ ] a\n", saf.data[page])
        assertNull("yerel kopya artık okunmaz", local())
        assertEquals("- [ ] a\n- [ ] ortak\n", File(tmp.root, "tasindi").walk().single { it.isFile }.readText())
        s.use { it.append(today, "- [ ] sonra") }
        assertTrue(saf.data[page]!!.endsWith("- [ ] sonra\n"))
    }

    @Test fun `tasima basarisizsa eski yerde kalinir`() {
        val s = store(null)
        s.use { it.append(today, "- [ ] a") }
        saf.available = false
        try { s.moveTo(repo()) { fail("kaydedilmemeli") }; fail() } catch (_: FolderUnavailable) {}
        assertEquals(listOf("a"), s.use { r -> r.day(today).map { it.body } })
    }

    @Test fun `tasima yarida kesilirse yeniden denenince cift olmaz`() {
        store(null).use { it.append(today, "- [ ] a"); it.append(yesterday, "- [ ] b") }
        saf.crashAt = 1
        try { store(null).moveTo(repo()) {}; fail() } catch (_: FakeFolder.Crash) {}
        store(null).moveTo(repo()) {}
        assertEquals("- [ ] a\n", saf.data[page])
        assertEquals("- [ ] b\n", saf.data["$yesterday.txt"])
    }

    @Test fun `erisim kaybolunca yeni kayitlar bekler donunce eklenir`() {
        saf.data[page] = "- [ ] eski\n"
        val s = store()
        s.use { it.day(today) }
        saf.available = false
        s.use { it.append(today, "- [ ] kayipken") }
        assertTrue(lost)
        assertEquals("- [ ] kayipken\n", local())
        saf.available = true
        s.use { it.append(today, "- [ ] hala yerel") }
        assertTrue("yeniden deneme istenene kadar yer değişmez", lost)
        s.retry()
        assertEquals(listOf("eski", "kayipken", "hala yerel"), s.use { r -> r.day(today).map { it.body } })
        assertFalse(lost)
        assertNull(local())
    }

    @Test fun `bekleyen kayitlar uygulama yeniden baslasa da aktarilir`() {
        val s = store()
        saf.available = false
        s.use { it.append(today, "- [ ] bekleyen") }
        saf.available = true
        assertEquals(listOf("bekleyen"), store().use { r -> r.day(today).map { it.body } })
    }

    @Test fun `erisim kaybinda saf metnin yalniz yeni satirlari kaydedilir`() {
        saf.data[page] = "- [ ] a\n- [ ] b\n"
        val s = store()
        val base = s.use { it.rawText(today) }
        saf.available = false
        s.use { it.saveRaw(today, base, "$base\n- [ ] c") }
        assertEquals("- [ ] c\n", local())
    }

    @Test fun `supurme eski ve degismemis dosyalari okumaz ama gelecekten geleni atlamaz`() {
        val at = 1_000L * 86_400_000
        val old = today.minusDays(30)
        saf.data["$old.txt"] = "- [ ] eskiden\n"; saf.modified["$old.txt"] = at - 5 * 86_400_000L
        saf.data["$yesterday.txt"] = "- [ ] onceden yazilmis\n"; saf.modified["$yesterday.txt"] = at - 5 * 86_400_000L
        val edited = today.minusDays(20)
        saf.data["$edited.txt"] = "- [ ] yeni eklenen\n"; saf.modified["$edited.txt"] = at + 1
        val r = repo()
        r.sweep(today, null, SweepMark(yesterday, at))
        assertEquals(setOf("onceden yazilmis", "yeni eklenen"), r.pool().map { it.body }.toSet())
        assertFalse(saf.reads.contains("$old.txt"))
    }

    @Test fun `baska dosyalara dokunulmaz`() {
        saf.data["alisveris.txt"] = "x"
        saf.data["2026-13-45.txt"] = "- [ ] y\n"
        val s = store(null)
        s.use { it.append(today, "- [ ] a") }
        s.moveTo(repo()) {}
        s.use { it.sweep(today.plusDays(1), null) }
        assertEquals("x", saf.data["alisveris.txt"])
        assertEquals("- [ ] y\n", saf.data["2026-13-45.txt"])
    }

    @Test fun `filtre etiketsizleri gizlemez`() {
        val all = listOf("- [ ] a #dusuk", "- [ ] b #yuksek", "- [ ] c", "* 14:30 d").mapIndexed(Syntax::parse)
        val f = filterByEnergy(all, Energy.LOW)
        assertEquals(listOf("a", "14:30 d"), f.main.map { it.title })
        assertEquals(listOf("c"), f.untagged.map { it.title })
        assertEquals(all, filterByEnergy(all, null).main)
    }

    @Test fun `oneri filtreye uyar ve ayni seyi tekrarlamaz`() {
        val pool = listOf("- [ ] a #dusuk", "- [ ] b #dusuk", "- [ ] c").mapIndexed(Syntax::parse)
        repeat(20) { assertEquals("b", pickOne(pool, Energy.LOW, pool[0])!!.title) }
        assertEquals("tek seçenek yine gelir", "c", pickOne(listOf(pool[2]), null, pool[2])!!.title)
        assertNull(pickOne(pool, Energy.HIGH, null))
    }

    @Test fun `not goreve cevrilir`() {
        val note = Syntax.parse(3, "* Ali'yi ara #dusuk ~a1b2c3")
        assertEquals("- [ ] Ali'yi ara #dusuk", Syntax.withKind(note, Kind.OPEN))
        assertEquals("odakta yazılan da görevdir", "- [ ] Ali'yi ara", Syntax.parseInput(" Ali'yi  ara ", java.time.LocalDate.of(2026, 12, 30))?.line)
    }
}
