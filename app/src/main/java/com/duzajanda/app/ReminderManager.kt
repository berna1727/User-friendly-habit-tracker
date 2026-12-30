package com.duzajanda.app

import android.Manifest
import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.duzajanda.app.core.Planned
import com.duzajanda.app.core.Reminder
import com.duzajanda.app.core.Repository
import com.duzajanda.app.core.duePlans
import com.duzajanda.app.core.planReminders
import java.io.File
import java.io.IOException
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeParseException
import kotlin.concurrent.thread
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/**
 * Saatle başlayan notların hatırlatmaları. Yalnızca sıradaki için alarm kurulur;
 * çaldığında notlar yeniden okunur, böylece silinen veya değişen not hatırlatılmaz.
 */
class ReminderManager(
    private val context: Context,
    private val settings: SettingsStore,
    private val timer: TimerManager,
    private val file: File,
    /** Notları okur; seçilen klasöre ulaşılamıyorsa ikinci değer false olur. */
    private val read: (LocalDate) -> Pair<List<Reminder>, Boolean>,
) {
    private val notifications = NotificationManagerCompat.from(context)

    private var plans = emptyList<Planned>()
    private var lead = 0
    private var zone = ""

    /** Henüz haber verilmemiş notlar ve haber verme anları; satırın altında gösterilir. */
    var rings by mutableStateOf(emptyMap<Reminder, Long>()); private set

    init {
        // Sesi yoktur; kullanıcı isterse sistem ayarından ses verebilir. Titreşimi uygulamanın ayarı belirler.
        notifications.createNotificationChannel(
            NotificationChannelCompat.Builder(CHANNEL, NotificationManagerCompat.IMPORTANCE_DEFAULT)
                .setName("Hatırlatmalar").setSound(null, null).setVibrationEnabled(false).build()
        )
        load()
    }

    /** Notları okur, zamanı gelenleri gösterir ve sıradaki alarmı kurar. */
    @Synchronized
    fun update() {
        val now = System.currentTimeMillis()
        val here = ZoneId.systemDefault()
        val before = settings.value.remindBefore
        val last = plans.map { it.reminder }
        val found = try {
            val (list, complete) = read(LocalDate.now())
            // Klasöre ulaşılamıyorsa son bilinen liste de geçerlidir.
            if (complete) list else list + last
        } catch (_: IOException) {
            last
        }
        plans = if (before < 0) emptyList()
        else planReminders(plans, found, before, now, here, replan = before != lead || here.id != zone)
        lead = before
        zone = here.id
        val due = duePlans(plans, now, here)
        due.forEach { show(it.reminder, now, here) }
        if (due.isNotEmpty() && timer.notificationsAllowed) timer.vibrate(250)
        plans = plans.map { if (it.ringMs <= now) it.copy(rung = true) else it }
        val waiting = plans.filter { !it.rung }
        val next = waiting.minOfOrNull { it.ringMs }
        if (next != null) timer.schedule(next, ::alarm) else timer.cancel(::alarm)
        rings = if (timer.notificationsAllowed) waiting.associate { it.reminder to it.ringMs } else emptyMap()
        save()
    }

    private fun alarm(spare: Int) = PendingIntent.getBroadcast(
        context, spare, Intent(context, ReminderReceiver::class.java), TimerManager.FLAGS,
    )

    @SuppressLint("MissingPermission") // Hemen başta denetleniyor.
    private fun show(reminder: Reminder, now: Long, zone: ZoneId) {
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(
                context, Manifest.permission.POST_NOTIFICATIONS
            ) != PackageManager.PERMISSION_GRANTED
        ) return
        val left = (reminder.atMs(zone) - now + Reminder.MINUTE - 1) / Reminder.MINUTE
        val open = PendingIntent.getActivity(
            context, 0, Intent(context, MainActivity::class.java), TimerManager.FLAGS,
        )
        fun base() = NotificationCompat.Builder(context, CHANNEL).setSmallIcon(R.drawable.ic_stat)
        val builder = base()
            .setContentTitle(reminder.text)
            .setContentText(
                when {
                    left <= 0 -> "Saati geldi"
                    left >= 60 -> "1 saat sonra"
                    else -> "$left dakika sonra"
                }
            )
            .setContentIntent(open)
            .setAutoCancel(true)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(base().setContentTitle("Ajanda hatırlatması").build())
        notifications.notify("hatirlatma", reminder.hashCode(), builder.build())
    }

    private fun save() = try {
        val list = JSONArray()
        plans.forEach {
            list.put(
                JSONObject().put("at", it.reminder.at.toString()).put("text", it.reminder.text)
                    .put("ring", it.ringMs).put("rung", it.rung)
            )
        }
        Repository.atomicWrite(file, JSONObject().put("lead", lead).put("zone", zone).put("plans", list).toString())
    } catch (_: IOException) {
        // Alarm kurulu; durum bir sonraki güncellemede yeniden yazılır.
    }

    private fun load() {
        if (!file.exists()) return
        try {
            val j = JSONObject(file.readText())
            val list = j.getJSONArray("plans")
            plans = (0 until list.length()).map(list::getJSONObject).map {
                Planned(Reminder(LocalDateTime.parse(it.getString("at")), it.getString("text")), it.getLong("ring"), it.getBoolean("rung"))
            }
            lead = j.getInt("lead")
            zone = j.getString("zone")
        } catch (_: JSONException) {
        } catch (_: DateTimeParseException) {
        } catch (_: IOException) {
        }
    }

    private companion object {
        const val CHANNEL = "hatirlatma"
    }
}

/** Dosya okuması ana iş parçacığını tutmasın diye arka planda çalışır. */
internal fun BroadcastReceiver.inBackground(block: () -> Unit) {
    val pending = goAsync()
    thread {
        try {
            block()
        } catch (_: IOException) {
            // Klasöre yazılamadı; uygulama açılınca yeniden denenir.
        } finally {
            pending.finish()
        }
    }
}

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) = inBackground { context.ajanda.updateAll() }
}
