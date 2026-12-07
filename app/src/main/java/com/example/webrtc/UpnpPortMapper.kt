package com.example.webrtc

import android.content.Context
import android.net.wifi.WifiManager
import android.util.Log
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.jupnp.DefaultUpnpServiceConfiguration
import org.jupnp.UpnpService
import org.jupnp.UpnpServiceImpl
import org.jupnp.support.igd.PortMappingListener
import org.jupnp.support.model.PortMapping
import java.net.Inet4Address
import java.net.NetworkInterface
import java.util.Collections
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Jami-inspired UPnP IGD port mapper built on jUPnP (the actively maintained Maven Central fork of Cling).
 * Discovers the local router asynchronously, requests a UDP port mapping (default 50000),
 * and cleanly removes the mapping on shutdown.
 */
class UpnpPortMapper(
  context: Context,
  private val udpPort: Int = DEFAULT_UDP_PORT,
) {
  companion object {
    private const val TAG = "UpnpPortMapper"
    const val DEFAULT_UDP_PORT = 50000
    private const val MAPPING_DESCRIPTION = "Kaiba Cell WebRTC UDP"
    private const val SEARCH_COOLDOWN_MS = 30_000L
  }

  private val appContext = context.applicationContext
  private val exceptionHandler = CoroutineExceptionHandler { _, throwable ->
    Log.w(TAG, "UPnP coroutine error: ${throwable.message}", throwable)
  }
  @OptIn(ExperimentalCoroutinesApi::class)
  private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(1) + exceptionHandler)
  private val started = AtomicBoolean(false)

  @Volatile
  private var upnpService: UpnpService? = null

  @Volatile
  private var multicastLock: WifiManager.MulticastLock? = null

  @Volatile
  private var lastSearchTimestampMs: Long = 0L

  fun ensurePortMappedAsync() {
    if (!started.compareAndSet(false, true)) {
      val now = System.currentTimeMillis()
      if (now - lastSearchTimestampMs >= SEARCH_COOLDOWN_MS) {
        lastSearchTimestampMs = now
        scope.launch {
          runCatching { upnpService?.controlPoint?.search() }
        }
      }
      return
    }
    lastSearchTimestampMs = System.currentTimeMillis()
    scope.launch {
      openPortMappingInternal()
    }
  }

  private fun openPortMappingInternal() {
    val localIp = resolveLocalIpv4Address()
    if (localIp.isNullOrBlank()) {
      Log.d(TAG, "No local IPv4 address available for UPnP mapping (likely cellular/4G); relying on STUN/TURN")
      started.set(false)
      return
    }

    runCatching {
      acquireMulticastLock()
      val mapping = PortMapping(
        udpPort,
        localIp,
        PortMapping.Protocol.UDP,
        MAPPING_DESCRIPTION,
      )
      val service = UpnpServiceImpl(DefaultUpnpServiceConfiguration())
      service.startup()
      service.registry?.addListener(PortMappingListener(mapping))
      upnpService = service
      service.controlPoint?.search()
      Log.d(TAG, "UPnP service started; requesting UDP port $udpPort -> $localIp")
    }.onFailure { err ->
      Log.w(TAG, "UPnP port mapping skipped/failed: ${err.message}")
      started.set(false)
      releaseMulticastLock()
    }
  }

  fun closePortMapping() {
    scope.launch {
      shutdownSync()
    }
  }

  fun shutdownSync() {
    val service = upnpService
    upnpService = null
    started.set(false)
    runCatching { service?.shutdown() }
    releaseMulticastLock()
  }

  fun dispose() {
    shutdownSync()
    runCatching { scope.cancel() }
  }

  private fun acquireMulticastLock() {
    runCatching {
      if (multicastLock == null) {
        val wifiManager = appContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
        multicastLock = wifiManager?.createMulticastLock("kaibacell_upnp_lock")?.apply {
          setReferenceCounted(false)
          acquire()
        }
      } else if (multicastLock?.isHeld == false) {
        multicastLock?.acquire()
      }
    }
  }

  private fun releaseMulticastLock() {
    runCatching {
      if (multicastLock?.isHeld == true) {
        multicastLock?.release()
      }
      multicastLock = null
    }
  }

  private fun resolveLocalIpv4Address(): String? {
    return runCatching {
      val interfaces = Collections.list(NetworkInterface.getNetworkInterfaces())
      for (intf in interfaces) {
        if (!intf.isUp || intf.isLoopback) continue
        val name = intf.name.lowercase()
        if (name.startsWith("rmnet") || name.startsWith("ccmni")) continue
        for (addr in Collections.list(intf.inetAddresses)) {
          if (!addr.isLoopbackAddress && addr is Inet4Address && addr.isSiteLocalAddress) {
            return addr.hostAddress
          }
        }
      }
      null
    }.getOrNull()
  }
}
