package com.alice.toast.assistant.privilege

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.RemoteInput
import androidx.core.content.ContextCompat
import com.alice.toast.assistant.MainActivity
import com.alice.toast.assistant.R
import com.alice.toast.assistant.ToastAssistantApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

internal object WirelessPairingNotifier {
    const val CHANNEL_ID = "wireless_adb_pairing"
    const val NOTIFICATION_ID = 0x5455
    const val KEY_PAIRING_CODE = "pairing_code"
    const val EXTRA_PAIRING_PORT = "pairing_port"
    internal val receiverScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private fun canPostNotifications(context: Context): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            return ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
        }
        return NotificationManagerCompat.from(context).areNotificationsEnabled()
    }

    private fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        if (manager.getNotificationChannel(CHANNEL_ID) != null) return
        val channel = NotificationChannel(
            CHANNEL_ID,
            "无线调试配对",
            NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            description = "在通知栏直接输入无线调试 6 位配对码"
            setSound(null, null)
            enableVibration(false)
        }
        manager.createNotificationChannel(channel)
    }

    private fun buildReplyAction(context: Context, port: Int): NotificationCompat.Action {
        val replyIntent = Intent(context, WirelessPairingReplyReceiver::class.java).apply {
            putExtra(EXTRA_PAIRING_PORT, port)
        }
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0
        val pendingIntent = PendingIntent.getBroadcast(
            context,
            NOTIFICATION_ID,
            replyIntent,
            flags,
        )
        val remoteInput = RemoteInput.Builder(KEY_PAIRING_CODE)
            .setLabel("输入 6 位配对码")
            .build()
        return NotificationCompat.Action.Builder(
            R.mipmap.ic_launcher,
            "输入配对码",
            pendingIntent,
        )
            .addRemoteInput(remoteInput)
            .setAllowGeneratedReplies(false)
            .build()
    }

    fun showPairingInputNotification(
        context: Context,
        port: Int,
        contentText: String? = null,
    ) {
        if (port !in 1..65535) return
        if (!canPostNotifications(context)) return
        ensureChannel(context)
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("已发现配对端口 $port")
            .setContentText(contentText ?: "下拉通知直接输入 6 位配对码即可完成配对")
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .addAction(buildReplyAction(context, port))
            .build()
        runCatching {
            NotificationManagerCompat.from(context).notify(NOTIFICATION_ID, notification)
        }
    }

    private fun buildOpenAppPendingIntent(context: Context): PendingIntent {
        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        return PendingIntent.getActivity(
            context,
            NOTIFICATION_ID + 1,
            openIntent,
            flags,
        )
    }

    fun showPairingResultNotification(
        context: Context,
        message: String,
        isError: Boolean,
        retryPort: Int? = null,
    ) {
        if (!canPostNotifications(context)) return
        ensureChannel(context)
        val builder = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(if (isError) "无线调试配对未通过" else "无线调试已连接")
            .setContentText(message)
            .setStyle(NotificationCompat.BigTextStyle().bigText(message))
            .setContentIntent(buildOpenAppPendingIntent(context))
            .setPriority(if (isError) NotificationCompat.PRIORITY_HIGH else NotificationCompat.PRIORITY_DEFAULT)
            .setAutoCancel(!isError)
            .setOngoing(false)
        if (isError && retryPort != null && retryPort in 1..65535) {
            builder.addAction(buildReplyAction(context, retryPort))
        }
        runCatching {
            NotificationManagerCompat.from(context).notify(NOTIFICATION_ID, builder.build())
        }
    }

    fun cancel(context: Context) {
        runCatching {
            NotificationManagerCompat.from(context).cancel(NOTIFICATION_ID)
        }
    }
}

internal fun isValidPairingCodeInput(raw: String): Boolean {
    return raw.length == 6 && raw.all { it in '0'..'9' }
}

class WirelessPairingReplyReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val code = RemoteInput.getResultsFromIntent(intent)
            ?.getCharSequence(WirelessPairingNotifier.KEY_PAIRING_CODE)
            ?.toString()
            ?.trim()
            .orEmpty()
        val port = intent.getIntExtra(WirelessPairingNotifier.EXTRA_PAIRING_PORT, -1)
        if (port !in 1..65535) {
            WirelessPairingNotifier.showPairingResultNotification(
                context = context,
                message = "配对端口无效，请回到应用重新点击「发现配对端口」",
                isError = true,
            )
            return
        }
        if (!isValidPairingCodeInput(code)) {
            WirelessPairingNotifier.showPairingResultNotification(
                context = context,
                message = "请输入纯 6 位数字配对码（勿含字母或空格）后重试",
                isError = true,
                retryPort = port,
            )
            return
        }
        val app = context.applicationContext as? ToastAssistantApp ?: return
        val pending = goAsync()
        WirelessPairingNotifier.receiverScope.launch {
            try {
                app.privilegeManager.wirelessAdb.pairAndConnect(port, code)
                    .onSuccess {
                        app.privilegeManager.setPreferredChannel(ChannelKind.WIRELESS_ADB)
                        app.privilegeManager.wirelessAdb.stopPairingPortDiscovery()
                        WirelessPairingNotifier.showPairingResultNotification(
                            context = context,
                            message = "配对并连接成功，返回吐司主题助手即可使用",
                            isError = false,
                        )
                    }
                    .onFailure { err ->
                        WirelessPairingNotifier.showPairingResultNotification(
                            context = context,
                            message = err.message ?: "配对失败，请确认配对码未过期后重试",
                            isError = true,
                            retryPort = port,
                        )
                    }
            } catch (t: Throwable) {
                WirelessPairingNotifier.showPairingResultNotification(
                    context = context,
                    message = "配对过程异常：${t.message ?: t.javaClass.simpleName}",
                    isError = true,
                    retryPort = port,
                )
            } finally {
                pending.finish()
            }
        }
    }
}
