package com.duzajanda.app.core

import com.duzajanda.app.core.Palette.Companion.contrast
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PaletteTest {
    @Test fun `her renk her zeminde okunur`() {
        for (hue in Hue.entries + null) for (tinted in listOf(true, false)) for (dark in listOf(true, false)) {
            val p = Palette.of(hue, tinted, dark)
            fun check(what: String, a: Int, b: Int, least: Double) =
                assertTrue("$hue renkli=$tinted koyu=$dark $what: ${contrast(a, b)}", contrast(a, b) >= least)
            check("yazı", p.ink, p.canvas, 6.5)
            check("soluk yazı", p.muted, p.canvas, 4.5)
            check("balonda yazı", p.ink, p.bubble, 6.5)
            check("balonda soluk yazı", p.muted, p.bubble, 4.5)
            check("düğme yazısı", p.onAccent, p.accent, 4.5)
            check("çerçeve", p.frame, p.canvas, 3.0)
        }
    }

    @Test fun `kontrast ve karisim`() {
        assertEquals(21.0, contrast(0xFFFFFF, 0x000000), 0.01)
        assertEquals(0x7F7F7F + 0x010101, Palette.mix(0xFFFFFF, 0x000000, 0.5))
    }
}
