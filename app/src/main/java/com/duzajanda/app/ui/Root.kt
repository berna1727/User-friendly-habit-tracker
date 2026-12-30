package com.duzajanda.app.ui

import android.Manifest
import android.content.ActivityNotFoundException
import android.os.Build
import android.provider.DocumentsContract
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.duzajanda.app.AjandaApp
import com.duzajanda.app.FOLDER_ACCESS
import com.duzajanda.app.SafFolder
import com.duzajanda.app.Screen
import kotlinx.coroutines.delay

@Composable
fun Root(app: AjandaApp) {
    val c = app.controller
    val theme = LocalAjandaTheme.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                c.refresh()
                delay(60_000)
            }
        }
    }
    // Burada durur, çünkü süre seçme ekranı cevap gelmeden kapanır.
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        app.timer.restore()
        c.refresh()
    }
    val askNotifications = {
        app.settings.update { it.copy(askedNotifications = true) }
        if (Build.VERSION.SDK_INT >= 33) ask.launch(Manifest.permission.POST_NOTIFICATIONS)
    }
    val folder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            app.contentResolver.takePersistableUriPermission(uri, FOLDER_ACCESS)
            c.chooseFolder(uri) { SafFolder(app, uri).displayName() }
        }
    }
    val pickFolder = {
        try {
            // İç depolamanın kökü seçilemez; doğrudan Belgeler'den başlamak o uyarıyı göstermez.
            folder.launch(DocumentsContract.buildDocumentUri("com.android.externalstorage.documents", "primary:Documents"))
        } catch (_: ActivityNotFoundException) {
            c.say("Bu telefonda klasör seçici bulunamadı.")
        }
    }
    val saved = rememberSaveableStateHolder()
    Column(
        Modifier
            .fillMaxSize()
            .background(theme.canvas)
            .safeDrawingPadding()
            .imePadding()
    ) {
        val timer = app.timer.current
        val choosing = c.choosing
        Box(Modifier.weight(1f).fillMaxWidth()) {
            when {
                timer != null -> FocusScreen(app, timer)
                choosing != null -> ChooseScreen(app, choosing, askNotifications)
                c.screen == Screen.SETTINGS -> SettingsScreen(app, pickFolder)
                c.screen == Screen.POOL -> PoolScreen(app)
                // Taslak metin, havuz veya odak ekranından dönünce yerinde durur.
                else -> saved.SaveableStateProvider("day") { DayScreen(app, pickFolder, askNotifications) }
            }
        }
        val message = c.message
        if (timer == null && choosing == null && message != null) {
            Line()
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Label(
                    message.text,
                    Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite },
                    14.sp,
                )
                message.undo?.let { FlatButton("Geri al", { c.undo(it) }) }
            }
        }
    }
    BackHandler(app.timer.current == null && c.choosing == null && c.screen != Screen.DAY) {
        if (c.suggestion != null) c.closeSuggestion() else c.screen = Screen.DAY
    }
}
