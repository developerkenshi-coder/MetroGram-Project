package com.metrowin.metrogram.telegram

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.performSemanticsAction

/** The less used commands of a message are behind "more": open it when the one wanted is not in sight. */
internal fun ComposeTestRule.openMore(tag: String) {
    if (!tag.startsWith("tg:act:") || onAllNodes(androidx.compose.ui.test.hasTestTag(tag), true).fetchSemanticsNodes().isNotEmpty()) return
    val more = onAllNodes(androidx.compose.ui.test.hasTestTag("tg:act:more"))
    if (more.fetchSemanticsNodes().isEmpty()) return
    more[0].performSemanticsAction(SemanticsActions.OnClick)
    waitForIdle()
}
