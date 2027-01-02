package com.alice.toast.assistant.privilege

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class PrivilegeState(
    val root: RootStatus = RootStatus(),
    val shizuku: ShizukuStatus = ShizukuStatus(),
    val wirelessAdb: WirelessAdbStatus = WirelessAdbStatus(),
    val preferredChannel: ChannelKind = ChannelKind.NONE,
) {
    val activeChannel: ChannelKind
        get() = when {
            preferredChannel == ChannelKind.ROOT && root.granted -> ChannelKind.ROOT
            preferredChannel == ChannelKind.SHIZUKU && shizuku.binderAlive && shizuku.permissionGranted -> ChannelKind.SHIZUKU
            preferredChannel == ChannelKind.WIRELESS_ADB && wirelessAdb.connected -> ChannelKind.WIRELESS_ADB
            root.granted -> ChannelKind.ROOT
            shizuku.binderAlive && shizuku.permissionGranted -> ChannelKind.SHIZUKU
            wirelessAdb.connected -> ChannelKind.WIRELESS_ADB
            else -> ChannelKind.NONE
        }

    val isReady: Boolean get() = activeChannel != ChannelKind.NONE
}

internal fun resolveRecommendedChannel(
    state: PrivilegeState,
    preferRoot: Boolean = false,
): ChannelKind = when {
    state.preferredChannel == ChannelKind.ROOT && state.root.suAvailable -> ChannelKind.ROOT
    state.preferredChannel == ChannelKind.SHIZUKU && state.shizuku.binderAlive -> ChannelKind.SHIZUKU
    state.preferredChannel == ChannelKind.WIRELESS_ADB -> ChannelKind.WIRELESS_ADB
    preferRoot && state.root.suAvailable -> ChannelKind.ROOT
    state.shizuku.binderAlive -> ChannelKind.SHIZUKU
    state.root.suAvailable -> ChannelKind.ROOT
    else -> ChannelKind.WIRELESS_ADB
}

class PrivilegeManager(context: Context) {
    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences("privilege_prefs", Context.MODE_PRIVATE)
    private val _state = MutableStateFlow(PrivilegeState())
    val state: StateFlow<PrivilegeState> = _state.asStateFlow()

    val root = RootBridge(appContext, prefs) { refresh() }
    val shizuku = ShizukuBridge(appContext) { refresh() }
    val wirelessAdb = WirelessAdbBridge(appContext) { refresh() }

    init {
        refresh()
    }

    fun setPreferredChannel(channel: ChannelKind) {
        prefs.edit().putString("preferred_channel", channel.name).apply()
        refresh()
    }

    fun refresh() {
        val preferred = runCatching {
            ChannelKind.valueOf(prefs.getString("preferred_channel", ChannelKind.NONE.name).orEmpty())
        }.getOrDefault(ChannelKind.NONE)
        _state.value = PrivilegeState(
            root = root.currentStatus(),
            shizuku = shizuku.currentStatus(),
            wirelessAdb = wirelessAdb.currentStatus(),
            preferredChannel = preferred,
        )
    }

    fun activeExecutor(): ShellExecutor? {
        return when (_state.value.activeChannel) {
            ChannelKind.ROOT -> root
            ChannelKind.SHIZUKU -> shizuku
            ChannelKind.WIRELESS_ADB -> wirelessAdb
            ChannelKind.NONE -> null
        }
    }

    fun release() {
        shizuku.release()
        wirelessAdb.release()
    }
}
