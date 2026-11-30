package com.example.service

import android.app.AlarmManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.os.IBinder
import android.os.SystemClock
import androidx.core.content.ContextCompat
import com.example.notifications.DeviceNotificationAdapter
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Clean Android native bridge (`nativeBridge`) hook coordinating foreground keep-alive execution,
 * background reception state tracking, and diagnostic visibility for Kaiba Cell.
 */
object NativeBackgroundBridge {
  private val _isKeepAliveActive = MutableStateFlow(false)
  val isKeepAliveActive: StateFlow<Boolean> = _isKeepAliveActive.asStateFlow()

  private val _lastSignalTimestampMillis = MutableStateFlow(0L)
  val lastSignalTimestampMillis: StateFlow<Long> = _lastSignalTimestampMillis.asStateFlow()

  fun startKeepAlive(context: Context, displayName: String) {
    CommunicationKeepAliveService.start(context, displayName)
  }

  fun stopKeepAlive(context: Context) {
    _isKeepAliveActive.value = false
    CommunicationKeepAliveService.stop(context)
  }

  fun recordSignalActivity() {
    _lastSignalTimestampMillis.value = System.currentTimeMillis()
  }

  internal fun markServiceRunning(running: Boolean) {
    _isKeepAliveActive.value = running
    if (running) {
      _lastSignalTimestampMillis.value = System.currentTimeMillis()
    }
  }
}

/**
 * Foreground keep-alive service (`dataSync`) that preserves WebSocket / Decentralized Mesh
 * signaling and LAN discovery while Kaiba Cell is in the background, swiped away, or screen-locked,
 * enabling instant status-bar message alerts and full-screen incoming call prompts.
 */
class CommunicationKeepAliveService : Service() {

  private var wifiLock: WifiManager.WifiLock? = null

  override fun onCreate() {
    super.onCreate()
    acquireWifiLockSafely()
    NativeBackgroundBridge.markServiceRunning(true)
  }

  override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
    if (intent?.action == ACTION_STOP) {
      NativeBackgroundBridge.markServiceRunning(false)
      stopSelf()
      return START_NOT_STICKY
    }

    val engine = KaibaCellEngine.getInstance(applicationContext)
    engine.ensureStartedInBackground()

    val state = engine.uiState.value
    val displayName = intent?.getStringExtra(EXTRA_DISPLAY_NAME).orEmpty().ifBlank { state.displayName }
    val adapter = DeviceNotificationAdapter(this)
    val notification = adapter.buildBackgroundServiceNotification(displayName, state.appLanguage)

    runCatching {
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        startForeground(
          DeviceNotificationAdapter.FOREGROUND_SERVICE_NOTIFICATION_ID,
          notification,
          ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
        )
      } else {
        startForeground(
          DeviceNotificationAdapter.FOREGROUND_SERVICE_NOTIFICATION_ID,
          notification,
        )
      }
    }
    NativeBackgroundBridge.markServiceRunning(true)
    return START_STICKY
  }

  override fun onTaskRemoved(rootIntent: Intent?) {
    super.onTaskRemoved(rootIntent)
    val state = runCatching { KaibaCellEngine.getInstance(applicationContext).uiState.value }.getOrNull()
    if (state?.isUnlocked == true) {
      runCatching {
        val restartIntent = Intent(applicationContext, CommunicationKeepAliveService::class.java).apply {
          action = ACTION_START
          putExtra(EXTRA_DISPLAY_NAME, state.displayName)
        }
        val piFlags = PendingIntent.FLAG_ONE_SHOT or PendingIntent.FLAG_IMMUTABLE
        val pendingIntent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
          PendingIntent.getForegroundService(applicationContext, 7001, restartIntent, piFlags)
        } else {
          PendingIntent.getService(applicationContext, 7001, restartIntent, piFlags)
        }
        val alarmManager = getSystemService(Context.ALARM_SERVICE) as? AlarmManager
        alarmManager?.set(
          AlarmManager.ELAPSED_REALTIME_WAKEUP,
          SystemClock.elapsedRealtime() + 1200L,
          pendingIntent,
        )
      }
    }
  }

  override fun onDestroy() {
    runCatching { KaibaCellEngine.getInstance(applicationContext).closeUpnpMapping() }
    NativeBackgroundBridge.markServiceRunning(false)
    releaseWifiLockSafely()
    super.onDestroy()
  }

  override fun onBind(intent: Intent?): IBinder? = null

  @Suppress("DEPRECATION")
  private fun acquireWifiLockSafely() {
    runCatching {
      val wifiManager = applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
        ?: return
      if (wifiLock == null) {
        val lockMode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
          WifiManager.WIFI_MODE_FULL_LOW_LATENCY
        } else {
          WifiManager.WIFI_MODE_FULL_HIGH_PERF
        }
        wifiLock = wifiManager.createWifiLock(lockMode, "KaibaCell:KeepAliveWifiLock").apply {
          setReferenceCounted(false)
        }
      }
      if (wifiLock?.isHeld == false) {
        wifiLock?.acquire()
      }
    }
  }

  private fun releaseWifiLockSafely() {
    runCatching {
      if (wifiLock?.isHeld == true) {
        wifiLock?.release()
      }
    }
    wifiLock = null
  }

  companion object {
    const val ACTION_START = "com.example.action.START_KEEP_ALIVE"
    const val ACTION_STOP = "com.example.action.STOP_KEEP_ALIVE"
    const val EXTRA_DISPLAY_NAME = "extra_display_name"

    fun start(context: Context, displayName: String) {
      val intent = Intent(context, CommunicationKeepAliveService::class.java).apply {
        action = ACTION_START
        putExtra(EXTRA_DISPLAY_NAME, displayName)
      }
      runCatching {
        ContextCompat.startForegroundService(context, intent)
      }
    }

    fun stop(context: Context) {
      val intent = Intent(context, CommunicationKeepAliveService::class.java)
      runCatching {
        context.stopService(intent)
      }
    }
  }
}
