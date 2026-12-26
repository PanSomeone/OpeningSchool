package com.openschedule.app

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.openschedule.core.model.ThemeMode
import com.openschedule.core.ui.OpenScheduleTheme

class MainActivity : ComponentActivity() {

    private val requestedTab = mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        requestedTab.value = intent?.getStringExtra(EXTRA_OPEN_TAB)

        val graph = (application as OpenScheduleApp).graph

        setContent {
            val settings by graph.settingsStore.settings.collectAsStateWithLifecycle()
            val dark = when (settings.themeMode) {
                ThemeMode.SYSTEM -> isSystemInDarkTheme()
                ThemeMode.LIGHT -> false
                ThemeMode.DARK -> true
            }

            SideEffect {
                WindowCompat.getInsetsController(window, window.decorView).apply {
                    isAppearanceLightStatusBars = !dark
                    isAppearanceLightNavigationBars = !dark
                }
            }

            OpenScheduleTheme(themeMode = settings.themeMode) {
                AppShell(
                    graph = graph,
                    requestedDestination = requestedTab.value,
                    onDestinationConsumed = { requestedTab.value = null },
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        intent.getStringExtra(EXTRA_OPEN_TAB)?.takeIf { it.isNotBlank() }?.let {
            requestedTab.value = it
        }
    }

    companion object {
        const val EXTRA_OPEN_TAB = "open_tab"
    }
}
