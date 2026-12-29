package com.alice.toast

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.ui.unit.dp

/** Single-source visual tokens aligned with `orange-ui 0.5.0-alpha03` (`OrangeCard` default `12.dp`). */
internal object UiRadius {
    val Card = 12.dp
    val Inner = 10.dp
    val Compact = 8.dp
    val Showcase = 18.dp
}

internal object UiHeight {
    val TopBar = 48.dp
    val QuickBar = 36.dp
    val ActionButton = 36.dp
    val SegmentedTab = 38.dp
    val Chip = 32.dp
    val ChipCompact = 28.dp
}

internal object UiSpace {
    val ScreenHorizontal = 16.dp
    val CardPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp)
    val BannerPadding = PaddingValues(horizontal = 12.dp, vertical = 9.dp)
    val SubPageMaxWidth = 720.dp
    val TwoPaneMasterWidth = 420.dp
    val WorkbenchMasterWidth = 520.dp
}

internal fun copyToClipboard(
    ctx: Context,
    label: String,
    text: String,
    state: ToastAppState? = null,
    toastMessage: String? = null,
) {
    val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
    cm?.setPrimaryClip(ClipData.newPlainText(label, text))
    if (state != null && toastMessage != null) state.toast(toastMessage)
}
