package com.alice.toast

import android.os.Build
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.orange.core.shape.G2RoundedCornerShape
import com.orange.core.theme.OrangeTheme
import com.orange.ui.OrangeButton
import com.orange.ui.OrangeButtonStyle
import com.orange.ui.OrangeDivider
import com.orange.ui.OrangeSnackbarHostState
import com.orange.ui.OrangeText
import java.util.Locale
import kotlinx.coroutines.delay

/**
 * Lightweight global progress stepper shared by online (4-step) and offline (3-step) shells.
 * Uses a flat underline indicator so it never visually competes with page-level segmented tabs.
 */
@Composable
internal fun WizardStepperBar(
    steps: List<String>,
    currentStep: Int,
    onSelectStep: (Int) -> Unit,
    modifier: Modifier = Modifier,
    stepBadges: List<String?> = emptyList(),
    stepDots: Set<Int> = emptySet(),
) {
    val colors = OrangeTheme.colors
    Row(
        modifier = modifier.height(34.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        steps.forEachIndexed { idx, label ->
            val active = idx == currentStep
            val completed = idx < currentStep
            val badge = stepBadges.getOrNull(idx)?.takeIf { it.isNotBlank() }
            val showDot = badge == null && idx in stepDots

            val badgeBg = when {
                active -> colors.primary
                completed -> colors.primary.copy(alpha = 0.16f)
                else -> colors.buttonGrayFill
            }
            val badgeText = when {
                active -> Color.White
                completed -> colors.primary
                else -> colors.textSecondary
            }
            val labelColor = when {
                active -> colors.primary
                completed -> colors.primary.copy(alpha = 0.85f)
                else -> colors.textSecondary
            }

            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = { onSelectStep(idx) },
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                    modifier = Modifier.padding(horizontal = 2.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(15.dp)
                            .clip(CircleShape)
                            .background(badgeBg),
                        contentAlignment = Alignment.Center,
                    ) {
                        OrangeText(
                            text = "${idx + 1}",
                            fontSize = 9.5.sp,
                            fontWeight = FontWeight.Bold,
                            color = badgeText,
                            maxLines = 1,
                        )
                    }
                    Spacer(Modifier.width(4.dp))
                    OrangeText(
                        text = label,
                        fontSize = 12.sp,
                        fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                        color = labelColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (badge != null) {
                        Spacer(Modifier.width(3.dp))
                        Box(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(colors.primary.copy(alpha = 0.14f))
                                .padding(horizontal = 4.dp, vertical = 0.5.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            OrangeText(
                                text = badge,
                                fontSize = 9.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = colors.primary,
                                maxLines = 1,
                            )
                        }
                    } else if (showDot) {
                        Spacer(Modifier.width(3.dp))
                        Box(
                            modifier = Modifier
                                .size(5.dp)
                                .clip(CircleShape)
                                .background(colors.primary),
                        )
                    }
                }
                if (active) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .width(26.dp)
                            .height(2.5.dp)
                            .clip(CircleShape)
                            .background(colors.primary),
                    )
                }
            }
        }
    }
}

/**
 * Directional step transition for wizard navigation (forward slides left, back slides right).
 */
internal fun wizardStepTransition(initialStep: Int, targetStep: Int): ContentTransform = when {
    targetStep > initialStep ->
        (slideInHorizontally(animationSpec = tween(200)) { it / 14 } + fadeIn(tween(180))) togetherWith
            (slideOutHorizontally(animationSpec = tween(160)) { -it / 14 } + fadeOut(tween(140)))
    targetStep < initialStep ->
        (slideInHorizontally(animationSpec = tween(200)) { -it / 14 } + fadeIn(tween(180))) togetherWith
            (slideOutHorizontally(animationSpec = tween(160)) { it / 14 } + fadeOut(tween(140)))
    else -> fadeIn() togetherWith fadeOut()
}

/**
 * Shared bottom wizard navigation bar with safe `minHeight = 42.dp` (never hard-clamp button height).
 */
@Composable
internal fun UnifiedBottomStepBar(
    nextLabel: String,
    onNext: () -> Unit,
    modifier: Modifier = Modifier,
    prevLabel: String? = "上一步",
    onPrev: (() -> Unit)? = null,
    nextEnabled: Boolean = true,
    nextStyle: OrangeButtonStyle = OrangeButtonStyle.Primary,
    extraLabel: String? = null,
    extraEnabled: Boolean = true,
    onExtra: (() -> Unit)? = null,
    contentPadding: PaddingValues = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
    topAccessory: (@Composable () -> Unit)? = null,
) {
    Column(modifier = modifier.fillMaxWidth()) {
        OrangeDivider()
        topAccessory?.invoke()
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(contentPadding),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (prevLabel != null && onPrev != null) {
                OrangeButton(
                    text = prevLabel,
                    style = OrangeButtonStyle.Secondary,
                    minHeight = 42.dp,
                    onClick = onPrev,
                )
            }
            OrangeButton(
                text = nextLabel,
                style = nextStyle,
                enabled = nextEnabled,
                minHeight = 42.dp,
                modifier = Modifier.weight(1f),
                onClick = onNext,
            )
            if (extraLabel != null && onExtra != null) {
                OrangeButton(
                    text = extraLabel,
                    style = OrangeButtonStyle.Secondary,
                    enabled = extraEnabled,
                    minHeight = 42.dp,
                    onClick = onExtra,
                )
            }
        }
    }
}

/**
 * Pure public-`Build` post-export icon apply guide shown across both offline and online export centers.
 */
internal fun deviceApplyGuideHint(): String = deviceApplyGuideHintForFormat(
    extension = "apk",
    isApk = true,
    isVendorTheme = false,
)

internal fun deviceApplyGuideHintForFormat(
    extension: String,
    isApk: Boolean,
    isVendorTheme: Boolean,
): String {
    val brand = (Build.BRAND ?: "").lowercase(Locale.ROOT)
    val maker = (Build.MANUFACTURER ?: "").lowercase(Locale.ROOT)
    val combined = "$brand $maker"
    if (isApk) {
        return when {
            "oppo" in combined || "oneplus" in combined || "realme" in combined || "oplus" in combined ->
                "启用路径：设置 → 壁纸与个性化 → 图标 → 选择已安装的图标包"
            "vivo" in combined || "iqoo" in combined ->
                "启用路径：OriginOS 7 设置 → 桌面、锁屏与壁纸 → 图标（旧版请改用 .itz）"
            "samsung" in combined ->
                "启用路径：Good Lock → Theme Park → 图标 → 选择已安装的图标包"
            "xiaomi" in combined || "redmi" in combined || "poco" in combined || "blackshark" in combined ->
                "提示：澎湃 / MIUI 系统桌面通常不支持直接选图标包，建议改用 .mtz 主题或第三方桌面"
            "huawei" in combined ->
                "提示：鸿蒙 / EMUI 系统桌面通常不支持直接选图标包，建议改用 .hwt 主题"
            "honor" in combined || "hihonor" in combined ->
                "提示：MagicOS 系统桌面通常不支持直接选图标包，建议改用 .hnt 主题"
            else -> "启用路径：在系统或桌面启动器的图标设置中选择已安装的图标包即可生效"
        }
    }
    if (!isVendorTheme) {
        return when (extension.lowercase(Locale.ROOT)) {
            "zip" -> "已保存压缩包，按需导入模块管理器或手动选用 PNG"
            else -> "导出完成，请前往对应工具导入"
        }
    }
    return when (extension.lowercase(Locale.ROOT)) {
        "hwt" -> "导入步骤：复制到内部存储 Huawei/Themes → 打开「主题」→ 我的 → 混搭 → 图标"
        "hnt" -> "导入步骤：复制到内部存储 Honor/Themes → 打开「主题」→ 我的 → 混搭 → 图标"
        "mtz" -> "启用路径：导入第三方 .mtz（需自行查找教程）→ 主题混搭中只勾「图标」"
        "itz" -> "启用路径：导入第三方 .itz（需自行查找教程）→ 设置 → 桌面、锁屏与壁纸 → 图标"
        "theme" -> "启用路径：导入第三方 .theme（ColorOS 建议优先使用图标包 APK）"
        else -> "导出完成，请按对应系统教程导入主题"
    }
}

/**
 * Compact translucent floating toast pill positioned above bottom action bars.
 */
@Composable
internal fun TusiToastOverlay(
    hostState: OrangeSnackbarHostState,
    modifier: Modifier = Modifier,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
    onDismiss: () -> Unit = {},
) {
    val active = hostState.currentData
    val hasAction = !actionLabel.isNullOrBlank() && onAction != null
    LaunchedEffect(active?.id, hasAction) {
        if (active != null) {
            val waitMs = if (hasAction) 4_500L else active.duration.durationMs
            if (waitMs > 0L) {
                delay(waitMs)
                if (hostState.currentData?.id == active.id) {
                    hostState.dismiss()
                    onDismiss()
                }
            }
        }
    }
    AnimatedContent(
        targetState = active,
        contentKey = { it?.id },
        transitionSpec = { fadeIn() togetherWith fadeOut() },
        label = "tusi_toast_pill",
        modifier = modifier,
    ) { data ->
        if (data != null) {
            val shape = G2RoundedCornerShape(14.dp)
            Row(
                modifier = Modifier
                    .wrapContentWidth()
                    .widthIn(max = 340.dp)
                    .clip(shape)
                    .background(Color(0xD8161920))
                    .border(0.75.dp, Color(0x2EFFFFFF), shape)
                    .clickable {
                        hostState.dismiss()
                        onDismiss()
                    }
                    .padding(horizontal = 14.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OrangeText(
                    text = data.message,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.Medium,
                    color = Color(0xFFF5F7FA),
                    textAlign = if (hasAction) TextAlign.Start else TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (hasAction) {
                    OrangeText(
                        text = actionLabel!!,
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color(0xFFFFB07C),
                        modifier = Modifier
                            .clip(G2RoundedCornerShape(8.dp))
                            .clickable {
                                val act = onAction
                                hostState.dismiss()
                                onDismiss()
                                act?.invoke()
                            }
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                }
            }
        }
    }
}
