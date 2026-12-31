package com.metrowin.metrogram.ui

import androidx.compose.foundation.layout.Box
import androidx.core.graphics.drawable.toDrawable
import android.app.ActivityManager
import android.graphics.Bitmap
import android.content.res.Configuration
import android.hardware.display.DisplayManager
import android.view.Display
import android.graphics.Color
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.toArgb
import java.time.LocalTime
import kotlinx.coroutines.delay

/** The shell of the app: an activity in the look of Windows Phone (the accent and the light or dark theme the user chose), edge to edge. Back leaves the app unless [Content] handles it first (a `BackHandler`). */
abstract class MetroActivity : ComponentActivity() {
    @Composable
    protected abstract fun Content()

    /** 0 leaves the choice to Android. */
    private fun askRefreshRate(fast: Boolean) {
        val display = getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY) ?: return
        val id = if (fast) fastestMode(display.mode, display.supportedModes) else 0
        window.attributes = window.attributes.apply { preferredDisplayModeId = id }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        Look.load(this)
        // The window shows before the first frame: it follows the choice of the app (not only the theme of Android), or it flashes white on a black page.
        val night = resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
        val dark = Look.dark(night, LocalTime.now().hour)
        window.setBackgroundDrawable((Look.att?.background ?: styleColors(Look.style, dark, Look.accentColor(this), wallpaper(this)).background).toArgb().toDrawable())
        // 0 in the animation scale of the developer options (or the "remove animations" of Android), or battery saver: the pages just appear.
        val reduce = Settings.Global.getFloat(contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f ||
            getSystemService(android.os.PowerManager::class.java)?.isPowerSaveMode == true
        setContent {
            // The theme "night" turns dark at its hour: the hour is looked at again every minute.
            var hour by remember { mutableIntStateOf(LocalTime.now().hour) }
            LaunchedEffect(Unit) { while (true) { delay(60_000); hour = LocalTime.now().hour } }
            val dark = Look.dark(isSystemInDarkTheme(), hour)
            val accent = Look.accentColor(this@MetroActivity)
            LaunchedEffect(Look.fast) { askRefreshRate(Look.fast) }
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
                CompositionLocalProvider(LocalAppTitle provides title.toString()) {
                    Box {
                        Content()
                        MetroToast.Host(androidx.compose.ui.Modifier.align(androidx.compose.ui.Alignment.BottomCenter))
                    }
                }
            }
        }
    }
}

/** The mode with the highest refresh rate among those of the same size as [now]: the resolution never changes. */
internal fun fastestMode(now: Display.Mode, modes: Array<Display.Mode>): Int =
    modes.filter { it.physicalWidth == now.physicalWidth && it.physicalHeight == now.physicalHeight }.maxByOrNull { it.refreshRate }?.modeId ?: 0
