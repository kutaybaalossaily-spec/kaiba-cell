package com.example.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * Restores Kaiba Cell background signaling & keep-alive service automatically after device reboot
 * or app update whenever persistent auto-login is active.
 */
class BootAndUpdateReceiver : BroadcastReceiver() {
  override fun onReceive(context: Context, intent: Intent?) {
    val action = intent?.action ?: return
    if (
      action == Intent.ACTION_BOOT_COMPLETED ||
      action == "android.intent.action.QUICKBOOT_POWERON" ||
      action == Intent.ACTION_MY_PACKAGE_REPLACED
    ) {
      KaibaCellEngine.startIfAutoLoginEnabled(context.applicationContext)
    }
  }
}
