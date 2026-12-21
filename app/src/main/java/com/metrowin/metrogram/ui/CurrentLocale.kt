package com.metrowin.metrogram.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalConfiguration
import java.util.Locale

/** The language of the person now; unlike Locale.getDefault() a change of language makes the screen draw again. */
@Composable
internal fun currentLocale(): Locale = LocalConfiguration.current.locales[0]
