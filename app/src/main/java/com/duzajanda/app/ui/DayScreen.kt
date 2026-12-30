package com.duzajanda.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.duzajanda.app.AjandaApp
import com.duzajanda.app.Screen
import com.duzajanda.app.core.Dated
import com.duzajanda.app.core.Energy
import com.duzajanda.app.core.Entry
import com.duzajanda.app.core.Kind
import com.duzajanda.app.core.Reminder
import com.duzajanda.app.core.Repeat
import com.duzajanda.app.core.Syntax
import com.duzajanda.app.core.filterByEnergy
import com.duzajanda.app.core.movable
import java.time.Instant
import java.time.ZoneId

@Composable
fun DayScreen(app: AjandaApp, pickFolder: () -> Unit, askNotifications: () -> Unit) {
    if (app.settings.value.rawMode) RawDay(app, pickFolder) else ListDay(app, pickFolder, askNotifications)
}

@Composable
private fun LostFolder(app: AjandaApp, pickFolder: () -> Unit) {
    if (app.controller.folderLost) Column(Modifier.padding(bottom = 16.dp), Arrangement.spacedBy(8.dp)) {
        Label("Klasöre erişilemiyor. Yeni yazdıkların güvende; klasör dönünce oraya eklenecek.")
        FlatButton("Klasörü yeniden seç", pickFolder)
    }
}

/** Yalnızca etiketli görev varken görünür; boşuna yer kaplamaz. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun EnergyFilter(app: AjandaApp, entries: List<Entry>) {
    val c = app.controller
    if (c.filter == null && entries.none { it.energy != null }) return
    FlowRow(
        Modifier.alignTab(),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        Label("Enerji:", Modifier.padding(start = TAB_PAD), size = 13.sp, muted = true)
        TextButton("Tümü", { c.filterBy(null) }, selected = c.filter == null, description = "Tüm görevleri göster")
        Energy.entries.forEach {
            TextButton(it.label, { c.filterBy(it) }, selected = c.filter == it, description = "${it.label} enerjili görevleri göster")
        }
    }
}

@Composable
private fun RawDay(app: AjandaApp, pickFolder: () -> Unit) {
    val c = app.controller
    val theme = LocalAjandaTheme.current
    Column(Modifier.fillMaxSize().padding(horizontal = 20.dp)) {
        Tabs(app)
        LostFolder(app, pickFolder)
        DayTitle(app)
        val text = c.rawText
        if (text != null) BasicTextField(
            value = text,
            onValueChange = c::editRaw,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(vertical = 8.dp)
                .semantics { contentDescription = "Sayfanın düz metni" },
            textStyle = theme.text(),
            cursorBrush = SolidColor(theme.ink),
        )
    }
}

@Composable
private fun ListDay(app: AjandaApp, pickFolder: () -> Unit, askNotifications: () -> Unit) {
    val c = app.controller
    var editing by remember(c.date) { mutableStateOf<Dated?>(null) }
    val shown = filterByEnergy(c.entries, c.filter)
    // Etiketsizler burada da gizlenmez; satırda gün yazdığı için ayrı başlık gerekmez.
    val week = c.week.filter { c.filter == null || it.entry.energy == null || it.entry.energy == c.filter }
    fun LazyListScope.rows(list: List<Dated>, inWeek: Boolean = false) = items(list, key = { "$inWeek ${it.date} ${it.entry.index}" }) { task ->
        val entry = task.entry
        if (editing == task) {
            EditRow(
                entry,
                onSave = { c.edit(entry, it, task.date); editing = null },
                onDelete = { c.delete(entry, task.date); editing = null },
                onCancel = { editing = null },
                // Bitmiş satır ertelenmez. Her gün yinelenen iş yarın zaten gelir, tekrarlar havuzda birikmez.
                onTomorrow = if (entry.kind.movable && task.date <= c.today && entry.repeat != Repeat(null)) ({
                    c.move(entry, it, task.date, c.today.plusDays(1)); editing = null
                }) else null,
                onPool = if (entry.kind == Kind.OPEN && entry.repeat == null) ({
                    c.move(entry, it, task.date, null); editing = null
                }) else null,
                // Saatli notlar hatırlatma için not kalır.
                onTask = if (entry.kind == Kind.NOTE && Syntax.clockOf(entry.body) == null) ({
                    c.toTask(entry, it, task.date); editing = null
                }) else null,
                onStop = if (c.repeats.any { it.body == entry.body }) ({ c.stopRepeat(entry); editing = null }) else null,
            )
        } else {
            EntryRow(
                entry,
                onToggle = { c.toggle(entry, task.date) },
                onEdit = { editing = task },
                onStart = if (task.date == c.today) ({ c.choosing = task }) else null,
                note = if (inWeek) c.weekday(task.date) else ring(app, task),
            )
        }
    }
    fun List<Entry>.here() = map { Dated(c.date, it) }
    val scroll = rememberLazyListState()
    LaunchedEffect(c.entryWanted) { if (c.entryWanted) scroll.scrollToItem(0) }
    LazyColumn(
        Modifier.fillMaxSize(),
        scroll,
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 32.dp),
    ) {
        item(key = "top") { Tabs(app) }
        item(key = "lost") { LostFolder(app, pickFolder) }
        item(key = "input") { QuickInput(app, askNotifications) }
        item(key = "title") { DayTitle(app) }
        item(key = "filter") { EnergyFilter(app, c.entries + c.week.map { it.entry }) }
        if (c.week.isNotEmpty() && c.entries.isEmpty()) item(key = "empty") {
            Label("Bugüne yazılmış bir şey yok.", Modifier.padding(vertical = 12.dp), muted = true)
        }
        rows(shown.main.here())
        if (shown.untagged.isNotEmpty()) {
            section("Etiketsiz")
            rows(shown.untagged.here())
        }
        if (week.isNotEmpty()) {
            section("Bu hafta")
            rows(week, inWeek = true)
        }
    }
}

private fun ring(app: AjandaApp, task: Dated): String? {
    val at = Reminder.of(task.date, task.entry)?.let { app.reminders.rings[it] } ?: return null
    val time = Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault())
    return "Hatırlatma %02d:%02d".format(time.hour, time.minute)
}

private fun LazyListScope.section(name: String) = item(key = name) {
    Label(name, Modifier.padding(top = 20.dp, bottom = 4.dp).semantics { heading() }, 14.sp, bold = true, muted = true)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Tabs(app: AjandaApp) {
    val c = app.controller
    val raw = app.settings.value.rawMode
    Column {
        FlowRow(Modifier.alignTab()) {
            TextButton("Bugün", { c.show(c.today) }, selected = c.date == c.today)
            TextButton("Havuz", { c.screen = Screen.POOL }, selected = false)
            TextButton("Saf Metin", { c.setRawMode(!raw) }, selected = raw)
            TextButton("Görünüm", { c.screen = Screen.SETTINGS }, selected = false)
        }
        Line(Modifier.padding(bottom = 12.dp))
    }
}

@Composable
private fun DayTitle(app: AjandaApp) {
    val c = app.controller
    // Üste hizalı: "Bugüne dön" çıkınca oklar yerinden oynamaz.
    Row(Modifier.padding(vertical = 4.dp)) {
        Column(Modifier.weight(1f)) {
            Box(Modifier.defaultMinSize(minHeight = 48.dp), Alignment.CenterStart) { Title(c.title(c.date)) }
            if (c.date != c.today) TextButton("Bugüne dön", { c.show(c.today) }, Modifier.alignTab())
        }
        Arrow("‹", "Önceki gün") { c.show(c.date.minusDays(1)) }
        Arrow("›", "Sonraki gün") { c.show(c.date.plusDays(1)) }
    }
}

@Composable
private fun Arrow(sign: String, description: String, onClick: () -> Unit) = Box(
    Modifier
        .size(48.dp)
        .clickable(onClickLabel = null, role = Role.Button, interactionSource = null, indication = null, onClick = onClick)
        .semantics { contentDescription = description },
    contentAlignment = Alignment.Center,
) { Label(sign, size = 22.sp) }

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun QuickInput(app: AjandaApp, askNotifications: () -> Unit) {
    val c = app.controller
    var value by rememberSaveable(stateSaver = TextFieldValue.Saver) { mutableStateOf(TextFieldValue()) }
    val focus = remember { FocusRequester() }
    // Yalnızca ekran ilk açıldığında; sayfalar arasında gezinirken klavye yeniden açılmaz.
    var opened by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        if (!opened && app.settings.value.keyboardOnOpen) focus.requestFocus()
        opened = true
    }
    val keyboard = LocalSoftwareKeyboardController.current
    LaunchedEffect(c.entryWanted) {
        if (c.entryWanted) {
            focus.requestFocus()
            keyboard?.show()
            c.entryWanted = false
        }
    }
    fun change(edit: (String) -> String) {
        val next = edit(value.text)
        value = TextFieldValue(next, TextRange(next.length))
        focus.requestFocus()
    }
    fun save() {
        val sent = value.text
        val ask = c.shouldAskNotifications(sent)
        val accepted = c.add(sent) {
            val back = listOf(sent, value.text).filter { it.isNotEmpty() }.joinToString(" ")
            value = TextFieldValue(back, TextRange(back.length))
        }
        // Hemen boşalır; art arda yazarken harf kaybolmaz.
        if (accepted) value = TextFieldValue()
        if (accepted && ask) askNotifications()
    }
    val text = value.text
    val minutes = Syntax.minutesOf(text)
    val energy = Syntax.energyOf(text)
    val day = Syntax.dayOf(text, c.today)
    Bubble(Modifier.padding(bottom = 8.dp)) {
        LineField(
            value, { value = it }, "Yeni satır", ::save,
            Modifier.fillMaxWidth().focusRequester(focus), hint = "Aklında ne var?", framed = false,
        )
        Row(verticalAlignment = Alignment.Bottom) {
            FlowRow(Modifier.weight(1f).alignTab()) {
                TextButton(
                    minutes?.let { "Süre: $it dk" } ?: "Süre",
                    { change(Syntax::cycleMinutes) }, selected = minutes != null,
                )
                TextButton(
                    energy?.let { "Enerji: ${it.label}" } ?: "Enerji",
                    { change(Syntax::cycleEnergy) }, selected = energy != null,
                )
                TextButton(
                    day?.let { "Gün: ${c.weekday(it)}" } ?: "Gün",
                    { change { Syntax.cycleDay(it, c.today) } }, selected = day != null,
                )
                val repeat = Syntax.repeatOf(text)
                TextButton(
                    repeat?.label ?: "Tekrar",
                    { change { Syntax.cycleRepeat(it, c.today, maxOf(c.date, c.today)) } }, selected = repeat != null,
                )
            }
            FlatButton("Ekle", ::save, strong = true)
        }
    }
}

@Composable
private fun EntryRow(entry: Entry, onToggle: () -> Unit, onEdit: () -> Unit, onStart: (() -> Unit)?, note: String? = null) {
    val theme = LocalAjandaTheme.current
    val task = entry.kind == Kind.OPEN || entry.kind == Kind.DONE
    val done = entry.kind == Kind.DONE
    Row(
        Modifier.fillMaxWidth().padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (task) Box(
            Modifier
                .size(48.dp)
                .toggleable(done, interactionSource = null, indication = null, role = Role.Checkbox) { onToggle() }
                .semantics { contentDescription = "${entry.title}, tamamlandı" },
            contentAlignment = Alignment.CenterStart,
        ) {
            // Çizim olduğu için büyük yazı boyutunda kutudan taşmaz.
            Canvas(Modifier.size(22.dp)) {
                val round = CornerRadius(Corner.box.toPx())
                if (done) {
                    drawRoundRect(theme.accent, cornerRadius = round)
                    val tick = Path().apply {
                        moveTo(size.width * 0.24f, size.height * 0.52f)
                        lineTo(size.width * 0.43f, size.height * 0.70f)
                        lineTo(size.width * 0.77f, size.height * 0.32f)
                    }
                    drawPath(tick, theme.onAccent, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
                } else {
                    val width = 1.5.dp.toPx()
                    drawRoundRect(
                        theme.frame, Offset(width / 2, width / 2),
                        Size(size.width - width, size.height - width), round, Stroke(width),
                    )
                }
            }
        } else Box(Modifier.size(48.dp), Alignment.CenterStart) {
            // Notlar görevlerle aynı hizada durur; kısa çizgi "işaretlenecek bir şey değil" der.
            Canvas(Modifier.size(22.dp, 2.dp)) {
                drawRoundRect(
                    theme.frame, Offset(size.width * 0.25f, 0f), Size(size.width / 2, size.height), CornerRadius(size.height / 2),
                )
            }
        }
        Column(
            Modifier
                .weight(1f)
                .defaultMinSize(minHeight = 48.dp)
                .clickable(null, null, onClickLabel = "Düzenle", onClick = onEdit),
            verticalArrangement = Arrangement.Center,
        ) {
            BasicText(
                entry.title,
                style = theme.text(color = if (done) theme.muted else theme.ink).copy(
                    textDecoration = if (done) TextDecoration.LineThrough else null,
                ),
            )
            listOfNotNull(note, meta(entry)).joinToString(" · ").ifEmpty { null }
                ?.let { Label(it, size = 13.sp, muted = true) }
        }
        if (entry.kind == Kind.OPEN && !entry.quick && onStart != null) {
            FlatButton("Başla", onStart, Modifier.padding(start = 12.dp), description = "Başla: ${entry.title}")
        }
    }
}

internal fun meta(entry: Entry): String? =
    listOfNotNull(entry.repeat?.label, entry.minutes?.let { "$it dk" }, entry.energy?.let { "${it.label} enerji" })
        .joinToString(" · ").ifEmpty { null }

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EditRow(
    entry: Entry,
    onSave: (String) -> Unit,
    onDelete: () -> Unit,
    onCancel: () -> Unit,
    onTomorrow: ((String) -> Unit)?,
    onPool: ((String) -> Unit)?,
    onTask: ((String) -> Unit)?,
    onStop: (() -> Unit)?,
) {
    var value by rememberSaveable(entry.raw, stateSaver = TextFieldValue.Saver) {
        mutableStateOf(TextFieldValue(entry.body, TextRange(entry.body.length)))
    }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    Column(Modifier.padding(vertical = 8.dp), Arrangement.spacedBy(8.dp)) {
        LineField(
            value, { value = it }, "Satırı düzenle", { onSave(value.text) },
            Modifier.fillMaxWidth().focusRequester(focus), strong = true,
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            FlatButton("Kaydet", { onSave(value.text) }, strong = true)
            FlatButton("Vazgeç", onCancel)
        }
        FlowRow(Modifier.alignTab()) {
            if (onTask != null) TextButton("Göreve çevir", { onTask(value.text) })
            if (onTomorrow != null) TextButton("Yarına ertele", { onTomorrow(value.text) })
            if (onPool != null) TextButton("Havuza gönder", { onPool(value.text) })
            TextButton("Sil", onDelete)
            if (onStop != null) TextButton("Tekrarı durdur", onStop)
        }
    }
}
