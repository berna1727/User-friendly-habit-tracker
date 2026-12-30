package com.duzajanda.app.ui

import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.duzajanda.app.AjandaApp
import com.duzajanda.app.core.Dated
import com.duzajanda.app.core.FocusTimer
import kotlinx.coroutines.delay

@Composable
internal fun Centered(content: @Composable ColumnScope.() -> Unit) = Box(Modifier.fillMaxSize()) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
        Arrangement.spacedBy(24.dp, Alignment.CenterVertically),
        content = content,
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ChooseScreen(app: AjandaApp, task: Dated, askNotifications: () -> Unit) {
    val c = app.controller
    val entry = task.entry
    val full = entry.minutes ?: FocusTimer.DEFAULT_MINUTES
    var step by rememberSaveable(stateSaver = TextFieldValue.Saver) { mutableStateOf(TextFieldValue()) }
    fun start(minutes: Int) {
        val first = Build.VERSION.SDK_INT >= 33 && !app.settings.value.askedNotifications &&
            !app.timer.notificationsAllowed
        if (first) askNotifications()
        c.startFocus(task, minutes, step.text)
    }
    val keyboard = LocalSoftwareKeyboardController.current
    BackHandler { c.choosing = null }
    Centered {
        Title(entry.title)
        LineField(
            step, { step = it }, "İlk küçük adım, isteğe bağlı", { keyboard?.hide() },
            Modifier.fillMaxWidth(), hint = "İlk küçük adım ne?",
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            FlatButton("Tam süre · $full dk", { start(full) }, strong = true)
            if (full != 2) FlatButton("Sadece 2 dk", { start(2) })
            TextButton("Vazgeç", { c.choosing = null })
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun FocusScreen(app: AjandaApp, timer: FocusTimer) {
    val c = app.controller
    val theme = LocalAjandaTheme.current
    var now by remember(timer) { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(timer) {
        while (timer.running) {
            now = System.currentTimeMillis()
            app.timer.tick(now)
            delay(1000)
        }
    }
    val left = timer.remaining(now)
    val finished = timer.finished(now)
    val status = when {
        finished -> "Süre doldu."
        !timer.running -> "Duraklatıldı · ${minutesLeft(left)}"
        else -> minutesLeft(left)
    }
    // Geri tuşu odağı yanlışlıkla bitirmez, yalnızca duraklatır.
    BackHandler { if (timer.running) c.pauseFocus() }
    Centered {
        Title(timer.title)
        timer.step?.let { Label("İlk adım: $it") }
        val fraction = left.toFloat() / timer.totalMs
        Box(
            Modifier
                .fillMaxWidth()
                .height(40.dp)
                .border(1.dp, theme.frame, Corner.control)
                .semantics {
                    contentDescription = "Kalan süre"
                    progressBarRangeInfo = ProgressBarRangeInfo(fraction, 0f..1f)
                }
                .padding(4.dp)
        ) {
            if (left > 0) Box(Modifier.fillMaxHeight().fillMaxWidth(fraction).background(theme.accent, Corner.inner))
        }
        Label(status, muted = true)
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            when {
                finished -> {
                    FlatButton("Bitti", { c.endFocus(true) }, strong = true)
                    FlatButton("5 dk daha", { c.extendFocus() })
                    FlatButton("Bırak", { c.endFocus(false) })
                }
                timer.running -> {
                    FlatButton("Duraklat", { c.pauseFocus() })
                    FlatButton("Bitti", { c.endFocus(true) }, strong = true)
                }
                else -> {
                    FlatButton("Devam", { c.resumeFocus() }, strong = true)
                    FlatButton("Bitti", { c.endFocus(true) })
                    FlatButton("Bırak", { c.endFocus(false) })
                }
            }
        }
        Capture(app)
    }
}

/** Akla gelen şey odak bozulmadan bugünün listesine eklenir; sonra işaretlenip düzenlenebilir. */
@Composable
private fun Capture(app: AjandaApp) {
    var value by rememberSaveable(stateSaver = TextFieldValue.Saver) { mutableStateOf(TextFieldValue()) }
    var saved by rememberSaveable { mutableStateOf(false) }
    fun save() {
        val sent = value.text
        val accepted = app.controller.capture(sent) {
            val back = listOf(sent, value.text).filter { it.isNotEmpty() }.joinToString(" ")
            value = TextFieldValue(back, TextRange(back.length))
            saved = false
        }
        if (accepted) {
            value = TextFieldValue()
            saved = true
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Line(Modifier.padding(bottom = 16.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            LineField(
                value, { value = it; if (it.text.isNotEmpty()) saved = false },
                "Aklına geleni listene ekle", ::save, Modifier.weight(1f), hint = "Aklına bir şey mi geldi?",
            )
            FlatButton("Ekle", ::save)
        }
        if (saved) Label(
            "Listene eklendi, sonra bakarsın.",
            Modifier.semantics { liveRegion = LiveRegionMode.Polite }, 14.sp, muted = true,
        )
    }
}

/** Saniye saymak yerine dakikaya yuvarlanır; ekranda sürekli değişen sayı olmaz. */
private fun minutesLeft(ms: Long): String {
    val minutes = (ms + FocusTimer.MINUTE - 1) / FocusTimer.MINUTE
    return if (ms < FocusTimer.MINUTE) "1 dakikadan az kaldı" else "$minutes dakika kaldı"
}
