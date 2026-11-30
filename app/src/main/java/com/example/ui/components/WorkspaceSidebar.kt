package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.GroupAdd
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.PersonAdd
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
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
import com.example.model.AppThemeMode
import com.example.model.ConversationThread
import com.example.model.ConversationType
import com.example.model.DecentralizedPeer
import com.example.model.MirsalUiState
import com.example.model.PendingRequest
import com.example.model.PresenceStatus
import com.example.ui.theme.LocalStrings
import com.example.ui.theme.MirsalTheme
import com.example.ui.theme.formatLocalizedTime

@Composable
fun WorkspaceSidebar(
  uiState: MirsalUiState,
  onCyclePresence: () -> Unit,
  onOpenAddContact: () -> Unit,
  onOpenQr: () -> Unit,
  onOpenCreateSwarm: () -> Unit,
  onOpenSettings: () -> Unit,
  onToggleThemeMode: () -> Unit,
  onToggleLanguage: () -> Unit,
  onSearchQueryChange: (String) -> Unit,
  onAddPeerOrStartChat: (String, (String?) -> Unit) -> Unit,
  onSelectConversation: (String) -> Unit,
  onAcceptPendingRequest: (String) -> Unit,
  onDeclinePendingRequest: (String) -> Unit,
  onBlockPendingRequest: (String) -> Unit,
  onCallLanPeer: (DecentralizedPeer) -> Unit,
  modifier: Modifier = Modifier,
) {
  var pendingExpanded by remember { mutableStateOf(true) }
  var lanPeersExpanded by remember { mutableStateOf(false) }
  var addPeerFeedback by remember { mutableStateOf<String?>(null) }

  val colors = MirsalTheme.colors
  val strings = LocalStrings.current

  val filteredConversations = remember(uiState.conversations, uiState.searchQuery) {
    val q = uiState.searchQuery.trim()
    if (q.isEmpty()) uiState.conversations
    else uiState.conversations.filter {
      it.title.contains(q, ignoreCase = true) ||
        it.peerId.contains(q, ignoreCase = true) ||
        it.alias.contains(q, ignoreCase = true) ||
        it.lastMessagePreview.contains(q, ignoreCase = true)
    }
  }

  val looksLikeDirectInvite = remember(uiState.searchQuery) {
    val q = uiState.searchQuery.trim()
    DecentralizedIdentityCrypto.isValid40HexPeerId(q) ||
      q.startsWith("@") ||
      q.startsWith("MRSL-PEER:") ||
      q.startsWith("https://kaibacell.app/", ignoreCase = true) ||
      q.startsWith("kaibacell://", ignoreCase = true)
  }

  Column(
    modifier = modifier
      .fillMaxHeight()
      .background(colors.surface),
  ) {
    // Clean, Spacious Top Profile Header
    Surface(
      color = colors.card,
      border = BorderStroke(1.dp, colors.divider),
      shadowElevation = if (colors.isDark) 0.dp else 2.dp,
    ) {
      Column(
        modifier = Modifier
          .fillMaxWidth()
          .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
      ) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
          PeerAvatar(
            title = uiState.displayName.ifBlank { strings.defaultUserName },
            seed = uiState.myPeerId,
            presence = uiState.presence,
            isGroup = false,
            size = 48.dp,
            borderColor = colors.card,
            modifier = Modifier
              .clip(CircleShape)
              .clickable(onClick = onCyclePresence)
              .testTag("profile_avatar_presence"),
          )

          Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Row(
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
              Text(
                text = uiState.displayName.ifBlank { strings.defaultUserName },
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = colors.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
              )
              if (uiState.alias.isNotBlank()) {
                Text(
                  text = "@${uiState.alias}",
                  style = MaterialTheme.typography.labelSmall,
                  color = colors.accentLavender,
                  maxLines = 1,
                  overflow = TextOverflow.Ellipsis,
                )
              }
            }
            PresenceChip(
              presence = uiState.presence,
              language = uiState.appLanguage,
              onClick = onCyclePresence,
            )
          }

          IconButton(
            onClick = onToggleThemeMode,
            modifier = Modifier.size(48.dp).testTag("sidebar_theme_toggle"),
          ) {
            Icon(
              imageVector = if (uiState.themeMode == AppThemeMode.DARK) Icons.Rounded.LightMode else Icons.Rounded.DarkMode,
              contentDescription = if (uiState.themeMode == AppThemeMode.DARK) strings.switchToLightDesc else strings.switchToDarkDesc,
              tint = colors.accentTeal,
              modifier = Modifier.size(22.dp),
            )
          }
          IconButton(
            onClick = onToggleLanguage,
            modifier = Modifier.size(48.dp).testTag("sidebar_language_toggle"),
          ) {
            Icon(
              imageVector = Icons.Rounded.Language,
              contentDescription = strings.languageSectionTitle,
              tint = colors.accentSky,
              modifier = Modifier.size(22.dp),
            )
          }
          IconButton(
            onClick = onOpenSettings,
            modifier = Modifier.size(48.dp).testTag("sidebar_settings_button"),
          ) {
            Icon(
              imageVector = Icons.Rounded.Settings,
              contentDescription = strings.settingsDesc,
              tint = colors.textSecondary,
              modifier = Modifier.size(22.dp),
            )
          }
        }

        // Primary Friend-Friendly Action Row: Add Contact + New Swarm + My QR
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(8.dp),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Button(
            onClick = onOpenAddContact,
            colors = ButtonDefaults.buttonColors(
              containerColor = colors.accentTeal,
              contentColor = colors.onAccent,
            ),
            shape = RoundedCornerShape(14.dp),
            contentPadding = PaddingValues(horizontal = 14.dp),
            modifier = Modifier
              .weight(1f)
              .height(48.dp)
              .testTag("open_add_contact_button"),
          ) {
            Icon(Icons.Rounded.PersonAdd, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(modifier = Modifier.width(6.dp))
            Text(
              text = strings.extra.addContactBtn,
              style = MaterialTheme.typography.labelLarge,
              fontWeight = FontWeight.Bold,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
          }

          OutlinedButton(
            onClick = onOpenCreateSwarm,
            shape = RoundedCornerShape(14.dp),
            border = BorderStroke(1.dp, colors.accentLavender.copy(alpha = 0.55f)),
            contentPadding = PaddingValues(horizontal = 12.dp),
            modifier = Modifier
              .height(48.dp)
              .testTag("sidebar_new_swarm_button"),
          ) {
            Icon(Icons.Rounded.GroupAdd, contentDescription = strings.swarmShort, tint = colors.accentLavender, modifier = Modifier.size(18.dp))
            Spacer(modifier = Modifier.width(5.dp))
            Text(
              text = strings.swarmShort,
              style = MaterialTheme.typography.labelMedium,
              color = colors.accentLavender,
              fontWeight = FontWeight.SemiBold,
            )
          }

          Surface(
            shape = RoundedCornerShape(14.dp),
            color = colors.cardElevated,
            border = BorderStroke(1.dp, colors.border),
            modifier = Modifier
              .size(48.dp)
              .clip(RoundedCornerShape(14.dp))
              .clickable(onClick = onOpenQr)
              .testTag("sidebar_qr_button"),
          ) {
            Box(contentAlignment = Alignment.Center) {
              Icon(Icons.Rounded.QrCode2, contentDescription = strings.qrShort, tint = colors.accentSky, modifier = Modifier.size(22.dp))
            }
          }
        }
      }
    }

    // Clean Search Bar
    Column(
      modifier = Modifier
        .fillMaxWidth()
        .padding(horizontal = 16.dp, vertical = 12.dp),
      verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      OutlinedTextField(
        value = uiState.searchQuery,
        onValueChange = {
          onSearchQueryChange(it)
          addPeerFeedback = null
        },
        placeholder = { Text(strings.extra.searchChatsPlaceholder, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        leadingIcon = {
          Icon(Icons.Rounded.Search, contentDescription = null, tint = colors.accentSky, modifier = Modifier.size(20.dp))
        },
        trailingIcon = {
          if (uiState.searchQuery.isNotBlank()) {
            IconButton(
              onClick = {
                onSearchQueryChange("")
                addPeerFeedback = null
              },
              modifier = Modifier.size(48.dp),
            ) {
              Icon(Icons.Rounded.Close, contentDescription = strings.closeDesc, tint = colors.textSecondary, modifier = Modifier.size(18.dp))
            }
          }
        },
        singleLine = true,
        textStyle = MaterialTheme.typography.bodyMedium,
        colors = OutlinedTextFieldDefaults.colors(
          focusedBorderColor = colors.accentTeal,
          unfocusedBorderColor = colors.border,
          focusedContainerColor = colors.cardElevated,
          unfocusedContainerColor = colors.cardElevated,
        ),
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier
          .fillMaxWidth()
          .testTag("sidebar_search_input"),
      )

      AnimatedVisibility(visible = looksLikeDirectInvite) {
        Button(
          onClick = {
            onAddPeerOrStartChat(uiState.searchQuery) { err ->
              addPeerFeedback = err
            }
          },
          colors = ButtonDefaults.buttonColors(containerColor = colors.accentTealSurface, contentColor = colors.accentTeal),
          shape = RoundedCornerShape(14.dp),
          modifier = Modifier
            .fillMaxWidth()
            .height(48.dp)
            .testTag("add_peer_from_search_button"),
        ) {
          Icon(Icons.Rounded.PersonAdd, contentDescription = null, modifier = Modifier.size(18.dp))
          Spacer(modifier = Modifier.width(6.dp))
          Text(strings.addAndStartDirectBtn, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
        }
      }

      AnimatedVisibility(visible = !addPeerFeedback.isNullOrBlank()) {
        Text(
          text = addPeerFeedback.orEmpty(),
          style = MaterialTheme.typography.labelSmall,
          color = colors.statusError,
        )
      }
    }

    HorizontalDivider(color = colors.divider)

    // Scrollable Workspace List: Pending Requests (only when non-empty) + Wi-Fi Peers + Conversations
    LazyColumn(
      modifier = Modifier.weight(1f).fillMaxWidth(),
      contentPadding = PaddingValues(16.dp),
      verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
      if (uiState.pendingRequests.isNotEmpty()) {
        item(key = "pending_header") {
          Surface(
            shape = MaterialTheme.shapes.medium,
            color = colors.statusWarningBg.copy(alpha = 0.55f),
            border = BorderStroke(1.dp, colors.statusWarning.copy(alpha = 0.5f)),
          ) {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
              Row(
                modifier = Modifier
                  .fillMaxWidth()
                  .clip(MaterialTheme.shapes.small)
                  .clickable { pendingExpanded = !pendingExpanded }
                  .padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
              ) {
                Row(
                  verticalAlignment = Alignment.CenterVertically,
                  horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                  Icon(
                    imageVector = Icons.Rounded.NotificationsActive,
                    contentDescription = null,
                    tint = colors.statusWarning,
                    modifier = Modifier.size(18.dp),
                  )
                  Text(
                    text = strings.pendingRequestsTitle(uiState.pendingRequests.size),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = colors.textPrimary,
                  )
                }
                Icon(
                  imageVector = if (pendingExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                  contentDescription = null,
                  tint = colors.textSecondary,
                )
              }

              AnimatedVisibility(
                visible = pendingExpanded,
                enter = expandVertically() + fadeIn(),
                exit = shrinkVertically() + fadeOut(),
              ) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                  uiState.pendingRequests.forEach { req ->
                    PendingRequestCard(
                      request = req,
                      onAccept = { onAcceptPendingRequest(req.id) },
                      onDecline = { onDeclinePendingRequest(req.id) },
                      onBlock = { onBlockPendingRequest(req.id) },
                    )
                  }
                }
              }
            }
          }
        }
      }

      if (uiState.lanDiscoveredPeers.isNotEmpty()) {
        item(key = "lan_peers_strip") {
          Surface(
            shape = MaterialTheme.shapes.medium,
            color = colors.statusConnectedBg.copy(alpha = 0.55f),
            border = BorderStroke(1.dp, colors.statusConnected.copy(alpha = 0.4f)),
          ) {
            Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)) {
              Row(
                modifier = Modifier
                  .fillMaxWidth()
                  .heightIn(min = 48.dp)
                  .clip(MaterialTheme.shapes.small)
                  .clickable { lanPeersExpanded = !lanPeersExpanded }
                  .padding(vertical = 8.dp)
                  .testTag("lan_peers_dropdown_toggle"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
              ) {
                Row(
                  verticalAlignment = Alignment.CenterVertically,
                  horizontalArrangement = Arrangement.spacedBy(8.dp),
                  modifier = Modifier.weight(1f),
                ) {
                  Icon(
                    imageVector = Icons.Rounded.Wifi,
                    contentDescription = null,
                    tint = colors.statusConnected,
                    modifier = Modifier.size(18.dp),
                  )
                  Text(
                    text = strings.lanPeersTitle(uiState.lanDiscoveredPeers.size),
                    style = MaterialTheme.typography.labelLarge,
                    color = colors.statusConnected,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                  )
                }
                Icon(
                  imageVector = if (lanPeersExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                  contentDescription = strings.lanPeersTitle(uiState.lanDiscoveredPeers.size),
                  tint = colors.statusConnected,
                )
              }

              AnimatedVisibility(
                visible = lanPeersExpanded,
                enter = expandVertically() + fadeIn(),
                exit = shrinkVertically() + fadeOut(),
              ) {
                Column(
                  modifier = Modifier.padding(top = 4.dp, bottom = 6.dp),
                  verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                  uiState.lanDiscoveredPeers.forEach { peer ->
                    Surface(
                      shape = MaterialTheme.shapes.small,
                      color = colors.card.copy(alpha = 0.92f),
                      modifier = Modifier
                        .fillMaxWidth()
                        .clip(MaterialTheme.shapes.small)
                        .clickable { onCallLanPeer(peer) }
                        .testTag("lan_peer_item_${peer.peerId}"),
                    ) {
                      Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                      ) {
                        PeerAvatar(
                          title = peer.displayName,
                          seed = peer.peerId,
                          presence = PresenceStatus.ONLINE,
                          size = 38.dp,
                          borderColor = colors.card,
                        )
                        Text(
                          text = peer.displayName,
                          style = MaterialTheme.typography.titleSmall,
                          color = colors.textPrimary,
                          fontWeight = FontWeight.SemiBold,
                          modifier = Modifier.weight(1f),
                        )
                        Text(
                          text = strings.autoPairShort,
                          style = MaterialTheme.typography.labelMedium,
                          color = colors.statusConnected,
                          fontWeight = FontWeight.Bold,
                        )
                      }
                    }
                  }
                }
              }
            }
          }
        }
      }

      item(key = "conversations_title") {
        Text(
          text = strings.chatsAndSwarmsTitle(filteredConversations.size),
          style = MaterialTheme.typography.labelLarge,
          color = colors.textSecondary,
          modifier = Modifier.padding(top = 4.dp, bottom = 2.dp),
        )
      }

      items(filteredConversations, key = { it.id }) { conv ->
        ConversationRowItem(
          conversation = conv,
          language = uiState.appLanguage,
          isSelected = conv.id == uiState.activeConversationId,
          onClick = { onSelectConversation(conv.id) },
        )
      }

      if (uiState.contacts.isEmpty() && uiState.searchQuery.isBlank()) {
        item(key = "friendly_empty_contacts_cta") {
          Surface(
            shape = MaterialTheme.shapes.large,
            color = colors.cardElevated,
            border = BorderStroke(1.dp, colors.border),
            modifier = Modifier
              .fillMaxWidth()
              .padding(top = 8.dp),
          ) {
            Column(
              modifier = Modifier.padding(20.dp),
              horizontalAlignment = Alignment.CenterHorizontally,
              verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
              Text(
                text = strings.extra.emptyChatsTitle,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = colors.textPrimary,
                textAlign = TextAlign.Center,
              )
              Text(
                text = strings.extra.emptyChatsSubtitle,
                style = MaterialTheme.typography.bodySmall,
                color = colors.textSecondary,
                textAlign = TextAlign.Center,
              )
              OutlinedButton(
                onClick = onOpenAddContact,
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, colors.accentTeal),
                modifier = Modifier.height(48.dp),
              ) {
                Icon(Icons.Rounded.PersonAdd, contentDescription = null, tint = colors.accentTeal, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text(strings.extra.addContactBtn, color = colors.accentTeal, fontWeight = FontWeight.Bold)
              }
            }
          }
        }
      }
    }
  }
}

@Composable
private fun PendingRequestCard(
  request: PendingRequest,
  onAccept: () -> Unit,
  onDecline: () -> Unit,
  onBlock: () -> Unit,
) {
  val colors = MirsalTheme.colors
  val strings = LocalStrings.current

  Surface(
    shape = MaterialTheme.shapes.small,
    color = colors.card,
    border = BorderStroke(1.dp, colors.border),
  ) {
    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        PeerAvatar(
          title = request.fromDisplayName,
          seed = request.fromPeerId,
          presence = PresenceStatus.ONLINE,
          size = 40.dp,
          borderColor = colors.card,
        )
        Column(modifier = Modifier.weight(1f)) {
          Text(
            text = request.fromDisplayName,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
            color = colors.textPrimary,
          )
          Text(
            text = if (request.isCallRequest) strings.callRequestChip else strings.chatRequestChip,
            style = MaterialTheme.typography.labelSmall,
            color = if (request.isCallRequest) colors.accentTeal else colors.accentSky,
          )
        }
      }

      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Button(
          onClick = onAccept,
          colors = ButtonDefaults.buttonColors(containerColor = colors.statusConnected, contentColor = colors.onAccent),
          shape = RoundedCornerShape(12.dp),
          contentPadding = PaddingValues(horizontal = 12.dp),
          modifier = Modifier.weight(1f).height(48.dp).testTag("accept_req_${request.id}"),
        ) {
          Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(18.dp))
          Spacer(modifier = Modifier.width(6.dp))
          Text(strings.acceptBtn, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
        }
        IconButton(
          onClick = onDecline,
          modifier = Modifier.size(48.dp).testTag("decline_req_${request.id}"),
        ) {
          Icon(Icons.Rounded.Close, contentDescription = strings.declineDesc, tint = colors.statusWarning)
        }
        IconButton(
          onClick = onBlock,
          modifier = Modifier.size(48.dp).testTag("block_req_${request.id}"),
        ) {
          Icon(Icons.Rounded.Block, contentDescription = strings.blockDesc, tint = colors.statusError)
        }
      }
    }
  }
}

@Composable
private fun ConversationRowItem(
  conversation: ConversationThread,
  language: AppLanguage,
  isSelected: Boolean,
  onClick: () -> Unit,
) {
  val colors = MirsalTheme.colors
  val strings = LocalStrings.current
  val isGroup = conversation.type == ConversationType.SWARM_GROUP
  val isOnline = conversation.presence == PresenceStatus.ONLINE

  Surface(
    shape = MaterialTheme.shapes.medium,
    color = if (isSelected) colors.cardElevated else colors.card,
    border = BorderStroke(1.dp, if (isSelected) colors.accentTeal.copy(alpha = 0.7f) else colors.border),
    shadowElevation = if (colors.isDark) 0.dp else 1.dp,
    modifier = Modifier
      .fillMaxWidth()
      .clip(MaterialTheme.shapes.medium)
      .clickable(onClick = onClick)
      .testTag("conv_item_${conversation.id}"),
  ) {
    Row(
      modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      PeerAvatar(
        title = conversation.title,
        seed = conversation.peerId.ifBlank { conversation.id },
        presence = if (isGroup) null else conversation.presence,
        isGroup = isGroup,
        size = 50.dp,
        showPresenceDot = !isGroup,
        borderColor = if (isSelected) colors.cardElevated else colors.card,
        presenceDotTestTag = if (isGroup) null else "conv_status_dot_${conversation.id}",
      )

      Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Row(
            modifier = Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
          ) {
            Text(
              text = conversation.title,
              style = MaterialTheme.typography.titleSmall,
              fontWeight = FontWeight.Bold,
              color = colors.textPrimary,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
            if (conversation.isMuted) {
              Icon(
                imageVector = Icons.AutoMirrored.Rounded.VolumeOff,
                contentDescription = strings.mutedDesc,
                tint = colors.textSecondary,
                modifier = Modifier.size(14.dp),
              )
            }
          }
          Text(
            text = formatLocalizedTime(conversation.lastTimestampMillis, language),
            style = MaterialTheme.typography.labelSmall,
            color = if (conversation.unreadCount > 0) colors.accentTeal else colors.textSecondary,
          )
        }

        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Text(
            text = conversation.lastMessagePreview.ifBlank {
              if (isGroup) strings.swarmMembersCount(conversation.members.size) else strings.encryptedDirectSubtitle
            },
            style = MaterialTheme.typography.bodySmall,
            color = colors.textSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
          )
          if (conversation.unreadCount > 0) {
            Surface(
              shape = CircleShape,
              color = colors.unreadBadgeBg,
              modifier = Modifier.padding(start = 8.dp),
            ) {
              Text(
                text = conversation.unreadCount.toString(),
                style = MaterialTheme.typography.labelSmall,
                color = colors.unreadBadgeText,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
              )
            }
          } else if (!isGroup) {
            Text(
              text = if (isOnline) strings.extra.onlineShortLabel else strings.extra.offlineShortLabel,
              style = MaterialTheme.typography.labelSmall,
              color = if (isOnline) colors.statusConnected else colors.textMuted,
              fontWeight = FontWeight.Medium,
            )
          } else {
            Text(
              text = strings.membersShortCount(conversation.members.size),
              style = MaterialTheme.typography.labelSmall,
              color = colors.accentLavender,
            )
          }
        }
      }
    }
  }
}
