package com.duzajanda.app

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.os.Build
import android.text.SpannableString
import android.text.Spanned
import android.text.style.StrikethroughSpan
import android.widget.RemoteViews
import android.widget.RemoteViewsService
import com.duzajanda.app.core.Entry
import com.duzajanda.app.core.Kind
import com.duzajanda.app.core.Palette
import java.io.IOException
import java.time.LocalDate

/** Ana ekran aracı: bugünün listesi. Satıra dokunmak işaretler, + yazmaya hazır açar. */
class AjandaWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) =
        inBackground { context.ajanda.updateAll() }

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != TOGGLE) return super.onReceive(context, intent)
        val day = intent.getStringExtra(DAY)?.let(LocalDate::parse) ?: return
        val raw = intent.getStringExtra(RAW) ?: return
        inBackground {
            context.ajanda.controller.toggleBlocking(day, intent.getIntExtra(INDEX, 0), raw)
            refresh(context)
        }
    }

    companion object {
        const val TOGGLE = "com.duzajanda.app.ISARETLE"
        const val DAY = "gun"
        const val INDEX = "sira"
        const val RAW = "satir"

        fun refresh(context: Context) {
            val manager = AppWidgetManager.getInstance(context) ?: return
            val ids = manager.getAppWidgetIds(ComponentName(context, AjandaWidget::class.java))
            if (ids.isEmpty()) return
            val open = Intent(context, MainActivity::class.java)
            val add = Intent(context, MainActivity::class.java).setAction(MainActivity.NEW_ENTRY)
            // Satır bilgisi dokunulduğunda eklendiği için bu niyet değiştirilebilir olmalı; hedefi sabittir.
            val mutable = if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0
            val toggle = PendingIntent.getBroadcast(
                context, 1, Intent(context, AjandaWidget::class.java).setAction(TOGGLE),
                mutable or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            val views = RemoteViews(context.packageName, R.layout.widget).apply {
                setTextViewText(R.id.date, context.ajanda.controller.longDate())
                setOnClickPendingIntent(R.id.date, PendingIntent.getActivity(context, 1, open, TimerManager.FLAGS))
                setOnClickPendingIntent(R.id.empty, PendingIntent.getActivity(context, 1, open, TimerManager.FLAGS))
                setOnClickPendingIntent(R.id.add, PendingIntent.getActivity(context, 2, add, TimerManager.FLAGS))
                setRemoteAdapter(R.id.list, Intent(context, WidgetService::class.java))
                setEmptyView(R.id.list, R.id.empty)
                setPendingIntentTemplate(R.id.list, toggle)
                val paint = Paint(context)
                paint(this, R.id.background, "setColorFilter") { it.canvas }
                paint(this, R.id.date, "setTextColor") { it.ink }
                paint(this, R.id.empty, "setTextColor") { it.muted }
                paint(this, R.id.line, "setColorFilter") { it.line }
                paint(this, R.id.add_fill, "setColorFilter") { it.accent }
                paint(this, R.id.add, "setColorFilter") { it.onAccent }
            }
            manager.updateAppWidget(ids, views)
            manager.notifyAppWidgetViewDataChanged(ids, R.id.list)
        }
    }
}

/** Uygulamada seçilen renkleri araca uygular; "Sistem" temasında açık ve koyu hâli birlikte verilir. */
private class Paint(private val context: Context) {
    private val settings = context.ajanda.settings.value
    private val light = Palette.of(settings.hue, settings.tinted, dark = false)
    private val dark = Palette.of(settings.hue, settings.tinted, dark = true)

    operator fun invoke(views: RemoteViews, id: Int, method: String, pick: (Palette) -> Int) {
        val day = 0xFF000000.toInt() or pick(if (settings.tone == Tone.DARK) dark else light)
        val night = 0xFF000000.toInt() or pick(if (settings.tone == Tone.LIGHT) light else dark)
        if (Build.VERSION.SDK_INT >= 31) views.setColorInt(id, method, day, night)
        else {
            val mode = context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
            views.setInt(id, method, if (mode == Configuration.UI_MODE_NIGHT_YES) night else day)
        }
    }
}

class WidgetService : RemoteViewsService() {
    override fun onGetViewFactory(intent: Intent): RemoteViewsFactory = Rows(applicationContext)

    private class Rows(private val context: Context) : RemoteViewsFactory {
        private var day = LocalDate.MIN
        private var rows = emptyList<Entry>()

        override fun onCreate() = Unit
        override fun onDestroy() = Unit

        override fun onDataSetChanged() = try {
            val (day, rows) = context.ajanda.controller.widgetRows()
            this.day = day
            this.rows = rows
        } catch (_: IOException) {
            // Okunamadıysa son liste kalır.
        }

        override fun getCount() = rows.size
        override fun getItemId(position: Int) = position.toLong()
        override fun hasStableIds() = false
        override fun getViewTypeCount() = 2
        override fun getLoadingView(): RemoteViews? = null

        override fun getViewAt(position: Int): RemoteViews {
            val entry = rows.getOrNull(position)
            val done = entry?.kind == Kind.DONE
            val views = RemoteViews(context.packageName, if (done) R.layout.widget_row_done else R.layout.widget_row)
            if (entry == null) return views
            val task = done || entry.kind == Kind.OPEN
            val title = SpannableString(entry.title)
            if (done) title.setSpan(StrikethroughSpan(), 0, title.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            views.setTextViewText(R.id.text, title)
            val paint = Paint(context)
            paint(views, R.id.text, "setTextColor") { if (done) it.muted else it.ink }
            if (done) {
                paint(views, R.id.fill, "setColorFilter") { it.accent }
                paint(views, R.id.box, "setColorFilter") { it.onAccent }
            } else {
                views.setImageViewResource(R.id.box, if (task) R.drawable.box else R.drawable.dash)
                paint(views, R.id.box, "setColorFilter") { it.frame }
            }
            views.setContentDescription(R.id.box, if (done) "Tamamlandı" else if (task) "Yapılacak" else "Not")
            if (task) views.setOnClickFillInIntent(
                R.id.row,
                Intent().putExtra(AjandaWidget.DAY, day.toString())
                    .putExtra(AjandaWidget.INDEX, entry.index).putExtra(AjandaWidget.RAW, entry.raw),
            )
            return views
        }
    }
}
