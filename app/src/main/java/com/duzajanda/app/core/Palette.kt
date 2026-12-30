package com.duzajanda.app.core

/** Seçilebilen renkler; açık zeminde ilk, koyu zeminde ikinci ton kullanılır. */
enum class Hue(val label: String, val light: Int, val dark: Int) {
    PURPLE("Mor", 0xAC92EC, 0x967BDC),
    BLUE("Mavi", 0x5E9BEB, 0x4A89DC),
    SKY("Gök", 0x4FC1E9, 0x3BAFDA),
    MINT("Nane", 0x48CFAD, 0x37BC9B),
    GRASS("Çimen", 0xA0D468, 0x8CC152),
    SUN("Güneş", 0xFFCE54, 0xF6BB42),
    ORANGE("Turuncu", 0xFB6E51, 0xE9573F),
    CORAL("Mercan", 0xED5565, 0xDA4453),
    PINK("Pembe", 0xEC87C0, 0xD772AD),
    GRAY("Gri", 0x656D78, 0xAAB2BD),
}

/** Ekranın bütün renkleri, 0xRRGGBB. Yazıların okunabilirliği PaletteTest ile denetlenir. */
data class Palette(
    val canvas: Int,
    val ink: Int,
    /** Düğme, işaretli kutu ve süre çubuğu. Açık zeminde yazı rengi olarak kullanılamayacak kadar soluktur. */
    val accent: Int,
    /** [accent] üstündeki yazı ve işaret. */
    val onAccent: Int,
    /** İkincil yazılar. */
    val muted: Int,
    /** Düğme, alan ve kutu çerçeveleri. */
    val frame: Int,
    /** Satırları ayıran ince çizgi; bilgi taşımaz. */
    val line: Int,
    /** Giriş balonunun içi. */
    val bubble: Int,
) {
    companion object {
        /** [hue] null ise renksiz, sade palet (Saf Metin). [tinted] zemine rengin hafif tonunu verir. */
        fun of(hue: Hue?, tinted: Boolean, dark: Boolean): Palette {
            val base = if (dark) 0x1A1A1A else 0xF6F7FA
            val ink = if (dark) 0xE6E9ED else 0x434A54
            val accent = if (hue == null) ink else if (dark) hue.dark else hue.light
            val canvas = if (tinted && hue != null) mix(accent, base, if (dark) 0.12 else 0.16) else base
            return Palette(
                canvas, ink, accent,
                onAccent = if (contrast(accent, 0x000000) >= contrast(accent, 0xFFFFFF)) {
                    if (dark) 0x000000 else 0x14161A
                } else 0xFFFFFF,
                muted = if (dark) 0xAAB2BD else 0x5A616B,
                frame = if (dark) 0x7F8794 else 0x757C88,
                line = mix(ink, canvas, if (dark) 0.16 else 0.14),
                bubble = if (dark) mix(ink, canvas, 0.06) else 0xFFFFFF,
            )
        }

        fun mix(a: Int, b: Int, share: Double): Int = listOf(16, 8, 0).fold(0) { sum, shift ->
            val value = (a shr shift and 255) * share + (b shr shift and 255) * (1 - share)
            sum or (Math.round(value).toInt() shl shift)
        }

        /** WCAG kontrast oranı. */
        fun contrast(a: Int, b: Int): Double {
            val (dark, light) = listOf(luminance(a), luminance(b)).sorted()
            return (light + 0.05) / (dark + 0.05)
        }

        private fun luminance(color: Int): Double {
            fun channel(shift: Int) = ((color shr shift and 255) / 255.0)
                .let { if (it <= 0.03928) it / 12.92 else Math.pow((it + 0.055) / 1.055, 2.4) }
            return 0.2126 * channel(16) + 0.7152 * channel(8) + 0.0722 * channel(0)
        }
    }
}
