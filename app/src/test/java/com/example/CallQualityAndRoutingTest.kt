package com.example

import com.example.model.AppLanguage
import com.example.model.CallLifecycleState
import com.example.model.CallRosterMember
import com.example.model.CallState
import com.example.model.MessageDeliveryState
import com.example.model.MirsalUiState
import com.example.model.NotificationSettingsState
import com.example.model.VideoQuality
import com.example.model.VideoQualityMode
import com.example.ui.theme.stringsFor
import com.example.webrtc.WebRtcEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CallQualityAndRoutingTest {

  @Test
  fun `default call state uses auto video quality and localized quality labels`() {
    val state = CallState()
    assertEquals(CallLifecycleState.IDLE, state.lifecycleState)
    assertEquals(VideoQualityMode.AUTO, state.videoQualityMode)
    assertFalse(state.isInCall)
    assertNull(state.groupCallNotice)

    val ar = stringsFor(AppLanguage.ARABIC)
    val en = stringsFor(AppLanguage.ENGLISH)
    assertEquals("تلقائي", ar.extra.videoQualityAutoChip)
    assertEquals("360p", ar.extra.videoQuality360Chip)
    assertEquals("Auto", en.extra.videoQualityAutoChip)
    assertEquals("360p", en.extra.videoQuality360Chip)
  }

  @Test
  fun `app build version matches 1_5_0_0 upgrade`() {
    assertEquals("1.5.0.0", BuildConfig.VERSION_NAME)
    assertEquals(1500, BuildConfig.VERSION_CODE)
  }

  @Test
  fun `video quality presets expose exact resolutions fps bitrates and default state`() {
    val uiState = MirsalUiState()
    assertEquals(VideoQuality.AUTO, uiState.currentVideoQuality)

    assertEquals("تلقائي", VideoQuality.AUTO.arabicLabel)
    assertEquals(640, VideoQuality.AUTO.width)
    assertEquals(480, VideoQuality.AUTO.height)
    assertEquals(30, VideoQuality.AUTO.fps)
    assertEquals(0, VideoQuality.AUTO.maxBitrate)

    assertEquals("360p", VideoQuality.HIGH_360P.arabicLabel)
    assertEquals(640, VideoQuality.HIGH_360P.width)
    assertEquals(360, VideoQuality.HIGH_360P.height)
    assertEquals(24, VideoQuality.HIGH_360P.fps)
    assertEquals(500000, VideoQuality.HIGH_360P.maxBitrate)

    assertEquals("240p", VideoQuality.LOW_240P.arabicLabel)
    assertEquals(426, VideoQuality.LOW_240P.width)
    assertEquals(240, VideoQuality.LOW_240P.height)
    assertEquals(15, VideoQuality.LOW_240P.fps)
    assertEquals(250000, VideoQuality.LOW_240P.maxBitrate)
  }

  @Test
  fun `group call leave event and call state notice keep group call active`() {
    val event = WebRtcEvent.RemotePeerLeftGroupCall("peer_abc123")
    assertEquals("peer_abc123", event.peerKey)

    val activeGroupCall = CallState(
      lifecycleState = CallLifecycleState.CONNECTED,
      isInCall = true,
      isGroupCall = true,
      groupCallNotice = "غادر أحمد المكالمة",
    )
    assertTrue(activeGroupCall.isInCall)
    assertTrue(activeGroupCall.isGroupCall)
    assertEquals("غادر أحمد المكالمة", activeGroupCall.groupCallNotice)
  }

  @Test
  fun `call roster member preserves peer metadata and join status`() {
    val host = CallRosterMember(
      peerId = "0123456789abcdef0123456789abcdef01234567",
      displayName = "Host",
      publicKey = "pk_host",
      isJoined = true,
    )
    val guest = CallRosterMember(
      peerId = "fedcba9876543210fedcba9876543210fedcba98",
      displayName = "Guest",
      isJoined = false,
    )
    assertTrue(host.isJoined)
    assertFalse(guest.isJoined)
    assertEquals("pk_host", host.publicKey)
  }

  @Test
  fun `notification settings expose overlay permission flags and localized prompts`() {
    val defaults = NotificationSettingsState()
    assertTrue(defaults.messageAlertsEnabled)
    assertTrue(defaults.callAlertsEnabled)
    assertFalse(defaults.hasOverlayPermission)
    assertTrue(defaults.hasFullScreenIntentPermission)

    val ar = stringsFor(AppLanguage.ARABIC)
    val en = stringsFor(AppLanguage.ENGLISH)
    assertTrue(ar.extra.overlayPermTitle.isNotBlank())
    assertTrue(ar.extra.grantOverlayBtn.isNotBlank())
    assertTrue(en.extra.overlayPermTitle.isNotBlank())
    assertTrue(en.extra.grantOverlayBtn.isNotBlank())
  }

  @Test
  fun `offline message delivery states show clock for sending and single check for sent`() {
    assertEquals("⏳", MessageDeliveryState.SENDING.symbol)
    assertEquals("✓", MessageDeliveryState.SENT.symbol)
    assertTrue(MessageDeliveryState.SENDING.rank < MessageDeliveryState.SENT.rank)
  }

  @Test
  fun `remote peer info and decentralized peer carry optional avatar base64`() {
    val defaultEvent = com.example.webrtc.WebRtcEvent.RemotePeerInfo(
      peerKey = "primary",
      peerName = "أحمد",
    )
    assertNull(defaultEvent.avatarBase64)

    val syncedEvent = com.example.webrtc.WebRtcEvent.RemotePeerInfo(
      peerKey = "primary",
      peerName = "أحمد",
      peerId = "0123456789abcdef0123456789abcdef01234567",
      avatarBase64 = "base64payload==",
    )
    assertEquals("base64payload==", syncedEvent.avatarBase64)

    val peer = com.example.model.DecentralizedPeer(
      peerId = syncedEvent.peerId,
      displayName = syncedEvent.peerName,
      avatarBase64 = syncedEvent.avatarBase64,
    )
    assertEquals("base64payload==", peer.avatarBase64)
  }
}
