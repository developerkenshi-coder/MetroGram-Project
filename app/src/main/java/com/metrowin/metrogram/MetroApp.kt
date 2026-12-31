package com.metrowin.metrogram

import android.app.Application

class MetroApp : Application() {
    override fun onCreate() {
        super.onCreate()
        // The files read before the first frame are loaded on another thread, so the screen waits less for them. Who reads them still waits until they are whole.
        Thread({ listOf("tgsecurity", "look", "tglook", "tgsafe").forEach { getSharedPreferences(it, MODE_PRIVATE) } }, "prefs").start()
    }
}
