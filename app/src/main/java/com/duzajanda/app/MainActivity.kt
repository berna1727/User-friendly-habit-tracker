package com.duzajanda.app

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import com.duzajanda.app.ui.LocalAjandaTheme
import com.duzajanda.app.ui.Root
import com.duzajanda.app.ui.themeFor

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) handle(intent)
        setContent {
            val theme = themeFor(ajanda.settings.value)
            LaunchedEffect(theme.dark) {
                val bars = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT) { theme.dark }
                enableEdgeToEdge(bars, bars)
            }
            CompositionLocalProvider(LocalAjandaTheme provides theme) { Root(ajanda) }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    private fun handle(intent: Intent) {
        // Son uygulamalardan dönüşte eski istek yinelenmez.
        val old = intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0
        if (intent.action == NEW_ENTRY && !old) ajanda.controller.startEntry()
    }

    companion object {
        const val NEW_ENTRY = "com.duzajanda.app.YENI"
    }

    override fun onStop() {
        ajanda.controller.flush()
        super.onStop()
    }
}
