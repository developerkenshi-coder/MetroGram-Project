package com.metrowin.metrogram.telegram

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.core.content.ContextCompat
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.createBitmap
import androidx.core.graphics.drawable.IconCompat
import com.metrowin.metrogram.R

/** A way to the app with its sign on the colour chosen: the launcher asks the person before it puts it on the home screen. */
internal object TgPinIcon {
    fun add(context: Context, argb: Int) {
        val side = 432
        val picture: Bitmap = createBitmap(side, side)
        val canvas = Canvas(picture)
        canvas.drawColor(argb)
        ContextCompat.getDrawable(context, R.drawable.ic_launcher_foreground)?.apply { setBounds(0, 0, side, side); draw(canvas) }
        val open = Intent(context, TelegramActivity::class.java).setAction(Intent.ACTION_MAIN)
        val shortcut = ShortcutInfoCompat.Builder(context, "colour:$argb")
            .setShortLabel(context.applicationInfo.loadLabel(context.packageManager))
            .setIcon(IconCompat.createWithAdaptiveBitmap(picture))
            .setIntent(open)
            .build()
        runCatching { ShortcutManagerCompat.requestPinShortcut(context, shortcut, null) }
    }
}
