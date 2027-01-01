package com.alice.tusi.ui

import android.graphics.Color as AndroidColor
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import com.orange.core.motion.OrangeNoSystemOverscroll
import com.orange.core.theme.OrangeTheme
import com.orange.core.theme.readSystemTexturedTier
import com.orange.core.theme.readSystemTouchLightEnabled
import com.orange.glass.LocalOrangeGlassQuality
import com.orange.glass.OrangeGlassQuality

private val TOAST_SEED_COLOR = Color(0xFFB04518)

@Composable
internal fun TusiThemeShell(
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
