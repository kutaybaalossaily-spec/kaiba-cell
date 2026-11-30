package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Reply
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.AttachFile
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.Hub
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.InsertDriveFile
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.example.crypto.DecentralizedIdentityCrypto
import com.example.model.AppLanguage
import com.example.model.AttachmentInfo
import com.example.model.ChatMessage
import com.example.model.ConnectionStatus
import com.example.model.ConversationThread
import com.example.model.ConversationType
import com.example.model.MessageDeliveryState
import com.example.model.MirsalUiState
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.LocalStrings
import com.example.ui.theme.MirsalTheme
import com.example.ui.theme.formatLocalizedTime
import com.example.ui.theme.presenceLabel
import java.io.File

private val QUICK_REACTIONS = listOf("👍", "❤️", "😂", "🔥", "👏")

@Composable
fun ChatWorkspacePanel(
  uiState: MirsalUiState,
  activeConversation: ConversationThread?,
  messages: List<ChatMessage>,
  showBackButton: Boolean,
  onBackToSidebar: () -> Unit,
  onStartAudioCall: () -> Unit,
  onStartVideoCall: () -> Unit,
  onOpenConnectionSheet: () -> Unit,
  onToggleDetailsDrawer: () -> Unit,
  onDraftChange: (String) -> Unit,
  onSendMessage: () -> Unit,
  onAttachFileClick: () -> Unit,
  onStartVoiceRecording: () -> Unit,
  onStopAndSendVoiceNote: () -> Unit,
  onCancelVoiceRecording: () -> Unit,
  onReplyToMessage: (ChatMessage) -> Unit,
  onCancelReply: () -> Unit,
  onToggleReaction: (String, String) -> Unit,
  onTogglePlayAttachment: (AttachmentInfo) -> Unit,
  onDownloadAttachment: (AttachmentInfo) -> Unit = {},
  modifier: Modifier = Modifier,
) {
  val colors = MirsalTheme.colors
  val strings = LocalStrings.current

  if (activeConversation == null) {
    Box(
      modifier = modifier
        .fillMaxSize()
        .background(colors.chatCanvas),
      contentAlignment = Alignment.Center,
    ) {
      Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier.padding(24.dp),
      ) {
        Surface(
          shape = CircleShape,
          color = colors.accentTealSurface,
          border = BorderStroke(1.dp, colors.accentTeal.copy(alpha = 0.35f)),
          modifier = Modifier.size(72.dp),
        ) {
          Box(contentAlignment = Alignment.Center) {
            Icon(Icons.Rounded.Groups, contentDescription = null, tint = colors.accentTeal, modifier = Modifier.size(36.dp))
          }
        }
        Text(
          text = strings.emptyChatTitle,
          style = MaterialTheme.typography.titleMedium,
          color = colors.textPrimary,
          fontWeight = FontWeight.Bold,
          textAlign = TextAlign.Center,
        )
        Text(
          text = strings.emptyChatSubtitle,
          style = MaterialTheme.typography.bodySmall,
          color = colors.textSecondary,
          textAlign = TextAlign.Center,
        )
      }
    }
    return
  }

  val listState = rememberLazyListState()
  LaunchedEffect(messages.size, activeConversation.id) {
    if (messages.isNotEmpty()) {
      listState.animateScrollToItem(messages.lastIndex)
    }
  }

  Column(
    modifier = modifier
      .fillMaxSize()
      .background(colors.chatCanvas),
  ) {
    // Clean Chat Header Bar
    Surface(
      color = colors.surface,
      border = BorderStroke(1.dp, colors.divider),
      shadowElevation = if (colors.isDark) 0.dp else 2.dp,
    ) {
      Row(
        modifier = Modifier
          .fillMaxWidth()
          .padding(horizontal = 10.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        if (showBackButton) {
          IconButton(
            onClick = onBackToSidebar,
            modifier = Modifier.size(48.dp).testTag("chat_back_button"),
          ) {
            Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = strings.backToChatsDesc, tint = colors.textPrimary)
          }
        }

        PeerAvatar(
          title = activeConversation.title,
          seed = activeConversation.peerId.ifBlank { activeConversation.id },
          presence = if (activeConversation.type == ConversationType.SWARM_GROUP) null else activeConversation.presence,
          isGroup = activeConversation.type == ConversationType.SWARM_GROUP,
          size = 42.dp,
          showPresenceDot = activeConversation.type != ConversationType.SWARM_GROUP,
          borderColor = colors.surface,
        )

        Column(modifier = Modifier.weight(1f)) {
          Text(
            text = activeConversation.title,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = colors.textPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
          Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
          ) {
            if (activeConversation.type == ConversationType.SWARM_GROUP) {
              Text(
                text = strings.swarmGroupMeta(activeConversation.members.size, activeConversation.cellKey),
                style = MaterialTheme.typography.labelSmall,
                color = colors.accentLavender,
              )
            } else {
              PresenceDot(presence = activeConversation.presence, size = 8.dp, borderColor = colors.surface)
              Text(
                text = presenceLabel(activeConversation.presence, uiState.appLanguage),
                style = MaterialTheme.typography.labelSmall,
                color = if (activeConversation.presence == com.example.model.PresenceStatus.ONLINE) {
                  colors.statusConnected
                } else {
                  colors.textSecondary
                },
              )
            }
          }
        }

        IconButton(
          onClick = onStartAudioCall,
          modifier = Modifier.size(48.dp).testTag("header_audio_call_button"),
        ) {
          Icon(Icons.Rounded.Call, contentDescription = strings.audioCallDesc, tint = colors.accentTeal)
        }
        IconButton(
          onClick = onStartVideoCall,
          modifier = Modifier.size(48.dp).testTag("header_video_call_button"),
        ) {
          Icon(Icons.Rounded.Videocam, contentDescription = strings.videoCallDesc, tint = colors.accentSky)
        }
        IconButton(
          onClick = onToggleDetailsDrawer,
          modifier = Modifier.size(48.dp).testTag("header_details_button"),
        ) {
          Icon(
            imageVector = Icons.Rounded.Info,
            contentDescription = strings.detailsAndMembersDesc,
            tint = if (uiState.showDetailsDrawer) colors.accentTeal else colors.textSecondary,
          )
        }
      }
    }

    // Message Stream
    LazyColumn(
      state = listState,
      modifier = Modifier.weight(1f).fillMaxWidth(),
      contentPadding = PaddingValues(horizontal = 12.dp, vertical = 12.dp),
      verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      items(messages, key = { it.id }) { msg ->
        if (msg.isSystem) {
          Box(
            modifier = Modifier.fillMaxWidth(),
            contentAlignment = Alignment.Center,
          ) {
            Surface(
              shape = RoundedCornerShape(50),
              color = colors.card,
              border = BorderStroke(1.dp, colors.border),
              shadowElevation = if (colors.isDark) 0.dp else 1.dp,
            ) {
              Text(
                text = msg.text,
                style = MaterialTheme.typography.labelSmall,
                color = colors.textSecondary,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
              )
            }
          }
        } else {
          ChatMessageBubble(
            message = msg,
            language = uiState.appLanguage,
            isGroup = activeConversation.type == ConversationType.SWARM_GROUP,
            isPlayingAudio = uiState.playingAttachmentId == msg.attachment?.id,
            onReply = { onReplyToMessage(msg) },
            onToggleReaction = { emoji -> onToggleReaction(msg.id, emoji) },
            onTogglePlayAttachment = { msg.attachment?.let(onTogglePlayAttachment) },
            onDownloadAttachment = { msg.attachment?.let(onDownloadAttachment) },
          )
        }
      }
    }

    // Composer Bar
    Surface(
      color = colors.surface,
      border = BorderStroke(1.dp, colors.divider),
    ) {
      Column(
        modifier = Modifier
          .fillMaxWidth()
          .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        uiState.replyingToMessage?.let { reply ->
          Surface(
            shape = MaterialTheme.shapes.small,
            color = colors.cardElevated,
            border = BorderStroke(1.dp, colors.accentTeal.copy(alpha = 0.45f)),
            modifier = Modifier.fillMaxWidth(),
          ) {
            Row(
              modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.SpaceBetween,
            ) {
              Column(modifier = Modifier.weight(1f)) {
                Text(
                  text = strings.replyToSender(reply.senderName),
                  style = MaterialTheme.typography.labelSmall,
                  color = colors.accentTeal,
                  fontWeight = FontWeight.Bold,
                )
                Text(
                  text = reply.text,
                  style = MaterialTheme.typography.bodySmall,
                  color = colors.textSecondary,
                  maxLines = 1,
                  overflow = TextOverflow.Ellipsis,
                )
              }
              IconButton(onClick = onCancelReply, modifier = Modifier.size(32.dp)) {
                Icon(Icons.Rounded.Close, contentDescription = strings.cancelReplyDesc, tint = colors.textSecondary, modifier = Modifier.size(16.dp))
              }
            }
          }
        }

        if (uiState.voiceRecording.isRecording) {
          Surface(
            shape = MaterialTheme.shapes.medium,
            color = colors.statusErrorBg,
            border = BorderStroke(1.dp, colors.statusError.copy(alpha = 0.5f)),
            modifier = Modifier.fillMaxWidth(),
          ) {
            Row(
              modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
              Icon(Icons.Rounded.GraphicEq, contentDescription = null, tint = colors.statusError)
              Text(
                text = strings.recordingVoiceLabel(formatCallDuration(uiState.voiceRecording.elapsedSeconds)),
                fontFamily = JetBrainsMonoFamily,
                style = MaterialTheme.typography.labelLarge,
                color = colors.statusError,
                modifier = Modifier.weight(1f),
              )
              IconButton(
                onClick = onCancelVoiceRecording,
                modifier = Modifier.size(40.dp).testTag("cancel_voice_note_button"),
              ) {
                Icon(Icons.Rounded.DeleteOutline, contentDescription = strings.cancelRecordingDesc, tint = colors.statusError)
              }
              IconButton(
                onClick = onStopAndSendVoiceNote,
                colors = IconButtonDefaults.iconButtonColors(containerColor = colors.accentTeal, contentColor = colors.onAccent),
                modifier = Modifier.size(44.dp).testTag("send_voice_note_button"),
              ) {
                Icon(Icons.Rounded.Stop, contentDescription = strings.stopAndSendVoiceDesc)
              }
            }
          }
        } else {
          Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
          ) {
            IconButton(
              onClick = onAttachFileClick,
              modifier = Modifier.size(46.dp).testTag("attach_file_button"),
            ) {
              Icon(Icons.Rounded.AttachFile, contentDescription = strings.attachFileDesc, tint = colors.accentSky)
            }

            OutlinedTextField(
              value = uiState.draftMessage,
              onValueChange = onDraftChange,
              placeholder = { Text(strings.messagePlaceholder(activeConversation.title), maxLines = 1, overflow = TextOverflow.Ellipsis) },
              maxLines = 4,
              keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
              keyboardActions = KeyboardActions(onSend = { onSendMessage() }),
              colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = colors.accentTeal,
                unfocusedBorderColor = colors.border,
                focusedContainerColor = colors.cardElevated,
                unfocusedContainerColor = colors.cardElevated,
              ),
              shape = RoundedCornerShape(22.dp),
              modifier = Modifier
                .weight(1f)
                .testTag("chat_message_input"),
            )

            if (uiState.draftMessage.isBlank()) {
              IconButton(
                onClick = onStartVoiceRecording,
                colors = IconButtonDefaults.iconButtonColors(
                  containerColor = colors.cardElevated,
                  contentColor = colors.accentTeal,
                ),
                modifier = Modifier.size(48.dp).testTag("record_voice_note_button"),
              ) {
                Icon(Icons.Rounded.Mic, contentDescription = strings.recordVoiceDesc)
              }
            } else {
              IconButton(
                onClick = onSendMessage,
                colors = IconButtonDefaults.iconButtonColors(
                  containerColor = colors.accentTeal,
                  contentColor = colors.onAccent,
                ),
                modifier = Modifier.size(48.dp).testTag("send_chat_button"),
              ) {
                Icon(Icons.AutoMirrored.Rounded.Send, contentDescription = strings.sendDesc)
              }
            }
          }
        }
      }
    }
  }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ChatMessageBubble(
  message: ChatMessage,
  language: AppLanguage,
  isGroup: Boolean,
  isPlayingAudio: Boolean,
  onReply: () -> Unit,
  onToggleReaction: (String) -> Unit,
  onTogglePlayAttachment: () -> Unit,
  onDownloadAttachment: () -> Unit,
) {
  val colors = MirsalTheme.colors
  val strings = LocalStrings.current
  val bubbleBg = if (message.isLocal) colors.outgoingBubble else colors.incomingBubble
  val bubbleBorder = if (message.isLocal) colors.outgoingBubbleBorder else colors.incomingBubbleBorder

  Column(
    modifier = Modifier.fillMaxWidth(),
    horizontalAlignment = if (message.isLocal) Alignment.End else Alignment.Start,
  ) {
    Surface(
      shape = RoundedCornerShape(
        topStart = 16.dp,
        topEnd = 16.dp,
        bottomStart = if (message.isLocal) 16.dp else 4.dp,
        bottomEnd = if (message.isLocal) 4.dp else 16.dp,
      ),
      color = bubbleBg,
      border = BorderStroke(1.dp, bubbleBorder),
      shadowElevation = if (colors.isDark) 0.dp else 1.dp,
      modifier = Modifier.widthIn(max = 320.dp),
    ) {
      Column(
        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp),
      ) {
        if (!message.isLocal || isGroup) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Text(
              text = if (message.isLocal) strings.youLabel else message.senderName,
              style = MaterialTheme.typography.labelSmall,
              fontWeight = FontWeight.Bold,
              color = if (message.isLocal) colors.accentTeal else colors.accentSky,
            )
            Icon(
              imageVector = Icons.AutoMirrored.Rounded.Reply,
              contentDescription = strings.replyDesc,
              tint = colors.textSecondary,
              modifier = Modifier
                .size(16.dp)
                .clickable(onClick = onReply),
            )
          }
        }

        if (!message.replyToPreview.isNullOrBlank()) {
          Surface(
            shape = RoundedCornerShape(8.dp),
            color = colors.quoteSurface,
            border = BorderStroke(1.dp, colors.accentTeal.copy(alpha = 0.35f)),
            modifier = Modifier.fillMaxWidth(),
          ) {
            Column(modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp)) {
              Text(
                text = message.replyToSender ?: strings.replyFallback,
                style = MaterialTheme.typography.labelSmall,
                color = colors.accentTeal,
                fontWeight = FontWeight.Bold,
              )
              Text(
                text = message.replyToPreview,
                style = MaterialTheme.typography.labelSmall,
                color = colors.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
              )
            }
          }
        }

        message.attachment?.let { att ->
          AttachmentBubbleContent(
            attachment = att,
            isPlayingAudio = isPlayingAudio,
            onTogglePlay = onTogglePlayAttachment,
            onDownload = onDownloadAttachment,
          )
        }

        if (message.text.isNotBlank() && message.attachment?.fileName != message.text) {
          Text(
            text = message.text,
            style = MaterialTheme.typography.bodyMedium,
            color = colors.textPrimary,
          )
        }

        FlowRow(
          horizontalArrangement = Arrangement.spacedBy(4.dp),
          verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
          message.reactions.forEach { (emoji, users) ->
            Surface(
              shape = RoundedCornerShape(50),
              color = colors.accentLavenderSurface,
              border = BorderStroke(1.dp, colors.accentLavender.copy(alpha = 0.45f)),
              modifier = Modifier
                .clip(RoundedCornerShape(50))
                .clickable { onToggleReaction(emoji) },
            ) {
              Text(
                text = "$emoji ${users.size}",
                style = MaterialTheme.typography.labelSmall,
                color = colors.textPrimary,
                modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
              )
            }
          }
          QUICK_REACTIONS.take(3).forEach { emoji ->
            if (!message.reactions.containsKey(emoji)) {
              Text(
                text = emoji,
                style = MaterialTheme.typography.labelSmall,
                modifier = Modifier
                  .clip(CircleShape)
                  .clickable { onToggleReaction(emoji) }
                  .padding(horizontal = 3.dp, vertical = 1.dp),
              )
            }
          }
        }

        // Timestamp + 3-stage Delivery/Read Ticks (✓ Sent, ✓✓ Delivered, ✓✓✓ Read)
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Text(
            text = formatLocalizedTime(message.timestampMillis, language),
            style = MaterialTheme.typography.labelSmall,
            color = colors.textSecondary,
          )
          Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
          ) {
            if (message.isLocal) {
              Text(
                text = message.deliveryState.symbol,
                style = MaterialTheme.typography.labelSmall.copy(
                  letterSpacing = (-1).sp,
                  fontWeight = FontWeight.ExtraBold,
                ),
                color = when (message.deliveryState) {
                  MessageDeliveryState.READ -> colors.readTick
                  MessageDeliveryState.DELIVERED -> colors.sentTick
                  MessageDeliveryState.SENT -> colors.textSecondary
                  MessageDeliveryState.SENDING -> colors.textMuted
                },
                modifier = Modifier.testTag("msg_ticks_${message.id}"),
              )
            }
            if (message.isLocal && !isGroup) {
              Icon(
                imageVector = Icons.AutoMirrored.Rounded.Reply,
                contentDescription = strings.replyDesc,
                tint = colors.textSecondary,
                modifier = Modifier
                  .size(15.dp)
                  .clickable(onClick = onReply),
              )
            }
          }
        }
      }
    }
  }
}

@Composable
private fun AttachmentBubbleContent(
  attachment: AttachmentInfo,
  isPlayingAudio: Boolean,
  onTogglePlay: () -> Unit,
  onDownload: () -> Unit,
) {
  val colors = MirsalTheme.colors
  val strings = LocalStrings.current
  val localPath = attachment.localPathOrUri.trim()
  val hasLocalFile = localPath.isNotBlank() && (
    localPath.startsWith("content://") ||
      localPath.startsWith("file://") ||
      File(localPath).let { it.exists() && it.length() > 0L }
    )
  val needsManualDownload = !attachment.isVoiceNote && (!attachment.isDownloaded || !hasLocalFile)

  when {
    attachment.isVoiceNote -> {
      Surface(
        shape = RoundedCornerShape(12.dp),
        color = colors.quoteSurface,
        border = BorderStroke(1.dp, colors.accentTeal.copy(alpha = 0.35f)),
        modifier = Modifier
          .fillMaxWidth()
          .clip(RoundedCornerShape(12.dp))
          .clickable(enabled = hasLocalFile, onClick = onTogglePlay)
          .testTag("voice_note_bubble_${attachment.id}"),
      ) {
        Row(
          modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          Surface(
            shape = CircleShape,
            color = if (hasLocalFile) colors.accentTeal else colors.textMuted,
            modifier = Modifier
              .size(48.dp)
              .clip(CircleShape)
              .clickable(enabled = hasLocalFile, onClick = onTogglePlay)
              .testTag("voice_note_play_${attachment.id}"),
          ) {
            Box(contentAlignment = Alignment.Center) {
              Icon(
                imageVector = if (isPlayingAudio) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                contentDescription = if (isPlayingAudio) strings.pauseDesc else strings.playDesc,
                tint = colors.onAccent,
              )
            }
          }
          Column(modifier = Modifier.weight(1f)) {
            Text(strings.voiceNoteTitle, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, color = colors.textPrimary)
            Text(
              text = formatCallDuration(attachment.durationSeconds),
              fontFamily = JetBrainsMonoFamily,
              style = MaterialTheme.typography.labelSmall,
              color = if (hasLocalFile) colors.accentTeal else colors.textMuted,
            )
          }
          Icon(Icons.Rounded.GraphicEq, contentDescription = null, tint = colors.accentSky)
        }
      }
    }
    needsManualDownload -> {
      val mediaIcon = when {
        attachment.mimeType.startsWith("image/") -> Icons.Rounded.Image
        attachment.mimeType.startsWith("video/") -> Icons.Rounded.Videocam
        else -> Icons.Rounded.InsertDriveFile
      }
      Surface(
        shape = RoundedCornerShape(14.dp),
        color = colors.quoteSurface,
        border = BorderStroke(1.dp, colors.accentSky.copy(alpha = 0.45f)),
        modifier = Modifier.fillMaxWidth(),
      ) {
        Column(
          modifier = Modifier.padding(12.dp),
          verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
          ) {
            Surface(
              shape = CircleShape,
              color = colors.accentSkySurface,
              modifier = Modifier.size(40.dp),
            ) {
              Box(contentAlignment = Alignment.Center) {
                Icon(mediaIcon, contentDescription = null, tint = colors.accentSky, modifier = Modifier.size(20.dp))
              }
            }
            Column(modifier = Modifier.weight(1f)) {
              Text(
                text = attachment.fileName,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                color = colors.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
              )
              Text(
                text = "${strings.kbSize((attachment.sizeBytes / 1024L).coerceAtLeast(1L))} • ${strings.extra.tapToDownloadMedia}",
                style = MaterialTheme.typography.labelSmall,
                color = colors.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
              )
            }
          }
          Button(
            onClick = onDownload,
            enabled = !attachment.isDownloading,
            colors = ButtonDefaults.buttonColors(
              containerColor = colors.accentSky,
              contentColor = colors.onAccent,
            ),
            shape = RoundedCornerShape(12.dp),
            contentPadding = PaddingValues(horizontal = 12.dp),
            modifier = Modifier
              .fillMaxWidth()
              .height(48.dp)
              .testTag("download_attachment_${attachment.id}"),
          ) {
            if (attachment.isDownloading) {
              CircularProgressIndicator(
                modifier = Modifier.size(18.dp),
                strokeWidth = 2.dp,
                color = colors.onAccent,
              )
              Text(
                text = "  ${strings.extra.downloadingLabel}",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
              )
            } else {
              Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(18.dp))
              Text(
                text = "  ${strings.extra.downloadMediaBtn}",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
              )
            }
          }
        }
      }
    }
    attachment.mimeType.startsWith("image/") && hasLocalFile -> {
      Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        AsyncImage(
          model = File(attachment.localPathOrUri),
          contentDescription = attachment.fileName,
          contentScale = ContentScale.Crop,
          modifier = Modifier
            .fillMaxWidth()
            .height(160.dp)
            .clip(RoundedCornerShape(12.dp)),
        )
        Text(
          text = attachment.fileName,
          style = MaterialTheme.typography.labelSmall,
          color = colors.textSecondary,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
      }
    }
    else -> {
      Surface(
        shape = RoundedCornerShape(12.dp),
        color = colors.quoteSurface,
        border = BorderStroke(1.dp, colors.accentSky.copy(alpha = 0.35f)),
      ) {
        Row(
          modifier = Modifier.fillMaxWidth().padding(10.dp),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          Icon(
            imageVector = if (attachment.mimeType.startsWith("video/")) Icons.Rounded.Videocam else Icons.Rounded.InsertDriveFile,
            contentDescription = null,
            tint = colors.accentSky,
          )
          Column(modifier = Modifier.weight(1f)) {
            Text(
              text = attachment.fileName,
              style = MaterialTheme.typography.labelMedium,
              color = colors.textPrimary,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
            Text(
              text = strings.kbSize((attachment.sizeBytes / 1024L).coerceAtLeast(1L)),
              style = MaterialTheme.typography.labelSmall,
              color = colors.textSecondary,
            )
          }
        }
      }
    }
  }
}
