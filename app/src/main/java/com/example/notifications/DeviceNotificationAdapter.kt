package com.example.notifications

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioManager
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
    private const val CALL_NOTIFICATION_ID = 4001
    private const val TEST_NOTIFICATION_ID = 4999
    private const val MESSAGE_NOTIFICATION_BASE_ID = 5000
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
  private var activeMessageRingtone: Ringtone? = null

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

    if (ringerMode == AudioManager.RINGER_MODE_NORMAL && (!hasNotifPerm || !launchFullScreenIfBackground)) {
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

    val isEn = language == AppLanguage.ENGLISH
    if (hasNotifPerm) {
      val callLabel = when {
        isVideoCall && isEn -> "Incoming video call — Tap to answer"
        !isVideoCall && isEn -> "Incoming voice call — Tap to answer"
        isVideoCall -> "مكالمة فيديو واردة — اضغط للرد"
        else -> "مكالمة صوتية واردة — اضغط للرد"
      }
      val displayTitle = if (groupTitle.isNotBlank()) "$groupTitle • $callerName" else callerName
      val fallbackTitle = if (isEn) "Incoming Call" else "مكالمة واردة"
      val builder = NotificationCompat.Builder(context, CHANNEL_INCOMING_CALLS)
        .setSmallIcon(R.drawable.kaiba_cell_icon)
        .setContentTitle(displayTitle.ifBlank { fallbackTitle })
        .setContentText(callLabel)
        .setPriority(NotificationCompat.PRIORITY_MAX)
        .setCategory(NotificationCompat.CATEGORY_CALL)
        .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
        .setOngoing(true)
        .setAutoCancel(true)
        .setContentIntent(fullScreenPendingIntent)
        .setFullScreenIntent(fullScreenPendingIntent, true)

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
      runCatching {
        context.startActivity(fullScreenIntent)
      }
    }
  }

  fun stopIncomingCallAlert() {
    runCatching {
      activeCallRingtone?.stop()
    }
    activeCallRingtone = null

    runCatching {
      getVibrator()?.cancel()
    }
    runCatching {
      NotificationManagerCompat.from(context).cancel(CALL_NOTIFICATION_ID)
    }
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

  private fun playDefaultSystemRingtone(): Boolean {
    return runCatching {
      val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE) ?: return false
      val ringtone = RingtoneManager.getRingtone(context, uri) ?: return false
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
        ringtone.audioAttributes = AudioAttributes.Builder()
          .setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE)
          .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
          .build()
      }
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        ringtone.isLooping = true
      }
      ringtone.play()
      activeCallRingtone = ringtone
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
