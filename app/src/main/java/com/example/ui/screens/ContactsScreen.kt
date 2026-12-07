package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.material.icons.automirrored.rounded.Chat
import androidx.compose.material.icons.outlined.People
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.PersonAdd
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FloatingActionButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.crypto.DecentralizedIdentityCrypto
import com.example.model.AppLanguage
import com.example.model.ConversationThread
import com.example.model.ConversationType
import com.example.model.DecentralizedPeer
import com.example.model.PresenceStatus
import com.example.ui.components.PeerAvatar
import com.example.ui.components.PresenceDot
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.LocalStrings
import com.example.ui.theme.MirsalTheme
import com.example.ui.theme.presenceLabel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ContactsModalSheet(
  contacts: List<DecentralizedPeer>,
  conversations: List<ConversationThread>,
  lanPeers: List<DecentralizedPeer>,
  language: AppLanguage,
  onSelectContact: (DecentralizedPeer) -> Unit,
  onOpenAddContact: () -> Unit,
  onDismiss: () -> Unit,
) {
  val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
  val colors = MirsalTheme.colors
  val strings = LocalStrings.current

  val resolvedContacts = remember(contacts, conversations, lanPeers) {
    val lanIds = lanPeers.map { it.peerId.lowercase() }.toSet()
    val convPresenceByPeer = conversations
      .filter { it.type == ConversationType.DIRECT && it.peerId.isNotBlank() }
      .associate { it.peerId.lowercase() to it.presence }

    contacts
      .map { peer ->
        val norm = peer.peerId.lowercase()
        val livePresence = when {
          norm in lanIds -> PresenceStatus.ONLINE
          convPresenceByPeer[norm] == PresenceStatus.ONLINE -> PresenceStatus.ONLINE
          convPresenceByPeer[norm] == PresenceStatus.BUSY -> PresenceStatus.BUSY
          else -> peer.presence
        }
        peer.copy(presence = livePresence)
      }
      .sortedWith(
        compareByDescending<DecentralizedPeer> { it.presence == PresenceStatus.ONLINE }
          .thenBy { it.displayName.lowercase() }
      )
  }

  ModalBottomSheet(
    onDismissRequest = onDismiss,
    sheetState = sheetState,
    containerColor = colors.surface,
    contentColor = colors.textPrimary,
    shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
    modifier = Modifier.testTag("contacts_sheet"),
  ) {
    Column(
      modifier = Modifier
        .fillMaxWidth()
        .navigationBarsPadding()
        .padding(bottom = 16.dp),
    ) {
      // Header + Top Add Contact FAB
      Column(
        modifier = Modifier
          .fillMaxWidth()
          .padding(horizontal = 20.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
      ) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.SpaceBetween,
        ) {
          Row(
            modifier = Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
          ) {
            Surface(
              shape = RoundedCornerShape(16.dp),
              color = colors.accentSkySurface,
              border = BorderStroke(1.dp, colors.accentSky.copy(alpha = 0.4f)),
              modifier = Modifier.size(44.dp),
            ) {
              Box(contentAlignment = Alignment.Center) {
                Icon(
                  imageVector = Icons.Outlined.People,
                  contentDescription = null,
                  tint = colors.accentSky,
                  modifier = Modifier.size(22.dp),
                )
              }
            }
            Column {
              Text(
                text = strings.extra.contactsTitle,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = colors.textPrimary,
              )
              Text(
                text = strings.extra.contactsSubtitle(resolvedContacts.size),
                style = MaterialTheme.typography.labelSmall,
                color = colors.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
              )
            }
          }

          IconButton(
            onClick = onDismiss,
            modifier = Modifier
              .size(48.dp)
              .testTag("close_contacts_sheet_button"),
          ) {
            Icon(
              imageVector = Icons.Rounded.Close,
              contentDescription = strings.closeDesc,
              tint = colors.textSecondary,
            )
          }
        }

        // Top Floating Action Button for adding a new contact (QR scan or manual Peer ID)
        Box(
          modifier = Modifier.fillMaxWidth(),
          contentAlignment = Alignment.CenterStart,
        ) {
          ExtendedFloatingActionButton(
            onClick = {
              onDismiss()
              onOpenAddContact()
            },
            icon = {
              Icon(
                imageVector = Icons.Rounded.PersonAdd,
                contentDescription = null,
                modifier = Modifier.size(20.dp),
              )
            },
            text = {
              Text(
                text = strings.extra.addContactBtn,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
              )
            },
            containerColor = colors.accentSky,
            contentColor = colors.onAccent,
            shape = RoundedCornerShape(18.dp),
            elevation = FloatingActionButtonDefaults.elevation(defaultElevation = 4.dp),
            modifier = Modifier
              .fillMaxWidth()
              .height(50.dp)
              .testTag("contacts_add_fab"),
          )
        }
      }

      Spacer(modifier = Modifier.height(8.dp))
      HorizontalDivider(color = colors.divider)

      if (resolvedContacts.isEmpty()) {
        Box(
          modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp, vertical = 36.dp),
          contentAlignment = Alignment.Center,
        ) {
          Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
          ) {
            Surface(
              shape = CircleShape,
              color = colors.accentSkySurface,
              border = BorderStroke(1.dp, colors.accentSky.copy(alpha = 0.35f)),
              modifier = Modifier.size(64.dp),
            ) {
              Box(contentAlignment = Alignment.Center) {
                Icon(
                  imageVector = Icons.Outlined.People,
                  contentDescription = null,
                  tint = colors.accentSky,
                  modifier = Modifier.size(30.dp),
                )
              }
            }
            Text(
              text = strings.extra.contactsEmptyTitle,
              style = MaterialTheme.typography.titleSmall,
              fontWeight = FontWeight.Bold,
              color = colors.textPrimary,
              textAlign = TextAlign.Center,
            )
            Text(
              text = strings.extra.contactsEmptySubtitle,
              style = MaterialTheme.typography.bodySmall,
              color = colors.textSecondary,
              textAlign = TextAlign.Center,
            )
          }
        }
      } else {
        LazyColumn(
          modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 180.dp, max = 460.dp),
          contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
          verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
          items(
            items = resolvedContacts,
            key = { it.peerId },
            contentType = { "contact" },
          ) { peer ->
            ContactListCard(
              peer = peer,
              language = language,
              onClick = { onSelectContact(peer) },
            )
          }
        }
      }
    }
  }
}

@Composable
private fun ContactListCard(
  peer: DecentralizedPeer,
  language: AppLanguage,
  onClick: () -> Unit,
) {
  val colors = MirsalTheme.colors
  val strings = LocalStrings.current
  val shortPeerId = remember(peer.peerId) { DecentralizedIdentityCrypto.shortPeerId(peer.peerId) }
  val resolvedTitle = peer.displayName.ifBlank { shortPeerId }
  val isOnline = peer.presence == PresenceStatus.ONLINE
  val statusColor = when (peer.presence) {
    PresenceStatus.ONLINE -> colors.statusConnected
    PresenceStatus.BUSY -> colors.statusWarning
    PresenceStatus.OFFLINE -> colors.textSecondary
  }

  Surface(
    shape = RoundedCornerShape(18.dp),
    color = colors.card,
    border = BorderStroke(
      width = 1.dp,
      color = if (isOnline) colors.statusConnected.copy(alpha = 0.4f) else colors.border,
    ),
    shadowElevation = if (colors.isDark) 0.dp else 1.dp,
    modifier = Modifier
      .fillMaxWidth()
      .clip(RoundedCornerShape(18.dp))
      .clickable(onClick = onClick)
      .testTag("contact_card_${peer.peerId}"),
  ) {
    Row(
      modifier = Modifier
        .fillMaxWidth()
        .padding(horizontal = 14.dp, vertical = 12.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      PeerAvatar(
        title = resolvedTitle,
        seed = peer.peerId,
        avatarBase64 = peer.avatarBase64,
        presence = peer.presence,
        isGroup = false,
        size = 50.dp,
        showPresenceDot = true,
        borderColor = colors.card,
      )

      Column(
        modifier = Modifier.weight(1f),
        verticalArrangement = Arrangement.spacedBy(4.dp),
      ) {
        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
          Text(
            text = resolvedTitle,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
            color = colors.textPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
          if (peer.alias.isNotBlank()) {
            Text(
              text = "@${peer.alias}",
              style = MaterialTheme.typography.labelSmall,
              color = colors.accentLavender,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
          }
        }

        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
          PresenceDot(
            presence = peer.presence,
            size = 8.dp,
            borderColor = colors.card,
          )
          Text(
            text = presenceLabel(peer.presence, language),
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            color = statusColor,
          )
          Text(
            text = "• $shortPeerId",
            fontFamily = JetBrainsMonoFamily,
            style = MaterialTheme.typography.labelSmall,
            color = colors.textMuted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
        }
      }

      Surface(
        shape = RoundedCornerShape(16.dp),
        color = colors.accentSkySurface,
        border = BorderStroke(1.dp, colors.accentSky.copy(alpha = 0.45f)),
      ) {
        Row(
          modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
          Icon(
            imageVector = Icons.AutoMirrored.Rounded.Chat,
            contentDescription = null,
            tint = colors.accentSky,
            modifier = Modifier.size(15.dp),
          )
          Text(
            text = strings.extra.contactsTapToChatHint,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Bold,
            color = colors.accentSky,
          )
        }
      }
    }
  }
}
