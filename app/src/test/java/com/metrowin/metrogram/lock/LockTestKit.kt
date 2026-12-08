package com.metrowin.metrogram.lock

import com.metrowin.metrogram.security.Crypt
import androidx.compose.ui.test.performTextReplacement
import java.io.File

/** A cipher that does not read like the text it was given, and can be made to fail, in place of the Keystore. */
class FakeCrypt(var broken: Boolean = false) : Crypt {
    override fun encrypt(plain: String) = "sealed:" + plain.reversed()
    override fun decrypt(text: String): String? = if (broken || !text.startsWith("sealed:")) null else text.removePrefix("sealed:").reversed()
}

/** A clock the tests move by hand. */
class Clock(var now: Long = 1_000_000L) { fun read() = now }

fun lockStore(dir: File, clock: Clock, crypt: Crypt = FakeCrypt()) = LockStore(File(dir, "applock.key"), crypt, now = clock::read)

/** Types in the text field that sits under the node with [tag] (the tag is on the box around it). */
fun androidx.compose.ui.test.junit4.ComposeContentTestRule.typeIn(tag: String, text: String) {
    onNode(androidx.compose.ui.test.hasSetTextAction() and androidx.compose.ui.test.hasAnyAncestor(androidx.compose.ui.test.hasTestTag(tag))).performTextReplacement(text)
    waitForIdle()
}

/** A phone without a fingerprint or face sensor. */
object NoSensor : Biometrics {
    override fun available(context: android.content.Context) = false
    override fun ask(context: android.content.Context, title: String, cancel: String, onOk: () -> Unit) = error("not asked")
}
