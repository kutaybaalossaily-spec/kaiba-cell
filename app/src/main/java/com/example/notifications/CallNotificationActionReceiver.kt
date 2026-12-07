package com.example.notifications

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.example.service.KaibaCellEngine

/**
 * Handles background notification action taps (such as Decline from the WhatsApp-style
 * CallStyle banner or floating Home Screen call overlay) without forcing the app open.
 */
class CallNotificationActionReceiver : BroadcastReceiver() {
  override fun onReceive(context: Context, intent: Intent?) {
    val action = intent?.action ?: return
    val appCtx = context.applicationContext
    when (action) {
      ACTION_DECLINE_CALL -> {
        DeviceNotificationAdapter(appCtx).stopIncomingCallAlert()
        KaibaCellEngine.getInstance(appCtx).declineIncomingCall()
      }
    }
  }

  companion object {
    const val ACTION_DECLINE_CALL = "com.example.action.DECLINE_INCOMING_CALL"
  }
}
