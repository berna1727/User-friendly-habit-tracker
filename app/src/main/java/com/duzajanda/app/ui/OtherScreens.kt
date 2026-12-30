package com.duzajanda.app.ui

import android.appwidget.AppWidgetManager
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS
import android.provider.Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM
import android.provider.Settings.EXTRA_APP_PACKAGE
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.work.ExistingPeriodicWorkPolicy
import com.duzajanda.app.AjandaApp
import com.duzajanda.app.AjandaWidget
import com.duzajanda.app.Font
import com.duzajanda.app.Screen
import com.duzajanda.app.Settings
import com.duzajanda.app.TextScale
import com.duzajanda.app.Tone
import com.duzajanda.app.core.Entry
import com.duzajanda.app.core.Hue
import com.duzajanda.app.core.Palette
import com.duzajanda.app.core.filterByEnergy

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PoolScreen(app: AjandaApp) {
    val c = app.controller
    c.suggestion?.let { return OneTask(app, it) }
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Back(app)
                Title("Havuz")
                Label(
                    if (c.pool.isEmpty()) "Şu an burada bir şey yok."
                    else "Hepsi burada duruyor. İstersen birini bugüne al.",
                    size = 14.sp, muted = true,
                )
            }
        }
        if (c.pool.isNotEmpty()) item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                EnergyFilter(app, c.pool)
                FlatButton("Bana bir tane seç", { c.suggest() }, strong = true)
            }
        }
        val shown = filterByEnergy(c.pool, c.filter)
        items(shown.main, key = { it.index }) { PoolRow(app, it) }
        if (shown.untagged.isNotEmpty()) {
            item { Label("Etiketsiz", Modifier.semantics { heading() }, 14.sp, muted = true) }
            items(shown.untagged, key = { it.index }) { PoolRow(app, it) }
        }
    }
}

/** Karar yükünü azaltmak için ekranda yalnızca önerilen görev durur. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun OneTask(app: AjandaApp, entry: Entry) = Centered {
    val c = app.controller
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Label("Şuna ne dersin?", size = 14.sp, muted = true)
        Title(entry.title)
        meta(entry)?.let { Label(it, size = 14.sp, muted = true) }
    }
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        FlatButton("Bugüne al", { c.takeToday(entry) }, strong = true)
        FlatButton("Başka seç", { c.suggest() })
        TextButton("Listeye dön", { c.closeSuggestion() })
    }
}

@Composable
private fun Back(app: AjandaApp) = Column {
    TextButton("‹ Sayfaya dön", { app.controller.screen = Screen.DAY }, Modifier.alignTab(), description = "Sayfaya dön")
    Line(Modifier.padding(bottom = 12.dp))
}

@Composable
private fun PoolRow(app: AjandaApp, entry: Entry) = Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
    Line()
    PoolEntry(app, entry)
}

@Composable
private fun PoolEntry(app: AjandaApp, entry: Entry) {
    val actions = @Composable {
        FlatButton("Bugüne al", { app.controller.takeToday(entry) }, description = "Bugüne al: ${entry.title}")
        TextButton("Bırak", { app.controller.drop(entry) }, description = "Bırak: ${entry.title}")
    }
    val text = @Composable { modifier: Modifier ->
        Column(modifier) {
            Label(entry.title)
            meta(entry)?.let { Label(it, size = 13.sp, muted = true) }
        }
    }
    // Büyük yazıda başlığa yer kalmaz; düğmeler alta iner.
    if (LocalDensity.current.fontScale * LocalAjandaTheme.current.scale > 1.3f) Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        text(Modifier)
        Row(verticalAlignment = Alignment.CenterVertically) { actions() }
    } else Row(verticalAlignment = Alignment.CenterVertically) {
        text(Modifier.weight(1f).padding(end = 12.dp))
        actions()
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(app: AjandaApp, pickFolder: () -> Unit) {
    val c = app.controller
    val s = app.settings.value
    val context = LocalContext.current
    // Sistem ayarlarından dönünce izin durumu yeniden okunur.
    var visit by remember { mutableIntStateOf(0) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        visit++
        app.timer.restore()
    }
    val exact = remember(visit) { app.timer.exactAlarmsAllowed }
    val notes = remember(visit) { app.timer.notificationsAllowed }
    fun open(intent: Intent) = try {
        context.startActivity(intent)
    } catch (_: ActivityNotFoundException) {
        context.startActivity(
            Intent(
                android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.fromParts("package", context.packageName, null),
            )
        )
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start = 20.dp, end = 20.dp, bottom = 32.dp),
        Arrangement.spacedBy(24.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Back(app)
            Title("Görünüm")
        }
        if (c.repeats.isNotEmpty()) Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Label("Tekrarlayanlar", size = 14.sp, muted = true)
            c.repeats.forEach { rule ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Label(rule.title)
                        meta(rule)?.let { Label(it, size = 13.sp, muted = true) }
                    }
                    TextButton("Durdur", { c.stopRepeat(rule) }, description = "Durdur: ${rule.title}")
                }
            }
        }
        val widgets = remember { AppWidgetManager.getInstance(context) }
        if (widgets.isRequestPinAppWidgetSupported) Choice("Bugünün listesi telefonun ana ekranında da durabilir.") {
            FlatButton("Ana ekrana ekle", {
                widgets.requestPinAppWidget(ComponentName(context, AjandaWidget::class.java), null, null)
            })
        }
        Choice("Renk: ${s.hue.label}") {
            Hue.entries.forEach { hue -> Swatch(hue, s.hue == hue) { app.settings.update { it.copy(hue = hue) }; c.refresh() } }
        }
        Choice("Zemin") {
            FlatButton("Renkli", { app.settings.update { it.copy(tinted = true) }; c.refresh() }, selected = s.tinted)
            FlatButton("Nötr", { app.settings.update { it.copy(tinted = false) }; c.refresh() }, selected = !s.tinted)
        }
        Choice("Tema") {
            Tone.entries.forEach { tone ->
                FlatButton(tone.label, { app.settings.update { it.copy(tone = tone) }; c.refresh() }, selected = s.tone == tone)
            }
        }
        Choice("Yazı tipi") {
            Font.entries.forEach { font ->
                FlatButton(font.label, { app.settings.update { it.copy(font = font) } }, selected = s.font == font)
            }
        }
        Choice("Yazı boyutu") {
            TextScale.entries.forEach { size ->
                FlatButton(size.label, { app.settings.update { it.copy(textScale = size) } }, selected = s.textScale == size)
            }
        }
        val first = remember { Settings() }
        fun Settings.plain() = copy(tone = first.tone, hue = first.hue, tinted = first.tinted, font = first.font, textScale = first.textScale)
        if (s != s.plain()) TextButton("Varsayılan görünüme dön", {
            app.settings.update { it.plain() }
            c.refresh()
        }, Modifier.alignTab())
        OnOff("Açılışta klavye", s.keyboardOnOpen) { on -> app.settings.update { it.copy(keyboardOnOpen = on) } }
        OnOff("Titreşim", s.vibration) { on -> app.settings.update { it.copy(vibration = on) } }
        Choice("Yeni gün saati") {
            listOf(0, 2, 4, 6).forEach { hour ->
                FlatButton("%02d:00".format(hour), {
                    app.settings.update { it.copy(dayStartHour = hour) }
                    app.scheduleSweep(ExistingPeriodicWorkPolicy.CANCEL_AND_REENQUEUE)
                    c.refresh()
                }, selected = s.dayStartHour == hour)
            }
        }
        Choice("Saatle başlayan notları hatırlat") {
            listOf(-1 to "Kapalı", 0 to "Saatinde", 5 to "5 dk önce", 15 to "15 dk önce", 30 to "30 dk önce", 60 to "1 saat önce")
                .forEach { (lead, name) ->
                    FlatButton(name, {
                        app.settings.update { it.copy(remindBefore = lead) }
                        c.refresh()
                    }, selected = s.remindBefore == lead)
                }
        }
        if (!notes) Choice("Bildirimler kapalı. Hatırlatma gelmez, süre yalnızca uygulama açıkken görünür.") {
            FlatButton("Bildirim ayarını aç", {
                open(Intent(ACTION_APP_NOTIFICATION_SETTINGS).putExtra(EXTRA_APP_PACKAGE, context.packageName))
            })
        }
        if (!exact && Build.VERSION.SDK_INT >= 31) Choice("Telefon uykudayken süre uyarısı ve hatırlatmalar geç gelebilir. Randevuların için bu izni açmanı öneririz.") {
            FlatButton("Tam zamanında uyar", {
                open(Intent(ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.fromParts("package", context.packageName, null)))
            })
        }
        if (s.folder == null) Choice(
            "Yazdıkların yalnızca bu telefonda, uygulamanın içinde durur. Uygulamayı kaldırırsan veya " +
                "telefon değiştirirsen silinir. Kalıcı olması için bir klasör seçebilirsin.",
        ) {
            FlatButton("Klasör seç", pickFolder)
        } else Choice(
            if (c.folderLost) "Seçtiğin klasöre şu an erişilemiyor."
            else "Notların şu klasörde: ${s.folderName ?: "seçtiğin klasör"}. Uygulamayı kaldırsan da orada kalır.",
        ) {
            FlatButton("Klasörü değiştir", pickFolder)
        }
    }
}

/** Renk karesi; seçili olan yalnızca renkle değil, çerçeve ve onay işaretiyle belli olur. */
@Composable
private fun Swatch(hue: Hue, selected: Boolean, onClick: () -> Unit) {
    val theme = LocalAjandaTheme.current
    val palette = Palette.of(hue, true, theme.dark)
    Box(
        Modifier
            .size(48.dp)
            .clip(Corner.control)
            .background(color(palette.accent))
            .border(if (selected) 3.dp else 1.dp, if (selected) theme.ink else theme.frame, Corner.control)
            .clickable(null, null, role = Role.Button, onClick = onClick)
            .semantics {
                this.selected = selected
                contentDescription = hue.label
            },
        Alignment.Center,
    ) { if (selected) Label("✓", color = color(palette.onAccent), bold = true) }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Choice(title: String, buttons: @Composable () -> Unit) =
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Label(title, size = 14.sp, muted = true)
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) { buttons() }
    }

@Composable
private fun OnOff(title: String, on: Boolean, set: (Boolean) -> Unit) = Choice(title) {
    FlatButton("Açık", { set(true) }, selected = on, description = "$title açık")
    FlatButton("Kapalı", { set(false) }, selected = !on, description = "$title kapalı")
}
