package com.example

import com.example.crypto.AppLockPinHasher
import com.example.crypto.SecureStorageCrypto
import com.example.model.AttachmentInfo
import com.example.model.ChatMessage
import com.example.model.ConversationThread
import com.example.model.ConversationType
import com.example.webrtc.ChunkAssemblyBuffer
import com.example.webrtc.InboundPayloadSanitizer
import com.example.webrtc.WebRtcEvent
import javax.crypto.KeyGenerator
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class QaAuditSafetyTest {

  @Test
  fun `chunk assembly buffer reassembles out of order chunks and clears state`() {
    val buffer = ChunkAssemblyBuffer(
      messageId = "msg_1",
      conversationId = "conv_1",
      senderId = "peer_a",
      senderName = "A",
      fileId = "file_1",
      fileName = "test.bin",
      mimeType = "application/octet-stream",
      isVoiceNote = false,
      durationSeconds = 0L,
      timestampMillis = 1234L,
      totalChunks = 3,
      maxTotalBytes = 1024L,
    )

    assertNull(buffer.putChunk(2, byteArrayOf(5, 6)))
    assertNull(buffer.putChunk(0, byteArrayOf(1, 2)))
    val assembled = buffer.putChunk(1, byteArrayOf(3, 4))

    assertNotNull(assembled)
    assertArrayEquals(byteArrayOf(1, 2, 3, 4, 5, 6), assembled)
    // Invalid chunk index is safely ignored without crashing
    assertNull(buffer.putChunk(-1, byteArrayOf(9)))
    assertNull(buffer.putChunk(3, byteArrayOf(9)))
  }

  @Test
  fun `chunk assembly buffer enforces max cumulative byte limit`() {
    val buffer = ChunkAssemblyBuffer(
      messageId = "msg_2",
      conversationId = "conv_1",
      senderId = "peer_a",
      senderName = "A",
      fileId = "file_2",
      fileName = "big.bin",
      mimeType = "application/octet-stream",
      isVoiceNote = false,
      durationSeconds = 0L,
      timestampMillis = 1234L,
      totalChunks = 2,
      maxTotalBytes = 10L,
    )

    assertNull(buffer.putChunk(0, ByteArray(6)))
    assertThrows(IllegalStateException::class.java) {
      buffer.putChunk(1, ByteArray(5))
    }
  }

  @Test
  fun `inbound payload sanitizer strips path traversal and control characters`() {
    val traversed = InboundPayloadSanitizer.sanitizeFileName("../../etc/passwd")
    assertFalse(traversed.contains("/"))
    assertFalse(traversed.contains(".."))
    assertEquals("passwd", traversed)

    val windowsTraversed = InboundPayloadSanitizer.sanitizeFileName("C:\\Users\\test\\..\\evil.apk")
    assertFalse(windowsTraversed.contains("\\"))
    assertFalse(windowsTraversed.contains(".."))
    assertEquals("evil.apk", windowsTraversed)

    val controlChars = InboundPayloadSanitizer.sanitizeFileName("doc\u0000\u0007name.pdf")
    assertEquals("docname.pdf", controlChars)

    val blankFallback = InboundPayloadSanitizer.sanitizeFileName("   /..  ", fallback = "ملف")
    assertTrue(blankFallback.isNotBlank())
    assertFalse(blankFallback.contains("/"))

    val maxLen = InboundPayloadSanitizer.sanitizeFileName("a".repeat(300))
    assertEquals(120, maxLen.length)
  }

  @Test
  fun `secure storage crypto encrypts with unique IVs and fails closed on tampering`() {
    val keyGen = KeyGenerator.getInstance("AES").apply { init(256) }
    val crypto = SecureStorageCrypto(keyGen.generateKey())
    val wrongKeyCrypto = SecureStorageCrypto(keyGen.generateKey())

    val secret = "private-ecdsa-key-base64-payload"
    val encrypted1 = crypto.encrypt(secret)
    val encrypted2 = crypto.encrypt(secret)

    assertTrue(crypto.isEncrypted(encrypted1))
    assertTrue(crypto.isEncrypted(encrypted2))
    assertNotEquals(secret, encrypted1)
    assertNotEquals(encrypted1, encrypted2)

    assertEquals(secret, crypto.decrypt(encrypted1))
    assertEquals(secret, crypto.decrypt(encrypted2))

    // Tampered ciphertext or wrong key must return empty string rather than leaking garbage
    val tampered = encrypted1.dropLast(2) + "AA"
    assertEquals("", crypto.decrypt(tampered))
    assertEquals("", wrongKeyCrypto.decrypt(encrypted1))
    assertEquals("", crypto.decrypt("ENCv1:bad_iv:bad_cipher"))

    // Legacy plaintext entries prior to migration pass through seamlessly
    assertEquals("legacy_plaintext_secret", crypto.decrypt("legacy_plaintext_secret"))
    assertFalse(crypto.isEncrypted("legacy_plaintext_secret"))
  }

  @Test
  fun `inbound payload sanitizer blocks deep traversal and multi-dot segments`() {
    val deepLinux = InboundPayloadSanitizer.sanitizeFileName("../../../../var/mobile/..secret.png")
    assertFalse(deepLinux.contains("/"))
    assertFalse(deepLinux.contains("\\"))
    assertFalse(deepLinux.contains(".."))

    val dotOnly = InboundPayloadSanitizer.sanitizeFileName("....", fallback = "file")
    assertFalse(dotOnly.contains(".."))
  }

  @Test
  fun `app lock pin hasher validates format, uses unique salts, and verifies correctly`() {
    assertFalse(AppLockPinHasher.isValidPinFormat("123"))
    assertFalse(AppLockPinHasher.isValidPinFormat("12ab"))
    assertTrue(AppLockPinHasher.isValidPinFormat("2468"))
    assertTrue(AppLockPinHasher.isValidPinFormat("01928374"))

    val hash1 = AppLockPinHasher.hashPin("2468")
    val hash2 = AppLockPinHasher.hashPin("2468")
    assertNotEquals(hash1, hash2)
    assertTrue(hash1.startsWith("PINv1:"))

    assertTrue(AppLockPinHasher.verifyPin("2468", hash1))
    assertTrue(AppLockPinHasher.verifyPin("2468", hash2))
    assertFalse(AppLockPinHasher.verifyPin("0000", hash1))
    assertFalse(AppLockPinHasher.verifyPin("2468", "invalid_hash_format"))
  }

  @Test
  fun `chat message edit, disappearing fields, and webrtc control events construct cleanly`() {
    val conv = ConversationThread(
      id = "dm_peer_1",
      type = ConversationType.DIRECT,
      title = "Peer",
      disappearingDurationMillis = 86_400_000L,
    )
    assertEquals(86_400_000L, conv.disappearingDurationMillis)

    val msg = ChatMessage(
      id = "m1",
      conversationId = conv.id,
      senderId = "me",
      senderName = "Me",
      text = "Edited text",
      timestampMillis = 1000L,
      isLocal = true,
      isEdited = true,
      expiryTimeMillis = 86_401_000L,
    )
    assertTrue(msg.isEdited)
    assertEquals(86_401_000L, msg.expiryTimeMillis)

    val editedEvent = WebRtcEvent.MessageEdited(conv.id, "m1", "Edited text", "peer_1")
    val deletedEvent = WebRtcEvent.MessageDeleted(conv.id, "m1", "peer_1")
    val timerEvent = WebRtcEvent.DisappearingTimerChanged(conv.id, 3_600_000L, "peer_1")
    assertEquals("Edited text", editedEvent.newText)
    assertEquals("m1", deletedEvent.messageId)
    assertEquals(3_600_000L, timerEvent.durationMillis)
  }

  @Test
  fun `view once attachment flags, chunk buffer, and opened event construct cleanly`() {
    val att = AttachmentInfo(
      id = "att_vo_1",
      fileName = "secret.jpg",
      mimeType = "image/jpeg",
      sizeBytes = 2048L,
      localPathOrUri = "/tmp/secret.jpg",
      isViewOnce = true,
      isOpened = false,
    )
    assertTrue(att.isViewOnce)
    assertFalse(att.isOpened)

    val openedAtt = att.copy(isOpened = true, isDownloaded = false, localPathOrUri = "")
    assertTrue(openedAtt.isViewOnce)
    assertTrue(openedAtt.isOpened)
    assertEquals("", openedAtt.localPathOrUri)

    val buffer = ChunkAssemblyBuffer(
      messageId = "msg_vo_1",
      conversationId = "dm_peer_1",
      senderId = "peer_a",
      senderName = "A",
      fileId = "att_vo_1",
      fileName = "secret.jpg",
      mimeType = "image/jpeg",
      isVoiceNote = false,
      durationSeconds = 0L,
      timestampMillis = 999L,
      totalChunks = 1,
      isViewOnce = true,
    )
    assertTrue(buffer.isViewOnce)

    val openedEvent = WebRtcEvent.ViewOnceOpenedReceived(
      conversationId = "dm_peer_1",
      messageId = "msg_vo_1",
      fileId = "att_vo_1",
      senderId = "peer_b",
    )
    assertEquals("att_vo_1", openedEvent.fileId)
    assertEquals("msg_vo_1", openedEvent.messageId)
  }

  @Test
  fun `link preview extractor detects http and https urls and blocks unsafe schemes`() {
    val extracted = com.example.model.LinkPreviewExtractor.extract(
      "شاهد هذا المستودع https://github.com/google/material-design-icons."
    )
    assertNotNull(extracted)
    assertEquals("https://github.com/google/material-design-icons", extracted!!.url)
    assertEquals("GitHub (github.com)", extracted.title)

    val httpExtracted = com.example.model.LinkPreviewExtractor.extract(
      "Visit http://www.example.org/docs?v=1!"
    )
    assertNotNull(httpExtracted)
    assertEquals("http://www.example.org/docs?v=1", httpExtracted!!.url)
    assertEquals("example.org", httpExtracted.title)

    assertNull(com.example.model.LinkPreviewExtractor.extract("no link in this message"))
    assertNull(com.example.model.LinkPreviewExtractor.sanitizeHttpUrl("javascript:alert(1)"))
    assertNull(com.example.model.LinkPreviewExtractor.sanitizeHttpUrl("file:///etc/passwd"))
  }
}
