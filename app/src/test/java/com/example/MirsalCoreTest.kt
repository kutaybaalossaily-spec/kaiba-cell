package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.data.SubscriberRepository
import com.example.signaling.SignalingCodec
import com.example.signaling.safeBoolean
import com.example.signaling.safeInt
import com.example.signaling.safeLong
import com.example.signaling.safeString
import com.example.signaling.safeStringAt
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.webrtc.IceCandidate
import org.webrtc.SessionDescription

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class MirsalCoreTest {

  private fun createTestStorageCrypto(): com.example.crypto.SecureStorageCrypto {
    val key = javax.crypto.KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
    return com.example.crypto.SecureStorageCrypto(key)
  }

  private fun createFailingStorageCrypto(): com.example.crypto.SecureStorageCrypto {
    val brokenKey = object : javax.crypto.SecretKey {
      override fun getAlgorithm(): String = "AES"
      override fun getFormat(): String = "RAW"
      override fun getEncoded(): ByteArray = throw IllegalStateException("Keystore locked")
    }
    return com.example.crypto.SecureStorageCrypto(brokenKey)
  }

  @Test
  fun `signaling codec round trips compact and json bundles`() {
    val offer = SessionDescription(SessionDescription.Type.OFFER, "v=0\r\no=- 123 2 IN IP4 127.0.0.1\r\n")
    val candidates = listOf(
      IceCandidate("0", 0, "candidate:1 1 UDP 2122252543 192.168.1.10 54321 typ host")
    )

    val compact = SignalingCodec.encodeBundle(offer, candidates, peerName = "أحمد", compact = true)
    assertTrue(compact.startsWith("MIRSAL1:"))
    val decodedCompact = SignalingCodec.decodeBundle(compact).getOrThrow()
    assertEquals(SessionDescription.Type.OFFER, decodedCompact.type)
    assertEquals(offer.description, decodedCompact.sdp)
    assertEquals("أحمد", decodedCompact.peerName)
    assertEquals(1, decodedCompact.candidates.size)

    val json = SignalingCodec.encodeBundle(offer, candidates, peerName = "سارة", compact = false)
    val decodedJson = SignalingCodec.decodeBundle(json).getOrThrow()
    assertEquals(SessionDescription.Type.OFFER, decodedJson.type)
    assertEquals("سارة", decodedJson.peerName)
    assertEquals(1, decodedJson.candidates.size)
  }

  @Test
  fun `signaling codec decodes ice candidates in compact and json formats`() {
    val ice = IceCandidate("audio", 0, "candidate:2 1 UDP 2122252543 192.168.1.25 41000 typ host")
    val compactIce = SignalingCodec.encodeIceCandidate(ice, compact = true)
    val parsedCompact = SignalingCodec.decodeIceCandidates(compactIce).getOrThrow()
    assertEquals(1, parsedCompact.size)
    assertEquals(ice.sdp, parsedCompact.first().sdp)

    val jsonIce = SignalingCodec.encodeIceCandidate(ice, compact = false)
    val parsedJson = SignalingCodec.decodeIceCandidates(jsonIce).getOrThrow()
    assertEquals(1, parsedJson.size)
    assertEquals("audio", parsedJson.first().sdpMid)
  }

  @Test
  fun `subscriber repository seeds defaults and manages codes`() = runTest {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val repo = SubscriberRepository(context, createTestStorageCrypto())
    repo.ensureSeeded()

    val seeded = repo.subscribersFlow.first()
    assertTrue(seeded.any { it.code == "SUB-101" })
    assertTrue(seeded.any { it.code == "SUB-202" })
    assertTrue(seeded.any { it.code == "VIP-777" && it.isVip })

    val valid = repo.verifyAndSaveSession("sub-101", "أحمد")
    assertNotNull(valid)

    val invalid = repo.verifyAndSaveSession("NOPE-999", "أحمد")
    assertNull(invalid)

    assertTrue(repo.addSubscriber("SUB-404", "ضيف", isVip = false))
    assertFalse(repo.addSubscriber("SUB-404", "مكرر", isVip = false))

    repo.toggleSubscriberEnabled("SUB-404")
    assertNull(repo.verifyAndSaveSession("SUB-404", "ضيف"))

    assertTrue(repo.removeSubscriber("SUB-404"))

    // Open user-defined passcodes (unlimited users) + optional Cell/Group key
    val custom1 = repo.registerOrUnlockPasscode("USER-ALPHA-99", "ليلى", "team-alpha")
    val custom2 = repo.registerOrUnlockPasscode("TEAM-2026", "كريم", "team-alpha")
    val custom3 = repo.registerOrUnlockPasscode("GUEST-X", "عمر", "")
    assertNotNull(custom1)
    assertNotNull(custom2)
    assertNotNull(custom3)
    assertEquals("team-alpha", custom1!!.cellKey)
    val allAfterOpen = repo.subscribersFlow.first()
    assertTrue(allAfterOpen.any { it.code == "USER-ALPHA-99" && it.cellKey == "team-alpha" })
    assertTrue(allAfterOpen.any { it.code == "TEAM-2026" })
    assertTrue(allAfterOpen.any { it.code == "GUEST-X" })
  }

  @Test
  fun `decentralized crypto identity signs verifies encrypts and decodes peer cards`() {
    val alice = com.example.crypto.DecentralizedIdentityCrypto.generateIdentity()
    val bob = com.example.crypto.DecentralizedIdentityCrypto.generateIdentity()

    assertTrue(com.example.crypto.DecentralizedIdentityCrypto.isValid40HexPeerId(alice.peerId))
    assertTrue(com.example.crypto.DecentralizedIdentityCrypto.isValid40HexPeerId(bob.peerId))
    assertEquals(40, alice.peerId.length)

    val card = com.example.crypto.DecentralizedIdentityCrypto.encodePeerCard(
      peerId = alice.peerId,
      displayName = "أليس",
      alias = "alice.lan",
      publicKeyBase64 = alice.publicKeyBase64,
    )
    val decoded = com.example.crypto.DecentralizedIdentityCrypto.decodePeerCard(card).getOrThrow()
    assertEquals(alice.peerId, decoded.peerId)
    assertEquals("أليس", decoded.displayName)
    assertEquals("alice.lan", decoded.alias)
    assertEquals(alice.publicKeyBase64, decoded.publicKeyBase64)

    val message = "offer-sdp-secret".toByteArray(Charsets.UTF_8)
    val sig = com.example.crypto.DecentralizedIdentityCrypto.sign(alice.privateKeyBase64, message)
    assertTrue(com.example.crypto.DecentralizedIdentityCrypto.verify(alice.publicKeyBase64, message, sig))

    val encrypted = com.example.crypto.DecentralizedIdentityCrypto.encryptForPeer(
      myPrivateKeyBase64 = alice.privateKeyBase64,
      peerPublicKeyBase64 = bob.publicKeyBase64,
      plaintext = message,
    )
    assertNotNull(encrypted)
    val decrypted = com.example.crypto.DecentralizedIdentityCrypto.decryptFromPeer(
      myPrivateKeyBase64 = bob.privateKeyBase64,
      peerPublicKeyBase64 = alice.publicKeyBase64,
      ivBase64 = encrypted!!.ivBase64,
      cipherBase64 = encrypted.cipherBase64,
    )
    assertEquals("offer-sdp-secret", decrypted?.toString(Charsets.UTF_8))
  }

  @Test
  fun `decentralized repository and workspace repository persist state`() = runTest {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val repo = com.example.data.DecentralizedRepository(context, createTestStorageCrypto())
    val id1 = repo.getOrCreateIdentity()
    val id2 = repo.getOrCreateIdentity()
    assertEquals(id1.peerId, id2.peerId)
    assertTrue(com.example.crypto.DecentralizedIdentityCrypto.isValid40HexPeerId(id1.peerId))

    val samplePeerId = "a1b2c3d4e5f60718293a4b5c6d7e8f9012345678"
    repo.upsertContact(
      com.example.model.DecentralizedPeer(
        peerId = samplePeerId,
        displayName = "خالد",
        publicKeyBase64 = "pubkey",
      )
    )
    assertTrue(repo.contactsFlow.first().any { it.peerId == samplePeerId })

    assertTrue(repo.addRelayNode("wss://custom.relay.example:8084/mqtt", "عقدة خاصة"))
    assertTrue(repo.relaysFlow.first().any { it.url == "wss://custom.relay.example:8084/mqtt" })

    repo.saveIceSettings(
      com.example.model.IceServerSettings(
        enablePublicStun = true,
        customTurnUrl = "turn:turn.example.org:3478",
        customTurnUsername = "u1",
        customTurnCredential = "p1",
      )
    )
    val savedIce = repo.iceSettingsFlow.first()
    assertEquals("turn:turn.example.org:3478", savedIce.customTurnUrl)

    val wsRepo = com.example.data.WorkspaceRepository(context)
    val conv = com.example.model.ConversationThread(
      id = "swarm_1",
      type = com.example.model.ConversationType.SWARM_GROUP,
      title = "مجموعة اختبار",
      members = listOf(com.example.model.SwarmMember(id1.peerId, "أنا", isAdmin = true)),
    )
    val msg = com.example.model.ChatMessage(
      id = "m1",
      conversationId = "swarm_1",
      senderId = id1.peerId,
      senderName = "أنا",
      text = "مرحباً بـ Swarm",
      timestampMillis = 1000L,
      isLocal = true,
      reactions = mapOf("👍" to listOf(id1.peerId)),
    )
    val snap = com.example.data.WorkspaceSnapshot(
      conversations = listOf(conv),
      messagesByConversation = mapOf("swarm_1" to listOf(msg)),
    )
    wsRepo.saveWorkspace(snap)
    val loaded = wsRepo.loadWorkspace()
    assertEquals(1, loaded.conversations.size)
    assertEquals("مجموعة اختبار", loaded.conversations.first().title)
    assertEquals(1, loaded.messagesByConversation["swarm_1"]?.size)
  }

  @Test
  fun `auto login flag and notification settings persist cleanly`() = runTest {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val subRepo = SubscriberRepository(context, createTestStorageCrypto())
    subRepo.ensureSeeded()

    // Registering/unlocking enables persistent auto-login
    assertFalse(subRepo.autoLoginEnabledFlow.first())
    subRepo.registerOrUnlockPasscode("KAIBA-99", "أحمد", "cell-1")
    assertTrue(subRepo.autoLoginEnabledFlow.first())
    assertEquals("أحمد", subRepo.lastDisplayNameFlow.first())
    assertEquals("KAIBA-99", subRepo.lastSubscriberCodeFlow.first())

    // Locking room disables auto-login while retaining profile fields
    subRepo.setAutoLoginEnabled(false)
    assertFalse(subRepo.autoLoginEnabledFlow.first())
    assertEquals("أحمد", subRepo.lastDisplayNameFlow.first())

    // Notification preferences default to enabled and persist toggles
    val decRepo = com.example.data.DecentralizedRepository(context, createTestStorageCrypto())
    val initialNotif = decRepo.notificationSettingsFlow.first()
    assertTrue(initialNotif.messageAlertsEnabled)
    assertTrue(initialNotif.callAlertsEnabled)
    assertTrue(initialNotif.vibrationEnabled)

    decRepo.saveNotificationSettings(messageAlerts = false, callAlerts = true, vibration = false)
    val updatedNotif = decRepo.notificationSettingsFlow.first()
    assertFalse(updatedNotif.messageAlertsEnabled)
    assertTrue(updatedNotif.callAlertsEnabled)
    assertFalse(updatedNotif.vibrationEnabled)

    // DeviceNotificationAdapter creates channels and stops alerts safely without custom audio assets
    val adapter = com.example.notifications.DeviceNotificationAdapter(context)
    adapter.ensureChannelsCreated()
    adapter.notifyIncomingMessage(
      senderName = "سارة",
      groupTitle = null,
      preview = "مرحباً",
      conversationId = "conv_1",
      settings = updatedNotif.copy(messageAlertsEnabled = true),
    )
    adapter.startIncomingCallAlert(
      callerName = "سارة",
      groupTitle = "",
      isVideoCall = true,
      settings = updatedNotif,
    )
    adapter.stopIncomingCallAlert()
  }

  @Test
  fun `call state machine starts idle and gates media flags until connected`() {
    val initial = com.example.model.CallState()
    assertEquals(com.example.model.CallLifecycleState.IDLE, initial.lifecycleState)
    assertFalse(initial.isInCall)
    assertFalse(initial.isAudioActive)
    assertFalse(initial.isVideoActive)
    assertFalse(initial.hasRemoteAudio)
    assertFalse(initial.hasRemoteVideo)

    val calling = initial.copy(
      lifecycleState = com.example.model.CallLifecycleState.CALLING,
      isInCall = true,
      pendingCallId = "call_123",
      requestedVideoCall = true,
      statusText = "جاري الاتصال... في انتظار الرد",
    )
    assertEquals(com.example.model.CallLifecycleState.CALLING, calling.lifecycleState)
    assertFalse(calling.isAudioActive)
    assertFalse(calling.isVideoActive)

    val inviteEvent = com.example.signaling.SignalingEvent.CallInviteReceived(
      callId = "call_123",
      fromPeerId = "peer_a",
      peerName = "أحمد",
      conversationId = "conv_1",
      isVideoCall = true,
    )
    assertEquals("call_123", inviteEvent.callId)
    assertTrue(inviteEvent.isVideoCall)

    val cancelEvent = com.example.signaling.MeshSignalEvent.CallCancelled(
      fromPeerId = "peer_a",
      fromName = "أحمد",
      callId = "call_123",
      reason = "timeout",
      conversationId = "conv_1",
    )
    assertEquals("timeout", cancelEvent.reason)
  }

  @Test
  fun `notification adapter builds tap-to-open chat intent, full-screen call intent, and background service notification`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val adapter = com.example.notifications.DeviceNotificationAdapter(context)

    val chatIntent = adapter.buildLaunchIntent(conversationId = "swarm_alpha", isIncomingCall = false)
    assertEquals(
      "swarm_alpha",
      chatIntent.getStringExtra(com.example.notifications.DeviceNotificationAdapter.EXTRA_CONVERSATION_ID),
    )
    assertFalse(
      chatIntent.getBooleanExtra(com.example.notifications.DeviceNotificationAdapter.EXTRA_INCOMING_CALL_WAKE, false)
    )

    val callIntent = adapter.buildLaunchIntent(
      conversationId = "dm_peer1",
      isIncomingCall = true,
      callId = "call_777",
    )
    assertEquals(
      "dm_peer1",
      callIntent.getStringExtra(com.example.notifications.DeviceNotificationAdapter.EXTRA_CONVERSATION_ID),
    )
    assertTrue(
      callIntent.getBooleanExtra(com.example.notifications.DeviceNotificationAdapter.EXTRA_INCOMING_CALL_WAKE, false)
    )
    assertTrue(
      callIntent.getBooleanExtra(com.example.notifications.DeviceNotificationAdapter.EXTRA_IS_INCOMING_CALL, false)
    )
    assertEquals(
      "call_777",
      callIntent.getStringExtra(com.example.notifications.DeviceNotificationAdapter.EXTRA_CALL_ID),
    )
    assertEquals(
      "call_777",
      callIntent.getStringExtra(com.example.notifications.DeviceNotificationAdapter.EXTRA_CALL_ID_SHORT),
    )

    val bgNotif = adapter.buildBackgroundServiceNotification("أحمد")
    assertNotNull(bgNotif)
    assertEquals("background_service_v2", com.example.notifications.DeviceNotificationAdapter.CHANNEL_BACKGROUND_SYNC)
    assertTrue((bgNotif.flags and android.app.Notification.FLAG_ONGOING_EVENT) != 0)
    @Suppress("DEPRECATION")
    assertEquals(android.app.Notification.PRIORITY_MIN, bgNotif.priority)
    if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
      val nm = context.getSystemService(android.app.NotificationManager::class.java)
      val bgChannel = nm.getNotificationChannel(com.example.notifications.DeviceNotificationAdapter.CHANNEL_BACKGROUND_SYNC)
      val callChannel = nm.getNotificationChannel(com.example.notifications.DeviceNotificationAdapter.CHANNEL_INCOMING_CALLS)
      assertEquals(android.app.NotificationManager.IMPORTANCE_MIN, bgChannel.importance)
      assertEquals(android.app.NotificationManager.IMPORTANCE_HIGH, callChannel.importance)
    }
    assertEquals(
      listOf(
        com.example.model.SignalingTransportMode.DECENTRALIZED_MESH,
        com.example.model.SignalingTransportMode.LAN_DIRECT,
      ),
      com.example.model.SignalingTransportMode.entries.toList(),
    )

    val defaultUiState = com.example.model.MirsalUiState()
    assertNull(defaultUiState.activeConversationId)
  }

  @Test
  fun `chat message signaling payload round trips and listener diagnostics and test notification work`() {
    val context = ApplicationProvider.getApplicationContext<Context>()

    val payloadJson = com.example.signaling.SignalingPayloadBuilder.chatMessage(
      id = "msg_99",
      conversationId = "swarm_cell42",
      groupTitle = "خلية الهندسة",
      senderId = "0123456789abcdef0123456789abcdef01234567",
      senderName = "خالد",
      subscriberId = "SUB-101",
      text = "رسالة خارج شاشة الدردشة",
      timestampMillis = 123456789L,
      replyToId = "msg_98",
      replyToSender = "سارة",
      replyToPreview = "أهلاً",
      targetPeerId = "fedcba9876543210fedcba9876543210fedcba98",
    )
    val parsed = com.example.signaling.parseSignalingEventJson(org.json.JSONObject(payloadJson))
    assertTrue(parsed is com.example.signaling.SignalingEvent.ChatMessageReceived)
    val chatEvent = parsed as com.example.signaling.SignalingEvent.ChatMessageReceived
    assertEquals("msg_99", chatEvent.id)
    assertEquals("swarm_cell42", chatEvent.conversationId)
    assertEquals("خلية الهندسة", chatEvent.groupTitle)
    assertEquals("خالد", chatEvent.senderName)
    assertEquals("رسالة خارج شاشة الدردشة", chatEvent.text)
    assertEquals("msg_98", chatEvent.replyToId)
    assertEquals("سارة", chatEvent.replyToSender)
    assertEquals("أهلاً", chatEvent.replyToPreview)

    assertEquals(
      listOf(
        com.example.model.SignalingListenerStatus.CONNECTED,
        com.example.model.SignalingListenerStatus.RECONNECTING,
        com.example.model.SignalingListenerStatus.DISCONNECTED,
      ),
      com.example.model.SignalingListenerStatus.entries.toList(),
    )

    com.example.service.NativeBackgroundBridge.recordSignalActivity()
    assertTrue(com.example.service.NativeBackgroundBridge.lastSignalTimestampMillis.value > 0L)

    val adapter = com.example.notifications.DeviceNotificationAdapter(context)
    adapter.notifyTestAlert(
      displayName = "خالد",
      settings = com.example.model.NotificationSettingsState(),
    )
  }

  @Test
  fun `three stage delivery ticks and msg_ack signaling round trip cleanly`() {
    assertEquals("✓", com.example.model.MessageDeliveryState.SENT.symbol)
    assertEquals("✓✓", com.example.model.MessageDeliveryState.DELIVERED.symbol)
    assertEquals("✓✓✓", com.example.model.MessageDeliveryState.READ.symbol)
    assertTrue(
      com.example.model.MessageDeliveryState.SENT.rank <
        com.example.model.MessageDeliveryState.DELIVERED.rank
    )
    assertTrue(
      com.example.model.MessageDeliveryState.DELIVERED.rank <
        com.example.model.MessageDeliveryState.READ.rank
    )

    val deliveredAckJson = com.example.signaling.SignalingPayloadBuilder.messageAck(
      conversationId = "dm_peer1",
      messageId = "msg_101",
      isRead = false,
      fromPeerId = "peer_a",
      targetPeerId = "peer_b",
    )
    val parsedDelivered = com.example.signaling.parseSignalingEventJson(org.json.JSONObject(deliveredAckJson))
    assertTrue(parsedDelivered is com.example.signaling.SignalingEvent.MessageAckReceived)
    val dEvent = parsedDelivered as com.example.signaling.SignalingEvent.MessageAckReceived
    assertEquals("dm_peer1", dEvent.conversationId)
    assertEquals("msg_101", dEvent.messageId)
    assertFalse(dEvent.isRead)
    assertEquals("peer_a", dEvent.fromPeerId)

    val readAckJson = com.example.signaling.SignalingPayloadBuilder.messageAck(
      conversationId = "dm_peer1",
      messageId = "msg_101",
      isRead = true,
      fromPeerId = "peer_a",
      targetPeerId = "peer_b",
    )
    val parsedRead = com.example.signaling.parseSignalingEventJson(org.json.JSONObject(readAckJson))
    assertTrue(parsedRead is com.example.signaling.SignalingEvent.MessageAckReceived)
    assertTrue((parsedRead as com.example.signaling.SignalingEvent.MessageAckReceived).isRead)
  }

  @Test
  fun `app language theme mode persistence and localization helpers work`() = runTest {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val repo = com.example.data.DecentralizedRepository(context, createTestStorageCrypto())

    assertEquals(com.example.model.AppLanguage.ARABIC, repo.appLanguageFlow.first())
    assertEquals(com.example.model.AppThemeMode.DARK, repo.themeModeFlow.first())

    repo.saveAppLanguage(com.example.model.AppLanguage.ENGLISH)
    repo.saveThemeMode(com.example.model.AppThemeMode.LIGHT)

    assertEquals(com.example.model.AppLanguage.ENGLISH, repo.appLanguageFlow.first())
    assertEquals(com.example.model.AppThemeMode.LIGHT, repo.themeModeFlow.first())

    assertEquals("Online", com.example.ui.theme.presenceLabel(com.example.model.PresenceStatus.ONLINE, com.example.model.AppLanguage.ENGLISH))
    assertEquals("متصل", com.example.ui.theme.presenceLabel(com.example.model.PresenceStatus.ONLINE, com.example.model.AppLanguage.ARABIC))
    assertEquals("Speaker", com.example.ui.theme.stringsFor(com.example.model.AppLanguage.ENGLISH).speakerOnLabel)
    assertEquals("السبيكر", com.example.ui.theme.stringsFor(com.example.model.AppLanguage.ARABIC).speakerOnLabel)

    val adapter = com.example.notifications.DeviceNotificationAdapter(context)
    adapter.notifyIncomingMessage(
      senderName = "Alex",
      groupTitle = null,
      preview = "Hello!",
      conversationId = "conv_en",
      settings = com.example.model.NotificationSettingsState(),
      language = com.example.model.AppLanguage.ENGLISH,
    )
  }

  @Test
  fun `invite deep link builder and decoder handle https and custom scheme links`() {
    val peer = com.example.crypto.DecentralizedIdentityCrypto.generateIdentity()
    val link = com.example.crypto.DecentralizedIdentityCrypto.buildInviteLink(
      peerId = peer.peerId,
      displayName = "سارة",
      alias = "sara.p2p",
    )
    assertTrue(link.startsWith("https://kaibacell.app/add?id=${peer.peerId}"))

    val decodedHttps = com.example.crypto.DecentralizedIdentityCrypto.decodePeerCard(link).getOrThrow()
    assertEquals(peer.peerId, decodedHttps.peerId)
    assertEquals("سارة", decodedHttps.displayName)
    assertEquals("sara.p2p", decodedHttps.alias)

    val customUri = "kaibacell://add?id=${peer.peerId}&name=Omar"
    val decodedCustom = com.example.crypto.DecentralizedIdentityCrypto.decodePeerCard(customUri).getOrThrow()
    assertEquals(peer.peerId, decodedCustom.peerId)
    assertEquals("Omar", decodedCustom.displayName)
  }

  @Test
  fun `attachment download state persists in workspace and voice note helpers handle edge cases safely`() = runTest {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val wsRepo = com.example.data.WorkspaceRepository(context)
    val att = com.example.model.AttachmentInfo(
      id = "att_pending_1",
      fileName = "photo.jpg",
      mimeType = "image/jpeg",
      sizeBytes = 20480L,
      localPathOrUri = "",
      isVoiceNote = false,
      isDownloaded = false,
      senderPeerId = "peer_abc",
    )
    val msg = com.example.model.ChatMessage(
      id = "m_att",
      conversationId = "dm_1",
      senderId = "peer_abc",
      senderName = "خالد",
      text = "photo.jpg",
      timestampMillis = 2000L,
      isLocal = false,
      attachment = att,
    )
    val conv = com.example.model.ConversationThread(
      id = "dm_1",
      type = com.example.model.ConversationType.DIRECT,
      title = "خالد",
    )
    wsRepo.saveWorkspace(
      com.example.data.WorkspaceSnapshot(
        conversations = listOf(conv),
        messagesByConversation = mapOf("dm_1" to listOf(msg)),
      )
    )
    val loadedAtt = wsRepo.loadWorkspace().messagesByConversation["dm_1"]?.firstOrNull()?.attachment
    assertNotNull(loadedAtt)
    assertFalse(loadedAtt!!.isDownloaded)
    assertEquals("peer_abc", loadedAtt.senderPeerId)

    val player = com.example.media.VoiceNotePlayer(context)
    var errorTriggered = false
    player.play("/nonexistent/path/voice.m4a", onComplete = {}, onError = { errorTriggered = true })
    assertTrue(errorTriggered)
    player.stop()

    val recorder = com.example.media.VoiceNoteRecorder(context)
    assertNull(recorder.stopAndGetFile())
    recorder.stopAndDiscard()
  }

  @Test
  fun `signaling event parser ignores chat messages targeted at a different peer`() {
    val payloadJson = com.example.signaling.SignalingPayloadBuilder.chatMessage(
      id = "msg_private_1",
      conversationId = "dm_peer_b",
      senderId = "peer_a",
      senderName = "Device A",
      text = "رسالة خاصة لجهاز ب",
      timestampMillis = 123456789L,
      targetPeerId = "peer_b",
    )
    val obj = org.json.JSONObject(payloadJson)

    // Device C should ignore a message addressed specifically to Device B
    assertNull(com.example.signaling.parseSignalingEventJson(obj, localPeerId = "peer_c"))

    // Device B should receive it (case-insensitive peer ID match)
    val receivedByB = com.example.signaling.parseSignalingEventJson(obj, localPeerId = "PEER_B")
    assertTrue(receivedByB is com.example.signaling.SignalingEvent.ChatMessageReceived)
    assertEquals("peer_b", (receivedByB as com.example.signaling.SignalingEvent.ChatMessageReceived).targetPeerId)

    // Broadcast messages without targetPeerId are delivered to any peer
    val broadcastJson = com.example.signaling.SignalingPayloadBuilder.chatMessage(
      id = "msg_group_1",
      conversationId = "swarm_1",
      senderId = "peer_a",
      senderName = "Device A",
      text = "رسالة عامة",
      timestampMillis = 123456790L,
      targetPeerId = "",
    )
    val receivedBroadcast = com.example.signaling.parseSignalingEventJson(
      org.json.JSONObject(broadcastJson),
      localPeerId = "peer_c",
    )
    assertTrue(receivedBroadcast is com.example.signaling.SignalingEvent.ChatMessageReceived)
  }

  @Test
  fun `call control signaling filters by targetPeerId and preserves group roster`() {
    val roster = listOf(
      com.example.model.CallRosterMember(peerId = "peer_a", displayName = "Alice", publicKey = "pk_a", isJoined = true),
      com.example.model.CallRosterMember(peerId = "peer_b", displayName = "Bob", publicKey = "pk_b", isJoined = false),
      com.example.model.CallRosterMember(peerId = "PEER_A", displayName = "Alice Duplicate", isJoined = true),
    )

    listOf("call_invite", "call_accept", "call_decline").forEach { controlType ->
      val payload = com.example.signaling.SignalingPayloadBuilder.callControl(
        type = controlType,
        callId = "call_900",
        peerName = "Alice",
        fromPeerId = "peer_a",
        targetPeerId = "peer_b",
        conversationId = "dm_peer_b",
        isVideoCall = true,
        reason = if (controlType == "call_decline") "busy" else "",
        participants = if (controlType == "call_invite") roster else emptyList(),
      )
      val jsonObj = org.json.JSONObject(payload)
      assertEquals("peer_b", jsonObj.optString("targetPeerId"))

      // Unintended device C must ignore call_invite / call_accept / call_decline
      assertNull(com.example.signaling.parseSignalingEventJson(jsonObj, localPeerId = "peer_c"))

      // Intended device B receives it (case-insensitive match)
      val eventForB = com.example.signaling.parseSignalingEventJson(jsonObj, localPeerId = "PEER_B")
      assertNotNull(eventForB)
    }

    val rosterPayload = com.example.signaling.SignalingPayloadBuilder.callControl(
      type = "call_roster",
      callId = "call_swarm_1",
      peerName = "Alice",
      fromPeerId = "peer_a",
      targetPeerId = "",
      conversationId = "swarm_room_1",
      groupTitle = "فريق التطوير",
      isVideoCall = true,
      participants = roster,
    )
    val parsedRoster = com.example.signaling.parseSignalingEventJson(
      org.json.JSONObject(rosterPayload),
      localPeerId = "peer_c",
    )
    assertTrue(parsedRoster is com.example.signaling.SignalingEvent.CallRosterReceived)
    val rosterEvent = parsedRoster as com.example.signaling.SignalingEvent.CallRosterReceived
    assertEquals("call_swarm_1", rosterEvent.callId)
    assertEquals("swarm_room_1", rosterEvent.conversationId)
    assertEquals(2, rosterEvent.participants.size)
    assertEquals("peer_a", rosterEvent.participants[0].peerId)
    assertTrue(rosterEvent.participants[0].isJoined)
    assertEquals("peer_b", rosterEvent.participants[1].peerId)
    assertFalse(rosterEvent.participants[1].isJoined)
  }

  @Test
  fun `video call quality defaults to AUTO and provides Auto and 360p localized labels`() {
    val defaultCallState = com.example.model.CallState()
    assertEquals(com.example.model.VideoQualityMode.AUTO, defaultCallState.videoQualityMode)

    val ar = com.example.ui.theme.stringsFor(com.example.model.AppLanguage.ARABIC)
    val en = com.example.ui.theme.stringsFor(com.example.model.AppLanguage.ENGLISH)
    assertEquals("تلقائي", ar.extra.videoQualityAutoChip)
    assertEquals("360p", ar.extra.videoQuality360Chip)
    assertEquals("Auto", en.extra.videoQualityAutoChip)
    assertEquals("360p", en.extra.videoQuality360Chip)
  }

  @Test
  fun `json safety accessors return fallbacks instead of literal null strings`() {
    val json = org.json.JSONObject(
      """
      {
        "displayName": null,
        "alias": null,
        "code": null,
        "unreadCount": null,
        "timestampMillis": null,
        "isMuted": null,
        "members": [null, "valid_id"]
      }
      """.trimIndent(),
    )
    assertEquals("FallbackName", json.safeString("displayName", "FallbackName"))
    assertEquals("", json.safeString("alias", ""))
    assertEquals("", json.safeString("code", ""))
    assertEquals(7, json.safeInt("unreadCount", 7))
    assertEquals(42L, json.safeLong("timestampMillis", 42L))
    assertEquals(true, json.safeBoolean("isMuted", true))
    val arr = json.getJSONArray("members")
    assertEquals("", arr.safeStringAt(0, ""))
    assertEquals("valid_id", arr.safeStringAt(1, ""))
  }

  @Test
  fun `decentralized repository persists and preserves peer avatarBase64`() = runTest {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val repo = com.example.data.DecentralizedRepository(context, createTestStorageCrypto())
    val peerId = "0123456789abcdef0123456789abcdef01234567"

    repo.upsertContact(
      com.example.model.DecentralizedPeer(
        peerId = peerId,
        displayName = "سارة",
        avatarBase64 = "avatar_b64_v1",
      )
    )
    val saved = repo.contactsFlow.first().first { it.peerId == peerId }
    assertEquals("avatar_b64_v1", saved.avatarBase64)

    // Subsequent update without avatar keeps existing avatarBase64
    repo.upsertContact(
      com.example.model.DecentralizedPeer(
        peerId = peerId,
        displayName = "سارة",
        avatarBase64 = null,
      )
    )
    val preserved = repo.contactsFlow.first().first { it.peerId == peerId }
    assertEquals("avatar_b64_v1", preserved.avatarBase64)
  }

  @Test
  fun `repositories fail closed instead of storing plaintext secrets when encryption fails`() = runTest {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val brokenDecRepo = com.example.data.DecentralizedRepository(context, createFailingStorageCrypto())
    val brokenSubRepo = SubscriberRepository(context, createFailingStorageCrypto())

    var decFailed = false
    try {
      brokenDecRepo.saveAppLockSettings(enabled = true, newPin = "2468")
    } catch (_: IllegalStateException) {
      decFailed = true
    }
    assertTrue(decFailed)

    var subFailed = false
    try {
      brokenSubRepo.resetDefaults()
    } catch (_: IllegalStateException) {
      subFailed = true
    }
    assertTrue(subFailed)
  }

  @Test
  fun `kaiba engine startup always completes preference hydration and activity clears FLAG_SECURE`() = runTest {
    val context = ApplicationProvider.getApplicationContext<Context>()
    com.example.crypto.SecureStorageCrypto.initAppContext(context)
    val engine = com.example.service.KaibaCellEngine.getInstance(context)

    val hydratedState = kotlinx.coroutines.withTimeout(5_000L) {
      engine.uiState.first { it.isPreferencesHydrated }
    }
    assertTrue(hydratedState.isPreferencesHydrated)

    val controller = org.robolectric.Robolectric.buildActivity(MainActivity::class.java).create().start().resume()
    org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
    val activity = controller.get()
    val initialFlags = activity.window?.attributes?.flags ?: 0
    assertEquals(0, initialFlags and android.view.WindowManager.LayoutParams.FLAG_SECURE)

    // Even if FLAG_SECURE is set externally before a lifecycle transition, onResume/onPause clear it
    activity.window?.addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
    controller.pause().resume()
    val clearedFlags = activity.window?.attributes?.flags ?: 0
    assertEquals(0, clearedFlags and android.view.WindowManager.LayoutParams.FLAG_SECURE)

    controller.pause().stop().destroy()
    org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
  }

  @Test
  fun `unlockRoom unlocks workspace cleanly and resets isUnlocking`() = runTest {
    val context = ApplicationProvider.getApplicationContext<Context>()
    com.example.crypto.SecureStorageCrypto.initAppContext(context)
    val engine = com.example.service.KaibaCellEngine.getInstance(context)
    kotlinx.coroutines.withTimeout(5_000L) {
      engine.uiState.first { it.isPreferencesHydrated }
    }
    engine.lockRoom()
    engine.updateGateInputs(displayName = "طارق", subscriberCode = "SUB-101")
    engine.unlockRoom()

    val deadline = System.currentTimeMillis() + 5_000L
    while (System.currentTimeMillis() < deadline && !engine.uiState.value.isUnlocked) {
      org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
      kotlinx.coroutines.delay(50L)
    }
    val unlockedState = engine.uiState.value
    assertTrue("Expected unlockRoom() to unlock workspace", unlockedState.isUnlocked)
    assertFalse(unlockedState.isUnlocking)
    assertNull(unlockedState.gateError)
    assertTrue(unlockedState.myPeerId.isNotBlank())
    engine.lockRoom()
  }
}
