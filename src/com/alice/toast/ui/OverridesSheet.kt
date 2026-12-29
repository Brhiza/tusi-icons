package com.alice.toast

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.orange.core.motion.orangeOverScroll
import com.orange.core.theme.OrangeTheme
import com.orange.ui.OrangeBottomSheet
import com.orange.ui.OrangeButton
import com.orange.ui.OrangeButtonStyle
import com.orange.ui.OrangeCard
import com.orange.ui.OrangeChip
import com.orange.ui.OrangeEmptyState
import com.orange.ui.OrangeIconButton
import com.orange.ui.OrangeText

@Composable
internal fun OverridesSheet(state: ToastAppState) {
    if (!state.showOverridesSheet) return
    val colors = OrangeTheme.colors
    val overrides = state.toneProfile.allOverrideKeys().filter { Product.SMARTISAN || !it.startsWith("s/") }

    OrangeBottomSheet(
        visible = true,
        onDismissRequest = { state.showOverridesSheet = false },
        title = "单枚微调（${overrides.size}）",
        headerTrailing = if (overrides.isNotEmpty()) {
            {
                OrangeChip(
                    label = "全部恢复",
                    onClick = { state.clearAllSingleTones() },
                    minHeight = UiHeight.Chip,
                )
            }
        } else {
            null
        },
    ) {
        if (overrides.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 28.dp),
                contentAlignment = Alignment.Center,
            ) {
                OrangeEmptyState(
                    title = "还没有单独微调的图标",
                    description = "点开任意图标即可单独调整。",
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false)
                    .orangeOverScroll(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(top = 4.dp, bottom = 8.dp),
            ) {
                items(overrides, key = { it }) { key ->
                    val name = state.labelForKey(key)
                    val tone = state.toneProfile.resolve(key)
                    val bd = state.toneProfile.resolveBackdrop(key)
                    OrangeCard(contentPadding = UiSpace.CardPadding) {
                        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            ToastIconShowcaseBox(
                                state = state,
                                key = key,
                                size = 44.dp,
                                iconSize = 38.dp,
                                cornerRadius = UiRadius.Inner,
                                tone = tone,
                                backdrop = bd,
                            )
                            Spacer(Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                OrangeText(
                                    name,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = colors.textPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                OrangeText(
                                    state.toneProfile.overrideSummary(key),
                                    fontSize = 11.sp,
                                    color = colors.textSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            OrangeButton(
                                onClick = {
                                    state.openSingleIconStudio(SingleToneTarget(key, name))
                                },
                                style = OrangeButtonStyle.Secondary,
                                minHeight = UiHeight.Chip,
                                cornerRadius = UiRadius.Inner,
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                            ) {
                                OrangeText("编辑", fontSize = 12.sp, color = colors.buttonGrayText)
                            }
                            Spacer(Modifier.width(6.dp))
                            OrangeIconButton(
                                onClick = { state.clearSingleToneLive(key, showToast = true) },
                                size = UiHeight.Chip,
                                useGlass = false,
                                containerColor = colors.destructive.copy(alpha = 0.12f),
                            ) {
                                ToastTrashIcon(size = 15.dp, tint = colors.destructive)
                            }
                        }
                    }
                }
            }
        }
    }
}
