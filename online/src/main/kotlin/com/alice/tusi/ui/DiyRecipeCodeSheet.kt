package com.alice.tusi.ui

import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.alice.toast.ToastAppearanceBridge
import com.orange.core.shape.G2RoundedCornerShape
import com.orange.core.theme.OrangeTheme
import com.orange.ui.OrangeBottomSheet
import com.orange.ui.OrangeButton
import com.orange.ui.OrangeButtonStyle
import com.orange.ui.OrangeCard
import com.orange.ui.OrangeTag
import com.orange.ui.OrangeTagTone
import com.orange.ui.OrangeText
import com.orange.ui.OrangeTextField

@Composable
internal fun DiyRecipeCodeSheet(
    hub: HubState,
    onApplyCode: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val ctx = LocalContext.current
    val colors = OrangeTheme.colors
    val activeCode = hub.activeRecipe.appearanceCode
    val styleId = hub.activeRecipe.primaryStyleId
    val summary = remember(activeCode, styleId) {
        ToastAppearanceBridge.summaryFor(activeCode, styleId)
    }
    val recipeCode = remember(activeCode) {
        ToastAppearanceBridge.exportRecipeCode(activeCode)
    }
    var importInput by remember { mutableStateOf("") }

    OrangeBottomSheet(
        visible = true,
        onDismissRequest = onDismiss,
        title = "外观配方码",
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            OrangeCard(contentPadding = PaddingValues(12.dp)) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        OrangeText(
                            text = "当前外观",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = colors.textPrimary,
                        )
                        OrangeTag(text = summary, tone = OrangeTagTone.Primary)
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(G2RoundedCornerShape(8.dp))
                            .background(colors.pageBackground)
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                    ) {
                        OrangeText(
                            text = recipeCode,
                            fontSize = 11.sp,
                            fontFamily = FontFamily.Monospace,
                            color = colors.textSecondary,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    OrangeButton(
                        text = "复制当前外观码",
                        style = OrangeButtonStyle.Secondary,
                        minHeight = 36.dp,
                        modifier = Modifier.fillMaxWidth(),
                        onClick = { hub.copyText("外观码", recipeCode, "已复制外观码") },
                    )
                }
            }

            OrangeCard(contentPadding = PaddingValues(12.dp)) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OrangeText(
                        text = "导入配方码",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.textPrimary,
                    )
                    OrangeTextField(
                        value = importInput,
                        onValueChange = { importInput = it.take(240) },
                        placeholder = "粘贴 TR1- 外观码或分享文案",
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        OrangeButton(
                            text = "粘贴",
                            style = OrangeButtonStyle.Secondary,
                            minHeight = 36.dp,
                            modifier = Modifier.weight(1f),
                            onClick = {
                                val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                val clip = cm?.primaryClip
                                    ?.takeIf { it.itemCount > 0 }
                                    ?.getItemAt(0)
                                    ?.coerceToText(ctx)
                                    ?.toString()
                                    .orEmpty()
                                if (clip.isBlank()) {
                                    hub.toast("剪贴板为空")
                                } else {
                                    importInput = clip.take(240)
                                }
                            },
                        )
                        OrangeButton(
                            text = "导入应用",
                            minHeight = 36.dp,
                            modifier = Modifier.weight(1.3f),
                            onClick = {
                                val parsed = ToastAppearanceBridge.tryParseRecipeCode(importInput)
                                if (parsed == null) {
                                    hub.toast("未识别到有效外观码，请检查 TR1- 开头文本")
                                } else {
                                    onApplyCode(parsed)
                                    hub.toast("已导入外观配方")
                                    onDismiss()
                                }
                            },
                        )
                    }
                }
            }
        }
    }
}
