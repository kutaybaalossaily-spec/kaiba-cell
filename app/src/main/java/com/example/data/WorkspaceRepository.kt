package com.example.data

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.example.model.AttachmentInfo
import com.example.model.ChatMessage
import com.example.model.ConversationThread
import com.example.model.ConversationType
import com.example.model.MessageDeliveryState
import com.example.model.PendingRequest
import com.example.model.PresenceStatus
import com.example.model.SwarmMember
import com.example.signaling.safeBoolean
import com.example.signaling.safeInt
import com.example.signaling.safeLong
import com.example.signaling.safeString
import com.example.signaling.safeStringAt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

data class WorkspaceSnapshot(
  val conversations: List<ConversationThread> = emptyList(),
  val messagesByConversation: Map<String, List<ChatMessage>> = emptyMap(),
  val pendingRequests: List<PendingRequest> = emptyList(),
)

class WorkspaceRepository(private val context: Context) {
  private val saveMutex = Mutex()
  private val workspaceFile: File get() = File(context.filesDir, "mirsal_workspace.json")
  private val attachmentsDir: File
    get() = File(context.filesDir, "attachments").apply { mkdirs() }
  private val groupAvatarsDir: File
    get() = File(context.filesDir, "group_avatars").apply { mkdirs() }

  suspend fun loadWorkspace(): WorkspaceSnapshot = withContext(Dispatchers.IO) {
    if (!workspaceFile.exists()) return@withContext WorkspaceSnapshot()
    runCatching {
      decodeWorkspace(JSONObject(workspaceFile.readText(Charsets.UTF_8)))
    }.getOrDefault(WorkspaceSnapshot())
  }

  suspend fun saveWorkspace(snapshot: WorkspaceSnapshot) = withContext(Dispatchers.IO) {
    saveMutex.withLock {
      runCatching {
        val json = encodeWorkspace(snapshot).toString()
        val tmp = File(context.filesDir, "mirsal_workspace.tmp")
        tmp.writeText(json, Charsets.UTF_8)
        if (!tmp.renameTo(workspaceFile)) {
          tmp.copyTo(workspaceFile, overwrite = true)
          tmp.delete()
        }
      }
    }
  }

  companion object {
    private const val MAX_ATTACHMENT_BYTES = 20 * 1024 * 1024
  }

  suspend fun copyUriToLocalAttachment(uri: Uri): Pair<AttachmentInfo, ByteArray>? =
    withContext(Dispatchers.IO) {
      runCatching {
        val resolver = context.contentResolver
        val mimeType = resolver.getType(uri) ?: "application/octet-stream"
        var fileName = "ملف_مرفق"
        runCatching {
          resolver.query(uri, null, null, null, null)?.use { cursor ->
            val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (idx >= 0 && cursor.moveToFirst()) {
              fileName = cursor.getString(idx) ?: fileName
            }
          }
        }
        val bytes = resolver.openInputStream(uri)?.use { input ->
          val buffer = java.io.ByteArrayOutputStream()
          val chunk = ByteArray(8192)
          var total = 0
          while (true) {
            val read = input.read(chunk)
            if (read <= 0) break
            total += read
            if (total > MAX_ATTACHMENT_BYTES) {
              return@runCatching null
            }
            buffer.write(chunk, 0, read)
          }
          buffer.toByteArray()
        } ?: return@runCatching null
        val id = UUID.randomUUID().toString()
        val safeName = fileName.replace(Regex("[^a-zA-Z0-9._\\-\\u0600-\\u06FF]"), "_")
          .trim('.')
          .take(80)
          .ifBlank { "file" }
        val baseDir = attachmentsDir
        val destFile = File(baseDir, "${id}_$safeName")
        if (!destFile.canonicalPath.startsWith(baseDir.canonicalPath + File.separator)) {
          return@runCatching null
        }
        destFile.writeBytes(bytes)
        val info = AttachmentInfo(
          id = id,
          fileName = fileName,
          mimeType = mimeType,
          sizeBytes = bytes.size.toLong(),
          localPathOrUri = destFile.absolutePath,
          isVoiceNote = false,
        )
        info to bytes
      }.getOrNull()
    }

  suspend fun saveReceivedAttachmentBytes(
    id: String,
    fileName: String,
    mimeType: String,
    bytes: ByteArray,
    isVoiceNote: Boolean,
    durationSeconds: Long,
    isViewOnce: Boolean = false,
  ): AttachmentInfo = withContext(Dispatchers.IO) {
    val safeId = id.replace(Regex("[^a-zA-Z0-9_\\-]"), "_").take(64).ifBlank {
      UUID.randomUUID().toString()
    }
    val safeName = fileName.replace(Regex("[^a-zA-Z0-9._\\-\\u0600-\\u06FF]"), "_")
      .trim('.')
      .take(80)
      .ifBlank { "file" }
    val baseDir = attachmentsDir
    val destFile = File(baseDir, "${safeId}_$safeName")
    val isSafePath = runCatching {
      destFile.canonicalPath.startsWith(baseDir.canonicalPath + File.separator)
    }.getOrDefault(false)
    val withinSizeLimit = bytes.size in 0..MAX_ATTACHMENT_BYTES
    val saved = if (isSafePath && withinSizeLimit) {
      runCatching { destFile.writeBytes(bytes) }.isSuccess
    } else {
      false
    }
    AttachmentInfo(
      id = safeId,
      fileName = safeName,
      mimeType = mimeType,
      sizeBytes = bytes.size.toLong().coerceAtLeast(0L),
      localPathOrUri = if (saved) destFile.absolutePath else "",
      isVoiceNote = isVoiceNote,
      durationSeconds = durationSeconds.coerceAtLeast(0L),
      isDownloaded = saved,
      isViewOnce = isViewOnce,
      isOpened = false,
    )
  }

  suspend fun copyUriToLocalGroupAvatar(uri: Uri, groupIdHint: String = "swarm"): String? =
    withContext(Dispatchers.IO) {
      runCatching {
        val resolver = context.contentResolver
        val bytes = resolver.openInputStream(uri)?.use { input ->
          val buffer = java.io.ByteArrayOutputStream()
          val chunk = ByteArray(8192)
          var total = 0
          val maxBytes = 10 * 1024 * 1024
          while (true) {
            val read = input.read(chunk)
            if (read <= 0) break
            total += read
            if (total > maxBytes) return@runCatching null
            buffer.write(chunk, 0, read)
          }
          buffer.toByteArray()
        } ?: return@runCatching null
        if (bytes.isEmpty()) return@runCatching null
        val safeHint = groupIdHint.replace(Regex("[^a-zA-Z0-9_\\-]"), "_").take(32).ifBlank { "swarm" }
        val baseDir = groupAvatarsDir
        val destFile = File(baseDir, "${safeHint}_${System.currentTimeMillis()}.jpg")
        if (!destFile.canonicalPath.startsWith(baseDir.canonicalPath + File.separator)) {
          return@runCatching null
        }
        destFile.writeBytes(bytes)
        Uri.fromFile(destFile).toString()
      }.getOrNull()
    }

  fun encodeWorkspace(snapshot: WorkspaceSnapshot): JSONObject {
    return JSONObject().apply {
      put("conversations", JSONArray().apply {
        snapshot.conversations.forEach { c ->
          put(
            JSONObject().apply {
              put("id", c.id)
              put("type", c.type.name)
              put("title", c.title)
              put("peerId", c.peerId)
              put("alias", c.alias)
              if (c.cellKey.isNotBlank()) put("cellKey", c.cellKey)
              put("presence", c.presence.name)
              put("lastMessagePreview", c.lastMessagePreview)
              put("lastTimestampMillis", c.lastTimestampMillis)
              put("unreadCount", c.unreadCount)
              put("isMuted", c.isMuted)
              if (!c.pinnedMessageId.isNullOrBlank()) put("pinnedMessageId", c.pinnedMessageId)
              if (c.disappearingDurationMillis > 0L) {
                put("disappearingDurationMillis", c.disappearingDurationMillis)
              }
              if (c.avatarUri.isNotBlank()) put("avatarUri", c.avatarUri)
              put("members", JSONArray().apply {
                c.members.forEach { m ->
                  put(
                    JSONObject().apply {
                      put("peerId", m.peerId)
                      put("displayName", m.displayName)
                      put("isAdmin", m.isAdmin)
                      put("presence", m.presence.name)
                    }
                  )
                }
              })
            }
          )
        }
      })

      put("messagesByConversation", JSONObject().apply {
        snapshot.messagesByConversation.forEach { (convId, list) ->
          put(convId, JSONArray().apply {
            list.forEach { msg ->
              put(
                JSONObject().apply {
                  put("id", msg.id)
                  put("conversationId", msg.conversationId)
                  put("senderId", msg.senderId)
                  put("senderName", msg.senderName)
                  put("subscriberId", msg.subscriberId)
                  put("text", msg.text)
                  put("timestampMillis", msg.timestampMillis)
                  put("isLocal", msg.isLocal)
                  put("isSystem", msg.isSystem)
                  put("deliveryState", msg.deliveryState.name)
                  if (msg.replyToId != null) put("replyToId", msg.replyToId)
                  if (msg.replyToSender != null) put("replyToSender", msg.replyToSender)
                  if (msg.replyToPreview != null) put("replyToPreview", msg.replyToPreview)
                  if (msg.isEdited) put("isEdited", true)
                  if (msg.expiryTimeMillis != null) put("expiryTimeMillis", msg.expiryTimeMillis)
                  if (!msg.linkUrl.isNullOrBlank()) put("linkUrl", msg.linkUrl)
                  if (!msg.linkTitle.isNullOrBlank()) put("linkTitle", msg.linkTitle)
                  if (msg.mentionedPeerIds.isNotEmpty()) {
                    put("mentionedPeerIds", JSONArray(msg.mentionedPeerIds))
                  }
                  put("reactions", JSONObject().apply {
                    msg.reactions.forEach { (emoji, users) ->
                      put(emoji, JSONArray(users))
                    }
                  })
                  msg.attachment?.let { att ->
                    put("attachment", JSONObject().apply {
                      put("id", att.id)
                      put("fileName", att.fileName)
                      put("mimeType", att.mimeType)
                      put("sizeBytes", att.sizeBytes)
                      put("localPathOrUri", att.localPathOrUri)
                      put("isVoiceNote", att.isVoiceNote)
                      put("durationSeconds", att.durationSeconds)
                      put("isDownloaded", att.isDownloaded)
                      if (att.senderPeerId.isNotBlank()) put("senderPeerId", att.senderPeerId)
                      if (att.isViewOnce) put("isViewOnce", true)
                      if (att.isOpened) put("isOpened", true)
                    })
                  }
                }
              )
            }
          })
        }
      })

      put("pendingRequests", JSONArray().apply {
        snapshot.pendingRequests.forEach { req ->
          put(
            JSONObject().apply {
              put("id", req.id)
              put("fromPeerId", req.fromPeerId)
              put("fromDisplayName", req.fromDisplayName)
              put("fromAlias", req.fromAlias)
              put("fromPublicKey", req.fromPublicKey)
              put("isCallRequest", req.isCallRequest)
              put("isEncrypted", req.isEncrypted)
              put("timestampMillis", req.timestampMillis)
            }
          )
        }
      })
    }
  }

  fun decodeWorkspace(root: JSONObject): WorkspaceSnapshot {
    val convs = buildList {
      val arr = root.optJSONArray("conversations") ?: JSONArray()
      for (i in 0 until arr.length()) {
        val o = arr.optJSONObject(i) ?: continue
        val convId = o.safeString("id").trim().ifBlank { continue }
        val members = buildList {
          val mArr = o.optJSONArray("members") ?: JSONArray()
          for (j in 0 until mArr.length()) {
            val mo = mArr.optJSONObject(j) ?: continue
            val memberPeerId = mo.safeString("peerId").trim().ifBlank { continue }
            add(
              SwarmMember(
                peerId = memberPeerId,
                displayName = mo.safeString("displayName", "عضو"),
                isAdmin = mo.safeBoolean("isAdmin", false),
                presence = runCatching {
                  PresenceStatus.valueOf(mo.safeString("presence", PresenceStatus.OFFLINE.name))
                }.getOrDefault(PresenceStatus.OFFLINE),
              )
            )
          }
        }
        add(
          ConversationThread(
            id = convId,
            type = runCatching {
              ConversationType.valueOf(o.safeString("type", ConversationType.DIRECT.name))
            }.getOrDefault(ConversationType.DIRECT),
            title = o.safeString("title", "محادثة"),
            peerId = o.safeString("peerId", ""),
            alias = o.safeString("alias", ""),
            cellKey = o.safeString("cellKey", ""),
            presence = runCatching {
              PresenceStatus.valueOf(o.safeString("presence", PresenceStatus.OFFLINE.name))
            }.getOrDefault(PresenceStatus.OFFLINE),
            members = members,
            lastMessagePreview = o.safeString("lastMessagePreview", ""),
            lastTimestampMillis = o.safeLong("lastTimestampMillis", 0L),
            unreadCount = o.safeInt("unreadCount", 0).coerceAtLeast(0),
            isMuted = o.safeBoolean("isMuted", false),
            pinnedMessageId = o.safeString("pinnedMessageId").ifBlank { null },
            disappearingDurationMillis = o.safeLong("disappearingDurationMillis", 0L).coerceAtLeast(0L),
            avatarUri = o.safeString("avatarUri", ""),
          )
        )
      }
    }

    val msgMap = mutableMapOf<String, List<ChatMessage>>()
    val msgObj = root.optJSONObject("messagesByConversation")
    if (msgObj != null) {
      val keys = msgObj.keys()
      while (keys.hasNext()) {
        val convId = keys.next()
        val arr = msgObj.optJSONArray(convId) ?: continue
        val list = buildList {
          for (i in 0 until arr.length()) {
            val mo = arr.optJSONObject(i) ?: continue
            val msgId = mo.safeString("id").trim().ifBlank { continue }
            val reactMap = mutableMapOf<String, List<String>>()
            mo.optJSONObject("reactions")?.let { rObj ->
              val rKeys = rObj.keys()
              while (rKeys.hasNext()) {
                val emoji = rKeys.next()
                val uArr = rObj.optJSONArray(emoji) ?: continue
                reactMap[emoji] = buildList {
                  for (u in 0 until uArr.length()) {
                    val user = uArr.safeStringAt(u).trim()
                    if (user.isNotEmpty()) add(user)
                  }
                }
              }
            }
            val att = mo.optJSONObject("attachment")?.let { ao ->
              val attId = ao.safeString("id").trim()
              if (attId.isBlank()) {
                null
              } else {
                AttachmentInfo(
                  id = attId,
                  fileName = ao.safeString("fileName", "ملف"),
                  mimeType = ao.safeString("mimeType", "application/octet-stream"),
                  sizeBytes = ao.safeLong("sizeBytes", 0L).coerceAtLeast(0L),
                  localPathOrUri = ao.safeString("localPathOrUri", ""),
                  isVoiceNote = ao.safeBoolean("isVoiceNote", false),
                  durationSeconds = ao.safeLong("durationSeconds", 0L).coerceAtLeast(0L),
                  isDownloaded = ao.safeBoolean("isDownloaded", true),
                  senderPeerId = ao.safeString("senderPeerId", ""),
                  isViewOnce = ao.safeBoolean("isViewOnce", false),
                  isOpened = ao.safeBoolean("isOpened", false),
                )
              }
            }
                val msgText = mo.safeString("text", "")
                val storedLinkUrl = com.example.model.LinkPreviewExtractor.sanitizeHttpUrl(
                  mo.safeString("linkUrl")
                )
                val fallbackLink = if (storedLinkUrl == null) {
                  com.example.model.LinkPreviewExtractor.extract(msgText)
                } else null
                val resolvedUrl = storedLinkUrl ?: fallbackLink?.url
                val resolvedTitle = if (resolvedUrl != null) {
                  mo.safeString("linkTitle").ifBlank {
                    fallbackLink?.title ?: com.example.model.LinkPreviewExtractor.extractSiteTitle(resolvedUrl)
                  }
                } else null
            add(
              ChatMessage(
                id = msgId,
                conversationId = mo.safeString("conversationId", convId),
                senderId = mo.safeString("senderId", ""),
                senderName = mo.safeString("senderName", "مستخدم"),
                subscriberId = mo.safeString("subscriberId", ""),
                text = msgText,
                timestampMillis = mo.safeLong("timestampMillis", 0L),
                isLocal = mo.safeBoolean("isLocal", false),
                isSystem = mo.safeBoolean("isSystem", false),
                deliveryState = runCatching {
                  MessageDeliveryState.valueOf(
                    mo.safeString("deliveryState", MessageDeliveryState.SENT.name)
                  )
                }.getOrDefault(MessageDeliveryState.SENT),
                replyToId = mo.safeString("replyToId").ifBlank { null },
                replyToSender = mo.safeString("replyToSender").ifBlank { null },
                replyToPreview = mo.safeString("replyToPreview").ifBlank { null },
                reactions = reactMap,
                attachment = att,
                isEdited = mo.safeBoolean("isEdited", false),
                expiryTimeMillis = mo.safeLong("expiryTimeMillis", 0L).takeIf { it > 0L },
                linkUrl = resolvedUrl,
                linkTitle = resolvedTitle,
                mentionedPeerIds = buildList {
                  val mArr = mo.optJSONArray("mentionedPeerIds")
                  if (mArr != null) {
                    for (mIdx in 0 until mArr.length()) {
                      val pid = mArr.safeStringAt(mIdx).trim()
                      if (pid.isNotEmpty()) add(pid)
                    }
                  }
                },
              )
            )
          }
        }
        msgMap[convId] = list
      }
    }

    val pending = buildList {
      val arr = root.optJSONArray("pendingRequests") ?: JSONArray()
      for (i in 0 until arr.length()) {
        val o = arr.optJSONObject(i) ?: continue
        val reqId = o.safeString("id").trim().ifBlank { continue }
        val fromId = o.safeString("fromPeerId").trim().ifBlank { continue }
        add(
          PendingRequest(
            id = reqId,
            fromPeerId = fromId,
            fromDisplayName = o.safeString("fromDisplayName", "مستخدم"),
            fromAlias = o.safeString("fromAlias", ""),
            fromPublicKey = o.safeString("fromPublicKey", ""),
            isCallRequest = o.safeBoolean("isCallRequest", false),
            isEncrypted = o.safeBoolean("isEncrypted", false),
            timestampMillis = o.safeLong("timestampMillis", 0L),
          )
        )
      }
    }

    return WorkspaceSnapshot(convs, msgMap, pending)
  }
}
