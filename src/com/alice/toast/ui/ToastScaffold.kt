package com.alice.toast

import android.graphics.Color as AndroidColor
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.orange.core.haptics.OrangeHapticType
import com.orange.core.haptics.rememberOrangeHaptics
import com.orange.core.motion.OrangeMotion
import com.orange.core.motion.OrangeNoSystemOverscroll
import com.orange.core.motion.orangeEdgeFade
import com.orange.core.motion.orangeOverScroll
import com.orange.core.shape.G2RoundedCornerShape
import com.orange.core.theme.OrangeTheme
import com.orange.core.theme.readSystemTexturedTier
import com.orange.core.theme.readSystemTouchLightEnabled
import com.orange.glass.LocalOrangeGlassQuality
import com.orange.glass.OrangeGlassQuality
import com.orange.navigation.OrangeCenteredContent
import com.orange.ui.OrangeBottomSheet
import com.orange.ui.OrangeIconButton
import com.orange.ui.OrangeText
import com.orange.ui.OrangeTopAppBar
import kotlin.math.abs

private val TOAST_SEED_COLOR = Color(0xFFB04518)

/** Shared Orange UI theme wrapper and edge-to-edge system bar setup across activities. */
@Composable
internal fun ToastThemeShell(
    activity: ComponentActivity,
    content: @Composable () -> Unit,
) {
    val darkTheme = isSystemInDarkTheme()
    val initialTier = remember(activity) { readSystemTexturedTier(activity) }
    val initialTouchLight = remember(activity) { readSystemTouchLightEnabled(activity) }

    DisposableEffect(darkTheme) {
        activity.enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.auto(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT) { darkTheme },
            navigationBarStyle = SystemBarStyle.auto(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT) { darkTheme },
        )
        onDispose {}
    }

    OrangeTheme(
        darkTheme = darkTheme,
        seedColor = TOAST_SEED_COLOR,
        texturedTier = initialTier,
        touchLightEnabled = initialTouchLight,
    ) {
        CompositionLocalProvider(LocalOrangeGlassQuality provides OrangeGlassQuality.Balanced) {
            OrangeNoSystemOverscroll(content = content)
        }
    }
}

/** Standard full-height secondary page scaffold with safe-area padding, OrangeTopAppBar, and large-screen max width. */
@Composable
internal fun SubPageScaffold(
    title: String,
    contentPadding: PaddingValues,
    onBack: () -> Unit,
    maxWidth: Dp = UiSpace.SubPageMaxWidth,
    trailing: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = OrangeTheme.colors
    val layoutDir = LocalLayoutDirection.current
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.pageBackground)
            .padding(
                start = contentPadding.calculateStartPadding(layoutDir),
                top = contentPadding.calculateTopPadding(),
                end = contentPadding.calculateEndPadding(layoutDir),
                bottom = contentPadding.calculateBottomPadding(),
            ),
    ) {
        OrangeTopAppBar(
            title = title,
            compact = true,
            applyStatusBarsPadding = false,
            navigationIcon = {
                OrangeIconButton(onClick = onBack, size = UiHeight.ActionButton, useGlass = false) {
                    ToastBackIcon(size = 18.dp, tint = colors.textPrimary)
                }
            },
            actions = {
                if (trailing != null) trailing()
            },
        )
        Box(modifier = Modifier.weight(1f)) {
            OrangeCenteredContent(maxWidth = maxWidth) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = UiSpace.ScreenHorizontal),
                    content = content,
                )
            }
        }
    }
}

/** Full-bleed secondary page scaffold for two-pane studios/centers managing their own inner padding. */
@Composable
internal fun FullWidthSubPageScaffold(
    title: String,
    contentPadding: PaddingValues,
    onBack: () -> Unit,
    actions: @Composable RowScope.() -> Unit = {},
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = OrangeTheme.colors
    val layoutDir = LocalLayoutDirection.current
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.pageBackground)
            .padding(
                start = contentPadding.calculateStartPadding(layoutDir),
                top = contentPadding.calculateTopPadding(),
                end = contentPadding.calculateEndPadding(layoutDir),
                bottom = contentPadding.calculateBottomPadding(),
            ),
    ) {
        OrangeTopAppBar(
            title = title,
            compact = true,
            applyStatusBarsPadding = false,
            navigationIcon = {
                OrangeIconButton(onClick = onBack, size = UiHeight.ActionButton, useGlass = false) {
                    ToastBackIcon(size = 18.dp, tint = colors.textPrimary)
                }
            },
            actions = actions,
        )
        content()
    }
}

/** Standard scrollable detail bottom sheet wrapper for compact screens. */
@Composable
internal fun DetailBottomSheet(
    visible: Boolean,
    title: String?,
    onDismiss: () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    OrangeBottomSheet(
        visible = visible,
        onDismissRequest = onDismiss,
        title = title,
    ) {
        if (visible) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState())
                    .orangeOverScroll(),
                content = content,
            )
        }
    }
}

/** Compact flush icon button without horizontal 48dp touch-target inflation, so edges align with full-width rows. */
@Composable
internal fun FlushIconButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 34.dp,
    shape: Shape = CircleShape,
    selected: Boolean = false,
    enabled: Boolean = true,
    containerColor: Color? = null,
    badgeColor: Color? = null,
    content: @Composable () -> Unit,
) {
    val colors = OrangeTheme.colors
    val bg = containerColor ?: if (selected) colors.primary.copy(alpha = 0.14f) else colors.buttonGrayFill
    Box(
        modifier = modifier
            .size(size)
            .alpha(if (enabled) 1f else 0.45f),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .clip(shape)
                .background(bg)
                .semantics { role = Role.Button }
                .clickable(enabled = enabled, onClick = onClick),
            contentAlignment = Alignment.Center,
        ) {
            content()
        }
        if (badgeColor != null) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 1.dp, end = 1.dp)
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(badgeColor),
            )
        }
    }
}

/**
 * Lightweight editorial underline tab strip (`36.dp` height) integrated directly inside the flat-bottom
 * workbench header — zero nested pills/tracks/borders.
 */
@Composable
internal fun WorkbenchSubTabStrip(
    tabs: List<String>,
    selectedIndex: Int,
    onTabSelected: (Int) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    equalWidth: Boolean = false,
) {
    if (tabs.isEmpty()) return
    val colors = OrangeTheme.colors
    val haptics = rememberOrangeHaptics()
    val clamped = selectedIndex.coerceIn(0, tabs.lastIndex)

    @Composable
    fun TabItem(index: Int, label: String, itemModifier: Modifier, indicatorWidth: Dp) {
        val isSelected = index == clamped
        val textColor by animateColorAsState(
            targetValue = if (isSelected) colors.primary else colors.textSecondary,
            animationSpec = OrangeMotion.snappySpring(),
            label = "wb_subtab_fg_$index",
        )
        Box(
            modifier = itemModifier
                .fillMaxHeight()
                .semantics {
                    role = Role.Tab
                    selected = isSelected
                }
                .clickable(
                    enabled = enabled,
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = {
                        if (!isSelected) haptics.perform(OrangeHapticType.SegmentTick)
                        onTabSelected(index)
                    },
                ),
            contentAlignment = Alignment.Center,
        ) {
            OrangeText(
                text = label,
                color = textColor,
                fontSize = 13.sp,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
            )
            if (isSelected) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .width(indicatorWidth)
                        .height(2.5.dp)
                        .clip(CircleShape)
                        .background(colors.primary),
                )
            }
        }
    }

    if (equalWidth) {
        Row(
            modifier = modifier
                .fillMaxWidth()
                .height(36.dp)
                .alpha(if (enabled) 1f else 0.45f)
                .selectableGroup(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            tabs.forEachIndexed { index, label ->
                TabItem(
                    index = index,
                    label = label,
                    itemModifier = Modifier.weight(1f),
                    indicatorWidth = 22.dp,
                )
            }
        }
    } else {
        val listState = rememberLazyListState()
        LaunchedEffect(clamped, tabs.size) {
            val layoutInfo = listState.layoutInfo
            val item = layoutInfo.visibleItemsInfo.firstOrNull { it.index == clamped }
            if (item != null && layoutInfo.viewportSize.width > 0) {
                val viewportCenter = (layoutInfo.viewportStartOffset + layoutInfo.viewportEndOffset) / 2
                val itemCenter = item.offset + item.size / 2
                if (abs(itemCenter - viewportCenter) > 4) {
                    listState.animateScrollToItem(
                        index = clamped,
                        scrollOffset = -(layoutInfo.viewportSize.width - item.size) / 2,
                    )
                }
            } else {
                listState.animateScrollToItem(index = clamped)
                val afterInfo = listState.layoutInfo
                val afterItem = afterInfo.visibleItemsInfo.firstOrNull { it.index == clamped }
                if (afterItem != null && afterInfo.viewportSize.width > 0) {
                    listState.animateScrollToItem(
                        index = clamped,
                        scrollOffset = -(afterInfo.viewportSize.width - afterItem.size) / 2,
                    )
                }
            }
        }
        LazyRow(
            state = listState,
            modifier = modifier
                .fillMaxWidth()
                .height(36.dp)
                .orangeEdgeFade(
                    fadeStart = listState.canScrollBackward,
                    fadeEnd = listState.canScrollForward,
                    fadeWidth = 20.dp,
                )
                .alpha(if (enabled) 1f else 0.45f)
                .selectableGroup(),
            horizontalArrangement = Arrangement.spacedBy(18.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            itemsIndexed(
                items = tabs,
                key = { index, label -> "${index}_$label" },
            ) { index, label ->
                TabItem(
                    index = index,
                    label = label,
                    itemModifier = Modifier,
                    indicatorWidth = 20.dp,
                )
            }
        }
    }
}
