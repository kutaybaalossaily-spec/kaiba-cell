package com.example.notifications

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.RemoteInput
import com.example.service.KaibaCellEngine

/**
 * Handles background notification action taps (such as Decline from the WhatsApp-style
 * CallStyle banner or Quick Reply via RemoteInput from message notifications) without
 * forcing the app open.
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
      ACTION_QUICK_REPLY -> {
        val replyText = RemoteInput.getResultsFromIntent(intent)
          ?.getCharSequence(DeviceNotificationAdapter.KEY_QUICK_REPLY_TEXT)
          ?.toString()
          ?.trim()
          .orEmpty()
        val conversationId = intent.getStringExtra(DeviceNotificationAdapter.EXTRA_CONVERSATION_ID)
          .orEmpty()
        val notificationId = intent.getIntExtra(DeviceNotificationAdapter.EXTRA_NOTIFICATION_ID, 0)
        if (replyText.isNotBlank() && conversationId.isNotBlank()) {
          val pendingResult = goAsync()
          KaibaCellEngine.getInstance(appCtx).sendQuickReplyFromNotification(
            conversationId = conversationId,
            replyText = replyText,
            notificationId = notificationId,
            onFinished = { pendingResult.finish() },
          )
        }
      }
    }
  }

  companion object {
    const val ACTION_DECLINE_CALL = "com.example.action.DECLINE_INCOMING_CALL"
    const val ACTION_QUICK_REPLY = "com.example.action.QUICK_REPLY_MESSAGE"
  }
}
