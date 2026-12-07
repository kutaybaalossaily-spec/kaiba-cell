package com.example.service

import android.app.AlarmManager
import android.app.ForegroundServiceStartNotAllowedException
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.example.notifications.DeviceNotificationAdapter
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Clean Android native bridge (`nativeBridge`) hook coordinating background keep-alive execution,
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
 * Foreground keep-alive service + JobScheduler fallback that keeps Mesh WebSocket relays,
 * local LAN WebSocket server, UDP peer discovery, and message/call notifications active
 * continuously in the background while using a silent/minimized IMPORTANCE_MIN notification channel.
 */
class CommunicationKeepAliveService : Service() {

  private var wifiLock: WifiManager.WifiLock? = null
  private var cpuWakeLock: PowerManager.WakeLock? = null
  private val serviceExceptionHandler = CoroutineExceptionHandler { _, throwable ->
    Log.w("KeepAliveService", "Background watchdog error: ${throwable.message}", throwable)
  }
  private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Default + serviceExceptionHandler)
  private var watchdogJob: Job? = null

  @Volatile
  private var isExplicitlyStopped = false

  override fun onCreate() {
    super.onCreate()
    val promoted = promoteToForeground("")
    if (stopRequestedFromApp) {
      if (promoted) {
        stopAndReleaseResources()
      } else {
        NativeBackgroundBridge.markServiceRunning(false)
        stopSelf()
      }
      return
    }
    if (!promoted) {
      stopSelf()
      return
    }
    acquireWifiLockSafely()
    acquireBriefCpuPulseWakeLock()
    NativeBackgroundBridge.markServiceRunning(true)
    startBackgroundWatchdog()
  }

  private fun stopAndReleaseResources() {
    isExplicitlyStopped = true
    NativeBackgroundBridge.markServiceRunning(false)
    watchdogJob?.cancel()
    watchdogJob = null
    BackgroundKeepAliveJobService.cancel(applicationContext)
    releaseWifiLockSafely()
    releaseCpuWakeLockSafely()
    runCatching {
      ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
    }
    stopSelf()
  }

  override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
    if (intent?.action == ACTION_STOP || stopRequestedFromApp) {
      stopAndReleaseResources()
      return START_NOT_STICKY
    }

    isExplicitlyStopped = false
    val displayName = intent?.getStringExtra(EXTRA_DISPLAY_NAME).orEmpty()
    if (!promoteToForeground(displayName)) {
      NativeBackgroundBridge.markServiceRunning(false)
      stopSelf()
      return START_NOT_STICKY
    }

    serviceScope.launch {
      if (stopRequestedFromApp) {
        stopAndReleaseResources()
        return@launch
      }
      val engine = runCatching { KaibaCellEngine.getInstance(applicationContext) }.getOrNull()
      if (intent == null && engine != null) {
        // After OS process kill (START_STICKY null intent), wait briefly for initial datastore hydration.
        delay(250L)
        val cur = engine.uiState.value
        if (stopRequestedFromApp || (!cur.isUnlocked && !cur.callState.isInCall && cur.incomingCallPrompt == null)) {
          stopAndReleaseResources()
          return@launch
        }
      }
      if (!stopRequestedFromApp) {
        runCatching { engine?.ensureStartedInBackground() }
      }
    }

    BackgroundKeepAliveJobService.schedule(applicationContext)
    NativeBackgroundBridge.markServiceRunning(true)
    startBackgroundWatchdog()
    return START_STICKY
  }

  private fun promoteToForeground(displayName: String): Boolean {
    val engineState = runCatching { KaibaCellEngine.getInstance(applicationContext).uiState.value }.getOrNull()
    val resolvedName = displayName.ifBlank { engineState?.displayName.orEmpty() }
    val language = engineState?.appLanguage ?: com.example.model.AppLanguage.ARABIC
    val notification = DeviceNotificationAdapter(applicationContext)
      .buildBackgroundServiceNotification(resolvedName, language)

    return try {
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        ServiceCompat.startForeground(
          this,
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
      true
    } catch (e: Exception) {
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && e is ForegroundServiceStartNotAllowedException) {
        Log.w("KeepAliveService", "Foreground service start not allowed from background: ${e.message}")
      } else {
        Log.w("KeepAliveService", "Failed to promote service to foreground: ${e.message}")
      }
      if (!isExplicitlyStopped && !stopRequestedFromApp) {
        BackgroundKeepAliveJobService.scheduleImmediateWake(applicationContext)
      }
      false
    }
  }

  private fun hasActiveNetwork(): Boolean {
    return runCatching {
      val cm = applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        ?: return true
      val active = cm.activeNetwork ?: return false
      val caps = cm.getNetworkCapabilities(active) ?: return false
      caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }.getOrDefault(true)
  }

  private fun startBackgroundWatchdog() {
    if (watchdogJob?.isActive == true) return
    watchdogJob = serviceScope.launch {
      while (isActive) {
        delay(60_000L)
        if (!hasActiveNetwork()) continue
        runCatching {
          KaibaCellEngine.getInstance(applicationContext).ensureStartedInBackground()
        }
      }
    }
  }

  override fun onTaskRemoved(rootIntent: Intent?) {
    super.onTaskRemoved(rootIntent)
    if (isExplicitlyStopped || stopRequestedFromApp) return
    val state = runCatching { KaibaCellEngine.getInstance(applicationContext).uiState.value }.getOrNull()
    if (state?.isUnlocked == true) {
      BackgroundKeepAliveJobService.schedule(applicationContext)
      BackgroundKeepAliveJobService.scheduleImmediateWake(applicationContext)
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
    watchdogJob?.cancel()
    watchdogJob = null
    serviceScope.cancel()
    runCatching { KaibaCellEngine.getInstance(applicationContext).closeUpnpMapping() }
    val state = runCatching { KaibaCellEngine.getInstance(applicationContext).uiState.value }.getOrNull()
    val shouldReschedule = !isExplicitlyStopped && !stopRequestedFromApp && state?.isUnlocked == true
    val stillScheduled = if (shouldReschedule) {
      BackgroundKeepAliveJobService.schedule(applicationContext)
    } else {
      BackgroundKeepAliveJobService.cancel(applicationContext)
      false
    }
    NativeBackgroundBridge.markServiceRunning(stillScheduled)
    releaseWifiLockSafely()
    releaseCpuWakeLockSafely()
    super.onDestroy()
  }

  override fun onBind(intent: Intent?): IBinder? = null

  @Suppress("DEPRECATION")
  private fun acquireWifiLockSafely() {
    runCatching {
      val wifiManager = applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
        ?: return
      if (wifiLock == null) {
        wifiLock = wifiManager.createWifiLock(
          WifiManager.WIFI_MODE_FULL_HIGH_PERF,
          "KaibaCell:KeepAliveWifiLock",
        ).apply {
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

  private fun acquireBriefCpuPulseWakeLock(durationMs: Long = 8_000L) {
    runCatching {
      val pm = applicationContext.getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return
      if (cpuWakeLock == null) {
        cpuWakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "KaibaCell:KeepAliveCpuLock").apply {
          setReferenceCounted(false)
        }
      }
      cpuWakeLock?.acquire(durationMs)
    }
  }

  private fun releaseCpuWakeLockSafely() {
    runCatching {
      if (cpuWakeLock?.isHeld == true) {
        cpuWakeLock?.release()
      }
    }
    cpuWakeLock = null
  }

  companion object {
    const val ACTION_START = "com.example.action.START_KEEP_ALIVE"
    const val ACTION_STOP = "com.example.action.STOP_KEEP_ALIVE"
    const val EXTRA_DISPLAY_NAME = "extra_display_name"

    @Volatile
    private var stopRequestedFromApp = false

    fun start(context: Context, displayName: String) {
      stopRequestedFromApp = false
      val scheduled = BackgroundKeepAliveJobService.schedule(context)
      val intent = Intent(context, CommunicationKeepAliveService::class.java).apply {
        action = ACTION_START
        putExtra(EXTRA_DISPLAY_NAME, displayName)
      }
      val started = runCatching {
        ContextCompat.startForegroundService(context, intent)
        true
      }.getOrDefault(false)
      if (!started) {
        BackgroundKeepAliveJobService.scheduleImmediateWake(context)
      }
      if (started || scheduled) {
        NativeBackgroundBridge.markServiceRunning(true)
      }
    }

    fun stop(context: Context) {
      stopRequestedFromApp = true
      NativeBackgroundBridge.markServiceRunning(false)
      BackgroundKeepAliveJobService.cancel(context)
      val intent = Intent(context, CommunicationKeepAliveService::class.java)
      runCatching {
        context.stopService(intent)
      }
    }
  }
}
