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
        tmp.renameTo(workspaceFile)
      }
    }
  }

  suspend fun copyUriToLocalAttachment(uri: Uri): Pair<AttachmentInfo, ByteArray>? =
    withContext(Dispatchers.IO) {
      runCatching {
        val resolver = context.contentResolver
        val mimeType = resolver.getType(uri) ?: "application/octet-stream"
        var fileName = "ملف_مرفق"
        resolver.query(uri, null, null, null, null)?.use { cursor ->
          val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
          if (idx >= 0 && cursor.moveToFirst()) {
            fileName = cursor.getString(idx) ?: fileName
          }
        }
        val bytes = resolver.openInputStream(uri)?.use { it.readBytes() } ?: return@runCatching null
        val id = UUID.randomUUID().toString()
        val safeName = fileName.replace(Regex("[^a-zA-Z0-9._\\-\\u0600-\\u06FF]"), "_")
        val destFile = File(attachmentsDir, "${id}_$safeName")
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
  ): AttachmentInfo = withContext(Dispatchers.IO) {
    val safeName = fileName.replace(Regex("[^a-zA-Z0-9._\\-\\u0600-\\u06FF]"), "_")
    val destFile = File(attachmentsDir, "${id}_$safeName")
    destFile.writeBytes(bytes)
    AttachmentInfo(
      id = id,
      fileName = fileName,
      mimeType = mimeType,
      sizeBytes = bytes.size.toLong(),
      localPathOrUri = destFile.absolutePath,
      isVoiceNote = isVoiceNote,
      durationSeconds = durationSeconds,
    )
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
        val o = arr.getJSONObject(i)
        val members = buildList {
          val mArr = o.optJSONArray("members") ?: JSONArray()
          for (j in 0 until mArr.length()) {
            val mo = mArr.getJSONObject(j)
            add(
              SwarmMember(
                peerId = mo.getString("peerId"),
                displayName = mo.optString("displayName", "عضو"),
                isAdmin = mo.optBoolean("isAdmin", false),
                presence = runCatching {
                  PresenceStatus.valueOf(mo.optString("presence", PresenceStatus.OFFLINE.name))
                }.getOrDefault(PresenceStatus.OFFLINE),
              )
            )
          }
        }
        add(
          ConversationThread(
            id = o.getString("id"),
            type = runCatching {
              ConversationType.valueOf(o.optString("type", ConversationType.DIRECT.name))
            }.getOrDefault(ConversationType.DIRECT),
            title = o.optString("title", "محادثة"),
            peerId = o.optString("peerId", ""),
            alias = o.optString("alias", ""),
            cellKey = o.optString("cellKey", ""),
            presence = runCatching {
              PresenceStatus.valueOf(o.optString("presence", PresenceStatus.OFFLINE.name))
            }.getOrDefault(PresenceStatus.OFFLINE),
            members = members,
            lastMessagePreview = o.optString("lastMessagePreview", ""),
            lastTimestampMillis = o.optLong("lastTimestampMillis", 0L),
            unreadCount = o.optInt("unreadCount", 0),
            isMuted = o.optBoolean("isMuted", false),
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
            val mo = arr.getJSONObject(i)
            val reactMap = mutableMapOf<String, List<String>>()
            mo.optJSONObject("reactions")?.let { rObj ->
              val rKeys = rObj.keys()
              while (rKeys.hasNext()) {
                val emoji = rKeys.next()
                val uArr = rObj.optJSONArray(emoji) ?: continue
                reactMap[emoji] = buildList {
                  for (u in 0 until uArr.length()) add(uArr.getString(u))
                }
              }
            }
            val att = mo.optJSONObject("attachment")?.let { ao ->
              AttachmentInfo(
                id = ao.getString("id"),
                fileName = ao.optString("fileName", "ملف"),
                mimeType = ao.optString("mimeType", "application/octet-stream"),
                sizeBytes = ao.optLong("sizeBytes", 0L),
                localPathOrUri = ao.optString("localPathOrUri", ""),
                isVoiceNote = ao.optBoolean("isVoiceNote", false),
                durationSeconds = ao.optLong("durationSeconds", 0L),
                isDownloaded = ao.optBoolean("isDownloaded", true),
                senderPeerId = ao.optString("senderPeerId", ""),
              )
            }
            add(
              ChatMessage(
                id = mo.getString("id"),
                conversationId = mo.optString("conversationId", convId),
                senderId = mo.optString("senderId", ""),
                senderName = mo.optString("senderName", "مستخدم"),
                subscriberId = mo.optString("subscriberId", ""),
                text = mo.optString("text", ""),
                timestampMillis = mo.optLong("timestampMillis", 0L),
                isLocal = mo.optBoolean("isLocal", false),
                isSystem = mo.optBoolean("isSystem", false),
                deliveryState = runCatching {
                  MessageDeliveryState.valueOf(
                    mo.optString("deliveryState", MessageDeliveryState.SENT.name)
                  )
                }.getOrDefault(MessageDeliveryState.SENT),
                replyToId = mo.optString("replyToId").ifBlank { null },
                replyToSender = mo.optString("replyToSender").ifBlank { null },
                replyToPreview = mo.optString("replyToPreview").ifBlank { null },
                reactions = reactMap,
                attachment = att,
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
        val o = arr.getJSONObject(i)
        add(
          PendingRequest(
            id = o.getString("id"),
            fromPeerId = o.getString("fromPeerId"),
            fromDisplayName = o.optString("fromDisplayName", "مستخدم"),
            fromAlias = o.optString("fromAlias", ""),
            fromPublicKey = o.optString("fromPublicKey", ""),
            isCallRequest = o.optBoolean("isCallRequest", false),
            isEncrypted = o.optBoolean("isEncrypted", false),
            timestampMillis = o.optLong("timestampMillis", 0L),
          )
        )
      }
    }

    return WorkspaceSnapshot(convs, msgMap, pending)
  }
}
