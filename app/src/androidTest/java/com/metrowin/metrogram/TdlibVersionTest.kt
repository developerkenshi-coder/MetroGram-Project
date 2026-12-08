package com.metrowin.metrogram

import androidx.test.ext.junit.runners.AndroidJUnit4
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.drinkless.tdlib.Client
import org.drinkless.tdlib.TdApi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** The native TDLib built by scripts/tdlib/build.sh loads and answers; the version is the pinned one (TD_VERSION in the script). */
@RunWith(AndroidJUnit4::class)
class TdlibVersionTest {
    @Test
    fun versionIsThePinnedOne() {
        Client.execute(TdApi.SetLogVerbosityLevel(0))
        val answer = arrayOfNulls<TdApi.Object>(1)
        val done = CountDownLatch(1)
        val client = Client.create({ }, null, null)
        client.send(TdApi.GetOption("version")) { answer[0] = it; done.countDown() }
        assertTrue("TDLib did not answer", done.await(20, TimeUnit.SECONDS))
        assertEquals("1.8.71", (answer[0] as TdApi.OptionValueString).value)
        client.send(TdApi.Close()) { }
    }
}
