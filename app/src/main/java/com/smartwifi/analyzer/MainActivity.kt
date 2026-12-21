package com.smartwifi.analyzer

import android.content.res.Configuration
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat

class MainActivity : ComponentActivity() {
    private val vm: AppViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Palette.load(this)
        Palette.sysDark = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES
        setContent {
            val sys = isSystemInDarkTheme()
            SideEffect { Palette.sysDark = sys }
            val dark = Palette.dark
            val scheme = if (dark) darkColorScheme(
                primary = Blue, secondary = Violet, background = Bg, surface = CardBg,
                onSurface = Ink, onBackground = Ink, surfaceVariant = Chip, outline = Line
            ) else lightColorScheme(
                primary = Blue, secondary = Violet, background = Bg, surface = CardBg,
                onSurface = Ink, onBackground = Ink, surfaceVariant = Chip, outline = Line
            )
            val view = LocalView.current
            SideEffect {
                val w = window
                w.statusBarColor = Bg.toArgb()
                w.navigationBarColor = CardBg.toArgb()
                val c = WindowCompat.getInsetsController(w, view)
                c.isAppearanceLightStatusBars = !dark
                c.isAppearanceLightNavigationBars = !dark
            }
            MaterialTheme(colorScheme = scheme) { AppRoot(vm) }
        }
    }

    override fun onStart() {
        super.onStart()
        vm.startMonitoring()
    }

    override fun onStop() {
        super.onStop()
        vm.stopMonitoring()
    }
}
