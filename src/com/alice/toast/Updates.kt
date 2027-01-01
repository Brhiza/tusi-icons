package com.alice.toast

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Manifest compatibility receiver; in-app updates now run through the shared updater engine. */
class Updates : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {}
}
