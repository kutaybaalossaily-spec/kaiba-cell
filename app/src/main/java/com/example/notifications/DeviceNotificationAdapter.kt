package com.example.notifications

import android.Manifest
import android.app.KeyguardManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.Ringtone
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.provider.Settings
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.Person
import androidx.core.app.RemoteInput
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import com.example.model.AppLanguage
import com.example.model.NotificationSettingsState

class DeviceNotificationAdapter(private val context: Context) {

  companion object {
    const val CHANNEL_MESSAGES = "kaiba_messages_v2"
    const val CHANNEL_INCOMING_CALLS = "kaiba_calls_v3"
    const val CHANNEL_BACKGROUND_SYNC = "background_service_v2"
    private const val LEGACY_CHANNEL_INCOMING_CALLS = "kaiba_calls_v2"
    private const val LEGACY_CHANNEL_BACKGROUND_SYNC = "kaiba_background_sync"
    private const val LEGACY_CHANNEL_BACKGROUND_SYNC_MIN = "kaiba_background_sync_min_v2"
    const val FOREGROUND_SERVICE_NOTIFICATION_ID = 3999
    const val EXTRA_CONVERSATION_ID = "extra_conversation_id"
    const val EXTRA_INCOMING_CALL_WAKE = "extra_incoming_call_wake"
    const val EXTRA_IS_INCOMING_CALL = "isIncomingCall"
    const val EXTRA_CALL_ID = "extra_call_id"
    const val EXTRA_CALL_ID_SHORT = "callId"
    const val EXTRA_ACCEPT_CALL_ACTION = "extra_accept_call_action"
    const val KEY_QUICK_REPLY_TEXT = "key_quick_reply_text"
    const val EXTRA_NOTIFICATION_ID = "extra_notification_id"
    private const val CALL_NOTIFICATION_ID = 4001
    private const val CALL_ACCEPT_REQUEST_CODE = 4011
    private const val CALL_DECLINE_REQUEST_CODE = 4012
    private const val TEST_NOTIFICATION_ID = 4999
    private const val MESSAGE_NOTIFICATION_BASE_ID = 5000
    private const val MESSAGE_REPLY_REQUEST_CODE_BASE = 6000
    private val CALL_VIBRATION_PATTERN = longArrayOf(0L, 700L, 900L)
    private val MESSAGE_VIBRATION_PATTERN = longArrayOf(0L, 180L, 90L, 180L)
  }

  private val notificationManager: NotificationManager? =
    context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager

  private val audioManager: AudioManager? =
    context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager

  private val powerManager: PowerManager? =
    context.getSystemService(Context.POWER_SERVICE) as? PowerManager

  private var activeCallRingtone: Ringtone? = null
  private var activeCallMediaPlayer: MediaPlayer? = null
  private var activeMessageRingtone: Ringtone? = null
  private var ringtoneAudioFocusRequest: AudioFocusRequest? = null

  init {
    ensureChannelsCreated()
  }

  fun ensureChannelsCreated(language: AppLanguage = AppLanguage.ARABIC) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
    val mgr = notificationManager ?: return
    val isEn = language == AppLanguage.ENGLISH

    val defaultNotifUri: Uri? = runCatching {
      RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
    }.getOrNull()

    val msgChannel = NotificationChannel(
      CHANNEL_MESSAGES,
      if (isEn) "Message Alerts" else "تنبيهات الرسائل",
      NotificationManager.IMPORTANCE_HIGH,
    ).apply {
      description = if (isEn) {
        "Incoming message alerts using the device default notification sound"
      } else {
        "إشعارات الرسائل الواردة باستخدام صوت إشعارات الجهاز الافتراضي"
      }
      enableVibration(true)
      vibrationPattern = MESSAGE_VIBRATION_PATTERN
      if (defaultNotifUri != null) {
        setSound(
          defaultNotifUri,
          AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_NOTIFICATION)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build(),
        )
      }
    }

    val defaultRingtoneUri: Uri? = runCatching {
      RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
    }.getOrNull()

    val callChannel = NotificationChannel(
      CHANNEL_INCOMING_CALLS,
      if (isEn) "Incoming Calls" else "المكالمات الواردة",
      NotificationManager.IMPORTANCE_HIGH,
    ).apply {
      description = if (isEn) {
        "Incoming voice and video calls using the device default ringtone"
      } else {
        "تنبيهات المكالمات الصوتية والفيديو الواردة بنغمة رنين الجهاز الافتراضية"
      }
      enableVibration(true)
      vibrationPattern = CALL_VIBRATION_PATTERN
      setBypassDnd(true)
      lockscreenVisibility = android.app.Notification.VISIBILITY_PUBLIC
      if (defaultRingtoneUri != null) {
        setSound(
          defaultRingtoneUri,
          AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .setLegacyStreamType(AudioManager.STREAM_RING)
            .build(),
        )
      }
    }

    val syncChannel = NotificationChannel(
      CHANNEL_BACKGROUND_SYNC,
      if (isEn) "Background Service" else "خدمة الخلفية",
      NotificationManager.IMPORTANCE_MIN,
    ).apply {
      description = if (isEn) {
        "Keeps incoming messages and calls ready while the app is closed"
      } else {
        "يحافظ على جاهزية استقبال الرسائل والمكالمات الواردة في الخلفية"
      }
      setShowBadge(false)
      enableVibration(false)
      enableLights(false)
      setSound(null, null)
      lockscreenVisibility = android.app.Notification.VISIBILITY_SECRET
    }

    runCatching {
      mgr.deleteNotificationChannel(LEGACY_CHANNEL_INCOMING_CALLS)
      mgr.deleteNotificationChannel(LEGACY_CHANNEL_BACKGROUND_SYNC)
      mgr.deleteNotificationChannel(LEGACY_CHANNEL_BACKGROUND_SYNC_MIN)
      mgr.createNotificationChannel(msgChannel)
      mgr.createNotificationChannel(callChannel)
      mgr.createNotificationChannel(syncChannel)
    }
  }

  fun hasNotificationPermission(): Boolean {
    val postGranted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
      ContextCompat.checkSelfPermission(
        context,
        Manifest.permission.POST_NOTIFICATIONS,
      ) == PackageManager.PERMISSION_GRANTED
    } else {
      true
    }
    val enabledInOs = runCatching {
      NotificationManagerCompat.from(context).areNotificationsEnabled()
    }.getOrDefault(true)
    return postGranted && enabledInOs
  }

  fun openSystemNotificationSettings() {
    val intent = Intent().apply {
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        action = Settings.ACTION_APP_NOTIFICATION_SETTINGS
        putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
      } else {
        action = Settings.ACTION_APPLICATION_DETAILS_SETTINGS
        data = Uri.fromParts("package", context.packageName, null)
      }
      addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    runCatching { context.startActivity(intent) }
  }

  fun hasOverlayPermission(): Boolean =
    runCatching { Settings.canDrawOverlays(context) }.getOrDefault(false)

  fun hasFullScreenIntentPermission(): Boolean {
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
      runCatching { notificationManager?.canUseFullScreenIntent() ?: true }.getOrDefault(true)
    } else {
      true
    }
  }

  fun openOverlayPermissionSettings() {
    val intent = Intent(
      Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
      Uri.parse("package:${context.packageName}"),
    ).apply {
      addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    runCatching { context.startActivity(intent) }
  }

  fun openFullScreenIntentSettings() {
    val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
      Intent(
        Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT,
        Uri.parse("package:${context.packageName}"),
      ).apply {
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
      }
    } else {
      openSystemNotificationSettings()
      return
    }
    val launched = runCatching {
      context.startActivity(intent)
      true
    }.getOrDefault(false)
    if (!launched) {
      openSystemNotificationSettings()
    }
  }

  fun buildBackgroundServiceNotification(
    displayName: String,
    language: AppLanguage = AppLanguage.ARABIC,
  ): android.app.Notification {
    ensureChannelsCreated(language)
    val isEn = language == AppLanguage.ENGLISH
    val subtitle = if (displayName.isNotBlank()) {
      if (isEn) {
        "Ready in background for messages & calls ($displayName)"
      } else {
        "جاهز في الخلفية لاستقبال الرسائل والمكالمات ($displayName)"
      }
    } else {
      if (isEn) {
        "Ready in background for incoming messages & calls"
      } else {
        "جاهز في الخلفية لاستقبال الرسائل والمكالمات الواردة"
      }
    }
    val title = if (isEn) "Kaiba Cell Connected" else "Kaiba Cell متصل بالشبكة"
    return NotificationCompat.Builder(context, CHANNEL_BACKGROUND_SYNC)
      .setSmallIcon(R.drawable.kaiba_cell_icon)
      .setContentTitle(title)
      .setContentText(subtitle)
      .setPriority(NotificationCompat.PRIORITY_MIN)
      .setSilent(true)
      .setOngoing(true)
      .setShowWhen(false)
      .setOnlyAlertOnce(true)
      .setLocalOnly(true)
      .setGroup("kaiba_silent_service")
      .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_DEFERRED)
      .setVisibility(NotificationCompat.VISIBILITY_SECRET)
      .setCategory(NotificationCompat.CATEGORY_SERVICE)
      .setContentIntent(createLaunchPendingIntent())
      .build()
  }

  fun notifyIncomingMessage(
    senderName: String,
    groupTitle: String?,
    preview: String,
    conversationId: String,
    settings: NotificationSettingsState,
    isAppInForeground: Boolean = false,
    language: AppLanguage = AppLanguage.ARABIC,
  ) {
    if (!settings.messageAlertsEnabled) return
    ensureChannelsCreated(language)

    val ringerMode = currentRingerMode()
    if (settings.vibrationEnabled && ringerMode != AudioManager.RINGER_MODE_SILENT) {
      triggerOneShotMessageVibration()
    }

    val permGranted = hasNotificationPermission()
    val shouldPlayForegroundChime =
      ringerMode == AudioManager.RINGER_MODE_NORMAL && (isAppInForeground || !permGranted)
    if (shouldPlayForegroundChime) {
      playDefaultMessageSound()
    }

    if (!permGranted) return

    val defaultNotifUri = runCatching {
      RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
    }.getOrNull()

    val isEn = language == AppLanguage.ENGLISH
    val title = if (!groupTitle.isNullOrBlank()) {
      "$groupTitle • $senderName"
    } else {
      senderName.ifBlank { if (isEn) "New message" else "رسالة جديدة" }
    }

    val notificationId = MESSAGE_NOTIFICATION_BASE_ID + (conversationId.hashCode() and 0x0FFF)
    val tapIntent = createLaunchPendingIntent(
      conversationId = conversationId,
      requestCode = notificationId,
      isIncomingCall = false,
    )

    val replyLabel = if (isEn) "Reply" else "رد"
    val remoteInput = RemoteInput.Builder(KEY_QUICK_REPLY_TEXT)
      .setLabel(replyLabel)
      .build()
    val replyIntent = Intent(context, CallNotificationActionReceiver::class.java).apply {
      action = CallNotificationActionReceiver.ACTION_QUICK_REPLY
      putExtra(EXTRA_CONVERSATION_ID, conversationId)
      putExtra(EXTRA_NOTIFICATION_ID, notificationId)
    }
    val replyPendingIntentFlags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
      PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
    } else {
      PendingIntent.FLAG_UPDATE_CURRENT
    }
    val replyPendingIntent = PendingIntent.getBroadcast(
      context,
      MESSAGE_REPLY_REQUEST_CODE_BASE + (conversationId.hashCode() and 0x0FFF),
      replyIntent,
      replyPendingIntentFlags,
    )
    val replyAction = NotificationCompat.Action.Builder(
      R.drawable.kaiba_cell_icon,
      replyLabel,
      replyPendingIntent,
    )
      .addRemoteInput(remoteInput)
      .setAllowGeneratedReplies(true)
      .build()

    val notification = NotificationCompat.Builder(context, CHANNEL_MESSAGES)
      .setSmallIcon(R.drawable.kaiba_cell_icon)
      .setContentTitle(title)
      .setContentText(preview)
      .setStyle(NotificationCompat.BigTextStyle().bigText(preview))
      .setPriority(NotificationCompat.PRIORITY_HIGH)
      .setCategory(NotificationCompat.CATEGORY_MESSAGE)
      .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
      .setAutoCancel(true)
      .setContentIntent(tapIntent)
      .addAction(replyAction)
      .apply {
        if (!settings.vibrationEnabled || ringerMode == AudioManager.RINGER_MODE_SILENT) {
          setVibrate(longArrayOf(0L))
        }
        if (ringerMode != AudioManager.RINGER_MODE_NORMAL || shouldPlayForegroundChime) {
          setSilent(true)
        } else {
          if (defaultNotifUri != null) {
            setSound(defaultNotifUri)
          }
          setDefaults(NotificationCompat.DEFAULT_SOUND)
        }
      }
      .build()

    runCatching {
      NotificationManagerCompat.from(context).notify(notificationId, notification)
    }
  }

  fun markMessageNotificationReplied(
    notificationId: Int,
    conversationId: String,
    senderOrChatTitle: String,
    replyText: String,
    language: AppLanguage = AppLanguage.ARABIC,
  ) {
    if (notificationId == 0) return
    if (!hasNotificationPermission()) {
      runCatching { NotificationManagerCompat.from(context).cancel(notificationId) }
      return
    }
    ensureChannelsCreated(language)
    val isEn = language == AppLanguage.ENGLISH
    val title = senderOrChatTitle.ifBlank { if (isEn) "Kaiba Cell" else "Kaiba Cell" }
    val statusText = if (isEn) "You: $replyText" else "أنت: $replyText"
    val tapIntent = createLaunchPendingIntent(
      conversationId = conversationId,
      requestCode = notificationId,
      isIncomingCall = false,
    )
    val updated = NotificationCompat.Builder(context, CHANNEL_MESSAGES)
      .setSmallIcon(R.drawable.kaiba_cell_icon)
      .setContentTitle(title)
      .setContentText(statusText)
      .setRemoteInputHistory(arrayOf(replyText))
      .setPriority(NotificationCompat.PRIORITY_LOW)
      .setCategory(NotificationCompat.CATEGORY_MESSAGE)
      .setSilent(true)
      .setOnlyAlertOnce(true)
      .setAutoCancel(true)
      .setTimeoutAfter(2_500L)
      .setContentIntent(tapIntent)
      .build()

    runCatching {
      NotificationManagerCompat.from(context).notify(notificationId, updated)
    }
  }

  fun notifyTestAlert(
    displayName: String,
    settings: NotificationSettingsState,
    language: AppLanguage = AppLanguage.ARABIC,
  ): Boolean {
    ensureChannelsCreated(language)
    val ringerMode = currentRingerMode()
    if (settings.vibrationEnabled && ringerMode != AudioManager.RINGER_MODE_SILENT) {
      triggerOneShotMessageVibration()
    }
    if (ringerMode == AudioManager.RINGER_MODE_NORMAL) {
      playDefaultMessageSound()
    }
    if (!hasNotificationPermission()) return false

    val isEn = language == AppLanguage.ENGLISH
    val defaultNotifUri = runCatching {
      RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
    }.getOrNull()
    val preview = if (isEn) {
      "System notification test for Kaiba Cell (${displayName.ifBlank { "Active Session" }}) — device default sound active."
    } else {
      "اختبار إشعارات النظام لـ Kaiba Cell (${displayName.ifBlank { "جلسة نشطة" }}) — صوت الإشعارات الافتراضي يعمل بنجاح."
    }
    val notification = NotificationCompat.Builder(context, CHANNEL_MESSAGES)
      .setSmallIcon(R.drawable.kaiba_cell_icon)
      .setContentTitle(if (isEn) "Kaiba Cell • Notification Test" else "Kaiba Cell • اختبار الإشعارات")
      .setContentText(preview)
      .setStyle(NotificationCompat.BigTextStyle().bigText(preview))
      .setPriority(NotificationCompat.PRIORITY_HIGH)
      .setCategory(NotificationCompat.CATEGORY_MESSAGE)
      .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
      .setAutoCancel(true)
      .setContentIntent(createLaunchPendingIntent(requestCode = TEST_NOTIFICATION_ID))
      .apply {
        if (!settings.vibrationEnabled || ringerMode == AudioManager.RINGER_MODE_SILENT) {
          setVibrate(longArrayOf(0L))
        }
        setSilent(true)
        if (defaultNotifUri != null && ringerMode == AudioManager.RINGER_MODE_NORMAL) {
          setSound(defaultNotifUri)
        }
      }
      .build()

    runCatching {
      NotificationManagerCompat.from(context).notify(TEST_NOTIFICATION_ID, notification)
    }
    return true
  }

  fun startIncomingCallAlert(
    callerName: String,
    groupTitle: String,
    isVideoCall: Boolean,
    settings: NotificationSettingsState,
    conversationId: String = "",
    callId: String = "",
    launchFullScreenIfBackground: Boolean = false,
    language: AppLanguage = AppLanguage.ARABIC,
  ) {
    stopIncomingCallAlert()
    if (!settings.callAlertsEnabled) return
    ensureChannelsCreated(language)

    val ringerMode = currentRingerMode()
    val hasNotifPerm = hasNotificationPermission()
    var ringtonePlaying = false

    if (ringerMode == AudioManager.RINGER_MODE_NORMAL) {
      ringtonePlaying = playDefaultSystemRingtone()
    }

    if (settings.vibrationEnabled && ringerMode != AudioManager.RINGER_MODE_SILENT) {
      startCallVibrationLoop()
    }

    if (launchFullScreenIfBackground) {
      acquireBriefWakeLock()
    }

    val fullScreenIntent = Intent(context, MainActivity::class.java).apply {
      flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
      if (conversationId.isNotBlank()) {
        putExtra(EXTRA_CONVERSATION_ID, conversationId)
      }
      putExtra(EXTRA_INCOMING_CALL_WAKE, true)
      putExtra(EXTRA_IS_INCOMING_CALL, true)
      if (callId.isNotBlank()) {
        putExtra(EXTRA_CALL_ID, callId)
        putExtra(EXTRA_CALL_ID_SHORT, callId)
      }
    }
    val fullScreenPendingIntent = PendingIntent.getActivity(
      context,
      0,
      fullScreenIntent,
      PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    val acceptIntent = Intent(fullScreenIntent).apply {
      putExtra(EXTRA_ACCEPT_CALL_ACTION, true)
    }
    val answerPendingIntent = PendingIntent.getActivity(
      context,
      CALL_ACCEPT_REQUEST_CODE,
      acceptIntent,
      PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    val declineIntent = Intent(context, CallNotificationActionReceiver::class.java).apply {
      action = CallNotificationActionReceiver.ACTION_DECLINE_CALL
      if (callId.isNotBlank()) {
        putExtra(EXTRA_CALL_ID, callId)
      }
    }
    val declinePendingIntent = PendingIntent.getBroadcast(
      context,
      CALL_DECLINE_REQUEST_CODE,
      declineIntent,
      PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    val isEn = language == AppLanguage.ENGLISH
    val fallbackTitle = if (isEn) "Incoming Call" else "مكالمة واردة"
    val displayTitle = (if (groupTitle.isNotBlank()) "$groupTitle • $callerName" else callerName)
      .ifBlank { fallbackTitle }

    if (hasNotifPerm) {
      val callLabel = when {
        isVideoCall && isEn -> "Incoming video call — Tap to answer"
        !isVideoCall && isEn -> "Incoming voice call — Tap to answer"
        isVideoCall -> "مكالمة فيديو واردة — اضغط للرد"
        else -> "مكالمة صوتية واردة — اضغط للرد"
      }
      val callerPerson = Person.Builder()
        .setName(displayTitle)
        .setImportant(true)
        .build()

      val builder = NotificationCompat.Builder(context, CHANNEL_INCOMING_CALLS)
        .setSmallIcon(R.drawable.kaiba_cell_icon)
        .setContentTitle(displayTitle)
        .setContentText(callLabel)
        .setPriority(NotificationCompat.PRIORITY_MAX)
        .setCategory(NotificationCompat.CATEGORY_CALL)
        .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
        .setOngoing(true)
        .setAutoCancel(false)
        .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
        .setContentIntent(fullScreenPendingIntent)
        .setFullScreenIntent(fullScreenPendingIntent, true)
        .setStyle(
          NotificationCompat.CallStyle.forIncomingCall(
            callerPerson,
            declinePendingIntent,
            answerPendingIntent,
          ).setIsVideo(isVideoCall)
        )

      if (ringtonePlaying || ringerMode != AudioManager.RINGER_MODE_NORMAL) {
        builder.setSilent(true)
      }
      if (!settings.vibrationEnabled || ringerMode == AudioManager.RINGER_MODE_SILENT) {
        builder.setVibrate(longArrayOf(0L))
      }

      val notification = builder.build().apply {
        if (!ringtonePlaying && ringerMode == AudioManager.RINGER_MODE_NORMAL) {
          flags = flags or android.app.Notification.FLAG_INSISTENT
        }
      }

      runCatching {
        NotificationManagerCompat.from(context).notify(CALL_NOTIFICATION_ID, notification)
      }
    }

    if (launchFullScreenIfBackground) {
      val keyguardLocked = runCatching {
        (context.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager)?.isKeyguardLocked == true
      }.getOrDefault(false)
      val screenOff = runCatching { powerManager?.isInteractive == false }.getOrDefault(false)
      val canDrawOverlay = hasOverlayPermission()

      if (keyguardLocked || screenOff || Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
        runCatching {
          context.startActivity(fullScreenIntent)
        }
      } else if (canDrawOverlay) {
        IncomingCallFloatingOverlay.show(
          context = context,
          callerName = callerName,
          groupTitle = groupTitle,
          isVideoCall = isVideoCall,
          language = language,
          fullScreenIntent = fullScreenIntent,
          acceptIntent = acceptIntent,
        )
      }
    }
  }

  fun stopIncomingCallAlert() {
    IncomingCallFloatingOverlay.dismiss(context)
    runCatching {
      activeCallRingtone?.stop()
    }
    activeCallRingtone = null
    runCatching {
      activeCallMediaPlayer?.stop()
      activeCallMediaPlayer?.release()
    }
    activeCallMediaPlayer = null
    abandonRingtoneAudioFocus()
    runCatching {
      if (audioManager?.mode == AudioManager.MODE_RINGTONE) {
        audioManager.mode = AudioManager.MODE_NORMAL
      }
    }

    runCatching {
      getVibrator()?.cancel()
    }
    runCatching {
      NotificationManagerCompat.from(context).cancel(CALL_NOTIFICATION_ID)
    }
  }

  fun stopAllAlerts() {
    stopIncomingCallAlert()
    runCatching { activeMessageRingtone?.stop() }
    activeMessageRingtone = null
  }

  @Suppress("DEPRECATION")
  private fun acquireBriefWakeLock() {
    runCatching {
      val pm = powerManager ?: return
      val screenLock = runCatching {
        pm.newWakeLock(
          PowerManager.SCREEN_BRIGHT_WAKE_LOCK or PowerManager.ACQUIRE_CAUSES_WAKEUP or PowerManager.ON_AFTER_RELEASE,
          "KaibaCell:IncomingCallScreenWake",
        )
      }.getOrElse {
        pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "KaibaCell:IncomingCallWake")
      }
      screenLock.setReferenceCounted(false)
      screenLock.acquire(8_000L)
    }
  }

  private fun currentRingerMode(): Int =
    runCatching { audioManager?.ringerMode ?: AudioManager.RINGER_MODE_NORMAL }
      .getOrDefault(AudioManager.RINGER_MODE_NORMAL)

  private fun playDefaultMessageSound(): Boolean {
    return runCatching {
      activeMessageRingtone?.stop()
      val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION) ?: return false
      val ringtone = RingtoneManager.getRingtone(context, uri) ?: return false
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
        ringtone.audioAttributes = AudioAttributes.Builder()
          .setUsage(AudioAttributes.USAGE_NOTIFICATION)
          .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
          .build()
      }
      ringtone.play()
      activeMessageRingtone = ringtone
      true
    }.getOrDefault(false)
  }

  private fun requestRingtoneAudioFocus(ringAttrs: AudioAttributes) {
    val am = audioManager ?: return
    runCatching {
      @Suppress("DEPRECATION")
      am.abandonAudioFocus(null)
    }
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
      runCatching {
        ringtoneAudioFocusRequest?.let { am.abandonAudioFocusRequest(it) }
        val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
          .setAudioAttributes(ringAttrs)
          .build()
        ringtoneAudioFocusRequest = req
        am.requestAudioFocus(req)
      }
    } else {
      @Suppress("DEPRECATION")
      runCatching {
        am.requestAudioFocus(
          null,
          AudioManager.STREAM_RING,
          AudioManager.AUDIOFOCUS_GAIN_TRANSIENT,
        )
      }
    }
  }

  private fun abandonRingtoneAudioFocus() {
    val am = audioManager ?: return
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
      ringtoneAudioFocusRequest?.let { req ->
        runCatching { am.abandonAudioFocusRequest(req) }
      }
      ringtoneAudioFocusRequest = null
    }
    @Suppress("DEPRECATION")
    runCatching { am.abandonAudioFocus(null) }
  }

  private fun playDefaultSystemRingtone(): Boolean {
    val ringAttrs = AudioAttributes.Builder()
      .setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE)
      .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
      .setLegacyStreamType(AudioManager.STREAM_RING)
      .build()

    audioManager?.let { am ->
      runCatching { am.mode = AudioManager.MODE_NORMAL }
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        runCatching { am.clearCommunicationDevice() }
      } else {
        @Suppress("DEPRECATION")
        runCatching { am.isSpeakerphoneOn = true }
      }
      requestRingtoneAudioFocus(ringAttrs)
    }
    val uri = runCatching { RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE) }.getOrNull()
      ?: return false

    val ringtoneStarted = runCatching {
      val ringtone = RingtoneManager.getRingtone(context, uri) ?: return@runCatching false
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
        ringtone.audioAttributes = ringAttrs
      } else {
        @Suppress("DEPRECATION")
        ringtone.streamType = AudioManager.STREAM_RING
      }
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        ringtone.isLooping = true
      }
      ringtone.play()
      activeCallRingtone = ringtone
      true
    }.getOrDefault(false)
    if (ringtoneStarted) return true

    return runCatching {
      val mp = MediaPlayer()
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
        mp.setAudioAttributes(ringAttrs)
      } else {
        @Suppress("DEPRECATION")
        mp.setAudioStreamType(AudioManager.STREAM_RING)
      }
      mp.setDataSource(context, uri)
      mp.isLooping = true
      mp.prepare()
      mp.start()
      activeCallMediaPlayer = mp
      true
    }.getOrDefault(false)
  }

  private fun startCallVibrationLoop() {
    runCatching {
      val vibrator = getVibrator() ?: return
      if (!vibrator.hasVibrator()) return
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        vibrator.vibrate(VibrationEffect.createWaveform(CALL_VIBRATION_PATTERN, 0))
      } else {
        @Suppress("DEPRECATION")
        vibrator.vibrate(CALL_VIBRATION_PATTERN, 0)
      }
    }
  }

  private fun triggerOneShotMessageVibration() {
    runCatching {
      val vibrator = getVibrator() ?: return
      if (!vibrator.hasVibrator()) return
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        vibrator.vibrate(VibrationEffect.createOneShot(180L, VibrationEffect.DEFAULT_AMPLITUDE))
      } else {
        @Suppress("DEPRECATION")
        vibrator.vibrate(180L)
      }
    }
  }

  private fun getVibrator(): Vibrator? {
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
      val mgr = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
      mgr?.defaultVibrator
    } else {
      @Suppress("DEPRECATION")
      context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
    }
  }

  fun buildLaunchIntent(
    conversationId: String? = null,
    isIncomingCall: Boolean = false,
    callId: String? = null,
  ): Intent = Intent(context, MainActivity::class.java).apply {
    flags = if (isIncomingCall) {
      Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
    } else {
      Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
    }
    if (!conversationId.isNullOrBlank()) {
      putExtra(EXTRA_CONVERSATION_ID, conversationId)
    }
    if (isIncomingCall) {
      putExtra(EXTRA_INCOMING_CALL_WAKE, true)
      putExtra(EXTRA_IS_INCOMING_CALL, true)
    }
    if (!callId.isNullOrBlank()) {
      putExtra(EXTRA_CALL_ID, callId)
      putExtra(EXTRA_CALL_ID_SHORT, callId)
    }
  }

  private fun createLaunchPendingIntent(
    conversationId: String? = null,
    requestCode: Int = 100,
    isIncomingCall: Boolean = false,
    callId: String? = null,
  ): PendingIntent {
    val intent = buildLaunchIntent(
      conversationId = conversationId,
      isIncomingCall = isIncomingCall,
      callId = callId,
    )
    val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    return PendingIntent.getActivity(context, requestCode, intent, flags)
  }
}
