package com.duzajanda.app

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.duzajanda.app.core.Hue
import com.duzajanda.app.core.Repository
import java.io.File
import java.io.IOException
import java.time.LocalDate
import java.time.format.DateTimeParseException
import org.json.JSONException
import org.json.JSONObject

enum class Font(val label: String) { MONO("Daktilo"), SANS("Düz"), SERIF("Kitap") }

enum class TextScale(val label: String, val factor: Float) { SMALL("Küçük", 0.9f), NORMAL("Orta", 1f), LARGE("Büyük", 1.2f) }

enum class Tone(val label: String) { SYSTEM("Sistem"), LIGHT("Açık"), DARK("Koyu") }

data class Settings(
    val rawMode: Boolean = false,
    val keyboardOnOpen: Boolean = true,
    val vibration: Boolean = true,
    val dayStartHour: Int = 4,
    /** Saatli nottan kaç dakika önce haber verilir; 0 tam saatinde, -1 kapalı. */
    val remindBefore: Int = 15,
    val tone: Tone = Tone.SYSTEM,
    val hue: Hue = Hue.PURPLE,
    /** Sayfa zemini seçilen rengin hafif tonunu alır. */
    val tinted: Boolean = true,
    val font: Font = Font.MONO,
    val textScale: TextScale = TextScale.NORMAL,
    val askedNotifications: Boolean = false,
    /** Aynı gün içinde yeniden süpürmemek için; böylece "Geri al" kalıcı olur. */
    val lastSweep: LocalDate? = null,
    val lastSweepAt: Long = 0,
    /** Tekrarların sayfaya en son yazıldığı gün; silinen satır aynı gün geri gelmez. */
    val lastRepeat: LocalDate? = null,
    /** Seçilen klasörün adresi; null ise notlar uygulamanın içinde. */
    val folder: String? = null,
    val folderName: String? = null,
)

class SettingsStore(private val file: File) {
    var value by mutableStateOf(load())
        private set

    @Synchronized
    fun update(change: (Settings) -> Settings) {
        value = change(value)
        val json = JSONObject()
            .put("rawMode", value.rawMode)
            .put("keyboardOnOpen", value.keyboardOnOpen)
            .put("vibration", value.vibration)
            .put("dayStartHour", value.dayStartHour)
            .put("remindBefore", value.remindBefore)
            .put("tone", value.tone.name)
            .put("hue", value.hue.name)
            .put("tinted", value.tinted)
            .put("font", value.font.name)
            .put("textScale", value.textScale.name)
            .put("askedNotifications", value.askedNotifications)
            .put("lastSweep", value.lastSweep?.toString())
            .put("lastSweepAt", value.lastSweepAt)
            .put("lastRepeat", value.lastRepeat?.toString())
            .put("folder", value.folder)
            .put("folderName", value.folderName)
        try {
            Repository.atomicWrite(file, json.toString(2))
        } catch (_: IOException) {
            // Ayar bu oturumda geçerli kalır; bir sonraki değişiklikte yeniden yazılır.
        }
    }

    private fun load(): Settings {
        val d = Settings()
        if (!file.exists()) return d
        return try {
            val j = JSONObject(file.readText())
            Settings(
                rawMode = j.optBoolean("rawMode", d.rawMode),
                keyboardOnOpen = j.optBoolean("keyboardOnOpen", d.keyboardOnOpen),
                vibration = j.optBoolean("vibration", d.vibration),
                dayStartHour = j.optInt("dayStartHour", d.dayStartHour).coerceIn(0, 12),
                remindBefore = j.optInt("remindBefore", d.remindBefore).coerceIn(-1, 60),
                tone = Tone.entries.firstOrNull { it.name == j.optString("tone") } ?: d.tone,
                hue = Hue.entries.firstOrNull { it.name == j.optString("hue") } ?: d.hue,
                tinted = j.optBoolean("tinted", d.tinted),
                font = Font.entries.firstOrNull { it.name == j.optString("font") } ?: d.font,
                textScale = TextScale.entries.firstOrNull { it.name == j.optString("textScale") } ?: d.textScale,
                askedNotifications = j.optBoolean("askedNotifications"),
                lastSweep = j.optString("lastSweep").ifEmpty { null }?.let(LocalDate::parse),
                lastSweepAt = j.optLong("lastSweepAt"),
                lastRepeat = j.optString("lastRepeat").ifEmpty { null }?.let(LocalDate::parse),
                folder = j.optString("folder").ifEmpty { null },
                folderName = j.optString("folderName").ifEmpty { null },
            )
        } catch (_: JSONException) {
            d
        } catch (_: DateTimeParseException) {
            d
        } catch (_: IOException) {
            d
        }
    }
}
