package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Hub
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.LinkOff
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Router
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.model.AppLanguage
import com.example.model.ConnectionStatus
import com.example.model.DecentralizedPeer
import com.example.model.IceServerSettings
import com.example.model.NetworkPathType
import com.example.model.SignalingListenerStatus
import com.example.model.SignalingTransportMode
import com.example.model.SignalingUiState
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.LocalStrings
import com.example.ui.theme.MirsalTheme
import com.example.ui.theme.listenerStatusLabel
import com.example.ui.theme.transportModeLabel

@Composable
fun LocalConnectionPanel(
  signaling: SignalingUiState,
  connectionStatus: ConnectionStatus,
  myPeerId: String,
  lanDiscoveredPeers: List<DecentralizedPeer>,
  appLanguage: AppLanguage = AppLanguage.ARABIC,
  onSelectTransport: (SignalingTransportMode) -> Unit,
  onTargetPeerInputChange: (String) -> Unit,
  onCallDecentralizedByInput: () -> Unit,
  onCallLanPeer: (DecentralizedPeer) -> Unit,
  onAddRelayNode: (String, String, (Boolean) -> Unit) -> Unit,
  onToggleRelayNode: (String) -> Unit,
  onRemoveRelayNode: (String) -> Unit,
  onSaveIceSettings: (IceServerSettings) -> Unit,
  onTriggerAutoPair: () -> Unit,
  onWsUrlChange: (String) -> Unit,
  onToggleLocalServer: () -> Unit,
  onConnectWs: () -> Unit,
  onDisconnectWs: () -> Unit,
  onReconnectSignaling: () -> Unit,
  onResetSession: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val clipboard = LocalClipboardManager.current
  var showRelayConfig by remember { mutableStateOf(false) }
  var showNatConfig by remember { mutableStateOf(false) }

  var newRelayUrl by remember { mutableStateOf("") }
  var newRelayLabel by remember { mutableStateOf("") }

  var editStunEnabled by remember(signaling.iceSettings) {
    mutableStateOf(signaling.iceSettings.enablePublicStun)
  }
  var editCustomStun by remember(signaling.iceSettings) {
    mutableStateOf(signaling.iceSettings.customStunUrl)
  }
  var editCustomTurn by remember(signaling.iceSettings) {
    mutableStateOf(signaling.iceSettings.customTurnUrl)
  }
  var editTurnUser by remember(signaling.iceSettings) {
    mutableStateOf(signaling.iceSettings.customTurnUsername)
  }
  var editTurnPass by remember(signaling.iceSettings) {
    mutableStateOf(signaling.iceSettings.customTurnCredential)
  }

  val colors = MirsalTheme.colors
  val strings = LocalStrings.current

  Column(
    modifier = modifier
      .verticalScroll(rememberScrollState())
      .padding(16.dp),
    verticalArrangement = Arrangement.spacedBy(14.dp),
  ) {
    Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.SpaceBetween,
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Column(modifier = Modifier.weight(1f)) {
        Text(
          text = strings.netPanelTitle,
          style = MaterialTheme.typography.titleLarge,
          fontWeight = FontWeight.Bold,
          color = colors.textPrimary,
        )
        Text(
          text = strings.netPanelSubtitle,
          style = MaterialTheme.typography.bodySmall,
          color = colors.textSecondary,
        )
      }
      ConnectionStatusBadge(status = connectionStatus)
    }

    if (signaling.networkPathType != NetworkPathType.UNKNOWN) {
      Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        Text(
          text = strings.activePathLabel,
          style = MaterialTheme.typography.labelSmall,
          color = colors.textSecondary,
        )
        NetworkPathChip(pathType = signaling.networkPathType)
      }
    }

    val (listenerFg, listenerBg) = when (signaling.listenerStatus) {
      SignalingListenerStatus.CONNECTED -> colors.statusConnected to colors.statusConnectedBg
      SignalingListenerStatus.RECONNECTING -> colors.statusWarning to colors.statusWarningBg
      SignalingListenerStatus.DISCONNECTED -> colors.statusError to colors.statusErrorBg
    }
    Surface(
      shape = MaterialTheme.shapes.medium,
      color = colors.card,
      border = BorderStroke(1.dp, listenerFg.copy(alpha = 0.45f)),
      modifier = Modifier
        .fillMaxWidth()
        .testTag("connection_panel_diagnostics_card"),
    ) {
      Column(
        modifier = Modifier.padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
      ) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Row(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.weight(1f),
          ) {
            Surface(
              shape = RoundedCornerShape(50),
              color = listenerBg,
            ) {
              Text(
                text = listenerStatusLabel(signaling.listenerStatus, appLanguage),
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                color = listenerFg,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
              )
            }
            Surface(
              shape = RoundedCornerShape(50),
              color = if (signaling.isNativeBridgeActive) colors.statusConnectedBg else colors.cardElevated,
            ) {
              Text(
                text = if (signaling.isNativeBridgeActive) strings.nativeBridgeActive else strings.nativeBridgeStopped,
                style = MaterialTheme.typography.labelSmall,
                color = if (signaling.isNativeBridgeActive) colors.statusConnected else colors.textSecondary,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
              )
            }
          }
          IconButton(
            onClick = onReconnectSignaling,
            modifier = Modifier.size(48.dp).testTag("panel_reconnect_signaling_button"),
          ) {
            Icon(
              imageVector = Icons.Rounded.Refresh,
              contentDescription = strings.reconnectSignalingBtn,
              tint = colors.accentTeal,
            )
          }
        }
        Text(
          text = signaling.listenerDetailText,
          style = MaterialTheme.typography.bodySmall,
          color = colors.textSecondary,
        )
      }
    }

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
      SignalingTransportMode.entries.forEach { mode ->
        val selected = signaling.transportMode == mode
        val icon = when (mode) {
          SignalingTransportMode.DECENTRALIZED_MESH -> Icons.Rounded.Public
          SignalingTransportMode.LAN_DIRECT -> Icons.Rounded.Wifi
        }
        FilterChip(
          selected = selected,
          onClick = { onSelectTransport(mode) },
          label = {
            Text(
              text = transportModeLabel(mode, appLanguage),
              style = MaterialTheme.typography.labelLarge,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
          },
          leadingIcon = {
            Icon(imageVector = icon, contentDescription = null, modifier = Modifier.size(18.dp))
          },
          colors = FilterChipDefaults.filterChipColors(
            selectedContainerColor = colors.accentTealSurface,
            selectedLabelColor = colors.accentTeal,
            selectedLeadingIconColor = colors.accentTeal,
          ),
          modifier = Modifier
            .fillMaxWidth()
            .testTag("transport_${mode.name.lowercase()}"),
        )
      }
    }

    AnimatedVisibility(visible = !signaling.signalingFeedback.isNullOrBlank()) {
      Surface(
        shape = MaterialTheme.shapes.small,
        color = colors.accentSkySurface,
        border = BorderStroke(1.dp, colors.accentSky.copy(alpha = 0.4f)),
        modifier = Modifier.fillMaxWidth(),
      ) {
        Text(
          text = signaling.signalingFeedback.orEmpty(),
          style = MaterialTheme.typography.bodySmall,
          color = colors.accentSky,
          modifier = Modifier.padding(10.dp),
        )
      }
    }

    when (signaling.transportMode) {
      SignalingTransportMode.DECENTRALIZED_MESH -> {
        Surface(
          shape = MaterialTheme.shapes.medium,
          color = colors.card,
          border = BorderStroke(1.dp, colors.border),
        ) {
          Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
          ) {
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Text(
                text = strings.callByPeerIdTitle,
                style = MaterialTheme.typography.titleMedium,
                color = colors.textPrimary,
              )
              Surface(
                shape = RoundedCornerShape(50),
                color = if (signaling.connectedRelayCount > 0) colors.statusConnectedBg else colors.cardElevated,
              ) {
                Text(
                  text = strings.connectedRelaysChip(signaling.connectedRelayCount, signaling.relayNodes.count { it.isEnabled }),
                  style = MaterialTheme.typography.labelSmall,
                  color = if (signaling.connectedRelayCount > 0) colors.statusConnected else colors.textSecondary,
                  modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                )
              }
            }

            Text(
              text = strings.myPeerIdPrefix(myPeerId),
              fontFamily = JetBrainsMonoFamily,
              style = MaterialTheme.typography.bodySmall,
              color = colors.accentTeal,
            )

            OutlinedTextField(
              value = signaling.targetPeerIdInput,
              onValueChange = onTargetPeerInputChange,
              label = { Text(strings.targetPeerInputLabel) },
              placeholder = { Text(strings.targetPeerInputPlaceholder) },
              textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMonoFamily),
              maxLines = 2,
              colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = colors.accentTeal,
                unfocusedBorderColor = colors.border,
              ),
              modifier = Modifier
                .fillMaxWidth()
                .testTag("target_peer_id_input"),
            )

            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              OutlinedButton(
                onClick = { clipboard.getText()?.text?.let(onTargetPeerInputChange) },
                border = BorderStroke(1.dp, colors.border),
                modifier = Modifier.height(48.dp),
              ) {
                Icon(Icons.Rounded.ContentPaste, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text(strings.pasteBtn)
              }
              Button(
                onClick = onCallDecentralizedByInput,
                enabled = signaling.targetPeerIdInput.isNotBlank(),
                colors = ButtonDefaults.buttonColors(
                  containerColor = colors.accentTeal,
                  contentColor = colors.onAccent,
                ),
                modifier = Modifier
                  .weight(1f)
                  .height(48.dp)
                  .testTag("call_decentralized_peer_button"),
              ) {
                androidx.compose.runtime.CompositionLocalProvider(
                  androidx.compose.ui.platform.LocalLayoutDirection provides androidx.compose.ui.unit.LayoutDirection.Ltr
                ) {
                  Icon(Icons.Rounded.Call, contentDescription = null, modifier = Modifier.size(18.dp))
                }
                Spacer(modifier = Modifier.width(6.dp))
                Text(strings.callPeerBtn, fontWeight = FontWeight.Bold)
              }
            }
          }
        }

        Surface(
          shape = MaterialTheme.shapes.medium,
          color = colors.card,
          border = BorderStroke(1.dp, colors.border),
        ) {
          Column(modifier = Modifier.padding(12.dp)) {
            Row(
              modifier = Modifier
                .fillMaxWidth()
                .clip(MaterialTheme.shapes.small)
                .clickable { showRelayConfig = !showRelayConfig }
                .padding(vertical = 4.dp),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
              ) {
                Icon(Icons.Rounded.Hub, contentDescription = null, tint = colors.accentSky, modifier = Modifier.size(18.dp))
                Text(
                  text = strings.relayNodesTitle(signaling.relayNodes.size),
                  style = MaterialTheme.typography.labelLarge,
                  color = colors.textPrimary,
                )
              }
              Icon(
                imageVector = if (showRelayConfig) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                contentDescription = null,
                tint = colors.textSecondary,
              )
            }

            AnimatedVisibility(visible = showRelayConfig) {
              Column(
                modifier = Modifier.padding(top = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
              ) {
                signaling.relayNodes.forEach { node ->
                  Surface(
                    shape = MaterialTheme.shapes.small,
                    color = colors.cardElevated,
                    border = BorderStroke(1.dp, colors.divider),
                  ) {
                    Row(
                      modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                      verticalAlignment = Alignment.CenterVertically,
                      horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                      Column(modifier = Modifier.weight(1f)) {
                        Text(node.label, style = MaterialTheme.typography.labelMedium, color = colors.textPrimary)
                        Text(
                          text = node.url,
                          fontFamily = JetBrainsMonoFamily,
                          style = MaterialTheme.typography.labelSmall,
                          color = if (node.isConnected) colors.statusConnected else colors.textSecondary,
                          maxLines = 1,
                          overflow = TextOverflow.Ellipsis,
                        )
                      }
                      Switch(
                        checked = node.isEnabled,
                        onCheckedChange = { onToggleRelayNode(node.url) },
                        colors = SwitchDefaults.colors(
                          checkedThumbColor = colors.onAccent,
                          checkedTrackColor = colors.accentTeal,
                        ),
                      )
                      if (signaling.relayNodes.size > 1) {
                        IconButton(
                          onClick = { onRemoveRelayNode(node.url) },
                          modifier = Modifier.size(36.dp),
                        ) {
                          Icon(Icons.Rounded.DeleteOutline, contentDescription = null, tint = colors.statusError)
                        }
                      }
                    }
                  }
                }

                OutlinedTextField(
                  value = newRelayUrl,
                  onValueChange = { newRelayUrl = it },
                  label = { Text(strings.addRelayLabel) },
                  textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMonoFamily),
                  singleLine = true,
                  modifier = Modifier.fillMaxWidth(),
                )
                Row(
                  modifier = Modifier.fillMaxWidth(),
                  horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                  OutlinedTextField(
                    value = newRelayLabel,
                    onValueChange = { newRelayLabel = it },
                    label = { Text(strings.relayNameLabel) },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                  )
                  Button(
                    onClick = {
                      onAddRelayNode(newRelayUrl, newRelayLabel) { ok ->
                        if (ok) {
                          newRelayUrl = ""
                          newRelayLabel = ""
                        }
                      }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = colors.accentSky, contentColor = colors.onAccent),
                    modifier = Modifier.height(54.dp),
                  ) {
                    Icon(Icons.Rounded.Add, contentDescription = strings.addBtn)
                  }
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
          Column(modifier = Modifier.padding(12.dp)) {
            Row(
              modifier = Modifier
                .fillMaxWidth()
                .clip(MaterialTheme.shapes.small)
                .clickable { showNatConfig = !showNatConfig }
                .padding(vertical = 4.dp),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
              ) {
                Icon(Icons.Rounded.Router, contentDescription = null, tint = colors.accentTeal, modifier = Modifier.size(18.dp))
                Text(strings.stunTurnTitle, style = MaterialTheme.typography.labelLarge, color = colors.textPrimary)
              }
              Icon(
                imageVector = if (showNatConfig) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                contentDescription = null,
                tint = colors.textSecondary,
              )
            }

            AnimatedVisibility(visible = showNatConfig) {
              Column(
                modifier = Modifier.padding(top = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
              ) {
                Row(
                  modifier = Modifier.fillMaxWidth(),
                  horizontalArrangement = Arrangement.SpaceBetween,
                  verticalAlignment = Alignment.CenterVertically,
                ) {
                  Text(strings.enablePublicStunLabel, style = MaterialTheme.typography.bodySmall, color = colors.textPrimary)
                  Switch(
                    checked = editStunEnabled,
                    onCheckedChange = { editStunEnabled = it },
                    colors = SwitchDefaults.colors(checkedThumbColor = colors.onAccent, checkedTrackColor = colors.accentTeal),
                  )
                }
                OutlinedTextField(
                  value = editCustomStun,
                  onValueChange = { editCustomStun = it },
                  label = { Text(strings.customStunLabel) },
                  placeholder = { Text("stun:stun.example.org:3478") },
                  textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMonoFamily),
                  singleLine = true,
                  modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                  value = editCustomTurn,
                  onValueChange = { editCustomTurn = it },
                  label = { Text(strings.customTurnLabel) },
                  placeholder = { Text("turn:turn.example.org:3478") },
                  textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMonoFamily),
                  singleLine = true,
                  modifier = Modifier.fillMaxWidth(),
                )
                Row(
                  modifier = Modifier.fillMaxWidth(),
                  horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                  OutlinedTextField(
                    value = editTurnUser,
                    onValueChange = { editTurnUser = it },
                    label = { Text(strings.turnUserLabel) },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                  )
                  OutlinedTextField(
                    value = editTurnPass,
                    onValueChange = { editTurnPass = it },
                    label = { Text(strings.turnPassLabel) },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                  )
                }
                Button(
                  onClick = {
                    onSaveIceSettings(
                      IceServerSettings(
                        enablePublicStun = editStunEnabled,
                        customStunUrl = editCustomStun,
                        customTurnUrl = editCustomTurn,
                        customTurnUsername = editTurnUser,
                        customTurnCredential = editTurnPass,
                      )
                    )
                  },
                  colors = ButtonDefaults.buttonColors(containerColor = colors.accentTeal, contentColor = colors.onAccent),
                  modifier = Modifier.fillMaxWidth().height(48.dp),
                ) {
                  Text(strings.saveNatBtn, fontWeight = FontWeight.Bold)
                }
              }
            }
          }
        }
      }

      SignalingTransportMode.LAN_DIRECT -> {
        Surface(
          shape = MaterialTheme.shapes.medium,
          color = colors.card,
          border = BorderStroke(1.dp, colors.border),
        ) {
          Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            Text(
              text = strings.lanDiscoveredTitle(lanDiscoveredPeers.size),
              style = MaterialTheme.typography.titleMedium,
              color = colors.textPrimary,
            )
            if (lanDiscoveredPeers.isEmpty()) {
              Text(
                text = strings.lanEmptyHint,
                style = MaterialTheme.typography.bodySmall,
                color = colors.textSecondary,
              )
            } else {
              lanDiscoveredPeers.forEach { peer ->
                Row(
                  modifier = Modifier
                    .fillMaxWidth()
                    .clip(MaterialTheme.shapes.small)
                    .background(colors.cardElevated)
                    .padding(10.dp),
                  verticalAlignment = Alignment.CenterVertically,
                  horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                  Column(modifier = Modifier.weight(1f)) {
                    Text(peer.displayName, style = MaterialTheme.typography.labelLarge, color = colors.textPrimary)
                    Text(
                      text = "${peer.lastKnownLanIp.orEmpty()}:${peer.lanWsPort}",
                      fontFamily = JetBrainsMonoFamily,
                      style = MaterialTheme.typography.labelSmall,
                      color = colors.statusConnected,
                    )
                  }
                  Button(
                    onClick = { onCallLanPeer(peer) },
                    colors = ButtonDefaults.buttonColors(containerColor = colors.statusConnected, contentColor = colors.onAccent),
                    modifier = Modifier.height(40.dp),
                  ) {
                    Text(strings.directPairBtn, fontWeight = FontWeight.Bold)
                  }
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
          Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
          ) {
            Row(
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              Icon(Icons.Rounded.Wifi, contentDescription = null, tint = colors.accentTeal)
              Text(
                text = strings.localServerTitle,
                style = MaterialTheme.typography.titleMedium,
                color = colors.textPrimary,
              )
            }
            val hostUrl = "ws://${signaling.localLanIp}:${signaling.localServerPort}"
            Surface(
              shape = MaterialTheme.shapes.small,
              color = colors.cardElevated,
              border = BorderStroke(1.dp, colors.divider),
            ) {
              Row(
                modifier = Modifier
                  .fillMaxWidth()
                  .padding(horizontal = 12.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
              ) {
                Text(
                  text = hostUrl,
                  fontFamily = JetBrainsMonoFamily,
                  style = MaterialTheme.typography.bodyMedium,
                  color = colors.accentTeal,
                )
                TextButton(
                  onClick = { clipboard.setText(AnnotatedString(hostUrl)) },
                ) {
                  Icon(Icons.Rounded.ContentCopy, contentDescription = strings.copyShortBtn, modifier = Modifier.size(16.dp))
                  Spacer(modifier = Modifier.width(4.dp))
                  Text(strings.copyShortBtn)
                }
              }
            }
            Button(
              onClick = onToggleLocalServer,
              colors = ButtonDefaults.buttonColors(
                containerColor = if (signaling.isLocalServerRunning) colors.statusError else colors.accentTeal,
                contentColor = colors.onAccent,
              ),
              modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .testTag("toggle_ws_server_button"),
            ) {
              Text(
                text = if (signaling.isLocalServerRunning) strings.stopLocalServerBtn else strings.startLocalServerBtn,
                fontWeight = FontWeight.Bold,
              )
            }
          }
        }

        Surface(
          shape = MaterialTheme.shapes.medium,
          color = colors.card,
          border = BorderStroke(1.dp, colors.border),
        ) {
          Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
          ) {
            Text(
              text = strings.directWsTitle,
              style = MaterialTheme.typography.titleMedium,
              color = colors.textPrimary,
            )
            OutlinedTextField(
              value = signaling.wsServerUrlInput,
              onValueChange = onWsUrlChange,
              label = { Text(strings.wsServerUrlLabel) },
              placeholder = { Text("ws://192.168.1.10:8765") },
              textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = JetBrainsMonoFamily),
              singleLine = true,
              colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = colors.accentSky,
                unfocusedBorderColor = colors.border,
              ),
              modifier = Modifier
                .fillMaxWidth()
                .testTag("ws_url_input"),
            )

            Surface(
              shape = RoundedCornerShape(8.dp),
              color = if (signaling.isWsConnected) colors.statusConnectedBg else colors.cardElevated,
            ) {
              Text(
                text = signaling.wsStatusText,
                style = MaterialTheme.typography.bodySmall,
                color = if (signaling.isWsConnected) colors.statusConnected else colors.textSecondary,
                modifier = Modifier
                  .fillMaxWidth()
                  .padding(horizontal = 10.dp, vertical = 8.dp),
              )
            }

            Button(
              onClick = if (signaling.isWsConnected) onDisconnectWs else onConnectWs,
              colors = ButtonDefaults.buttonColors(
                containerColor = if (signaling.isWsConnected) colors.statusError else colors.accentSky,
                contentColor = colors.onAccent,
              ),
              modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .testTag("connect_ws_button"),
            ) {
              Icon(
                imageVector = if (signaling.isWsConnected) Icons.Rounded.LinkOff else Icons.Rounded.Link,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
              )
              Spacer(modifier = Modifier.width(6.dp))
              Text(
                text = if (signaling.isWsConnected) strings.disconnectWsBtn else strings.connectWsBtn,
                fontWeight = FontWeight.Bold,
              )
            }

            if (signaling.isWsConnected) {
              Button(
                onClick = onTriggerAutoPair,
                colors = ButtonDefaults.buttonColors(
                  containerColor = colors.accentTeal,
                  contentColor = colors.onAccent,
                ),
                modifier = Modifier
                  .fillMaxWidth()
                  .height(48.dp),
              ) {
                Text(strings.autoPairNowBtn, fontWeight = FontWeight.Bold)
              }
            }
          }
        }
      }
    }

    HorizontalDivider(color = colors.divider)

    OutlinedButton(
      onClick = onResetSession,
      border = BorderStroke(1.dp, colors.statusError.copy(alpha = 0.45f)),
      modifier = Modifier
        .fillMaxWidth()
        .height(48.dp)
        .testTag("reset_webrtc_button"),
    ) {
      Icon(
        imageVector = Icons.Rounded.Refresh,
        contentDescription = null,
        tint = colors.statusError,
        modifier = Modifier.size(18.dp),
      )
      Spacer(modifier = Modifier.width(8.dp))
      Text(strings.resetSessionBtn, color = colors.statusError)
    }
  }
}
