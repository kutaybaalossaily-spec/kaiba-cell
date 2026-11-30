package com.example.signaling

import android.content.Context
import android.net.wifi.WifiManager
import com.example.model.DecentralizedPeer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.util.concurrent.ConcurrentHashMap

/**
 * Automatic UDP broadcast discovery for peers on the same Wi-Fi / LAN router (similar to Jami LAN discovery).
 */
class LanDiscoveryService(context: Context) {
  private val appContext = context.applicationContext
  private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

  private var listenSocket: DatagramSocket? = null
  private var listenJob: Job? = null
  private var beaconJob: Job? = null
  private var multicastLock: WifiManager.MulticastLock? = null

  private val seenPeers = ConcurrentHashMap<String, Pair<DecentralizedPeer, Long>>()

  private val _discoveredPeers = MutableStateFlow<List<DecentralizedPeer>>(emptyList())
  val discoveredPeers: StateFlow<List<DecentralizedPeer>> = _discoveredPeers.asStateFlow()

  @Volatile
  private var isRunning = false

  fun start(
    myPeerId: String,
    displayName: String,
    publicKeyBase64: String,
    wsPort: Int,
  ) {
    stop()
    if (myPeerId.isBlank()) return
    isRunning = true

    runCatching {
      val wifi = appContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
      multicastLock = wifi?.createMulticastLock("MirsalLanDiscovery")?.apply {
        setReferenceCounted(false)
        acquire()
      }
    }

    listenJob = scope.launch {
      try {
        val socket = DatagramSocket(null).apply {
          reuseAddress = true
          broadcast = true
          soTimeout = 2500
          bind(InetSocketAddress(DISCOVERY_PORT))
        }
        listenSocket = socket
        val buffer = ByteArray(4096)

        while (isActive && isRunning) {
          try {
            val packet = DatagramPacket(buffer, buffer.size)
            socket.receive(packet)
            val payload = String(packet.data, 0, packet.length, Charsets.UTF_8)
            val obj = JSONObject(payload)
            if (obj.optString("kind") != "mirsal_beacon") continue
            val peerId = obj.optString("peerId").trim().lowercase()
            if (peerId.isEmpty() || peerId == myPeerId.lowercase()) continue

            val senderIp = packet.address?.hostAddress ?: obj.optString("ip")
            val peer = DecentralizedPeer(
              peerId = peerId,
              displayName = obj.optString("name", "مستخدم محلي"),
              publicKeyBase64 = obj.optString("pubKey", ""),
              isTrusted = false,
              lastKnownLanIp = senderIp,
              lanWsPort = obj.optInt("wsPort", wsPort),
              isOnlineOnLan = true,
            )
            seenPeers[peerId] = peer to System.currentTimeMillis()
            publishFreshPeers()
          } catch (_: Exception) {
            pruneStalePeers()
          }
        }
      } catch (_: Exception) {
        // Discovery socket unavailable
      }
    }

    beaconJob = scope.launch {
      while (isActive && isRunning) {
        runCatching {
          val localIp = SignalingCodec.getLocalWifiIpAddress()
          val beacon = JSONObject().apply {
            put("kind", "mirsal_beacon")
            put("peerId", myPeerId)
            put("name", displayName)
            put("pubKey", publicKeyBase64)
            put("ip", localIp)
            put("wsPort", wsPort)
            put("ts", System.currentTimeMillis())
          }.toString().toByteArray(Charsets.UTF_8)

          DatagramSocket().use { sender ->
            sender.broadcast = true
            val targets = collectBroadcastAddresses()
            for (addr in targets) {
              runCatching {
                sender.send(DatagramPacket(beacon, beacon.size, addr, DISCOVERY_PORT))
              }
            }
          }
        }
        pruneStalePeers()
        delay(BEACON_INTERVAL_MS)
      }
    }
  }

  private fun collectBroadcastAddresses(): List<InetAddress> {
    val set = linkedSetOf<InetAddress>()
    runCatching { set.add(InetAddress.getByName("255.255.255.255")) }
    runCatching {
      val interfaces = NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
      for (iface in interfaces) {
        if (!iface.isUp || iface.isLoopback) continue
        for (ia in iface.interfaceAddresses) {
          ia.broadcast?.let { set.add(it) }
        }
      }
    }
    return set.toList()
  }

  private fun pruneStalePeers() {
    val cutoff = System.currentTimeMillis() - PEER_TTL_MS
    val changed = seenPeers.entries.removeIf { it.value.second < cutoff }
    if (changed) publishFreshPeers()
  }

  private fun publishFreshPeers() {
    _discoveredPeers.value = seenPeers.values
      .map { it.first }
      .sortedBy { it.displayName }
  }

  fun stop() {
    isRunning = false
    beaconJob?.cancel()
    beaconJob = null
    listenJob?.cancel()
    listenJob = null
    runCatching { listenSocket?.close() }
    listenSocket = null
    runCatching {
      if (multicastLock?.isHeld == true) multicastLock?.release()
    }
    multicastLock = null
    seenPeers.clear()
    _discoveredPeers.value = emptyList()
  }

  companion object {
    private const val DISCOVERY_PORT = 45678
    private const val BEACON_INTERVAL_MS = 3000L
    private const val PEER_TTL_MS = 12000L
  }
}
