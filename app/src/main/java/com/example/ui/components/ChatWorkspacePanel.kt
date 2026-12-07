package com.example.ui.components

import android.app.Activity
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Reply
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.AttachFile
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.Hub
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.InsertDriveFile
import androidx.compose.material.icons.rounded.LooksOne
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PersonAdd
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.RadioButtonChecked
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.SoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.foundation.layout.statusBarsPadding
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
import com.example.model.PresenceStatus
import com.example.model.SwarmMember
import com.example.model.VoiceRecordingState
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.LocalStrings
import com.example.ui.theme.MirsalTheme
import com.example.ui.theme.formatLocalizedTime
import com.example.ui.theme.presenceLabel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

private val QUICK_REACTIONS = listOf("👍", "❤️", "😂", "🔥", "👏")
private val MENTION_TRIGGER_REGEX = Regex("(?:^|\\s)@([^\\s@]*)$")

@OptIn(ExperimentalMaterial3Api::class)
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
  onTogglePinMessage: (String) -> Unit = {},
  onEditMessage: (String, String) -> Unit = { _, _ -> },
  onDeleteMessage: (String) -> Unit = {},
  onSetDisappearingDuration: (Long) -> Unit = {},
  onSavePeerToContacts: () -> Unit = {},
  onBlockPeer: (String, String) -> Unit = { _, _ -> },
  onUnblockPeer: (String) -> Unit = {},
  onTogglePlayAttachment: (AttachmentInfo) -> Unit,
  onDownloadAttachment: (AttachmentInfo) -> Unit = {},
  onMarkViewOnceOpened: (String, String) -> Unit = { _, _ -> },
  onMentionMemberSelected: (peerId: String, displayName: String) -> Unit = { _, _ -> },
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
  val coroutineScope = rememberCoroutineScope()
  val context = LocalContext.current
  val clipboard = LocalClipboardManager.current
  val inputFocusRequester = remember { FocusRequester() }
  val keyboardController = LocalSoftwareKeyboardController.current
  val lastMessageId = messages.lastOrNull()?.id
  var hasScrolledOnOpen by remember(activeConversation.id) { mutableStateOf(false) }
  var prevMessageCount by remember(activeConversation.id) { mutableIntStateOf(0) }
  var actionTargetMessage by remember(activeConversation.id) { mutableStateOf<ChatMessage?>(null) }
  var editingTargetMessage by remember(activeConversation.id) { mutableStateOf<ChatMessage?>(null) }
  var editMessageDraft by remember(activeConversation.id) { mutableStateOf("") }
  var showDisappearingSheet by remember(activeConversation.id) { mutableStateOf(false) }
  var showContactProfileSheet by remember(activeConversation.id) { mutableStateOf(false) }
  var viewingViewOnceTarget by remember(activeConversation.id) { mutableStateOf<Pair<ChatMessage, AttachmentInfo>?>(null) }

  LaunchedEffect(uiState.replyingToMessage?.id) {
    if (uiState.replyingToMessage != null) {
      runCatching {
        inputFocusRequester.requestFocus()
        keyboardController?.show()
      }
    }
  }

  LaunchedEffect(activeConversation.id, messages.size, lastMessageId) {
    if (messages.isNotEmpty()) {
      if (!hasScrolledOnOpen) {
        val unreadIdx = uiState.unreadAnchorMessageId?.let { anchor ->
          messages.indexOfFirst { it.id == anchor }
        } ?: -1
        val scrollTarget = if (unreadIdx >= 0) unreadIdx else (messages.size - 1)
        listState.scrollToItem(scrollTarget)
        hasScrolledOnOpen = true
      } else if (messages.size > prevMessageCount) {
        listState.scrollToItem(messages.size - 1)
      }
    }
    prevMessageCount = messages.size
  }

  val typingPeers = uiState.typingPeersByConversation[activeConversation.id].orEmpty()
  val typingBannerText = remember(typingPeers, activeConversation.type, strings) {
    if (typingPeers.isEmpty()) null
    else if (activeConversation.type == ConversationType.SWARM_GROUP) {
      val firstTyper = typingPeers.values.firstOrNull { it.isNotBlank() }
      if (firstTyper != null) strings.extra.peerTypingNowLabel(firstTyper) else strings.extra.typingNowLabel
    } else {
      strings.extra.typingNowLabel
    }
  }
  val isDirectPeerUnsaved = remember(activeConversation.type, activeConversation.peerId, uiState.contacts) {
    activeConversation.type == ConversationType.DIRECT &&
      activeConversation.peerId.isNotBlank() &&
      uiState.contacts.none { it.peerId.equals(activeConversation.peerId, ignoreCase = true) }
  }
  val pinnedMessage = remember(activeConversation.pinnedMessageId, messages) {
    activeConversation.pinnedMessageId?.let { pinId ->
      messages.firstOrNull { it.id == pinId }
    }
  }

  val onOpenMessageActions = remember<(ChatMessage) -> Unit> {
    { msg -> actionTargetMessage = msg }
  }
  val onOpenViewOnceViewer = remember<(ChatMessage, AttachmentInfo) -> Unit> {
    { msg, att ->
      if (!msg.isLocal && att.isViewOnce && !att.isOpened && att.localPathOrUri.isNotBlank()) {
        viewingViewOnceTarget = msg to att
      }
    }
  }
  val onOpenHeaderProfileOrDetails = remember(activeConversation.type, onToggleDetailsDrawer) {
    {
      if (activeConversation.type == ConversationType.DIRECT) {
        showContactProfileSheet = true
      } else {
        onToggleDetailsDrawer()
      }
    }
  }
  val onOpenDisappearingSheet = remember { { showDisappearingSheet = true } }
  val activePeerAvatarBase64 = remember(activeConversation.peerId, activeConversation.type, uiState.contacts) {
    if (activeConversation.type == ConversationType.SWARM_GROUP || activeConversation.peerId.isBlank()) {
      null
    } else {
      uiState.contacts.firstOrNull {
        it.peerId.equals(activeConversation.peerId, ignoreCase = true)
      }?.avatarBase64
    }
  }
  val onScrollToPinned = remember(pinnedMessage?.id, messages) {
    {
      pinnedMessage?.let { pinned ->
        val idx = messages.indexOfFirst { it.id == pinned.id }
        if (idx >= 0) {
          coroutineScope.launch { listState.animateScrollToItem(idx) }
        }
      }
      Unit
    }
  }

  Column(
    modifier = modifier
      .fillMaxSize()
      .background(colors.chatCanvas),
  ) {
    ChatHeaderBar(
      title = activeConversation.title,
      seed = activeConversation.peerId.ifBlank { activeConversation.id },
      groupAvatarUri = if (activeConversation.type == ConversationType.SWARM_GROUP) activeConversation.avatarUri.ifBlank { null } else null,
      peerAvatarBase64 = activePeerAvatarBase64,
      presence = activeConversation.presence,
      isGroup = activeConversation.type == ConversationType.SWARM_GROUP,
      memberCount = activeConversation.members.size,
      cellKey = activeConversation.cellKey,
      disappearingDurationMillis = activeConversation.disappearingDurationMillis,
      showBackButton = showBackButton,
      showDetailsDrawer = uiState.showDetailsDrawer,
      typingBannerText = typingBannerText,
      appLanguage = uiState.appLanguage,
      onBackToSidebar = onBackToSidebar,
      onOpenProfileOrDetails = onOpenHeaderProfileOrDetails,
      onStartAudioCall = onStartAudioCall,
      onStartVideoCall = onStartVideoCall,
      onOpenDisappearingSheet = onOpenDisappearingSheet,
      onToggleDetailsDrawer = onToggleDetailsDrawer,
    )

    UnsavedPeerPromptBar(
      visible = isDirectPeerUnsaved,
      onSavePeerToContacts = onSavePeerToContacts,
    )

    PinnedMessageBanner(
      pinnedMessage = pinnedMessage,
      onScrollToPinned = onScrollToPinned,
      onUnpinMessage = onTogglePinMessage,
    )

    ChatMessagesStream(
      listState = listState,
      messages = messages,
      unreadAnchorMessageId = uiState.unreadAnchorMessageId,
      pinnedMessageId = activeConversation.pinnedMessageId,
      playingAttachmentId = uiState.playingAttachmentId,
      appLanguage = uiState.appLanguage,
      isGroup = activeConversation.type == ConversationType.SWARM_GROUP,
      myPeerId = uiState.myPeerId,
      myDisplayName = uiState.displayName,
      myAlias = uiState.alias,
      groupMembers = if (activeConversation.type == ConversationType.SWARM_GROUP) activeConversation.members else emptyList(),
      onReplyToMessage = onReplyToMessage,
      onOpenMessageActions = onOpenMessageActions,
      onToggleReaction = onToggleReaction,
      onTogglePlayAttachment = onTogglePlayAttachment,
      onDownloadAttachment = onDownloadAttachment,
      onOpenViewOnce = onOpenViewOnceViewer,
      modifier = Modifier
        .weight(1f)
        .fillMaxWidth(),
    )

    ChatComposerBar(
      conversationTitle = activeConversation.title,
      isGroup = activeConversation.type == ConversationType.SWARM_GROUP,
      members = activeConversation.members,
      myPeerId = uiState.myPeerId,
      draftMessage = uiState.draftMessage,
      replyingToMessage = uiState.replyingToMessage,
      voiceRecording = uiState.voiceRecording,
      inputFocusRequester = inputFocusRequester,
      keyboardController = keyboardController,
      onDraftChange = onDraftChange,
      onSendMessage = onSendMessage,
      onAttachFileClick = onAttachFileClick,
      onStartVoiceRecording = onStartVoiceRecording,
      onStopAndSendVoiceNote = onStopAndSendVoiceNote,
      onCancelVoiceRecording = onCancelVoiceRecording,
      onCancelReply = onCancelReply,
      onMentionMemberSelected = onMentionMemberSelected,
    )
  }

  val sheetTarget = actionTargetMessage
  if (sheetTarget != null) {
    val isCurrentlyPinned = activeConversation.pinnedMessageId == sheetTarget.id
    ModalBottomSheet(
      onDismissRequest = { actionTargetMessage = null },
      sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
      containerColor = colors.surface,
      contentColor = colors.textPrimary,
    ) {
      Column(
        modifier = Modifier
          .fillMaxWidth()
          .navigationBarsPadding()
          .padding(horizontal = 18.dp)
          .padding(bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        // Quick reactions row
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceEvenly,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          QUICK_REACTIONS.forEach { emoji ->
            Surface(
              shape = CircleShape,
              color = colors.cardElevated,
              border = BorderStroke(1.dp, colors.border),
              modifier = Modifier
                .size(48.dp)
                .clip(CircleShape)
                .clickable {
                  onToggleReaction(sheetTarget.id, emoji)
                  actionTargetMessage = null
                },
            ) {
              Box(contentAlignment = Alignment.Center) {
                Text(text = emoji, fontSize = 20.sp)
              }
            }
          }
        }

        HorizontalDivider(color = colors.divider)

        // Pin / Unpin Action
        Surface(
          shape = MaterialTheme.shapes.medium,
          color = colors.card,
          border = BorderStroke(1.dp, colors.border),
          modifier = Modifier
            .fillMaxWidth()
            .height(52.dp)
            .clip(MaterialTheme.shapes.medium)
            .clickable {
              onTogglePinMessage(sheetTarget.id)
              actionTargetMessage = null
            }
            .testTag("message_pin_action"),
        ) {
          Row(
            modifier = Modifier.padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
          ) {
            Icon(
              imageVector = Icons.Rounded.PushPin,
              contentDescription = null,
              tint = colors.accentLavender,
            )
            Text(
              text = if (isCurrentlyPinned) strings.extra.unpinMessageAction else strings.extra.pinMessageAction,
              style = MaterialTheme.typography.titleSmall,
              fontWeight = FontWeight.Bold,
              color = colors.textPrimary,
            )
          }
        }

        // Reply Action
        Surface(
          shape = MaterialTheme.shapes.medium,
          color = colors.card,
          border = BorderStroke(1.dp, colors.border),
          modifier = Modifier
            .fillMaxWidth()
            .height(52.dp)
            .clip(MaterialTheme.shapes.medium)
            .clickable {
              onReplyToMessage(sheetTarget)
              actionTargetMessage = null
            }
            .testTag("message_reply_action"),
        ) {
          Row(
            modifier = Modifier.padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
          ) {
            Icon(
              imageVector = Icons.AutoMirrored.Rounded.Reply,
              contentDescription = null,
              tint = colors.accentTeal,
            )
            Text(
              text = strings.replyDesc,
              style = MaterialTheme.typography.titleSmall,
              fontWeight = FontWeight.Bold,
              color = colors.textPrimary,
            )
          }
        }

        // Copy Text Action
        if (sheetTarget.text.isNotBlank()) {
          Surface(
            shape = MaterialTheme.shapes.medium,
            color = colors.card,
            border = BorderStroke(1.dp, colors.border),
            modifier = Modifier
              .fillMaxWidth()
              .height(52.dp)
              .clip(MaterialTheme.shapes.medium)
              .clickable {
                clipboard.setText(AnnotatedString(sheetTarget.text))
                Toast.makeText(context, strings.extra.messageCopiedToast, Toast.LENGTH_SHORT).show()
                actionTargetMessage = null
              }
              .testTag("message_copy_action"),
          ) {
            Row(
              modifier = Modifier.padding(horizontal = 16.dp),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
              Icon(
                imageVector = Icons.Rounded.ContentCopy,
                contentDescription = null,
                tint = colors.accentSky,
              )
              Text(
                text = strings.extra.copyTextAction,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = colors.textPrimary,
              )
            }
          }
        }

        // Edit Message Action (local text messages only)
        if (sheetTarget.isLocal && !sheetTarget.isSystem && sheetTarget.attachment == null) {
          Surface(
            shape = MaterialTheme.shapes.medium,
            color = colors.card,
            border = BorderStroke(1.dp, colors.border),
            modifier = Modifier
              .fillMaxWidth()
              .height(52.dp)
              .clip(MaterialTheme.shapes.medium)
              .clickable {
                editingTargetMessage = sheetTarget
                editMessageDraft = sheetTarget.text
                actionTargetMessage = null
              }
              .testTag("message_edit_action"),
          ) {
            Row(
              modifier = Modifier.padding(horizontal = 16.dp),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
              Icon(
                imageVector = Icons.Rounded.Edit,
                contentDescription = null,
                tint = colors.accentTeal,
              )
              Text(
                text = strings.extra.editMessageAction,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = colors.textPrimary,
              )
            }
          }
        }

        // Delete Message Action
        if (!sheetTarget.isSystem) {
          Surface(
            shape = MaterialTheme.shapes.medium,
            color = colors.statusErrorBg.copy(alpha = 0.45f),
            border = BorderStroke(1.dp, colors.statusError.copy(alpha = 0.45f)),
            modifier = Modifier
              .fillMaxWidth()
              .height(52.dp)
              .clip(MaterialTheme.shapes.medium)
              .clickable {
                onDeleteMessage(sheetTarget.id)
                actionTargetMessage = null
              }
              .testTag("message_delete_action"),
          ) {
            Row(
              modifier = Modifier.padding(horizontal = 16.dp),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
              Icon(
                imageVector = Icons.Rounded.DeleteOutline,
                contentDescription = null,
                tint = colors.statusError,
              )
              Text(
                text = strings.extra.deleteMessageAction,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = colors.statusError,
              )
            }
          }
        }
      }
    }
  }

  // Edit Message Dialog
  val editTarget = editingTargetMessage
  if (editTarget != null) {
    AlertDialog(
      onDismissRequest = { editingTargetMessage = null },
      containerColor = colors.surface,
      titleContentColor = colors.textPrimary,
      textContentColor = colors.textPrimary,
      title = {
        Text(
          text = strings.extra.editMessageDialogTitle,
          fontWeight = FontWeight.Bold,
        )
      },
      text = {
        OutlinedTextField(
          value = editMessageDraft,
          onValueChange = { editMessageDraft = it },
          label = { Text(strings.extra.editMessageInputLabel) },
          maxLines = 5,
          colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = colors.accentTeal,
            unfocusedBorderColor = colors.border,
          ),
          modifier = Modifier
            .fillMaxWidth()
            .testTag("edit_message_input"),
        )
      },
      confirmButton = {
        Button(
          onClick = {
            val cleaned = editMessageDraft.trim()
            if (cleaned.isNotEmpty()) {
              onEditMessage(editTarget.id, cleaned)
            }
            editingTargetMessage = null
          },
          enabled = editMessageDraft.trim().isNotEmpty(),
          colors = ButtonDefaults.buttonColors(
            containerColor = colors.accentTeal,
            contentColor = colors.onAccent,
          ),
          modifier = Modifier.testTag("edit_message_confirm"),
        ) {
          Text(strings.extra.saveEditBtn)
        }
      },
      dismissButton = {
        TextButton(onClick = { editingTargetMessage = null }) {
          Text(strings.cancelBtn, color = colors.textSecondary)
        }
      },
    )
  }

  // Disappearing Messages Timer Sheet
  if (showDisappearingSheet) {
    val options = remember(strings) {
      listOf(
        0L to strings.extra.disappearingOffLabel,
        60_000L to strings.extra.disappearing1MinLabel,
        3_600_000L to strings.extra.disappearing1HourLabel,
        86_400_000L to strings.extra.disappearing24HoursLabel,
        7L * 86_400_000L to strings.extra.disappearing7DaysLabel,
      )
    }
    ModalBottomSheet(
      onDismissRequest = { showDisappearingSheet = false },
      sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
      containerColor = colors.surface,
      contentColor = colors.textPrimary,
    ) {
      Column(
        modifier = Modifier
          .fillMaxWidth()
          .navigationBarsPadding()
          .padding(horizontal = 18.dp)
          .padding(bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
          Icon(
            imageVector = Icons.Rounded.Timer,
            contentDescription = null,
            tint = colors.accentTeal,
          )
          Text(
            text = strings.extra.disappearingSheetTitle,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = colors.textPrimary,
          )
        }
        Text(
          text = strings.extra.disappearingSheetSubtitle,
          style = MaterialTheme.typography.bodySmall,
          color = colors.textSecondary,
        )
        HorizontalDivider(color = colors.divider)
        options.forEach { (durationMs, label) ->
          val isSelected = activeConversation.disappearingDurationMillis == durationMs
          Surface(
            shape = MaterialTheme.shapes.medium,
            color = if (isSelected) colors.accentTealSurface else colors.card,
            border = BorderStroke(1.dp, if (isSelected) colors.accentTeal else colors.border),
            modifier = Modifier
              .fillMaxWidth()
              .height(52.dp)
              .clip(MaterialTheme.shapes.medium)
              .clickable {
                onSetDisappearingDuration(durationMs)
                showDisappearingSheet = false
              }
              .testTag("disappearing_option_$durationMs"),
          ) {
            Row(
              modifier = Modifier.padding(horizontal = 16.dp),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.SpaceBetween,
            ) {
              Text(
                text = label,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                color = if (isSelected) colors.accentTeal else colors.textPrimary,
              )
              Icon(
                imageVector = if (isSelected) Icons.Rounded.RadioButtonChecked else Icons.Rounded.RadioButtonUnchecked,
                contentDescription = null,
                tint = if (isSelected) colors.accentTeal else colors.textSecondary,
              )
            }
          }
        }
      }
    }
  }

  // Full-Screen View Once Photo Viewer (deletes local file & notifies sender on close)
  val viewOncePair = viewingViewOnceTarget
  if (viewOncePair != null) {
    val (voMsg, voAtt) = viewOncePair
    val closeAndConsumeViewOnce = {
      viewingViewOnceTarget = null
      onMarkViewOnceOpened(voMsg.id, voAtt.id)
    }
    Dialog(
      onDismissRequest = closeAndConsumeViewOnce,
      properties = DialogProperties(
        usePlatformDefaultWidth = false,
        decorFitsSystemWindows = false,
      ),
    ) {
      BackHandler { closeAndConsumeViewOnce() }
      DisposableEffect(voAtt.id) {
        val window = (context as? Activity)?.window
        val hadSecureFlag = ((window?.attributes?.flags ?: 0) and WindowManager.LayoutParams.FLAG_SECURE) != 0
        if (!hadSecureFlag) {
          window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
        onDispose {
          if (!hadSecureFlag) {
            window?.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
          }
        }
      }
      Box(
        modifier = Modifier
          .fillMaxSize()
          .background(Color.Black),
      ) {
        AsyncImage(
          model = remember(voAtt.localPathOrUri) { File(voAtt.localPathOrUri) },
          contentDescription = strings.extra.viewOnceViewerTitle,
          contentScale = ContentScale.Fit,
          modifier = Modifier.fillMaxSize(),
        )
        Row(
          modifier = Modifier
            .fillMaxWidth()
            .align(Alignment.TopCenter)
            .background(Color.Black.copy(alpha = 0.55f))
            .statusBarsPadding()
            .padding(horizontal = 12.dp, vertical = 10.dp),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.SpaceBetween,
        ) {
          Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            Surface(
              shape = CircleShape,
              color = colors.accentTeal,
              modifier = Modifier.size(30.dp),
            ) {
              Box(contentAlignment = Alignment.Center) {
                Text(
                  text = "1",
                  style = MaterialTheme.typography.labelMedium,
                  fontWeight = FontWeight.ExtraBold,
                  color = Color.White,
                )
              }
            }
            Text(
              text = strings.extra.viewOnceViewerTitle,
              style = MaterialTheme.typography.titleSmall,
              fontWeight = FontWeight.Bold,
              color = Color.White,
            )
          }
          IconButton(
            onClick = closeAndConsumeViewOnce,
            modifier = Modifier
              .size(48.dp)
              .testTag("view_once_close_button"),
          ) {
            Icon(
              imageVector = Icons.Rounded.Close,
              contentDescription = strings.closeBtn,
              tint = Color.White,
            )
          }
        }
        Surface(
          color = Color.Black.copy(alpha = 0.65f),
          shape = RoundedCornerShape(50),
          modifier = Modifier
            .align(Alignment.BottomCenter)
            .navigationBarsPadding()
            .padding(horizontal = 20.dp, vertical = 20.dp),
        ) {
          Text(
            text = strings.extra.viewOnceViewerHint,
            style = MaterialTheme.typography.labelMedium,
            color = Color.White.copy(alpha = 0.9f),
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
          )
        }
      }
    }
  }

  // Contact Profile ModalBottomSheet (Direct chats)
  if (showContactProfileSheet && activeConversation.type == ConversationType.DIRECT) {
    val contactAvatarBase64 = remember(activeConversation.peerId, uiState.contacts) {
      uiState.contacts.firstOrNull {
        it.peerId.equals(activeConversation.peerId, ignoreCase = true)
      }?.avatarBase64
    }
    val isPeerBlocked = remember(activeConversation.peerId, uiState.blockedPeers) {
      activeConversation.peerId.isNotBlank() &&
        uiState.blockedPeers.any { it.peerId.equals(activeConversation.peerId, ignoreCase = true) }
    }
    ContactProfileModalSheet(
      conversation = activeConversation,
      avatarBase64 = contactAvatarBase64,
      isBlocked = isPeerBlocked,
      messages = messages,
      playingAttachmentId = uiState.playingAttachmentId,
      language = uiState.appLanguage,
      onSendMessageClick = {
        showContactProfileSheet = false
        runCatching {
          inputFocusRequester.requestFocus()
          keyboardController?.show()
        }
      },
      onStartCallClick = {
        showContactProfileSheet = false
        onStartAudioCall()
      },
      onBlockPeer = onBlockPeer,
      onUnblockPeer = onUnblockPeer,
      onTogglePlayAttachment = onTogglePlayAttachment,
      onDownloadAttachment = onDownloadAttachment,
      onDismiss = { showContactProfileSheet = false },
    )
  }
}

@Composable
private fun ChatHeaderBar(
  title: String,
  seed: String,
  groupAvatarUri: String?,
  peerAvatarBase64: String?,
  presence: PresenceStatus,
  isGroup: Boolean,
  memberCount: Int,
  cellKey: String,
  disappearingDurationMillis: Long,
  showBackButton: Boolean,
  showDetailsDrawer: Boolean,
  typingBannerText: String?,
  appLanguage: AppLanguage,
  onBackToSidebar: () -> Unit,
  onOpenProfileOrDetails: () -> Unit,
  onStartAudioCall: () -> Unit,
  onStartVideoCall: () -> Unit,
  onOpenDisappearingSheet: () -> Unit,
  onToggleDetailsDrawer: () -> Unit,
) {
  val colors = MirsalTheme.colors
  val strings = LocalStrings.current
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

      Row(
        modifier = Modifier
          .weight(1f)
          .heightIn(min = 48.dp)
          .clip(RoundedCornerShape(12.dp))
          .clickable(onClick = onOpenProfileOrDetails)
          .padding(horizontal = 4.dp, vertical = 2.dp)
          .testTag("chat_header_profile_button"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        PeerAvatar(
          title = title,
          seed = seed,
          imageUri = groupAvatarUri,
          avatarBase64 = peerAvatarBase64,
          presence = if (isGroup) null else presence,
          isGroup = isGroup,
          size = 42.dp,
          showPresenceDot = !isGroup,
          borderColor = colors.surface,
        )

        Column(modifier = Modifier.weight(1f)) {
          Text(
            text = title,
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
            if (typingBannerText != null) {
              Text(
                text = typingBannerText,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                color = colors.accentTeal,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.testTag("chat_typing_indicator"),
              )
            } else if (isGroup) {
              Text(
                text = strings.swarmGroupMeta(memberCount, cellKey),
                style = MaterialTheme.typography.labelSmall,
                color = colors.accentLavender,
              )
            } else {
              PresenceDot(presence = presence, size = 8.dp, borderColor = colors.surface)
              Text(
                text = presenceLabel(presence, appLanguage),
                style = MaterialTheme.typography.labelSmall,
                color = if (presence == PresenceStatus.ONLINE) {
                  colors.statusConnected
                } else {
                  colors.textSecondary
                },
              )
            }
          }
        }
      }

      IconButton(
        onClick = onStartAudioCall,
        modifier = Modifier.size(48.dp).testTag("header_audio_call_button"),
      ) {
        androidx.compose.runtime.CompositionLocalProvider(
          androidx.compose.ui.platform.LocalLayoutDirection provides androidx.compose.ui.unit.LayoutDirection.Ltr
        ) {
          Icon(Icons.Rounded.Call, contentDescription = strings.audioCallDesc, tint = colors.accentTeal)
        }
      }
      IconButton(
        onClick = onStartVideoCall,
        modifier = Modifier.size(48.dp).testTag("header_video_call_button"),
      ) {
        androidx.compose.runtime.CompositionLocalProvider(
          androidx.compose.ui.platform.LocalLayoutDirection provides androidx.compose.ui.unit.LayoutDirection.Ltr
        ) {
          Icon(Icons.Rounded.Videocam, contentDescription = strings.videoCallDesc, tint = colors.accentSky)
        }
      }
      IconButton(
        onClick = onOpenDisappearingSheet,
        modifier = Modifier.size(48.dp).testTag("header_disappearing_timer_button"),
      ) {
        Icon(
          imageVector = Icons.Rounded.Timer,
          contentDescription = strings.extra.disappearingTimerDesc,
          tint = if (disappearingDurationMillis > 0L) colors.accentTeal else colors.textSecondary,
        )
      }
      IconButton(
        onClick = onToggleDetailsDrawer,
        modifier = Modifier.size(48.dp).testTag("header_details_button"),
      ) {
        Icon(
          imageVector = Icons.Rounded.Info,
          contentDescription = strings.detailsAndMembersDesc,
          tint = if (showDetailsDrawer) colors.accentTeal else colors.textSecondary,
        )
      }
    }
  }
}

@Composable
private fun UnsavedPeerPromptBar(
  visible: Boolean,
  onSavePeerToContacts: () -> Unit,
) {
  val colors = MirsalTheme.colors
  val strings = LocalStrings.current
  AnimatedVisibility(visible = visible) {
    Surface(
      color = colors.cardElevated,
      border = BorderStroke(1.dp, colors.accentTeal.copy(alpha = 0.35f)),
      modifier = Modifier.fillMaxWidth(),
    ) {
      Row(
        modifier = Modifier
          .fillMaxWidth()
          .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        Text(
          text = strings.extra.unsavedPeerHint,
          style = MaterialTheme.typography.bodySmall,
          color = colors.textSecondary,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
          modifier = Modifier.weight(1f),
        )
        Button(
          onClick = onSavePeerToContacts,
          colors = ButtonDefaults.buttonColors(
            containerColor = colors.accentTeal,
            contentColor = colors.onAccent,
          ),
          shape = RoundedCornerShape(12.dp),
          contentPadding = PaddingValues(horizontal = 12.dp),
          modifier = Modifier
            .height(48.dp)
            .testTag("chat_add_to_contacts_button"),
        ) {
          Icon(Icons.Rounded.PersonAdd, contentDescription = null, modifier = Modifier.size(18.dp))
          Spacer(modifier = Modifier.width(6.dp))
          Text(
            text = strings.extra.addToContactsBtn,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Bold,
          )
        }
      }
    }
  }
}

@Composable
private fun PinnedMessageBanner(
  pinnedMessage: ChatMessage?,
  onScrollToPinned: () -> Unit,
  onUnpinMessage: (String) -> Unit,
) {
  val colors = MirsalTheme.colors
  val strings = LocalStrings.current
  AnimatedVisibility(visible = pinnedMessage != null) {
    pinnedMessage?.let { pinned ->
      Surface(
        color = colors.cardElevated,
        border = BorderStroke(1.dp, colors.accentLavender.copy(alpha = 0.45f)),
        modifier = Modifier
          .fillMaxWidth()
          .clickable(onClick = onScrollToPinned)
          .testTag("pinned_message_banner"),
      ) {
        Row(
          modifier = Modifier
            .fillMaxWidth()
            .padding(start = 12.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
          Icon(
            imageVector = Icons.Rounded.PushPin,
            contentDescription = null,
            tint = colors.accentLavender,
            modifier = Modifier.size(18.dp),
          )
          Column(modifier = Modifier.weight(1f)) {
            Text(
              text = strings.extra.pinnedMessageBannerTitle,
              style = MaterialTheme.typography.labelSmall,
              color = colors.accentLavender,
              fontWeight = FontWeight.Bold,
            )
            Text(
              text = pinned.text.ifBlank { pinned.attachment?.fileName.orEmpty() },
              style = MaterialTheme.typography.bodySmall,
              color = colors.textPrimary,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
          }
          IconButton(
            onClick = { onUnpinMessage(pinned.id) },
            modifier = Modifier.size(48.dp).testTag("unpin_banner_button"),
          ) {
            Icon(
              imageVector = Icons.Rounded.Close,
              contentDescription = strings.extra.unpinMessageDesc,
              tint = colors.textSecondary,
              modifier = Modifier.size(18.dp),
            )
          }
        }
      }
    }
  }
}

@Composable
private fun ChatMessagesStream(
  listState: LazyListState,
  messages: List<ChatMessage>,
  unreadAnchorMessageId: String?,
  pinnedMessageId: String?,
  playingAttachmentId: String?,
  appLanguage: AppLanguage,
  isGroup: Boolean,
  myPeerId: String,
  myDisplayName: String,
  myAlias: String,
  groupMembers: List<SwarmMember>,
  onReplyToMessage: (ChatMessage) -> Unit,
  onOpenMessageActions: (ChatMessage) -> Unit,
  onToggleReaction: (String, String) -> Unit,
  onTogglePlayAttachment: (AttachmentInfo) -> Unit,
  onDownloadAttachment: (AttachmentInfo) -> Unit,
  onOpenViewOnce: (ChatMessage, AttachmentInfo) -> Unit,
  modifier: Modifier = Modifier,
) {
  val colors = MirsalTheme.colors
  val strings = LocalStrings.current
  val mentionRegex = remember(isGroup, groupMembers, myDisplayName, myAlias) {
    if (!isGroup) {
      null
    } else {
      val mentionNames = (groupMembers.map { it.displayName } + listOf(myDisplayName, myAlias))
        .map { it.trim() }
        .filter { it.isNotEmpty() }
        .distinctBy { it.lowercase() }
        .sortedByDescending { it.length }
      buildMentionTokenRegex(mentionNames)
    }
  }

  LazyColumn(
    state = listState,
    modifier = modifier,
    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 12.dp),
    verticalArrangement = Arrangement.spacedBy(8.dp),
  ) {
    items(
      items = messages,
      key = { it.id },
      contentType = { if (it.isSystem) "system" else "message" },
    ) { msg ->
      if (msg.id == unreadAnchorMessageId) {
        Row(
          modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp)
            .testTag("unread_messages_separator"),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
          HorizontalDivider(
            modifier = Modifier.weight(1f),
            color = colors.accentTeal.copy(alpha = 0.45f),
          )
          Surface(
            shape = RoundedCornerShape(50),
            color = colors.accentTealSurface,
            border = BorderStroke(1.dp, colors.accentTeal.copy(alpha = 0.45f)),
          ) {
            Text(
              text = strings.extra.unreadMessagesSeparator,
              style = MaterialTheme.typography.labelSmall,
              fontWeight = FontWeight.Bold,
              color = colors.accentTeal,
              modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
            )
          }
          HorizontalDivider(
            modifier = Modifier.weight(1f),
            color = colors.accentTeal.copy(alpha = 0.45f),
          )
        }
      }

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
        SwipeToReplyMessageWrapper(
          message = msg,
          onReply = onReplyToMessage,
        ) {
          ChatMessageBubble(
            message = msg,
            language = appLanguage,
            isGroup = isGroup,
            myPeerId = myPeerId,
            myDisplayName = myDisplayName,
            myAlias = myAlias,
            mentionRegex = mentionRegex,
            isPinned = pinnedMessageId == msg.id,
            isPlayingAudio = playingAttachmentId != null && playingAttachmentId == msg.attachment?.id,
            onReply = onReplyToMessage,
            onLongClick = onOpenMessageActions,
            onToggleReaction = onToggleReaction,
            onTogglePlayAttachment = onTogglePlayAttachment,
            onDownloadAttachment = onDownloadAttachment,
            onOpenViewOnce = onOpenViewOnce,
          )
        }
      }
    }
  }
}

@Composable
private fun ChatComposerBar(
  conversationTitle: String,
  isGroup: Boolean,
  members: List<SwarmMember>,
  myPeerId: String,
  draftMessage: String,
  replyingToMessage: ChatMessage?,
  voiceRecording: VoiceRecordingState,
  inputFocusRequester: FocusRequester,
  keyboardController: SoftwareKeyboardController?,
  onDraftChange: (String) -> Unit,
  onSendMessage: () -> Unit,
  onAttachFileClick: () -> Unit,
  onStartVoiceRecording: () -> Unit,
  onStopAndSendVoiceNote: () -> Unit,
  onCancelVoiceRecording: () -> Unit,
  onCancelReply: () -> Unit,
  onMentionMemberSelected: (peerId: String, displayName: String) -> Unit,
) {
  val colors = MirsalTheme.colors
  val strings = LocalStrings.current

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
      replyingToMessage?.let { reply ->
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
                text = reply.text.ifBlank { reply.attachment?.fileName.orEmpty() },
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

      val mentionMatch = remember(draftMessage, isGroup, voiceRecording.isRecording) {
        if (!isGroup || voiceRecording.isRecording) {
          null
        } else {
          MENTION_TRIGGER_REGEX.find(draftMessage)
        }
      }
      val mentionSuggestions = remember(mentionMatch, members, myPeerId) {
        val match = mentionMatch ?: return@remember emptyList()
        val query = match.groupValues.getOrNull(1).orEmpty().trim()
        val others = members.filter { !it.peerId.equals(myPeerId, ignoreCase = true) }
        val pool = if (others.isNotEmpty()) others else members
        pool.filter { member ->
          query.isEmpty() || member.displayName.contains(query, ignoreCase = true)
        }.take(5)
      }

      AnimatedVisibility(visible = mentionSuggestions.isNotEmpty()) {
        Surface(
          shape = RoundedCornerShape(14.dp),
          color = colors.card,
          border = BorderStroke(1.dp, colors.accentLavender.copy(alpha = 0.55f)),
          shadowElevation = if (colors.isDark) 0.dp else 3.dp,
          modifier = Modifier
            .fillMaxWidth()
            .testTag("mention_suggestions_list"),
        ) {
          Column(modifier = Modifier.padding(vertical = 6.dp)) {
            Text(
              text = strings.extra.mentionMembersHeader,
              style = MaterialTheme.typography.labelSmall,
              fontWeight = FontWeight.Bold,
              color = colors.accentLavender,
              modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
            )
            HorizontalDivider(color = colors.divider)
            mentionSuggestions.forEach { member ->
              val shortId = remember(member.peerId) {
                DecentralizedIdentityCrypto.shortPeerId(member.peerId)
              }
              Row(
                modifier = Modifier
                  .fillMaxWidth()
                  .heightIn(min = 48.dp)
                  .clickable {
                    val match = MENTION_TRIGGER_REGEX.find(draftMessage)
                    val updatedText = if (match != null) {
                      val atIdx = draftMessage.lastIndexOf('@')
                      val prefix = if (atIdx >= 0) draftMessage.substring(0, atIdx) else draftMessage
                      "$prefix@${member.displayName} "
                    } else {
                      val sep = if (draftMessage.isBlank() || draftMessage.endsWith(" ")) "" else " "
                      "$draftMessage$sep@${member.displayName} "
                    }
                    onDraftChange(updatedText)
                    onMentionMemberSelected(member.peerId, member.displayName)
                  }
                  .padding(horizontal = 12.dp, vertical = 6.dp)
                  .testTag("mention_suggestion_${member.peerId}"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
              ) {
                PeerAvatar(
                  title = member.displayName,
                  seed = member.peerId,
                  presence = member.presence,
                  size = 34.dp,
                  borderColor = colors.card,
                )
                Column(modifier = Modifier.weight(1f)) {
                  Text(
                    text = member.displayName,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = colors.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                  )
                  Text(
                    text = shortId,
                    fontFamily = JetBrainsMonoFamily,
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.textSecondary,
                    maxLines = 1,
                  )
                }
                Text(
                  text = "@${member.displayName}",
                  style = MaterialTheme.typography.labelMedium,
                  color = colors.accentLavender,
                  fontWeight = FontWeight.SemiBold,
                  maxLines = 1,
                  overflow = TextOverflow.Ellipsis,
                )
              }
            }
          }
        }
      }

      if (voiceRecording.isRecording) {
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
              text = strings.recordingVoiceLabel(formatCallDuration(voiceRecording.elapsedSeconds)),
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
            value = draftMessage,
            onValueChange = onDraftChange,
            placeholder = { Text(strings.messagePlaceholder(conversationTitle), maxLines = 1, overflow = TextOverflow.Ellipsis) },
            singleLine = false,
            maxLines = 4,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Default),
            colors = OutlinedTextFieldDefaults.colors(
              focusedBorderColor = colors.accentTeal,
              unfocusedBorderColor = colors.border,
              focusedContainerColor = colors.cardElevated,
              unfocusedContainerColor = colors.cardElevated,
            ),
            shape = RoundedCornerShape(22.dp),
            modifier = Modifier
              .weight(1f)
              .focusRequester(inputFocusRequester)
              .testTag("chat_message_input"),
          )

          if (draftMessage.isBlank()) {
            IconButton(
              onClick = onStartVoiceRecording,
              colors = IconButtonDefaults.iconButtonColors(
                containerColor = colors.cardElevated,
                contentColor = colors.accentTeal,
              ),
              modifier = Modifier.size(48.dp).testTag("record_voice_note_button"),
            ) {
              androidx.compose.runtime.CompositionLocalProvider(
                androidx.compose.ui.platform.LocalLayoutDirection provides androidx.compose.ui.unit.LayoutDirection.Ltr
              ) {
                Icon(Icons.Rounded.Mic, contentDescription = strings.recordVoiceDesc)
              }
            }
          } else {
            IconButton(
              onClick = {
                onSendMessage()
                inputFocusRequester.requestFocus()
                keyboardController?.show()
              },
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SwipeToReplyMessageWrapper(
  message: ChatMessage,
  onReply: (ChatMessage) -> Unit,
  content: @Composable () -> Unit,
) {
  val colors = MirsalTheme.colors
  val strings = LocalStrings.current
  val haptic = LocalHapticFeedback.current
  val messageId = message.id
  val currentMessage by rememberUpdatedState(message)
  val currentOnReply by rememberUpdatedState(onReply)
  var replyTriggered by remember(messageId) { mutableStateOf(false) }

  val dismissState = rememberSwipeToDismissBoxState(
    confirmValueChange = { targetValue ->
      if (targetValue != SwipeToDismissBoxValue.Settled && !replyTriggered) {
        replyTriggered = true
        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        currentOnReply(currentMessage)
      }
      false
    },
  )

  LaunchedEffect(dismissState.targetValue) {
    if (dismissState.targetValue != SwipeToDismissBoxValue.Settled) {
      if (!replyTriggered) {
        replyTriggered = true
        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        currentOnReply(currentMessage)
      }
    } else if (replyTriggered) {
      delay(220L)
      replyTriggered = false
    }
  }

  LaunchedEffect(replyTriggered, dismissState.targetValue) {
    if (replyTriggered && dismissState.targetValue == SwipeToDismissBoxValue.Settled) {
      delay(220L)
      replyTriggered = false
    }
  }

  SwipeToDismissBox(
    state = dismissState,
    enableDismissFromStartToEnd = true,
    enableDismissFromEndToStart = true,
    modifier = Modifier
      .fillMaxWidth()
      .testTag("swipe_reply_box_$messageId"),
    backgroundContent = {
      val direction = dismissState.dismissDirection
      val isSwiping = direction != SwipeToDismissBoxValue.Settled
      val isThresholdMet = dismissState.targetValue != SwipeToDismissBoxValue.Settled
      val iconScale by animateFloatAsState(
        targetValue = if (isThresholdMet) 1.15f else if (isSwiping) 0.92f else 0.6f,
        animationSpec = spring(dampingRatio = 0.6f, stiffness = 450f),
        label = "swipe_reply_icon_scale",
      )
      val iconAlpha by animateFloatAsState(
        targetValue = if (isSwiping) 1f else 0f,
        label = "swipe_reply_icon_alpha",
      )
      val alignment = when (direction) {
        SwipeToDismissBoxValue.StartToEnd -> Alignment.CenterStart
        SwipeToDismissBoxValue.EndToStart -> Alignment.CenterEnd
        SwipeToDismissBoxValue.Settled -> Alignment.CenterStart
      }

      Box(
        modifier = Modifier
          .fillMaxSize()
          .padding(horizontal = 16.dp),
        contentAlignment = alignment,
      ) {
        AnimatedContent(
          targetState = isSwiping,
          transitionSpec = {
            (fadeIn() + scaleIn(initialScale = 0.7f)) togetherWith
              (fadeOut() + scaleOut(targetScale = 0.7f))
          },
          label = "swipe_reply_icon_visibility",
        ) { visible ->
          if (visible) {
            Surface(
              shape = CircleShape,
              color = if (isThresholdMet) colors.accentTeal else colors.accentTealSurface,
              border = BorderStroke(1.dp, colors.accentTeal.copy(alpha = 0.6f)),
              modifier = Modifier
                .size(36.dp)
                .scale(iconScale)
                .alpha(iconAlpha)
                .testTag("swipe_reply_icon_$messageId"),
            ) {
              Box(contentAlignment = Alignment.Center) {
                Icon(
                  imageVector = Icons.AutoMirrored.Rounded.Reply,
                  contentDescription = strings.extra.swipeToReplyHint,
                  tint = if (isThresholdMet) colors.onAccent else colors.accentTeal,
                  modifier = Modifier.size(18.dp),
                )
              }
            }
          }
        }
      }
    },
    content = { content() },
  )
}

@OptIn(ExperimentalLayoutApi::class, ExperimentalFoundationApi::class)
@Composable
private fun ChatMessageBubble(
  message: ChatMessage,
  language: AppLanguage,
  isGroup: Boolean,
  myPeerId: String = "",
  myDisplayName: String = "",
  myAlias: String = "",
  mentionRegex: Regex? = null,
  isPinned: Boolean = false,
  isPlayingAudio: Boolean,
  onReply: (ChatMessage) -> Unit,
  onLongClick: (ChatMessage) -> Unit = {},
  onToggleReaction: (String, String) -> Unit,
  onTogglePlayAttachment: (AttachmentInfo) -> Unit,
  onDownloadAttachment: (AttachmentInfo) -> Unit,
  onOpenViewOnce: (ChatMessage, AttachmentInfo) -> Unit = { _, _ -> },
) {
  val colors = MirsalTheme.colors
  val strings = LocalStrings.current
  val isMentioningMe = remember(
    isGroup,
    message.mentionedPeerIds,
    message.text,
    myPeerId,
    myDisplayName,
    myAlias,
  ) {
    if (!isGroup) return@remember false
    val idMatched = myPeerId.isNotBlank() &&
      message.mentionedPeerIds.any { it.equals(myPeerId, ignoreCase = true) }
    val nameMatched = myDisplayName.isNotBlank() && containsMentionToken(message.text, myDisplayName)
    val aliasMatched = myAlias.isNotBlank() && containsMentionToken(message.text, myAlias)
    idMatched || nameMatched || aliasMatched
  }
  val bubbleBg = when {
    isMentioningMe -> colors.accentLavenderSurface
    message.isLocal -> colors.outgoingBubble
    else -> colors.incomingBubble
  }
  val bubbleBorder = when {
    isMentioningMe -> colors.accentLavender.copy(alpha = 0.85f)
    isPinned -> colors.accentLavender.copy(alpha = 0.7f)
    message.isLocal -> colors.outgoingBubbleBorder
    else -> colors.incomingBubbleBorder
  }
  val availableQuickReactions = remember(message.reactions) {
    QUICK_REACTIONS.take(3).filterNot { message.reactions.containsKey(it) }
  }
  val formattedTime = remember(message.timestampMillis, language) {
    formatLocalizedTime(message.timestampMillis, language)
  }
  val bubbleShape = remember(message.isLocal) {
    RoundedCornerShape(
      topStart = 16.dp,
      topEnd = 16.dp,
      bottomStart = if (message.isLocal) 16.dp else 4.dp,
      bottomEnd = if (message.isLocal) 4.dp else 16.dp,
    )
  }
  val styledMessageText = remember(
    message.text,
    isGroup,
    mentionRegex,
    myDisplayName,
    myAlias,
    colors.accentLavender,
    colors.accentTeal,
  ) {
    if (!isGroup || mentionRegex == null) {
      AnnotatedString(message.text)
    } else {
      buildMentionHighlightedAnnotatedString(
        text = message.text,
        tokenRegex = mentionRegex,
        myDisplayName = myDisplayName,
        myAlias = myAlias,
        selfMentionColor = colors.accentLavender,
        otherMentionColor = colors.accentTeal,
      )
    }
  }

  Column(
    modifier = Modifier.fillMaxWidth(),
    horizontalAlignment = if (message.isLocal) Alignment.End else Alignment.Start,
  ) {
    Surface(
      shape = bubbleShape,
      color = bubbleBg,
      border = BorderStroke(if (isMentioningMe) 1.5.dp else 1.dp, bubbleBorder),
      shadowElevation = if (colors.isDark) 0.dp else 1.dp,
      modifier = Modifier
        .widthIn(max = 320.dp)
        .clip(bubbleShape)
        .combinedClickable(
          onClick = {},
          onLongClick = { onLongClick(message) },
        )
        .let { base ->
          if (isMentioningMe) base.testTag("mention_highlight_bubble_${message.id}") else base
        },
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
            Row(
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(6.dp),
              modifier = Modifier.weight(1f),
            ) {
              Text(
                text = if (message.isLocal) strings.youLabel else message.senderName,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                color = if (message.isLocal) colors.accentTeal else colors.accentSky,
              )
              if (isMentioningMe) {
                Surface(
                  shape = RoundedCornerShape(50),
                  color = colors.accentLavender.copy(alpha = 0.22f),
                  border = BorderStroke(1.dp, colors.accentLavender.copy(alpha = 0.55f)),
                ) {
                  Text(
                    text = "@ ${strings.extra.mentionedYouBadge}",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = colors.accentLavender,
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp),
                  )
                }
              }
            }
            Icon(
              imageVector = Icons.AutoMirrored.Rounded.Reply,
              contentDescription = strings.replyDesc,
              tint = colors.textSecondary,
              modifier = Modifier
                .size(16.dp)
                .clickable { onReply(message) },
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
            isLocalMessage = message.isLocal,
            isPlayingAudio = isPlayingAudio,
            onTogglePlay = { onTogglePlayAttachment(att) },
            onDownload = { onDownloadAttachment(att) },
            onOpenViewOnce = { onOpenViewOnce(message, att) },
          )
        }

        if (message.text.isNotBlank() &&
          message.attachment?.fileName != message.text &&
          message.attachment?.isViewOnce != true
        ) {
          Text(
            text = styledMessageText,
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
                .clickable { onToggleReaction(message.id, emoji) },
            ) {
              Text(
                text = "$emoji ${users.size}",
                style = MaterialTheme.typography.labelSmall,
                color = colors.textPrimary,
                modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
              )
            }
          }
          availableQuickReactions.forEach { emoji ->
            Text(
              text = emoji,
              style = MaterialTheme.typography.labelSmall,
              modifier = Modifier
                .clip(CircleShape)
                .clickable { onToggleReaction(message.id, emoji) }
                .padding(horizontal = 3.dp, vertical = 1.dp),
            )
          }
        }

        // Timestamp + 3-stage Delivery/Read Ticks (✓ Sent, ✓✓ Delivered, ✓✓✓ Read)
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
          ) {
            if (isPinned) {
              Icon(
                imageVector = Icons.Rounded.PushPin,
                contentDescription = strings.extra.pinnedMessageBannerTitle,
                tint = colors.accentLavender,
                modifier = Modifier.size(13.dp),
              )
            }
            if (message.expiryTimeMillis != null) {
              Icon(
                imageVector = Icons.Rounded.Timer,
                contentDescription = strings.extra.disappearingTimerDesc,
                tint = colors.accentTeal,
                modifier = Modifier.size(13.dp),
              )
            }
            Text(
              text = formattedTime,
              style = MaterialTheme.typography.labelSmall,
              color = colors.textSecondary,
            )
            if (message.isEdited) {
              Text(
                text = "• ${strings.extra.editedBadgeLabel}",
                style = MaterialTheme.typography.labelSmall,
                color = colors.textSecondary,
                modifier = Modifier.testTag("msg_edited_${message.id}"),
              )
            }
          }
          Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
          ) {
            if (message.isLocal) {
              Text(
                text = message.deliveryState.symbol,
                style = MaterialTheme.typography.labelSmall.copy(
                  letterSpacing = if (message.deliveryState == MessageDeliveryState.SENDING) 0.sp else (-1).sp,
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
                  .clickable { onReply(message) },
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
  isLocalMessage: Boolean,
  isPlayingAudio: Boolean,
  onTogglePlay: () -> Unit,
  onDownload: () -> Unit,
  onOpenViewOnce: () -> Unit = {},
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
  val needsManualDownload = !attachment.isVoiceNote && (!attachment.isDownloaded || !hasLocalFile)

  when {
    attachment.isViewOnce && attachment.isOpened -> {
      Surface(
        shape = RoundedCornerShape(12.dp),
        color = colors.quoteSurface.copy(alpha = 0.65f),
        border = BorderStroke(1.dp, colors.border),
        modifier = Modifier
          .fillMaxWidth()
          .testTag("view_once_opened_${attachment.id}"),
      ) {
        Row(
          modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          Icon(
            imageVector = Icons.Rounded.RadioButtonUnchecked,
            contentDescription = null,
            tint = colors.textMuted,
            modifier = Modifier.size(18.dp),
          )
          Text(
            text = strings.extra.viewOnceOpenedLabel,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Medium,
            color = colors.textSecondary,
          )
        }
      }
    }
    attachment.isViewOnce && !attachment.isOpened && needsManualDownload -> {
      Surface(
        shape = RoundedCornerShape(14.dp),
        color = colors.quoteSurface,
        border = BorderStroke(1.dp, colors.accentTeal.copy(alpha = 0.55f)),
        modifier = Modifier
          .fillMaxWidth()
          .testTag("view_once_download_card_${attachment.id}"),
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
              color = colors.accentTealSurface,
              modifier = Modifier.size(40.dp),
            ) {
              Box(contentAlignment = Alignment.Center) {
                Icon(
                  imageVector = Icons.Rounded.LooksOne,
                  contentDescription = null,
                  tint = colors.accentTeal,
                  modifier = Modifier.size(22.dp),
                )
              }
            }
            Column(modifier = Modifier.weight(1f)) {
              Text(
                text = strings.extra.viewOncePhotoTitle,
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
              containerColor = colors.accentTeal,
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
    attachment.isViewOnce && !attachment.isOpened -> {
      val imageFile = remember(localPath) { File(localPath) }
      Surface(
        shape = RoundedCornerShape(14.dp),
        color = colors.quoteSurface,
        border = BorderStroke(1.dp, colors.accentTeal.copy(alpha = 0.65f)),
        modifier = Modifier
          .fillMaxWidth()
          .height(124.dp)
          .clip(RoundedCornerShape(14.dp))
          .clickable(enabled = !isLocalMessage && hasLocalFile, onClick = onOpenViewOnce)
          .testTag("view_once_bubble_${attachment.id}"),
      ) {
        Box(modifier = Modifier.fillMaxSize()) {
          if (hasLocalFile) {
            AsyncImage(
              model = imageFile,
              contentDescription = null,
              contentScale = ContentScale.Crop,
              modifier = Modifier
                .fillMaxSize()
                .blur(26.dp),
            )
          }
          Box(
            modifier = Modifier
              .fillMaxSize()
              .background(Color.Black.copy(alpha = 0.58f)),
          )
          Row(
            modifier = Modifier
              .fillMaxSize()
              .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
          ) {
            Surface(
              shape = CircleShape,
              color = colors.accentTeal,
              modifier = Modifier.size(44.dp),
            ) {
              Box(contentAlignment = Alignment.Center) {
                Text(
                  text = "1",
                  style = MaterialTheme.typography.titleMedium,
                  fontWeight = FontWeight.ExtraBold,
                  color = Color.White,
                )
              }
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
              Text(
                text = strings.extra.viewOncePhotoTitle,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
              )
              Text(
                text = if (isLocalMessage) strings.extra.viewOnceLabel else strings.extra.viewOnceTapToOpen,
                style = MaterialTheme.typography.labelSmall,
                color = Color.White.copy(alpha = 0.85f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
              )
            }
            Icon(
              imageVector = if (isLocalMessage) Icons.Rounded.VisibilityOff else Icons.Rounded.Image,
              contentDescription = strings.extra.viewOncePhotoTitle,
              tint = Color.White.copy(alpha = 0.9f),
            )
          }
        }
      }
    }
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
      val imageFile = remember(localPath) { File(localPath) }
      Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        AsyncImage(
          model = imageFile,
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

private fun containsMentionToken(text: String, name: String): Boolean {
  val clean = name.trim()
  if (clean.isEmpty()) return false
  val pattern = Regex("(?i)(?:^|\\s)@${Regex.escape(clean)}(?=$|\\s|[.,!?:;،؟])")
  return pattern.containsMatchIn(text) || text.contains("@$clean", ignoreCase = true)
}

private fun buildMentionTokenRegex(mentionNames: List<String>): Regex {
  val knownTokens = mentionNames.map { "@$it" }
  val regexParts = buildList {
    knownTokens.forEach { add(Regex.escape(it)) }
    add("@[^\\s@.,!?:;،؟]+")
  }
  return Regex(regexParts.joinToString("|"), RegexOption.IGNORE_CASE)
}

private fun buildMentionHighlightedAnnotatedString(
  text: String,
  tokenRegex: Regex,
  myDisplayName: String,
  myAlias: String,
  selfMentionColor: Color,
  otherMentionColor: Color,
): AnnotatedString {
  if (text.isBlank()) return AnnotatedString(text)
  val matches = tokenRegex.findAll(text).toList()
  if (matches.isEmpty()) return AnnotatedString(text)

  return buildAnnotatedString {
    var cursor = 0
    for (match in matches) {
      if (match.range.first > cursor) {
        append(text.substring(cursor, match.range.first))
      }
      val token = match.value
      val isSelf = (myDisplayName.isNotBlank() && token.equals("@$myDisplayName", ignoreCase = true)) ||
        (myAlias.isNotBlank() && token.equals("@$myAlias", ignoreCase = true))
      val accent = if (isSelf) selfMentionColor else otherMentionColor
      withStyle(
        SpanStyle(
          fontWeight = FontWeight.Bold,
          color = accent,
          background = accent.copy(alpha = 0.16f),
        )
      ) {
        append(token)
      }
      cursor = match.range.last + 1
    }
    if (cursor < text.length) {
      append(text.substring(cursor))
    }
  }
}
