package com.example.ui.components

import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.CheckCircleOutline
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.InsertDriveFile
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import com.example.model.AppLanguage
import com.example.model.AttachmentInfo
import com.example.model.ChatMessage
import com.example.model.ConversationThread
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.LocalStrings
import com.example.ui.theme.MirsalTheme
import com.example.ui.theme.formatLocalizedTime
import com.example.ui.theme.presenceLabel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

private enum class ContactMediaFilter {
  ALL,
  IMAGES,
  FILES,
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ContactProfileModalSheet(
  conversation: ConversationThread,
  avatarBase64: String?,
  isBlocked: Boolean,
  messages: List<ChatMessage>,
  playingAttachmentId: String?,
  language: AppLanguage,
  onSendMessageClick: () -> Unit,
  onStartCallClick: () -> Unit,
  onBlockPeer: (String, String) -> Unit,
  onUnblockPeer: (String) -> Unit,
  onTogglePlayAttachment: (AttachmentInfo) -> Unit,
  onDownloadAttachment: (AttachmentInfo) -> Unit,
  onDismiss: () -> Unit,
) {
  val colors = MirsalTheme.colors
  val strings = LocalStrings.current
  val context = LocalContext.current
  val clipboard = LocalClipboardManager.current

  var showBlockConfirmDialog by remember { mutableStateOf(false) }
  var selectedFilter by remember { mutableStateOf(ContactMediaFilter.ALL) }
  var previewImagePath by remember { mutableStateOf<String?>(null) }

  val allSharedMedia = remember(messages) {
    messages
      .filter { it.attachment != null && !it.attachment.isViewOnce }
      .reversed()
  }

  val filteredMedia = remember(allSharedMedia, selectedFilter) {
    when (selectedFilter) {
      ContactMediaFilter.ALL -> allSharedMedia
      ContactMediaFilter.IMAGES -> allSharedMedia.filter {
        it.attachment?.mimeType?.startsWith("image/") == true
      }
      ContactMediaFilter.FILES -> allSharedMedia.filter {
        it.attachment?.mimeType?.startsWith("image/") != true
      }
    }
  }

  ModalBottomSheet(
    onDismissRequest = onDismiss,
    sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    containerColor = colors.surface,
    contentColor = colors.textPrimary,
  ) {
    LazyColumn(
      modifier = Modifier
        .fillMaxWidth()
        .heightIn(max = 680.dp)
        .navigationBarsPadding()
        .testTag("contact_profile_sheet"),
      contentPadding = PaddingValues(start = 18.dp, end = 18.dp, bottom = 28.dp),
      verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
      // Header bar with title and close button
      item {
        Row(
          modifier = Modifier.fillMaxWidth(),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.SpaceBetween,
        ) {
          Text(
            text = strings.extra.contactProfileTitle,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = colors.textPrimary,
          )
          IconButton(
            onClick = onDismiss,
            modifier = Modifier
              .size(48.dp)
              .testTag("contact_profile_close_button"),
          ) {
            Icon(
              imageVector = Icons.Rounded.Close,
              contentDescription = strings.closeBtn,
              tint = colors.textSecondary,
            )
          }
        }
      }

      // Avatar + Name + Alias + Presence
      item {
        Column(
          modifier = Modifier.fillMaxWidth(),
          horizontalAlignment = Alignment.CenterHorizontally,
          verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          PeerAvatar(
            title = conversation.title,
            seed = conversation.peerId.ifBlank { conversation.id },
            avatarBase64 = avatarBase64,
            presence = conversation.presence,
            isGroup = false,
            size = 88.dp,
            showPresenceDot = true,
            borderColor = colors.surface,
            modifier = Modifier.testTag("contact_profile_avatar"),
          )

          Text(
            text = conversation.title,
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
            color = colors.textPrimary,
            textAlign = TextAlign.Center,
            modifier = Modifier.testTag("contact_profile_name"),
          )

          if (conversation.alias.isNotBlank()) {
            Text(
              text = "@${conversation.alias}",
              style = MaterialTheme.typography.labelLarge,
              color = colors.accentLavender,
              fontWeight = FontWeight.Medium,
            )
          }

          Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            Surface(
              shape = RoundedCornerShape(50),
              color = colors.cardElevated,
              border = BorderStroke(1.dp, colors.border),
            ) {
              Row(
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
              ) {
                PresenceDot(presence = conversation.presence, size = 8.dp, borderColor = colors.cardElevated)
                Text(
                  text = presenceLabel(conversation.presence, language),
                  style = MaterialTheme.typography.labelSmall,
                  color = colors.textSecondary,
                  fontWeight = FontWeight.SemiBold,
                )
              }
            }
            if (isBlocked) {
              Surface(
                shape = RoundedCornerShape(50),
                color = colors.statusErrorBg,
                border = BorderStroke(1.dp, colors.statusError.copy(alpha = 0.45f)),
              ) {
                Text(
                  text = strings.extra.contactBlockedBadge,
                  style = MaterialTheme.typography.labelSmall,
                  color = colors.statusError,
                  fontWeight = FontWeight.Bold,
                  modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                )
              }
            }
          }
        }
      }

      // Peer ID card
      item {
        Surface(
          shape = MaterialTheme.shapes.medium,
          color = colors.card,
          border = BorderStroke(1.dp, colors.border),
          modifier = Modifier.fillMaxWidth(),
        ) {
          Row(
            modifier = Modifier
              .fillMaxWidth()
              .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
          ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
              Text(
                text = strings.cryptoPeerId40Label,
                style = MaterialTheme.typography.labelSmall,
                color = colors.textSecondary,
              )
              Text(
                text = conversation.peerId.ifBlank { strings.unregisteredPeerId },
                fontFamily = JetBrainsMonoFamily,
                style = MaterialTheme.typography.bodySmall,
                color = colors.accentTeal,
                modifier = Modifier.testTag("contact_profile_peer_id"),
              )
            }
            if (conversation.peerId.isNotBlank()) {
              IconButton(
                onClick = {
                  clipboard.setText(AnnotatedString(conversation.peerId))
                  Toast.makeText(context, strings.copiedShort, Toast.LENGTH_SHORT).show()
                },
                modifier = Modifier
                  .size(48.dp)
                  .testTag("contact_profile_copy_id"),
              ) {
                Icon(
                  imageVector = Icons.Rounded.ContentCopy,
                  contentDescription = strings.copyIdDesc,
                  tint = colors.accentTeal,
                )
              }
            }
          }
        }
      }

      // Action Buttons: Send Message, Make Call, Block
      item {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
          ProfileActionTile(
            icon = Icons.AutoMirrored.Rounded.Send,
            label = strings.extra.contactSendMessageBtn,
            accentColor = colors.accentTeal,
            containerColor = colors.accentTealSurface,
            onClick = onSendMessageClick,
            modifier = Modifier
              .weight(1f)
              .testTag("contact_profile_send_message"),
          )
          ProfileActionTile(
            icon = Icons.Rounded.Call,
            label = strings.extra.contactMakeCallBtn,
            accentColor = colors.accentSky,
            containerColor = colors.accentSkySurface,
            onClick = onStartCallClick,
            modifier = Modifier
              .weight(1f)
              .testTag("contact_profile_make_call"),
          )
          ProfileActionTile(
            icon = if (isBlocked) Icons.Rounded.CheckCircleOutline else Icons.Rounded.Block,
            label = if (isBlocked) strings.extra.contactUnblockBtn else strings.extra.contactBlockBtn,
            accentColor = if (isBlocked) colors.accentTeal else colors.statusError,
            containerColor = if (isBlocked) colors.accentTealSurface else colors.statusErrorBg.copy(alpha = 0.55f),
            enabled = conversation.peerId.isNotBlank(),
            onClick = {
              if (isBlocked) {
                onUnblockPeer(conversation.peerId)
              } else {
                showBlockConfirmDialog = true
              }
            },
            modifier = Modifier
              .weight(1f)
              .testTag("contact_profile_block_button"),
          )
        }
      }

      item { HorizontalDivider(color = colors.divider) }

      // Shared Media Header + Filter Chips
      item {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
          Text(
            text = strings.extra.contactSharedMediaCount(allSharedMedia.size),
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
            color = colors.textPrimary,
          )
          Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
          ) {
            listOf(
              ContactMediaFilter.ALL to strings.extra.contactMediaAllTab,
              ContactMediaFilter.IMAGES to strings.extra.contactMediaImagesTab,
              ContactMediaFilter.FILES to strings.extra.contactMediaFilesTab,
            ).forEach { (filter, label) ->
              val selected = selectedFilter == filter
              FilterChip(
                selected = selected,
                onClick = { selectedFilter = filter },
                label = {
                  Text(
                    text = label,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                  )
                },
                colors = FilterChipDefaults.filterChipColors(
                  selectedContainerColor = colors.accentTealSurface,
                  selectedLabelColor = colors.accentTeal,
                  containerColor = colors.card,
                  labelColor = colors.textSecondary,
                ),
              )
            }
          }
        }
      }

      // Shared Media & Files List
      if (filteredMedia.isEmpty()) {
        item {
          Surface(
            shape = MaterialTheme.shapes.medium,
            color = colors.card,
            border = BorderStroke(1.dp, colors.border),
            modifier = Modifier
              .fillMaxWidth()
              .testTag("contact_profile_no_media"),
          ) {
            Column(
              modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 24.dp, horizontal = 16.dp),
              horizontalAlignment = Alignment.CenterHorizontally,
              verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
              Icon(
                imageVector = Icons.Rounded.InsertDriveFile,
                contentDescription = null,
                tint = colors.textMuted,
                modifier = Modifier.size(32.dp),
              )
              Text(
                text = strings.extra.contactNoSharedMedia,
                style = MaterialTheme.typography.bodySmall,
                color = colors.textSecondary,
                textAlign = TextAlign.Center,
              )
            }
          }
        }
      } else {
        items(
          items = filteredMedia,
          key = { it.id },
          contentType = { "shared_media" },
        ) { msg ->
          val att = msg.attachment ?: return@items
          SharedMediaRowCard(
            message = msg,
            attachment = att,
            language = language,
            isPlayingAudio = playingAttachmentId == att.id,
            onPreviewImage = { localPath -> previewImagePath = localPath },
            onTogglePlay = { onTogglePlayAttachment(att) },
            onDownload = { onDownloadAttachment(att) },
          )
        }
      }
    }
  }

  if (showBlockConfirmDialog) {
    AlertDialog(
      onDismissRequest = { showBlockConfirmDialog = false },
      containerColor = colors.surface,
      titleContentColor = colors.textPrimary,
      textContentColor = colors.textSecondary,
      title = {
        Text(
          text = strings.extra.contactBlockConfirmTitle,
          fontWeight = FontWeight.Bold,
        )
      },
      text = {
        Text(strings.extra.contactBlockConfirmBody(conversation.title))
      },
      confirmButton = {
        Button(
          onClick = {
            onBlockPeer(conversation.peerId, conversation.title)
            showBlockConfirmDialog = false
          },
          colors = ButtonDefaults.buttonColors(
            containerColor = colors.statusError,
            contentColor = Color.White,
          ),
          modifier = Modifier.testTag("contact_profile_confirm_block"),
        ) {
          Text(strings.extra.contactBlockBtn)
        }
      },
      dismissButton = {
        TextButton(onClick = { showBlockConfirmDialog = false }) {
          Text(strings.cancelBtn, color = colors.textSecondary)
        }
      },
    )
  }

  val activePreviewPath = previewImagePath
  if (activePreviewPath != null) {
    Dialog(
      onDismissRequest = { previewImagePath = null },
      properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
      Box(
        modifier = Modifier
          .fillMaxSize()
          .background(Color.Black.copy(alpha = 0.94f))
          .clickable { previewImagePath = null },
      ) {
        AsyncImage(
          model = remember(activePreviewPath) { File(activePreviewPath) },
          contentDescription = null,
          contentScale = ContentScale.Fit,
          modifier = Modifier.fillMaxSize(),
        )
        IconButton(
          onClick = { previewImagePath = null },
          modifier = Modifier
            .align(Alignment.TopEnd)
            .padding(16.dp)
            .size(48.dp),
        ) {
          Icon(
            imageVector = Icons.Rounded.Close,
            contentDescription = strings.closeBtn,
            tint = Color.White,
          )
        }
      }
    }
  }
}

@Composable
private fun ProfileActionTile(
  icon: ImageVector,
  label: String,
  accentColor: Color,
  containerColor: Color,
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
  enabled: Boolean = true,
) {
  Surface(
    shape = RoundedCornerShape(14.dp),
    color = if (enabled) containerColor else containerColor.copy(alpha = 0.45f),
    border = BorderStroke(1.dp, accentColor.copy(alpha = if (enabled) 0.45f else 0.2f)),
    modifier = modifier
      .heightIn(min = 68.dp)
      .clip(RoundedCornerShape(14.dp))
      .clickable(enabled = enabled, onClick = onClick),
  ) {
    Column(
      modifier = Modifier
        .fillMaxWidth()
        .padding(horizontal = 8.dp, vertical = 12.dp),
      horizontalAlignment = Alignment.CenterHorizontally,
      verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
      Icon(
        imageVector = icon,
        contentDescription = label,
        tint = if (enabled) accentColor else accentColor.copy(alpha = 0.5f),
        modifier = Modifier.size(22.dp),
      )
      Text(
        text = label,
        style = MaterialTheme.typography.labelMedium,
        fontWeight = FontWeight.Bold,
        color = if (enabled) accentColor else accentColor.copy(alpha = 0.5f),
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        textAlign = TextAlign.Center,
      )
    }
  }
}

@Composable
private fun SharedMediaRowCard(
  message: ChatMessage,
  attachment: AttachmentInfo,
  language: AppLanguage,
  isPlayingAudio: Boolean,
  onPreviewImage: (String) -> Unit,
  onTogglePlay: () -> Unit,
  onDownload: () -> Unit,
) {
  val colors = MirsalTheme.colors
  val strings = LocalStrings.current
  val localPath = attachment.localPathOrUri.trim()
  val hasLocalFile by produceState(
    initialValue = localPath.startsWith("content://") || localPath.startsWith("file://"),
    key1 = localPath,
  ) {
    value = when {
      localPath.isBlank() -> false
      localPath.startsWith("content://") || localPath.startsWith("file://") -> true
      else -> withContext(Dispatchers.IO) {
        runCatching { File(localPath).let { it.exists() && it.length() > 0L } }.getOrDefault(false)
      }
    }
  }

  val isImage = attachment.mimeType.startsWith("image/")
  val isVideo = attachment.mimeType.startsWith("video/")
  val needsDownload = !attachment.isVoiceNote && (!attachment.isDownloaded || !hasLocalFile)
  val typeLabel = when {
    attachment.isVoiceNote -> strings.extra.contactVoiceNoteType
    isImage -> strings.extra.contactImageType
    isVideo -> strings.extra.contactVideoType
    else -> strings.extra.contactFileType
  }
  val sizeText = strings.kbSize((attachment.sizeBytes / 1024L).coerceAtLeast(1L))
  val timeText = remember(message.timestampMillis, language) {
    formatLocalizedTime(message.timestampMillis, language)
  }

  Surface(
    shape = MaterialTheme.shapes.medium,
    color = colors.card,
    border = BorderStroke(1.dp, colors.border),
    modifier = Modifier
      .fillMaxWidth()
      .clip(MaterialTheme.shapes.medium)
      .clickable(enabled = isImage && hasLocalFile && !needsDownload) {
        onPreviewImage(localPath)
      },
  ) {
    Row(
      modifier = Modifier
        .fillMaxWidth()
        .padding(10.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      if (isImage && hasLocalFile && !needsDownload) {
        AsyncImage(
          model = remember(localPath) { File(localPath) },
          contentDescription = attachment.fileName,
          contentScale = ContentScale.Crop,
          modifier = Modifier
            .size(52.dp)
            .clip(RoundedCornerShape(10.dp)),
        )
      } else {
        val icon = when {
          attachment.isVoiceNote -> Icons.Rounded.GraphicEq
          isImage -> Icons.Rounded.Image
          isVideo -> Icons.Rounded.Videocam
          else -> Icons.Rounded.InsertDriveFile
        }
        Surface(
          shape = RoundedCornerShape(10.dp),
          color = colors.accentSkySurface,
          modifier = Modifier.size(52.dp),
        ) {
          Box(contentAlignment = Alignment.Center) {
            Icon(
              imageVector = icon,
              contentDescription = typeLabel,
              tint = colors.accentSky,
              modifier = Modifier.size(24.dp),
            )
          }
        }
      }

      Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(
          text = if (attachment.isVoiceNote) strings.voiceNoteTitle else attachment.fileName,
          style = MaterialTheme.typography.labelLarge,
          fontWeight = FontWeight.SemiBold,
          color = colors.textPrimary,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
        Text(
          text = "$typeLabel • $sizeText • $timeText",
          style = MaterialTheme.typography.labelSmall,
          color = colors.textSecondary,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
      }

      if (attachment.isVoiceNote && hasLocalFile) {
        IconButton(
          onClick = onTogglePlay,
          modifier = Modifier.size(48.dp),
        ) {
          Icon(
            imageVector = if (isPlayingAudio) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
            contentDescription = if (isPlayingAudio) strings.pauseDesc else strings.playDesc,
            tint = colors.accentTeal,
          )
        }
      } else if (needsDownload) {
        IconButton(
          onClick = onDownload,
          enabled = !attachment.isDownloading,
          modifier = Modifier.size(48.dp),
        ) {
          if (attachment.isDownloading) {
            CircularProgressIndicator(
              modifier = Modifier.size(20.dp),
              strokeWidth = 2.dp,
              color = colors.accentSky,
            )
          } else {
            Icon(
              imageVector = Icons.Rounded.Download,
              contentDescription = strings.extra.downloadMediaBtn,
              tint = colors.accentSky,
            )
          }
        }
      }
    }
  }
}
