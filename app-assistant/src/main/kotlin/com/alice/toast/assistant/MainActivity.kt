package com.alice.toast.assistant

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import com.alice.toast.assistant.ui.AssistantState
import com.alice.toast.assistant.ui.AuthGateScreen
import com.alice.toast.assistant.ui.ConnectionSheet
import com.alice.toast.assistant.ui.FreePlaceholdersSheet
import com.alice.toast.assistant.ui.WorkbenchScreen
import com.alice.tusi.design.TusiThemeShell
import com.orange.ui.OrangeScaffold
import com.orange.ui.rememberOrangeSnackbarHostState

class MainActivity : ComponentActivity() {
    private var activeState: AssistantState? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val app = application as ToastAssistantApp

        setContent {
            TusiThemeShell(this) {
                val scope = rememberCoroutineScope()
                val snackbarHostState = rememberOrangeSnackbarHostState()
                val state = remember {
                    AssistantState(
                        context = applicationContext,
                        scope = scope,
                        privilegeManager = app.privilegeManager,
                        snackbarHostState = snackbarHostState,
                    )
                }

                LaunchedEffect(state) {
                    activeState = state
                    val incoming = intent
                    if (incoming != null && incoming.action != Intent.ACTION_MAIN) {
                        state.handleIncomingIntent(incoming)
                        setIntent(Intent(Intent.ACTION_MAIN))
                    }
                }

                val pickItzLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.OpenDocument(),
                ) { uri ->
                    if (uri != null) state.importThemeUri(uri)
                }

                val exportItzLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.CreateDocument("application/octet-stream"),
                ) { uri ->
                    if (uri != null) state.exportSelectedThemeToUri(uri)
                }

                val pickCloneBadgeLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.OpenDocument(),
                ) { uri ->
                    if (uri != null) state.importCustomCloneBadge(uri)
                }

                OrangeScaffold(
                    contentWindowInsets = WindowInsets.systemBars.union(WindowInsets.displayCutout),
                    snackbarHostState = snackbarHostState,
                ) { padding ->
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(padding),
                    ) {
                        AnimatedContent(
                            targetState = state.showAuthGate,
                            transitionSpec = { fadeIn() togetherWith fadeOut() },
                            label = "auth_gate_switch",
                        ) { showGate ->
                            if (showGate) {
                                AuthGateScreen(state = state)
                            } else {
                                WorkbenchScreen(
                                    state = state,
                                    onPickItz = { pickItzLauncher.launch(arrayOf("*/*")) },
                                    onExportItz = { suggestedName -> exportItzLauncher.launch(suggestedName) },
                                    onPickCloneBadge = { pickCloneBadgeLauncher.launch(arrayOf("image/*")) },
                                )
                            }
                        }

                        ConnectionSheet(state = state)
                        FreePlaceholdersSheet(state = state)
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        val state = activeState
        if (state != null && intent.action != Intent.ACTION_MAIN) {
            state.handleIncomingIntent(intent)
            setIntent(Intent(Intent.ACTION_MAIN))
        } else {
            setIntent(intent)
        }
    }

    override fun onResume() {
        super.onResume()
        activeState?.refreshDiagnostics()
    }

    override fun onDestroy() {
        activeState?.stopPairingDiscoveryIfActive()
        activeState = null
        super.onDestroy()
    }
}
