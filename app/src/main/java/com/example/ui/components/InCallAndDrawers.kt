package com.example.ui.components

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ExitToApp
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.AddAPhoto
import androidx.compose.material.icons.rounded.AdminPanelSettings
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Hub
import androidx.compose.material.icons.rounded.InsertDriveFile
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.PersonAdd
import androidx.compose.material.icons.rounded.PersonRemove
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.crypto.DecentralizedIdentityCrypto
import com.example.model.ChatMessage
import com.example.model.ConversationThread
import com.example.model.ConversationType
import com.example.model.DecentralizedPeer
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.LocalStrings
import com.example.ui.theme.MirsalTheme

@Composable
fun DetailsDrawerPanel(
  conversation: ConversationThread,
  messages: List<ChatMessage>,
  contacts: List<DecentralizedPeer>,
  myPeerId: String,
  onAddMemberToSwarm: (String, (String?) -> Unit) -> Unit,
  onToggleMemberAdmin: (String) -> Unit,
  onRemoveMemberFromSwarm: (String) -> Unit,
  onUpdateGroupAvatar: (Uri) -> Unit = {},
  onBuildSwarmInviteLink: (ConversationThread) -> String = { "kaibacell://join?id=${it.id}" },
  onToggleMute: () -> Unit,
  onClearMessages: () -> Unit,
  onLeaveOrDeleteConversation: () -> Unit,
  onSaveToContacts: () -> Unit = {},
  onOpenQr: () -> Unit,
  onClose: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val context = LocalContext.current
  val clipboard = LocalClipboardManager.current
  var inviteInput by remember { mutableStateOf("") }
  var inviteError by remember { mutableStateOf<String?>(null) }
  var generatedInviteLink by remember(conversation.id) { mutableStateOf<String?>(null) }

  val colors = MirsalTheme.colors
  val strings = LocalStrings.current

  val groupAvatarPicker = rememberLauncherForActivityResult(
    contract = ActivityResultContracts.PickVisualMedia(),
  ) { uri ->
    if (uri != null) {
      onUpdateGroupAvatar(uri)
      Toast.makeText(context, strings.extra.groupPhotoUpdatedToast, Toast.LENGTH_SHORT).show()
    }
  }

  val sharedMediaMessages = remember(messages) {
    messages.filter { it.attachment != null && !it.attachment.isViewOnce }
  }

  Column(
    modifier = modifier
      .fillMaxHeight()
      .background(colors.surface)
      .verticalScroll(rememberScrollState())
      .padding(14.dp),
    verticalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.SpaceBetween,
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Text(
        text = if (conversation.type == ConversationType.SWARM_GROUP) strings.swarmDetailsTitle else strings.peerDetailsTitle,
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.Bold,
        color = colors.textPrimary,
      )
      IconButton(onClick = onClose, modifier = Modifier.size(36.dp)) {
        Icon(Icons.Rounded.Close, contentDescription = strings.closeDetailsDesc, tint = colors.textSecondary)
      }
    }

    HorizontalDivider(color = colors.divider)

    if (conversation.type == ConversationType.DIRECT) {
      Surface(
        shape = MaterialTheme.shapes.medium,
        color = colors.card,
        border = BorderStroke(1.dp, colors.border),
      ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
          Text(conversation.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = colors.textPrimary)
          if (conversation.alias.isNotBlank()) {
            Text("@${conversation.alias}", style = MaterialTheme.typography.labelMedium, color = colors.accentLavender)
          }
          Text(
            text = conversation.peerId.ifBlank { strings.unregisteredPeerId },
            fontFamily = JetBrainsMonoFamily,
            style = MaterialTheme.typography.bodySmall,
            color = colors.accentTeal,
          )
          Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(
              onClick = { clipboard.setText(AnnotatedString(conversation.peerId)) },
              modifier = Modifier.weight(1f).height(48.dp),
            ) {
              Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
              Spacer(modifier = Modifier.width(4.dp))
              Text(strings.copyIdShort, style = MaterialTheme.typography.labelSmall)
            }
            OutlinedButton(
              onClick = onOpenQr,
              modifier = Modifier.height(48.dp),
            ) {
              Icon(Icons.Rounded.QrCode2, contentDescription = strings.qrShort, modifier = Modifier.size(18.dp))
            }
          }
          val isPeerSaved = remember(conversation.peerId, contacts) {
            conversation.peerId.isNotBlank() &&
              contacts.any { it.peerId.equals(conversation.peerId, ignoreCase = true) }
          }
          if (conversation.peerId.isNotBlank() && !isPeerSaved) {
            Button(
              onClick = onSaveToContacts,
              colors = ButtonDefaults.buttonColors(
                containerColor = colors.accentTeal,
                contentColor = colors.onAccent,
              ),
              shape = RoundedCornerShape(14.dp),
              modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .testTag("details_add_to_contacts_button"),
            ) {
              Icon(Icons.Rounded.PersonAdd, contentDescription = null, modifier = Modifier.size(18.dp))
              Spacer(modifier = Modifier.width(6.dp))
              Text(strings.extra.addToContactsBtn, fontWeight = FontWeight.Bold)
            }
          }
        }
      }
    } else {
      Surface(
        shape = MaterialTheme.shapes.medium,
        color = colors.card,
        border = BorderStroke(1.dp, colors.border),
        modifier = Modifier.fillMaxWidth(),
      ) {
        Column(
          modifier = Modifier.padding(12.dp),
          verticalArrangement = Arrangement.spacedBy(10.dp),
          horizontalAlignment = Alignment.CenterHorizontally,
        ) {
          PeerAvatar(
            title = conversation.title,
            seed = conversation.id,
            imageUri = conversation.avatarUri.ifBlank { null },
            isGroup = true,
            size = 64.dp,
            borderColor = colors.card,
            modifier = Modifier.testTag("swarm_details_avatar"),
          )
          Text(
            text = conversation.title,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = colors.textPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
          OutlinedButton(
            onClick = {
              groupAvatarPicker.launch(
                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
              )
            },
            shape = RoundedCornerShape(12.dp),
            border = BorderStroke(1.dp, colors.accentLavender.copy(alpha = 0.55f)),
            modifier = Modifier
              .fillMaxWidth()
              .heightIn(min = 48.dp)
              .testTag("swarm_change_avatar_button"),
          ) {
            Icon(
              imageVector = Icons.Rounded.AddAPhoto,
              contentDescription = null,
              tint = colors.accentLavender,
              modifier = Modifier.size(18.dp),
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
              text = if (conversation.avatarUri.isBlank()) strings.extra.chooseGroupPhotoBtn else strings.extra.changeGroupPhotoBtn,
              color = colors.accentLavender,
              fontWeight = FontWeight.SemiBold,
            )
          }
        }
      }

      if (conversation.cellKey.isNotBlank()) {
        Surface(
          shape = MaterialTheme.shapes.small,
          color = colors.accentTealSurface,
          border = BorderStroke(1.dp, colors.accentTeal.copy(alpha = 0.45f)),
          modifier = Modifier.fillMaxWidth(),
        ) {
          Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            Icon(Icons.Rounded.Hub, contentDescription = null, tint = colors.accentTeal, modifier = Modifier.size(16.dp))
            Text(
              text = strings.linkedCellKey(conversation.cellKey),
              style = MaterialTheme.typography.labelMedium,
              color = colors.accentTeal,
              fontWeight = FontWeight.Bold,
            )
          }
        }
      }

      // Group Invite Link Card
      Surface(
        shape = MaterialTheme.shapes.medium,
        color = colors.card,
        border = BorderStroke(1.dp, colors.border),
        modifier = Modifier.fillMaxWidth(),
      ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
          Button(
            onClick = { generatedInviteLink = onBuildSwarmInviteLink(conversation) },
            colors = ButtonDefaults.buttonColors(
              containerColor = colors.accentLavender,
              contentColor = colors.onAccent,
            ),
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier
              .fillMaxWidth()
              .heightIn(min = 48.dp)
              .testTag("create_swarm_invite_link_button"),
          ) {
            Icon(Icons.Rounded.Link, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(modifier = Modifier.width(6.dp))
            Text(strings.extra.createInviteLinkBtn, fontWeight = FontWeight.Bold)
          }

          val activeInviteLink = generatedInviteLink
          if (!activeInviteLink.isNullOrBlank()) {
            Text(
              text = strings.extra.swarmInviteLinkTitle,
              style = MaterialTheme.typography.labelMedium,
              color = colors.accentTeal,
              fontWeight = FontWeight.Bold,
            )
            Surface(
              shape = RoundedCornerShape(10.dp),
              color = colors.cardElevated,
              border = BorderStroke(1.dp, colors.border),
              modifier = Modifier.fillMaxWidth(),
            ) {
              Text(
                text = activeInviteLink,
                fontFamily = JetBrainsMonoFamily,
                style = MaterialTheme.typography.bodySmall,
                color = colors.textPrimary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                  .padding(10.dp)
                  .testTag("swarm_invite_link_text"),
              )
            }
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              OutlinedButton(
                onClick = {
                  clipboard.setText(AnnotatedString(activeInviteLink))
                  Toast.makeText(context, strings.extra.swarmInviteLinkCopiedToast, Toast.LENGTH_SHORT).show()
                },
                modifier = Modifier
                  .weight(1f)
                  .heightIn(min = 48.dp)
                  .testTag("copy_swarm_invite_link_button"),
              ) {
                Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(4.dp))
                Text(strings.copyShortBtn, style = MaterialTheme.typography.labelMedium)
              }
              Button(
                onClick = {
                  val shareText = strings.extra.shareSwarmInviteMsg(conversation.title, activeInviteLink)
                  val intent = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_TEXT, shareText)
                  }
                  runCatching {
                    context.startActivity(Intent.createChooser(intent, strings.extra.swarmInviteLinkTitle))
                  }
                },
                colors = ButtonDefaults.buttonColors(
                  containerColor = colors.accentTeal,
                  contentColor = colors.onAccent,
                ),
                modifier = Modifier
                  .weight(1f)
                  .heightIn(min = 48.dp)
                  .testTag("share_swarm_invite_link_button"),
              ) {
                Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(4.dp))
                Text(strings.extra.shareViaAppsBtn, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
              }
            }
          }
        }
      }

      Surface(
        shape = MaterialTheme.shapes.medium,
        color = colors.card,
        border = BorderStroke(1.dp, colors.border),
      ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
          Text(
            text = strings.membersTitle(conversation.members.size),
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
            color = colors.textPrimary,
          )

          conversation.members.forEach { member ->
            key(member.peerId) {
              val shortMemberId = remember(member.peerId) {
                DecentralizedIdentityCrypto.shortPeerId(member.peerId)
              }
              Row(
                modifier = Modifier
                  .fillMaxWidth()
                  .clip(RoundedCornerShape(10.dp))
                  .background(colors.cardElevated)
                  .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
              ) {
                PresenceDot(presence = member.presence, size = 10.dp, borderColor = colors.cardElevated)
                Column(modifier = Modifier.weight(1f)) {
                  Text(
                    text = if (member.peerId == myPeerId) "${member.displayName} (${strings.youLabel})" else member.displayName,
                    style = MaterialTheme.typography.labelLarge,
                    color = colors.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                  )
                  Text(
                    text = shortMemberId,
                    fontFamily = JetBrainsMonoFamily,
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.textSecondary,
                  )
                }
                if (member.isAdmin) {
                  Surface(shape = RoundedCornerShape(50), color = colors.accentLavenderSurface) {
                    Text(
                      text = strings.adminBadge,
                      style = MaterialTheme.typography.labelSmall,
                      color = colors.accentLavender,
                      modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                    )
                  }
                }
                if (member.peerId != myPeerId) {
                  IconButton(
                    onClick = { onToggleMemberAdmin(member.peerId) },
                    modifier = Modifier.size(34.dp),
                  ) {
                    Icon(Icons.Rounded.AdminPanelSettings, contentDescription = strings.toggleAdminDesc, tint = colors.accentLavender, modifier = Modifier.size(18.dp))
                  }
                  IconButton(
                    onClick = { onRemoveMemberFromSwarm(member.peerId) },
                    modifier = Modifier.size(34.dp),
                  ) {
                    Icon(Icons.Rounded.PersonRemove, contentDescription = strings.removeMemberDesc, tint = colors.statusError, modifier = Modifier.size(18.dp))
                  }
                }
              }
            }
          }

          OutlinedTextField(
            value = inviteInput,
            onValueChange = {
              inviteInput = it
              inviteError = null
            },
            label = { Text(strings.inviteMemberLabel) },
            singleLine = true,
            textStyle = MaterialTheme.typography.bodySmall,
            modifier = Modifier.fillMaxWidth().testTag("swarm_invite_member_input"),
          )

          if (contacts.isNotEmpty()) {
            val available = remember(contacts, conversation.members) {
              contacts.filter { c -> conversation.members.none { it.peerId == c.peerId } }
            }
            if (available.isNotEmpty()) {
              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
              ) {
                available.take(2).forEach { contact ->
                  key(contact.peerId) {
                    TextButton(
                      onClick = { onAddMemberToSwarm(contact.peerId) { inviteError = it } },
                    ) {
                      Text("+ ${contact.displayName}", style = MaterialTheme.typography.labelSmall, color = colors.accentTeal)
                    }
                  }
                }
              }
            }
          }

          if (!inviteError.isNullOrBlank()) {
            Text(inviteError.orEmpty(), style = MaterialTheme.typography.labelSmall, color = colors.statusError)
          }

          Button(
            onClick = {
              onAddMemberToSwarm(inviteInput) { err ->
                if (err == null) inviteInput = ""
                inviteError = err
              }
            },
            enabled = inviteInput.isNotBlank(),
            colors = ButtonDefaults.buttonColors(containerColor = colors.accentTeal, contentColor = colors.onAccent),
            modifier = Modifier.fillMaxWidth().height(44.dp).testTag("swarm_invite_member_button"),
          ) {
            Icon(Icons.Rounded.PersonAdd, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(modifier = Modifier.width(6.dp))
            Text(strings.addToGroupBtn, fontWeight = FontWeight.Bold)
          }
        }
      }
    }

    Surface(
      shape = MaterialTheme.shapes.medium,
      color = colors.card,
      border = BorderStroke(1.dp, colors.border),
    ) {
      Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
          text = strings.sharedMediaTitle(sharedMediaMessages.size),
          style = MaterialTheme.typography.titleSmall,
          fontWeight = FontWeight.Bold,
          color = colors.textPrimary,
        )
        if (sharedMediaMessages.isEmpty()) {
          Text(
            text = strings.noSharedMediaYet,
            style = MaterialTheme.typography.bodySmall,
            color = colors.textSecondary,
          )
        } else {
          val recentSharedMedia = remember(sharedMediaMessages) {
            sharedMediaMessages.takeLast(6).reversed()
          }
          recentSharedMedia.forEach { item ->
            key(item.id) {
              Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
              ) {
                Icon(Icons.Rounded.InsertDriveFile, contentDescription = null, tint = colors.accentSky, modifier = Modifier.size(16.dp))
                Text(
                  text = item.attachment?.fileName ?: item.text,
                  style = MaterialTheme.typography.bodySmall,
                  color = colors.textPrimary,
                  maxLines = 1,
                  overflow = TextOverflow.Ellipsis,
                  modifier = Modifier.weight(1f),
                )
              }
            }
          }
        }
      }
    }

    OutlinedButton(
      onClick = onToggleMute,
      border = BorderStroke(1.dp, colors.border),
      modifier = Modifier.fillMaxWidth().height(46.dp),
    ) {
      Icon(
        imageVector = if (conversation.isMuted) Icons.AutoMirrored.Rounded.VolumeUp else Icons.AutoMirrored.Rounded.VolumeOff,
        contentDescription = null,
        tint = colors.accentSky,
      )
      Spacer(modifier = Modifier.width(8.dp))
      Text(if (conversation.isMuted) strings.unmuteNotificationsBtn else strings.muteNotificationsBtn)
    }

    OutlinedButton(
      onClick = onClearMessages,
      border = BorderStroke(1.dp, colors.border),
      modifier = Modifier.fillMaxWidth().height(46.dp),
    ) {
      Icon(Icons.Rounded.DeleteSweep, contentDescription = null, tint = colors.statusWarning)
      Spacer(modifier = Modifier.width(8.dp))
      Text(strings.clearMessagesBtn)
    }

    OutlinedButton(
      onClick = onLeaveOrDeleteConversation,
      border = BorderStroke(1.dp, colors.statusError.copy(alpha = 0.5f)),
      modifier = Modifier.fillMaxWidth().height(46.dp),
    ) {
      Icon(Icons.AutoMirrored.Rounded.ExitToApp, contentDescription = null, tint = colors.statusError)
      Spacer(modifier = Modifier.width(8.dp))
      Text(
        text = if (conversation.type == ConversationType.SWARM_GROUP) strings.leaveGroupBtn else strings.deleteChatBtn,
        color = colors.statusError,
      )
    }
  }
}
