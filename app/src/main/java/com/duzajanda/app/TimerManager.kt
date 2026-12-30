package com.duzajanda.app

import android.Manifest
import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.duzajanda.app.core.ActiveTask
import com.duzajanda.app.core.FocusTimer
import com.duzajanda.app.core.Repository
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.time.LocalDate
import java.time.format.DateTimeParseException

/** Odak zamanlayıcısının kalıcı durumu, alarmları ve bildirimi. Ana iş parçacığından kullanılır. */
class TimerManager(
    private val context: Context,
    private val settings: SettingsStore,
    private val file: File,
) {
    private val alarms = context.getSystemService(AlarmManager::class.java)
    private val notifications = NotificationManagerCompat.from(context)

    var current by mutableStateOf(load())
        private set

    init {
        notifications.createNotificationChannel(
            NotificationChannelCompat.Builder(CHANNEL, NotificationManagerCompat.IMPORTANCE_LOW)
                .setName("Odak süresi").build()
        )
    }

    val exactAlarmsAllowed: Boolean
        get() = Build.VERSION.SDK_INT < 31 || alarms.canScheduleExactAlarms()
    val notificationsAllowed: Boolean get() = notifications.areNotificationsEnabled()

    fun set(timer: FocusTimer?) {
        current = timer
        try {
            if (timer == null) file.delete() else Repository.atomicWrite(file, encode(timer))
        } catch (_: IOException) {
            // Zamanlayıcı bu oturumda çalışmaya devam eder.
        }
        refreshSystem()
    }

    /** Yeniden başlatma sonrası: süre arada dolduysa bitiş bildirimi gösterilir. */
    fun restore() = refreshSystem()

    /** Hem alarmdan hem açık ekrandan çağrılabilir; uyarı yine de bir kez verilir. */
    fun tick(now: Long = System.currentTimeMillis()) {
        val t = current ?: return
        if (t.shouldWarn(now)) {
            set(t.copy(warned = true))
            vibrate(120)
        } else if (t.running && t.finished(now)) {
            set(t.pause(now))
            vibrate(250)
        }
    }

    private fun refreshSystem() {
        val t = current
        cancel(alarmIntent(WARN))
        cancel(alarmIntent(END))
        val end = t?.endAt
        if (t != null && end != null) {
            if (!t.warned) t.warningLeadMs?.let { schedule(end - it, alarmIntent(WARN)) }
            schedule(end, alarmIntent(END))
        }
        notify(t)
    }

    /** [intent], 0 için asıl, 1 için yedek alarmın niyetini verir; ikisi de aynı işi yapar. */
    fun cancel(intent: (Int) -> PendingIntent) {
        alarms.cancel(intent(0))
        alarms.cancel(intent(1))
    }

    fun schedule(at: Long, intent: (Int) -> PendingIntent) {
        if (exactAlarmsAllowed) {
            try {
                alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, intent(0))
                alarms.cancel(intent(1))
                return
            } catch (_: SecurityException) {
                // İzin tam bu anda geri alınmış olabilir.
            }
        }
        // İlki derin uykuda da çalışır ama bir saate kadar gecikebilir; ikincisi uyku dışında 10 dakikayı aşmaz.
        alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, intent(0))
        alarms.setWindow(AlarmManager.RTC_WAKEUP, at, WINDOW, intent(1))
    }

    private fun alarmIntent(kind: Int): (Int) -> PendingIntent = { spare ->
        PendingIntent.getBroadcast(context, kind + spare * 10, Intent(context, TimerReceiver::class.java), FLAGS)
    }

    private fun notify(t: FocusTimer?) {
        val now = System.currentTimeMillis()
        val allowed = Build.VERSION.SDK_INT < 33 || ContextCompat.checkSelfPermission(
            context, Manifest.permission.POST_NOTIFICATIONS
        ) == PackageManager.PERMISSION_GRANTED
        if (t == null || !allowed) {
            notifications.cancel(NOTE_ID)
            return
        }
        val open = PendingIntent.getActivity(
            context, 0, Intent(context, MainActivity::class.java), FLAGS
        )
        val builder = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat)
            .setContentTitle(t.title)
            .setContentIntent(open)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
        val end = t.endAt
        when {
            t.finished(now) -> builder.setContentText("Süre doldu").setShowWhen(false)
            end != null -> builder.setOngoing(true).setUsesChronometer(true)
                .setChronometerCountDown(true).setWhen(end).setShowWhen(true)
                .setTimeoutAfter(end - now)
            else -> builder.setContentText("Duraklatıldı").setOngoing(true).setShowWhen(false)
        }
        notifications.notify(NOTE_ID, builder.build())
    }

    fun vibrate(ms: Long) {
        if (!settings.value.vibration) return
        val attributes = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_NOTIFICATION_EVENT).build()
        @Suppress("DEPRECATION")
        context.getSystemService(Vibrator::class.java)
            ?.vibrate(VibrationEffect.createOneShot(ms, 80), attributes)
    }

    private fun encode(t: FocusTimer) = JSONObject()
        .put("date", t.task.date.toString())
        .put("raw", t.task.raw)
        .put("title", t.title)
        .put("totalMs", t.totalMs)
        .put("endAt", t.endAt ?: JSONObject.NULL)
        .put("pausedMs", t.pausedMs)
        .put("warned", t.warned)
        .put("step", t.step)
        .toString()

    private fun load(): FocusTimer? {
        if (!file.exists()) return null
        return try {
            val j = JSONObject(file.readText())
            FocusTimer(
                ActiveTask(LocalDate.parse(j.getString("date")), j.getString("raw")),
                j.getString("title"),
                j.getLong("totalMs"),
                if (j.isNull("endAt")) null else j.getLong("endAt"),
                j.getLong("pausedMs"),
                j.getBoolean("warned"),
                j.optString("step").ifEmpty { null },
            )
        } catch (_: JSONException) {
            null
        } catch (_: DateTimeParseException) {
            null
        } catch (_: IOException) {
            null
        }
    }

    companion object {
        private const val CHANNEL = "focus"
        private const val NOTE_ID = 1
        private const val WARN = 1
        private const val END = 2

        /** Kesin alarm izni olmadan verilebilen en dar aralık. */
        private const val WINDOW = 10 * 60_000L
        const val FLAGS = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
    }
}

class TimerReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) = context.ajanda.timer.tick()
}
