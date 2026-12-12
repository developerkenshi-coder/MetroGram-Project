package com.metrowin.metrogram.telegram

import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class TgDocMimeTest {
    @Test fun anInstallerFileIsAlwaysThePackageTypeSoThePhoneOffersTheInstaller() {
        val apk = "application/vnd.android.package-archive"
        assertEquals(apk, docMime("app.apk", "application/octet-stream"))
        assertEquals(apk, docMime("App.APK", ""))
        assertEquals(apk, docMime("app.apk", "application/zip"))
    }

    @Test fun aVagueTypeFallsBackToTheExtensionAndAGoodTypeIsKept() {
        assertEquals("application/pdf", docMime("a.pdf", "application/octet-stream"))
        assertEquals("application/pdf", docMime("a.pdf", ""))
        assertEquals("audio/ogg", docMime("a.bin", "audio/ogg"))
        assertEquals("*/*", docMime("noext", ""))
    }
}
