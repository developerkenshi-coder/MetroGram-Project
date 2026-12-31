package com.metrowin.metrogram.call

import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.text.input.KeyboardCapitalization
import org.drinkless.tdlib.TdApi
import com.metrowin.metrogram.telegram.Toggle
import com.metrowin.metrogram.telegram.TgContactCall
import androidx.compose.runtime.produceState
import androidx.compose.runtime.collectAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.metrowin.metrogram.R
import com.metrowin.metrogram.telegram.TgSession
import com.metrowin.metrogram.ui.ButtonRole
import com.metrowin.metrogram.ui.MetroButton
import com.metrowin.metrogram.ui.MetroTextField
import com.metrowin.metrogram.ui.PageNote

/** The line at the top of the app while a call goes on elsewhere: a touch brings its page back. */
@Composable
fun CallBanner(call: CallUi?) {
    val context = LocalContext.current
    if (call == null || call.phase == CallPhase.Ended) return
    val view = androidx.compose.ui.platform.LocalView.current
    val at = androidx.compose.runtime.remember { intArrayOf(0, 0, 0, 0) }
    MetroButton(stringResource(R.string.tg_call_return), Modifier.fillMaxWidth().navigationBarsPadding().onGloballyPositioned { val b = it.boundsInWindow(); at[0] = b.left.toInt(); at[1] = b.top.toInt(); at[2] = b.width.toInt(); at[3] = b.height.toInt() }.testTag("call:banner"), ButtonRole.Primary) {
        context.startActivity(CallActivity.intent(context), android.app.ActivityOptions.makeScaleUpAnimation(view, at[0], at[1], at[2], at[3]).toBundle())
    }
}
