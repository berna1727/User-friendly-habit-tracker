package com.duzajanda.app

import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.net.Uri
import android.os.Build
import androidx.core.net.toUri
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequest
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import com.duzajanda.app.core.JournaledFolder
import com.duzajanda.app.core.NoteStore
import com.duzajanda.app.core.Repository
import java.io.File
import java.time.Duration
import java.time.LocalDateTime
import java.util.UUID
import java.util.concurrent.TimeUnit

class AjandaApp : Application() {
    lateinit var settings: SettingsStore private set
    lateinit var timer: TimerManager private set
    lateinit var controller: AppController private set
    lateinit var reminders: ReminderManager private set

    override fun onCreate() {
        super.onCreate()
        val data = File(filesDir, "ajanda")
        settings = SettingsStore(File(data, "theme.json"))
        timer = TimerManager(this, settings, File(filesDir, "timer.json"))
        controller = AppController(settings, timer, ::folderAt, { reminders.update(); AjandaWidget.refresh(this) }) { onLost ->
            NoteStore(data, filesDir, settings.value.folder?.let { folderAt(it.toUri()) }, onLost)
        }
        reminders = ReminderManager(this, settings, timer, File(filesDir, "hatirlatma.json"), controller::reminders)
        scheduleSweep(ExistingPeriodicWorkPolicy.KEEP)
        releaseOldFolders()
    }

    /** Android 12 öncesinde araç, tema değişince kendiliğinden yenilenmez. */
    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (Build.VERSION.SDK_INT < 31) AjandaWidget.refresh(this)
    }

    /** Günlük işler, hatırlatmalar ve ana ekran aracı; arka planda çağrılır. */
    fun updateAll() {
        try {
            controller.dailyBlocking()
        } finally {
            reminders.update()
            AjandaWidget.refresh(this)
        }
    }

    /** Artık kullanılmayan klasörlerin erişim izni geri verilir. */
    private fun releaseOldFolders() = contentResolver.persistedUriPermissions
        .filter { it.uri.toString() != settings.value.folder }
        .forEach { contentResolver.releasePersistableUriPermission(it.uri, FOLDER_ACCESS) }

    /** Her klasörün işlem kaydı ayrıdır; biri diğerine uygulanamaz. */
    private fun folderAt(uri: Uri): Repository {
        val id = UUID.nameUUIDFromBytes(uri.toString().toByteArray())
        val journals = File(filesDir, "klasor/$id")
        return Repository(JournaledFolder(SafFolder(this, uri), File(journals, "pending_write.txt")), journals)
    }

    /** İşin saati kesin değildir; asıl güvence uygulama açılışındaki süpürmedir. */
    fun scheduleSweep(policy: ExistingPeriodicWorkPolicy) {
        val now = LocalDateTime.now()
        var next = now.toLocalDate().atTime(settings.value.dayStartHour, 5)
        if (next <= now) next = next.plusDays(1)
        val request = PeriodicWorkRequest.Builder(SweepWorker::class.java, 1, TimeUnit.DAYS)
            .setInitialDelay(Duration.between(now, next).toMillis(), TimeUnit.MILLISECONDS)
            .build()
        WorkManager.getInstance(this).enqueueUniquePeriodicWork("sweep", policy, request)
    }
}

const val FOLDER_ACCESS = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION

val Context.ajanda get() = applicationContext as AjandaApp

class SweepWorker(context: Context, params: WorkerParameters) : Worker(context, params) {
    override fun doWork(): Result = try {
        applicationContext.ajanda.updateAll()
        Result.success()
    } catch (_: java.io.IOException) {
        Result.retry()
    }
}

/** Yeniden başlatma, güncelleme, saat ve saat dilimi değişikliği: alarmlar yeniden kurulur. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        context.ajanda.timer.restore()
        inBackground { context.ajanda.updateAll() }
    }
}
