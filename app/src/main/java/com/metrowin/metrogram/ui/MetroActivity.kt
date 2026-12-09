package com.metrowin.metrogram.ui

import android.app.ActivityManager
import android.graphics.Bitmap
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.graphics.toArgb

/** The shell of the app: an activity in the look of Windows Phone (the accent and the light or dark theme the user chose), edge to edge. Back leaves the app unless [Content] handles it first (a `BackHandler`). */
abstract class MetroActivity : ComponentActivity() {
    @Composable
    protected abstract fun Content()

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        Look.load(this)
        // The window shows before the first frame: it follows the choice of the app (not only the theme of Android), or it flashes white on a black page.
        val night = resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
        val dark = when (Look.theme) { Look.DARK -> true; Look.LIGHT -> false; else -> night }
        window.setBackgroundDrawable(ColorDrawable((if (dark) DarkColors else LightColors).background.toArgb()))
        // 0 in the animation scale of the developer options (or the "remove animations" of Android): the pages just appear.
        val reduce = Settings.Global.getFloat(contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
        setContent {
            val dark = when (Look.theme) {
                Look.DARK -> true
                Look.LIGHT -> false
                else -> isSystemInDarkTheme()
            }
            val accent = MetroAccents[Look.accent]
            MetroTheme(accent, dark, reduce) {
                // Light page: dark icons in the bars.
                LaunchedEffect(dark) {
                    val bar = if (dark) SystemBarStyle.dark(Color.TRANSPARENT) else SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
                    enableEdgeToEdge(statusBarStyle = bar, navigationBarStyle = bar)
                }
                // The Recents of Android show the name of the app and the accent of the theme.
                LaunchedEffect(accent) {
                    @Suppress("DEPRECATION")
                    setTaskDescription(ActivityManager.TaskDescription(title.toString(), null as Bitmap?, accent.toArgb() or 0xFF000000.toInt()))
                }
                CompositionLocalProvider(LocalAppTitle provides title.toString()) { Content() }
            }
        }
    }
}
