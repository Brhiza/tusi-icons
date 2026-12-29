package com.alice.tusi.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.orange.core.theme.OrangeSpacing
import com.orange.core.theme.OrangeTheme
import com.orange.ui.OrangeButton
import com.orange.ui.OrangeButtonStyle
import com.orange.ui.OrangeDivider
import com.orange.ui.OrangeEmptyState
import com.orange.ui.OrangeSegmentedTabRow

private val REPLACE_MODES = listOf("应用", "系列", "社区")

/**
 * Step 2: Three unified tabs — 应用 (apps + originals toggle + pending cards),
 * 系列 (visualized 14 series + region badges + per-app toggle + diff), and 社区 (online plaza).
 */
@Composable
internal fun AdaptReplaceStep(
    hub: HubState,
    contentPadding: PaddingValues,
    onPickLocalIcon: () -> Unit,
    onSaveSingleIcon: (String) -> Unit,
    onPrev: () -> Unit,
    onNext: () -> Unit,
) {
    val layoutDir = LocalLayoutDirection.current
    val catalog = hub.catalogData
    val mapping = hub.mappingBundle
    val startPad = contentPadding.calculateStartPadding(layoutDir) + 12.dp
    val endPad = contentPadding.calculateEndPadding(layoutDir) + 12.dp
    var modeTab by remember { mutableIntStateOf(0) }

    if (catalog == null || mapping == null) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            OrangeEmptyState(
                title = "暂无云端图库",
                actionText = "立即同步",
                onAction = { hub.refreshAll(forceRemote = true) },
            )
        }
        return
    }

    Column(modifier = Modifier.fillMaxSize()) {
        OrangeSegmentedTabRow(
            tabs = REPLACE_MODES,
            selectedIndex = modeTab,
            onTabSelected = { modeTab = it },
            accentSelected = true,
            height = 30.dp,
            cornerRadius = 10.dp,
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = startPad, end = endPad, top = 4.dp, bottom = 3.dp),
        )

        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            when (modeTab) {
                0 -> AppsReplaceTab(
                    hub = hub,
                    startPad = startPad,
                    endPad = endPad,
                )
                1 -> SeriesVisualTab(
                    hub = hub,
                    startPad = startPad,
                    endPad = endPad,
                )
                else -> CommunityPlazaTab(
                    hub = hub,
                    startPad = startPad,
                    endPad = endPad,
                )
            }
        }

        OrangeDivider()
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(
                    start = startPad,
                    end = endPad,
                    top = 5.dp,
                    bottom = contentPadding.calculateBottomPadding() + 5.dp,
                ),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OrangeButton(
                text = "上一步",
                style = OrangeButtonStyle.Secondary,
                minHeight = 38.dp,
                modifier = Modifier.height(38.dp),
                onClick = onPrev,
            )
            OrangeButton(
                text = "下一步：DIY",
                minHeight = 38.dp,
                modifier = Modifier.weight(1f).height(38.dp),
                onClick = onNext,
            )
        }
    }

    hub.pendingCompareApp?.let { app ->
        AppIconReplaceSheet(
            hub = hub,
            app = app,
            onPickLocalIcon = {
                hub.pendingLocalIconTarget = app
                hub.pendingCompareApp = null
                onPickLocalIcon()
            },
            onSaveSingleIcon = onSaveSingleIcon,
        )
    }

    hub.pendingCommunityApply?.let { entry ->
        CommunityIconApplySheet(hub = hub, entry = entry)
    }
}

/**
 * Reusable top-right checkmark badge for selectable / replaced icons.
 * When checked: filled primary circle with crisp white checkmark.
 * When unchecked: translucent ring indicating tappable toggle.
 */
@Composable
internal fun SelectionCheckBadge(
    checked: Boolean,
    borderColor: Color,
    modifier: Modifier = Modifier,
    size: Dp = 18.dp,
) {
    val colors = OrangeTheme.colors
    if (checked) {
        Box(
            modifier = modifier
                .size(size)
                .clip(CircleShape)
                .background(colors.primary)
                .border(1.5.dp, borderColor, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            CheckIcon(tint = Color.White, size = size * 0.58f)
        }
    } else {
        Box(
            modifier = modifier
                .size(size)
                .clip(CircleShape)
                .background(borderColor.copy(alpha = 0.85f))
                .border(1.5.dp, colors.textTertiary.copy(alpha = 0.5f), CircleShape),
        )
    }
}
