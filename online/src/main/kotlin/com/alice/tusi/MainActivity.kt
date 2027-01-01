package com.alice.tusi

import android.graphics.Color as AndroidColor
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.alice.tusi.ui.AppShellConfig
import com.alice.tusi.ui.HubState
import com.alice.tusi.ui.TusiAppHost

class MainActivity : ComponentActivity() {
    private var activeHubState: HubState? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.auto(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.auto(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT),
        )

        setContent {
            TusiAppHost(
                activity = this,
                config = AppShellConfig(),
                onHubStateReady = { activeHubState = it },
            )
        }
    }

    override fun onResume() {
        super.onResume()
        activeHubState?.refreshLocalState()
        activeHubState?.onAppResumed()
    }

    override fun onPause() {
        super.onPause()
        activeHubState?.onAppPaused()
    }
}
