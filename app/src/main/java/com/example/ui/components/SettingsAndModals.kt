package com.example.ui.components

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.Hub
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material.icons.rounded.RadioButtonChecked
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.BuildConfig
import com.example.crypto.AppLockPinHasher
import com.example.model.AppLanguage
import com.example.model.AppThemeMode
import com.example.model.MediaDeviceItem
import com.example.model.MirsalUiState
import com.example.model.SettingsTab
import com.example.model.SignalingListenerStatus
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.LocalStrings
import com.example.ui.theme.MirsalTheme
import com.example.ui.theme.listenerStatusLabel
import com.example.ui.theme.settingsTabLabel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsModal(
  uiState: MirsalUiState,
  onSelectTab: (SettingsTab) -> Unit,
  onSaveProfile: (String, String) -> Unit,
  onUpdateProfilePicture: (Uri) -> Unit = {},
  onSetAppLanguage: (AppLanguage) -> Unit,
  onSetThemeMode: (AppThemeMode) -> Unit,
  onOpenQr: () -> Unit,
  onExportBackup: () -> Unit,
  onImportBackup: () -> Unit,
  onRegenerateIdentity: () -> Unit,
  onLockRoom: () -> Unit,
  onRefreshMediaDevices: () -> Unit,
  onSelectAudioInput: (String) -> Unit,
  onSelectAudioOutput: (String) -> Unit,
  onSelectVideoInput: (String) -> Unit,
  onToggleStrictAuthorizedOnly: (Boolean) -> Unit,
  onConfigureAppLock: (Boolean, String?) -> Unit = { _, _ -> },
  onOpenSubscribersModal: () -> Unit,
  onUnblockPeer: (String) -> Unit,
  onOpenConnectionPanel: () -> Unit,
  onToggleMessageAlerts: (Boolean) -> Unit,
  onToggleCallAlerts: (Boolean) -> Unit,
  onToggleVibration: (Boolean) -> Unit,
  onRequestNotificationPermission: () -> Unit,
  onOpenSystemNotificationSettings: () -> Unit,
  onOpenOverlayPermissionSettings: () -> Unit = {},
  onOpenFullScreenIntentSettings: () -> Unit = {},
  onTestNotification: () -> Unit,
  onReconnectSignaling: () -> Unit,
  onSimulatePendingRequest: () -> Unit = {},
  onDismiss: () -> Unit,
) {
  val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
  val clipboard = LocalClipboardManager.current
  var editName by remember(uiState.displayName) { mutableStateOf(uiState.displayName) }
  var editAlias by remember(uiState.alias) { mutableStateOf(uiState.alias) }
  var savedToast by remember { mutableStateOf(false) }
  var showAdvancedIdentity by rememberSaveable { mutableStateOf(false) }
  var showAdvancedNetwork by rememberSaveable { mutableStateOf(false) }
  var showPinSetupDialog by rememberSaveable { mutableStateOf(false) }
  var pinDraft by rememberSaveable { mutableStateOf("") }
  var pinConfirmDraft by rememberSaveable { mutableStateOf("") }
  var pinSetupError by rememberSaveable { mutableStateOf<String?>(null) }
  val photoPickerLauncher = rememberLauncherForActivityResult(
    contract = ActivityResultContracts.PickVisualMedia(),
  ) { uri ->
    if (uri != null) {
      onUpdateProfilePicture(uri)
    }
  }

  val colors = MirsalTheme.colors
  val strings = LocalStrings.current

  ModalBottomSheet(
    onDismissRequest = onDismiss,
    sheetState = sheetState,
    containerColor = colors.surface,
    contentColor = colors.textPrimary,
  ) {
    Column(
      modifier = Modifier
        .fillMaxWidth()
        .navigationBarsPadding()
        .padding(horizontal = 18.dp)
        .padding(bottom = 22.dp),
      verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      Text(strings.settingsTitle, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = colors.textPrimary)

      PrimaryScrollableTabRow(
        selectedTabIndex = uiState.activeSettingsTab.ordinal,
        containerColor = colors.cardElevated,
        contentColor = colors.accentTeal,
        edgePadding = 4.dp,
      ) {
        SettingsTab.entries.forEach { tab ->
          Tab(
            selected = uiState.activeSettingsTab == tab,
            onClick = { onSelectTab(tab) },
            text = {
              Text(
                text = settingsTabLabel(tab, uiState.appLanguage),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.labelMedium,
              )
            },
            modifier = Modifier.testTag("settings_tab_${tab.name.lowercase()}"),
          )
        }
      }

      Column(
        modifier = Modifier
          .fillMaxWidth()
          .height(440.dp)
          .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp),
      ) {
        when (uiState.activeSettingsTab) {
          SettingsTab.ACCOUNT -> {
            // Circular Profile Avatar with Camera Picker Badge
            Surface(
              shape = MaterialTheme.shapes.medium,
              color = colors.card,
              border = BorderStroke(1.dp, colors.border),
              modifier = Modifier.fillMaxWidth(),
            ) {
              Row(
                modifier = Modifier
                  .fillMaxWidth()
                  .padding(14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
              ) {
                Box(
                  modifier = Modifier
                    .size(84.dp)
                    .clip(CircleShape)
                    .clickable {
                      photoPickerLauncher.launch(
                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                      )
                    }
                    .testTag("settings_profile_avatar_picker"),
                ) {
                  PeerAvatar(
                    title = uiState.displayName.ifBlank { strings.defaultUserName },
                    seed = uiState.myPeerId,
                    imageUri = uiState.profileImageUri,
                    presence = null,
                    isGroup = false,
                    size = 84.dp,
                    showPresenceDot = false,
                    borderColor = colors.card,
                  )
                  Surface(
                    shape = CircleShape,
                    color = colors.accentTeal,
                    border = BorderStroke(2.dp, colors.card),
                    modifier = Modifier
                      .align(Alignment.BottomEnd)
                      .size(28.dp),
                  ) {
                    Box(contentAlignment = Alignment.Center) {
                      Icon(
                        imageVector = Icons.Rounded.PhotoCamera,
                        contentDescription = strings.extra.changeProfilePhotoDesc,
                        tint = colors.onAccent,
                        modifier = Modifier.size(15.dp),
                      )
                    }
                  }
                }
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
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
                      style = MaterialTheme.typography.labelMedium,
                      color = colors.accentLavender,
                      maxLines = 1,
                      overflow = TextOverflow.Ellipsis,
                    )
                  }
                  Text(
                    text = strings.extra.changeProfilePhotoDesc,
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.accentTeal,
                  )
                }
              }
            }

            // Appearance (Day / Night) & Language (Arabic / English)
            Surface(
              shape = MaterialTheme.shapes.medium,
              color = colors.card,
              border = BorderStroke(1.dp, colors.border),
            ) {
              Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                  text = strings.themeSectionTitle,
                  style = MaterialTheme.typography.titleSmall,
                  fontWeight = FontWeight.Bold,
                  color = colors.accentTeal,
                )

                // Theme Toggle Pills
                Row(
                  modifier = Modifier.fillMaxWidth(),
                  horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                  val darkSelected = uiState.themeMode == AppThemeMode.DARK
                  Surface(
                    shape = MaterialTheme.shapes.small,
                    color = if (darkSelected) colors.accentTealSurface else colors.cardElevated,
                    border = BorderStroke(1.dp, if (darkSelected) colors.accentTeal else colors.border),
                    modifier = Modifier
                      .weight(1f)
                      .height(46.dp)
                      .clip(MaterialTheme.shapes.small)
                      .clickable { onSetThemeMode(AppThemeMode.DARK) }
                      .testTag("settings_theme_dark"),
                  ) {
                    Row(
                      modifier = Modifier.padding(horizontal = 10.dp),
                      verticalAlignment = Alignment.CenterVertically,
                      horizontalArrangement = Arrangement.Center,
                    ) {
                      Icon(
                        Icons.Rounded.DarkMode,
                        contentDescription = null,
                        tint = if (darkSelected) colors.accentTeal else colors.textSecondary,
                        modifier = Modifier.size(18.dp),
                      )
                      Spacer(modifier = Modifier.width(6.dp))
                      Text(
                        text = strings.darkModeLabel,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = if (darkSelected) FontWeight.Bold else FontWeight.Medium,
                        color = if (darkSelected) colors.accentTeal else colors.textPrimary,
                      )
                    }
                  }

                  val lightSelected = uiState.themeMode == AppThemeMode.LIGHT
                  Surface(
                    shape = MaterialTheme.shapes.small,
                    color = if (lightSelected) colors.accentTealSurface else colors.cardElevated,
                    border = BorderStroke(1.dp, if (lightSelected) colors.accentTeal else colors.border),
                    modifier = Modifier
                      .weight(1f)
                      .height(46.dp)
                      .clip(MaterialTheme.shapes.small)
                      .clickable { onSetThemeMode(AppThemeMode.LIGHT) }
                      .testTag("settings_theme_light"),
                  ) {
                    Row(
                      modifier = Modifier.padding(horizontal = 10.dp),
                      verticalAlignment = Alignment.CenterVertically,
                      horizontalArrangement = Arrangement.Center,
                    ) {
                      Icon(
                        Icons.Rounded.LightMode,
                        contentDescription = null,
                        tint = if (lightSelected) colors.accentTeal else colors.textSecondary,
                        modifier = Modifier.size(18.dp),
                      )
                      Spacer(modifier = Modifier.width(6.dp))
                      Text(
                        text = strings.lightModeLabel,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = if (lightSelected) FontWeight.Bold else FontWeight.Medium,
                        color = if (lightSelected) colors.accentTeal else colors.textPrimary,
                      )
                    }
                  }
                }

                // Language Toggle Pills
                Row(
                  modifier = Modifier.fillMaxWidth(),
                  horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                  val arSelected = uiState.appLanguage == AppLanguage.ARABIC
                  Surface(
                    shape = MaterialTheme.shapes.small,
                    color = if (arSelected) colors.accentSkySurface else colors.cardElevated,
                    border = BorderStroke(1.dp, if (arSelected) colors.accentSky else colors.border),
                    modifier = Modifier
                      .weight(1f)
                      .height(46.dp)
                      .clip(MaterialTheme.shapes.small)
                      .clickable { onSetAppLanguage(AppLanguage.ARABIC) }
                      .testTag("settings_lang_arabic"),
                  ) {
                    Row(
                      modifier = Modifier.padding(horizontal = 10.dp),
                      verticalAlignment = Alignment.CenterVertically,
                      horizontalArrangement = Arrangement.Center,
                    ) {
                      Icon(
                        Icons.Rounded.Language,
                        contentDescription = null,
                        tint = if (arSelected) colors.accentSky else colors.textSecondary,
                        modifier = Modifier.size(18.dp),
                      )
                      Spacer(modifier = Modifier.width(6.dp))
                      Text(
                        text = strings.arabicName,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = if (arSelected) FontWeight.Bold else FontWeight.Medium,
                        color = if (arSelected) colors.accentSky else colors.textPrimary,
                      )
                    }
                  }

                  val enSelected = uiState.appLanguage == AppLanguage.ENGLISH
                  Surface(
                    shape = MaterialTheme.shapes.small,
                    color = if (enSelected) colors.accentSkySurface else colors.cardElevated,
                    border = BorderStroke(1.dp, if (enSelected) colors.accentSky else colors.border),
                    modifier = Modifier
                      .weight(1f)
                      .height(46.dp)
                      .clip(MaterialTheme.shapes.small)
                      .clickable { onSetAppLanguage(AppLanguage.ENGLISH) }
                      .testTag("settings_lang_english"),
                  ) {
                    Row(
                      modifier = Modifier.padding(horizontal = 10.dp),
                      verticalAlignment = Alignment.CenterVertically,
                      horizontalArrangement = Arrangement.Center,
                    ) {
                      Icon(
                        Icons.Rounded.Language,
                        contentDescription = null,
                        tint = if (enSelected) colors.accentSky else colors.textSecondary,
                        modifier = Modifier.size(18.dp),
                      )
                      Spacer(modifier = Modifier.width(6.dp))
                      Text(
                        text = strings.englishName,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = if (enSelected) FontWeight.Bold else FontWeight.Medium,
                        color = if (enSelected) colors.accentSky else colors.textPrimary,
                      )
                    }
                  }
                }
              }
            }

            OutlinedTextField(
              value = editName,
              onValueChange = { editName = it; savedToast = false },
              label = { Text(strings.displayNameLabel) },
              singleLine = true,
              modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
              value = editAlias,
              onValueChange = { editAlias = it; savedToast = false },
              label = { Text(strings.aliasLabel) },
              singleLine = true,
              modifier = Modifier.fillMaxWidth(),
            )
            Button(
              onClick = {
                onSaveProfile(editName, editAlias)
                savedToast = true
              },
              colors = ButtonDefaults.buttonColors(containerColor = colors.accentTeal, contentColor = colors.onAccent),
              shape = RoundedCornerShape(16.dp),
              modifier = Modifier.fillMaxWidth().height(48.dp),
            ) {
              Icon(Icons.Rounded.Save, contentDescription = null, modifier = Modifier.size(18.dp))
              Spacer(modifier = Modifier.width(6.dp))
              Text(if (savedToast) strings.saveChangesSaved else strings.saveAccountBtn, fontWeight = FontWeight.Bold)
            }

            OutlinedButton(
              onClick = onOpenQr,
              shape = RoundedCornerShape(16.dp),
              modifier = Modifier.fillMaxWidth().height(48.dp),
            ) {
              Icon(Icons.Rounded.QrCode2, contentDescription = null, tint = colors.accentSky, modifier = Modifier.size(18.dp))
              Spacer(modifier = Modifier.width(6.dp))
              Text(strings.qrCardBtn)
            }

            // Collapsible Advanced Identity & Backup section (hidden by default)
            Surface(
              shape = MaterialTheme.shapes.medium,
              color = colors.card,
              border = BorderStroke(1.dp, colors.border),
              modifier = Modifier
                .fillMaxWidth()
                .clip(MaterialTheme.shapes.medium)
                .clickable { showAdvancedIdentity = !showAdvancedIdentity }
                .testTag("advanced_identity_toggle"),
            ) {
              Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                  modifier = Modifier.fillMaxWidth(),
                  horizontalArrangement = Arrangement.SpaceBetween,
                  verticalAlignment = Alignment.CenterVertically,
                ) {
                  Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                  ) {
                    Icon(Icons.Rounded.Tune, contentDescription = null, tint = colors.textSecondary, modifier = Modifier.size(18.dp))
                    Column {
                      Text(strings.extra.advancedIdentityTitle, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = colors.textPrimary)
                      Text(strings.extra.advancedIdentitySubtitle, style = MaterialTheme.typography.labelSmall, color = colors.textSecondary)
                    }
                  }
                  Icon(
                    imageVector = if (showAdvancedIdentity) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                    contentDescription = null,
                    tint = colors.textSecondary,
                  )
                }

                AnimatedVisibility(
                  visible = showAdvancedIdentity,
                  enter = expandVertically() + fadeIn(),
                  exit = shrinkVertically() + fadeOut(),
                ) {
                  Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Surface(
                      shape = MaterialTheme.shapes.small,
                      color = colors.cardElevated,
                      border = BorderStroke(1.dp, colors.border),
                    ) {
                      Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(strings.fullPeerIdLabel, style = MaterialTheme.typography.labelSmall, color = colors.accentTeal)
                        Text(
                          text = uiState.myPeerId,
                          fontFamily = JetBrainsMonoFamily,
                          style = MaterialTheme.typography.bodySmall,
                          color = colors.textPrimary,
                        )
                        OutlinedButton(
                          onClick = { clipboard.setText(AnnotatedString(uiState.myPeerId)) },
                          modifier = Modifier.fillMaxWidth().height(48.dp),
                        ) {
                          Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                          Spacer(modifier = Modifier.width(4.dp))
                          Text(strings.copyFullIdBtn)
                        }
                      }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                      OutlinedButton(
                        onClick = onExportBackup,
                        modifier = Modifier.weight(1f).height(48.dp).testTag("export_backup_button"),
                      ) {
                        Icon(Icons.Rounded.Download, contentDescription = null, tint = colors.accentTeal, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(strings.exportJsonBtn)
                      }
                      OutlinedButton(
                        onClick = onImportBackup,
                        modifier = Modifier.weight(1f).height(48.dp).testTag("import_backup_button"),
                      ) {
                        Icon(Icons.Rounded.UploadFile, contentDescription = null, tint = colors.accentSky, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(strings.importJsonBtn)
                      }
                    }

                    OutlinedButton(
                      onClick = onRegenerateIdentity,
                      border = BorderStroke(1.dp, colors.border),
                      modifier = Modifier.fillMaxWidth().height(48.dp),
                    ) {
                      Icon(Icons.Rounded.Refresh, contentDescription = null, tint = colors.accentSky)
                      Spacer(modifier = Modifier.width(8.dp))
                      Text(strings.regenerateIdBtn)
                    }
                  }
                }
              }
            }

            OutlinedButton(
              onClick = onLockRoom,
              border = BorderStroke(1.dp, colors.statusError.copy(alpha = 0.5f)),
              shape = RoundedCornerShape(16.dp),
              modifier = Modifier.fillMaxWidth().height(48.dp).testTag("settings_lock_room_button"),
            ) {
              Icon(Icons.Rounded.Lock, contentDescription = null, tint = colors.statusError)
              Spacer(modifier = Modifier.width(8.dp))
              Text(strings.lockRoomBtn, color = colors.statusError)
            }
          }

          SettingsTab.NOTIFICATIONS -> {
            NotificationsSettingsSection(
              settings = uiState.notificationSettings,
              onToggleMessageAlerts = onToggleMessageAlerts,
              onToggleCallAlerts = onToggleCallAlerts,
              onToggleVibration = onToggleVibration,
              onRequestNotificationPermission = onRequestNotificationPermission,
              onOpenSystemNotificationSettings = onOpenSystemNotificationSettings,
              onOpenOverlayPermissionSettings = onOpenOverlayPermissionSettings,
              onOpenFullScreenIntentSettings = onOpenFullScreenIntentSettings,
              onTestNotification = onTestNotification,
              statusNotice = uiState.statusBannerMessage,
            )
          }

          SettingsTab.MEDIA -> {
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Text(strings.mediaDiscoveryTitle, style = MaterialTheme.typography.labelLarge, color = colors.textPrimary)
              TextButton(onClick = onRefreshMediaDevices) {
                Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(4.dp))
                Text(strings.refreshBtn)
              }
            }

            DeviceSelectorGroup(
              title = strings.micInputTitle,
              items = uiState.mediaDevices.audioInputs,
              selectedId = uiState.mediaDevices.selectedAudioInputId,
              onSelect = onSelectAudioInput,
            )
            DeviceSelectorGroup(
              title = strings.speakerOutputTitle,
              items = uiState.mediaDevices.audioOutputs,
              selectedId = uiState.mediaDevices.selectedAudioOutputId,
              onSelect = onSelectAudioOutput,
            )
            DeviceSelectorGroup(
              title = strings.cameraInputTitle,
              items = uiState.mediaDevices.videoInputs,
              selectedId = uiState.mediaDevices.selectedVideoInputId,
              onSelect = onSelectVideoInput,
            )
          }

          SettingsTab.NETWORK_PRIVACY -> {
            // App Lock (Biometric + PIN) card
            Surface(
              shape = MaterialTheme.shapes.medium,
              color = colors.card,
              border = BorderStroke(1.dp, if (uiState.appLockEnabled) colors.accentTeal.copy(alpha = 0.55f) else colors.border),
            ) {
              Column(
                modifier = Modifier.fillMaxWidth().padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
              ) {
                Row(
                  modifier = Modifier.fillMaxWidth(),
                  horizontalArrangement = Arrangement.SpaceBetween,
                  verticalAlignment = Alignment.CenterVertically,
                ) {
                  Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                      Icon(Icons.Rounded.Fingerprint, contentDescription = null, tint = colors.accentTeal, modifier = Modifier.size(18.dp))
                      Text(strings.extra.appLockTitle, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = colors.textPrimary)
                    }
                    Text(
                      text = strings.extra.appLockSubtitle,
                      style = MaterialTheme.typography.bodySmall,
                      color = colors.textSecondary,
                    )
                  }
                  Switch(
                    checked = uiState.appLockEnabled,
                    onCheckedChange = { enable ->
                      if (enable) {
                        if (uiState.hasAppLockPin) {
                          onConfigureAppLock(true, null)
                        } else {
                          pinDraft = ""
                          pinConfirmDraft = ""
                          pinSetupError = null
                          showPinSetupDialog = true
                        }
                      } else {
                        onConfigureAppLock(false, null)
                      }
                    },
                    colors = SwitchDefaults.colors(checkedThumbColor = colors.onAccent, checkedTrackColor = colors.accentTeal),
                    modifier = Modifier.testTag("app_lock_switch"),
                  )
                }
                Row(
                  modifier = Modifier.fillMaxWidth(),
                  horizontalArrangement = Arrangement.SpaceBetween,
                  verticalAlignment = Alignment.CenterVertically,
                ) {
                  Text(
                    text = if (uiState.hasAppLockPin) strings.extra.appLockPinConfigured else strings.extra.appLockPinNeededHint,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (uiState.hasAppLockPin) colors.statusConnected else colors.textSecondary,
                  )
                  TextButton(
                    onClick = {
                      pinDraft = ""
                      pinConfirmDraft = ""
                      pinSetupError = null
                      showPinSetupDialog = true
                    },
                    modifier = Modifier.testTag("change_app_lock_pin_button"),
                  ) {
                    Text(
                      text = strings.extra.appLockChangePinBtn,
                      color = colors.accentSky,
                      style = MaterialTheme.typography.labelMedium,
                      fontWeight = FontWeight.Bold,
                    )
                  }
                }
              }
            }

            Surface(
              shape = MaterialTheme.shapes.medium,
              color = colors.card,
              border = BorderStroke(1.dp, colors.border),
            ) {
              Row(
                modifier = Modifier.fillMaxWidth().padding(12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
              ) {
                Column(modifier = Modifier.weight(1f)) {
                  Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icon(Icons.Rounded.Security, contentDescription = null, tint = colors.accentTeal, modifier = Modifier.size(18.dp))
                    Text(strings.strictAuthTitle, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = colors.textPrimary)
                  }
                  Text(
                    text = strings.strictAuthSubtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.textSecondary,
                  )
                }
                Switch(
                  checked = uiState.strictAuthorizedOnly,
                  onCheckedChange = onToggleStrictAuthorizedOnly,
                  colors = SwitchDefaults.colors(checkedThumbColor = colors.onAccent, checkedTrackColor = colors.accentTeal),
                  modifier = Modifier.testTag("strict_authorized_switch"),
                )
              }
            }

            OutlinedButton(
              onClick = {
                onDismiss()
                onOpenSubscribersModal()
              },
              shape = RoundedCornerShape(16.dp),
              modifier = Modifier.fillMaxWidth().height(48.dp),
            ) {
              Icon(Icons.Rounded.Group, contentDescription = null, tint = colors.accentTeal)
              Spacer(modifier = Modifier.width(8.dp))
              Text(strings.manageSubscribersBtn(uiState.authorizedSubscribers.size))
            }

            if (uiState.blockedPeers.isNotEmpty()) {
              Text(strings.blockedPeersTitle(uiState.blockedPeers.size), style = MaterialTheme.typography.labelLarge, color = colors.textPrimary)
              uiState.blockedPeers.forEach { blocked ->
                Row(
                  modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(colors.card)
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                  horizontalArrangement = Arrangement.SpaceBetween,
                  verticalAlignment = Alignment.CenterVertically,
                ) {
                  Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Rounded.Block, contentDescription = null, tint = colors.statusError, modifier = Modifier.size(16.dp))
                    Text(blocked.displayName, style = MaterialTheme.typography.bodySmall, color = colors.textPrimary)
                  }
                  TextButton(onClick = { onUnblockPeer(blocked.peerId) }) {
                    Text(strings.unblockBtn, color = colors.accentSky, style = MaterialTheme.typography.labelSmall)
                  }
                }
              }
            }

            // Collapsible "Advanced Settings" hiding TURN/STUN, Local LAN IP, WebSocket, and Diagnostics
            Surface(
              shape = MaterialTheme.shapes.medium,
              color = colors.card,
              border = BorderStroke(1.dp, if (showAdvancedNetwork) colors.accentSky.copy(alpha = 0.5f) else colors.border),
              modifier = Modifier
                .fillMaxWidth()
                .clip(MaterialTheme.shapes.medium)
                .clickable { showAdvancedNetwork = !showAdvancedNetwork }
                .testTag("advanced_settings_toggle"),
            ) {
              Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                  modifier = Modifier.fillMaxWidth(),
                  horizontalArrangement = Arrangement.SpaceBetween,
                  verticalAlignment = Alignment.CenterVertically,
                ) {
                  Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                  ) {
                    Icon(Icons.Rounded.Hub, contentDescription = null, tint = colors.accentSky, modifier = Modifier.size(20.dp))
                    Column {
                      Text(strings.extra.advancedSettingsTitle, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = colors.textPrimary)
                      Text(strings.extra.advancedSettingsSubtitle, style = MaterialTheme.typography.labelSmall, color = colors.textSecondary)
                    }
                  }
                  Icon(
                    imageVector = if (showAdvancedNetwork) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                    contentDescription = null,
                    tint = colors.textSecondary,
                  )
                }

                AnimatedVisibility(
                  visible = showAdvancedNetwork,
                  enter = expandVertically() + fadeIn(),
                  exit = shrinkVertically() + fadeOut(),
                ) {
                  val (listenerFg, listenerBg) = when (uiState.signaling.listenerStatus) {
                    SignalingListenerStatus.CONNECTED -> colors.statusConnected to colors.statusConnectedBg
                    SignalingListenerStatus.RECONNECTING -> colors.statusWarning to colors.statusWarningBg
                    SignalingListenerStatus.DISCONNECTED -> colors.statusError to colors.statusErrorBg
                  }

                  Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Surface(
                      shape = MaterialTheme.shapes.small,
                      color = colors.cardElevated,
                      border = BorderStroke(1.dp, listenerFg.copy(alpha = 0.45f)),
                    ) {
                      Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                          modifier = Modifier.fillMaxWidth(),
                          horizontalArrangement = Arrangement.SpaceBetween,
                          verticalAlignment = Alignment.CenterVertically,
                        ) {
                          Text(strings.signalingDiagTitle, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, color = colors.textPrimary)
                          Surface(
                            shape = RoundedCornerShape(50),
                            color = listenerBg,
                            modifier = Modifier.testTag("signaling_listener_status_badge"),
                          ) {
                            Text(
                              text = listenerStatusLabel(uiState.signaling.listenerStatus, uiState.appLanguage),
                              style = MaterialTheme.typography.labelSmall,
                              fontWeight = FontWeight.Bold,
                              color = listenerFg,
                              modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                            )
                          }
                        }
                        Text(
                          text = uiState.signaling.listenerDetailText,
                          style = MaterialTheme.typography.bodySmall,
                          color = colors.textSecondary,
                        )
                        Row(
                          horizontalArrangement = Arrangement.spacedBy(8.dp),
                          verticalAlignment = Alignment.CenterVertically,
                        ) {
                          Surface(
                            shape = RoundedCornerShape(50),
                            color = if (uiState.signaling.isNativeBridgeActive) colors.statusConnectedBg else colors.card,
                          ) {
                            Text(
                              text = if (uiState.signaling.isNativeBridgeActive) strings.bgServiceActive else strings.bgServiceStopped,
                              style = MaterialTheme.typography.labelSmall,
                              color = if (uiState.signaling.isNativeBridgeActive) colors.statusConnected else colors.textSecondary,
                              modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                            )
                          }
                          ConnectionStatusBadge(status = uiState.connectionStatus)
                          NetworkPathChip(pathType = uiState.signaling.networkPathType)
                        }
                        Text(
                          text = strings.wifiAndRelaysLine(uiState.signaling.localLanIp, uiState.signaling.connectedRelayCount),
                          style = MaterialTheme.typography.bodySmall,
                          color = colors.textSecondary,
                        )
                      }
                    }

                    Row(
                      modifier = Modifier.fillMaxWidth(),
                      horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                      OutlinedButton(
                        onClick = onReconnectSignaling,
                        modifier = Modifier
                          .weight(1f)
                          .height(48.dp)
                          .testTag("reconnect_signaling_button"),
                      ) {
                        Icon(Icons.Rounded.Refresh, contentDescription = null, tint = colors.accentTeal, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(strings.reconnectSignalingBtn, maxLines = 1, overflow = TextOverflow.Ellipsis)
                      }
                      OutlinedButton(
                        onClick = onTestNotification,
                        modifier = Modifier
                          .weight(1f)
                          .height(48.dp)
                          .testTag("network_test_notification_button"),
                      ) {
                        Icon(Icons.Rounded.NotificationsActive, contentDescription = null, tint = colors.accentSky, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(strings.testNotificationShortBtn, maxLines = 1, overflow = TextOverflow.Ellipsis)
                      }
                    }

                    Button(
                      onClick = {
                        onDismiss()
                        onOpenConnectionPanel()
                      },
                      colors = ButtonDefaults.buttonColors(containerColor = colors.accentSky, contentColor = colors.onAccent),
                      shape = RoundedCornerShape(14.dp),
                      modifier = Modifier.fillMaxWidth().height(48.dp).testTag("open_advanced_network_panel_button"),
                    ) {
                      Icon(Icons.Rounded.Hub, contentDescription = null, modifier = Modifier.size(18.dp))
                      Spacer(modifier = Modifier.width(6.dp))
                      Text(strings.openWebRtcNetworkBtn, fontWeight = FontWeight.Bold)
                    }

                    OutlinedButton(
                      onClick = {
                        onSimulatePendingRequest()
                        onDismiss()
                      },
                      modifier = Modifier.fillMaxWidth().height(48.dp).testTag("simulate_pending_request_button"),
                    ) {
                      Text(strings.testRequestBtn, color = colors.accentSky)
                    }
                  }
                }
              }
            }
          }
        }

        // App Version & Developer Credit Footer (visible at bottom of all tabs)
        Column(
          modifier = Modifier
            .fillMaxWidth()
            .padding(top = 16.dp, bottom = 8.dp)
            .testTag("settings_app_version_footer"),
          horizontalAlignment = Alignment.CenterHorizontally,
          verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
          Text(
            text = "Kaiba Cell v${BuildConfig.VERSION_NAME}",
            style = MaterialTheme.typography.labelMedium,
            color = colors.textSecondary.copy(alpha = 0.5f),
            textAlign = TextAlign.Center,
          )
          Text(
            text = "Developed by K. Al Ossaily",
            style = MaterialTheme.typography.labelSmall,
            color = colors.textSecondary.copy(alpha = 0.5f),
            textAlign = TextAlign.Center,
          )
        }
      }
    }
  }

  if (showPinSetupDialog) {
    AlertDialog(
      onDismissRequest = { showPinSetupDialog = false },
      containerColor = colors.surface,
      titleContentColor = colors.textPrimary,
      textContentColor = colors.textPrimary,
      title = {
        Text(text = strings.extra.appLockSetPinTitle, fontWeight = FontWeight.Bold)
      },
      text = {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
          OutlinedTextField(
            value = pinDraft,
            onValueChange = { next ->
              if (next.length <= 12 && next.all { it.isDigit() }) {
                pinDraft = next
                pinSetupError = null
              }
            },
            label = { Text(strings.extra.appLockNewPinLabel) },
            singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
            modifier = Modifier.fillMaxWidth().testTag("app_lock_new_pin_input"),
          )
          OutlinedTextField(
            value = pinConfirmDraft,
            onValueChange = { next ->
              if (next.length <= 12 && next.all { it.isDigit() }) {
                pinConfirmDraft = next
                pinSetupError = null
              }
            },
            label = { Text(strings.extra.appLockConfirmPinLabel) },
            singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
            modifier = Modifier.fillMaxWidth().testTag("app_lock_confirm_pin_input"),
          )
          if (!pinSetupError.isNullOrBlank()) {
            Text(
              text = pinSetupError.orEmpty(),
              style = MaterialTheme.typography.bodySmall,
              color = colors.statusError,
            )
          }
        }
      },
      confirmButton = {
        Button(
          onClick = {
            when {
              !AppLockPinHasher.isValidPinFormat(pinDraft) -> {
                pinSetupError = strings.extra.appLockPinFormatError
              }
              pinDraft != pinConfirmDraft -> {
                pinSetupError = strings.extra.appLockPinMismatchError
              }
              else -> {
                onConfigureAppLock(true, pinDraft)
                showPinSetupDialog = false
              }
            }
          },
          colors = ButtonDefaults.buttonColors(containerColor = colors.accentTeal, contentColor = colors.onAccent),
          modifier = Modifier.testTag("app_lock_save_pin_button"),
        ) {
          Text(strings.saveAccountBtn)
        }
      },
      dismissButton = {
        TextButton(onClick = { showPinSetupDialog = false }) {
          Text(strings.cancelBtn, color = colors.textSecondary)
        }
      },
    )
  }
}

@Composable
private fun DeviceSelectorGroup(
  title: String,
  items: List<MediaDeviceItem>,
  selectedId: String,
  onSelect: (String) -> Unit,
) {
  val colors = MirsalTheme.colors
  val strings = LocalStrings.current

  Surface(
    shape = MaterialTheme.shapes.medium,
    color = colors.card,
    border = BorderStroke(1.dp, colors.border),
  ) {
    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
      Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = colors.accentTeal)
      if (items.isEmpty()) {
        Text(strings.noDevicesAvailable, style = MaterialTheme.typography.bodySmall, color = colors.textSecondary)
      } else {
        items.forEach { item ->
          val selected = item.id == selectedId
          Row(
            modifier = Modifier
              .fillMaxWidth()
              .clip(RoundedCornerShape(8.dp))
              .clickable { onSelect(item.id) }
              .padding(vertical = 6.dp, horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            Icon(
              imageVector = if (selected) Icons.Rounded.RadioButtonChecked else Icons.Rounded.RadioButtonUnchecked,
              contentDescription = null,
              tint = if (selected) colors.accentTeal else colors.textSecondary,
              modifier = Modifier.size(18.dp),
            )
            Column(modifier = Modifier.weight(1f)) {
              Text(item.name, style = MaterialTheme.typography.bodySmall, color = colors.textPrimary, fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal)
              Text(item.kindLabel, style = MaterialTheme.typography.labelSmall, color = colors.textSecondary)
            }
          }
        }
      }
    }
  }
}
