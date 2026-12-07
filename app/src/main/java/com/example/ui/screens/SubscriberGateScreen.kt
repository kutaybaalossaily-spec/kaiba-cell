package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Login
import androidx.compose.material.icons.rounded.AlternateEmail
import androidx.compose.material.icons.rounded.Badge
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.Hub
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.crypto.DecentralizedIdentityCrypto
import com.example.model.AppLanguage
import com.example.model.AppThemeMode
import com.example.model.ConnectionStatus
import com.example.model.SubscriberCode
import com.example.ui.components.ConnectionStatusBadge
import com.example.ui.components.LanIpChip
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.LocalStrings
import com.example.ui.theme.MirsalTheme

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SubscriberGateScreen(
  displayName: String,
  alias: String,
  subscriberCode: String,
  cellKey: String,
  myPeerId: String,
  gateError: String?,
  localLanIp: String,
  authorizedSubscribers: List<SubscriberCode>,
  appLanguage: AppLanguage,
  themeMode: AppThemeMode,
  isUnlocking: Boolean = false,
  onDisplayNameChange: (String) -> Unit,
  onAliasChange: (String) -> Unit,
  onSubscriberCodeChange: (String) -> Unit,
  onCellKeyChange: (String) -> Unit,
  onUnlockClick: () -> Unit,
  onOpenSubscribersModal: () -> Unit,
  onOpenQrModal: () -> Unit,
  onImportBackupClick: () -> Unit,
  onSetAppLanguage: (AppLanguage) -> Unit,
  onSetThemeMode: (AppThemeMode) -> Unit,
) {
  val enabledCodes = authorizedSubscribers.filter { it.isEnabled }
  val clipboard = LocalClipboardManager.current
  val colors = MirsalTheme.colors
  val strings = LocalStrings.current

  Box(
    modifier = Modifier
      .fillMaxSize()
      .background(colors.canvas)
      .drawBehind {
        drawCircle(
          brush = Brush.radialGradient(
            colors = listOf(colors.accentTeal.copy(alpha = if (colors.isDark) 0.14f else 0.08f), Color.Transparent),
            center = Offset(size.width * 0.5f, size.height * 0.18f),
            radius = size.minDimension * 0.75f,
          )
        )
        drawCircle(
          brush = Brush.radialGradient(
            colors = listOf(colors.accentSky.copy(alpha = if (colors.isDark) 0.10f else 0.06f), Color.Transparent),
            center = Offset(size.width * 0.85f, size.height * 0.82f),
            radius = size.minDimension * 0.65f,
          )
        )
      }
      .statusBarsPadding()
      .navigationBarsPadding()
      .imePadding(),
  ) {
    Column(
      modifier = Modifier
        .fillMaxSize()
        .verticalScroll(rememberScrollState())
        .padding(horizontal = 20.dp, vertical = 20.dp),
      horizontalAlignment = Alignment.CenterHorizontally,
      verticalArrangement = Arrangement.Center,
    ) {
      Column(
        modifier = Modifier.widthIn(max = 480.dp).fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(14.dp),
      ) {
        // Top status + quick Language & Day/Night switcher
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          ConnectionStatusBadge(status = ConnectionStatus.LOCKED)
          Row(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Surface(
              shape = RoundedCornerShape(50),
              color = colors.card,
              border = BorderStroke(1.dp, colors.border),
              modifier = Modifier
                .clip(RoundedCornerShape(50))
                .clickable {
                  onSetAppLanguage(if (appLanguage == AppLanguage.ARABIC) AppLanguage.ENGLISH else AppLanguage.ARABIC)
                }
                .testTag("gate_language_toggle"),
            ) {
              Row(
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
              ) {
                Icon(Icons.Rounded.Language, contentDescription = null, tint = colors.accentSky, modifier = Modifier.size(14.dp))
                Text(
                  text = if (appLanguage == AppLanguage.ARABIC) "EN" else "عربي",
                  style = MaterialTheme.typography.labelSmall,
                  fontWeight = FontWeight.Bold,
                  color = colors.textPrimary,
                )
              }
            }
            Surface(
              shape = RoundedCornerShape(50),
              color = colors.card,
              border = BorderStroke(1.dp, colors.border),
              modifier = Modifier
                .clip(RoundedCornerShape(50))
                .clickable {
                  onSetThemeMode(if (themeMode == AppThemeMode.DARK) AppThemeMode.LIGHT else AppThemeMode.DARK)
                }
                .testTag("gate_theme_toggle"),
            ) {
              Icon(
                imageVector = if (themeMode == AppThemeMode.DARK) Icons.Rounded.LightMode else Icons.Rounded.DarkMode,
                contentDescription = if (themeMode == AppThemeMode.DARK) strings.switchToLightDesc else strings.switchToDarkDesc,
                tint = colors.accentTeal,
                modifier = Modifier.padding(6.dp).size(16.dp),
              )
            }
            LanIpChip(ipAddress = localLanIp)
          }
        }

        Image(
          painter = painterResource(id = R.drawable.kaiba_cell_icon),
          contentDescription = strings.appLogoDesc,
          contentScale = ContentScale.Crop,
          modifier = Modifier
            .size(80.dp)
            .clip(RoundedCornerShape(22.dp)),
        )

        Column(
          horizontalAlignment = Alignment.CenterHorizontally,
          verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
          Text(
            text = strings.gateHeadline,
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
            color = colors.textPrimary,
            textAlign = TextAlign.Center,
          )
          Text(
            text = strings.gateSubtitle,
            style = MaterialTheme.typography.bodyMedium,
            color = colors.textSecondary,
            textAlign = TextAlign.Center,
          )
          if (myPeerId.isNotBlank()) {
            Surface(
              shape = RoundedCornerShape(16.dp),
              color = colors.accentTealSurface,
              border = BorderStroke(1.dp, colors.accentTeal.copy(alpha = 0.4f)),
              modifier = Modifier.fillMaxWidth(),
            ) {
              Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
              ) {
                Column(modifier = Modifier.weight(1f)) {
                  Text(
                    text = strings.cryptoPeerId40Label,
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.accentTeal,
                  )
                  Text(
                    text = DecentralizedIdentityCrypto.shortPeerId(myPeerId),
                    fontFamily = JetBrainsMonoFamily,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                  )
                }
                IconButton(
                  onClick = { clipboard.setText(AnnotatedString(myPeerId)) },
                  modifier = Modifier.size(40.dp).testTag("gate_copy_peer_id_button"),
                ) {
                  Icon(Icons.Rounded.ContentCopy, contentDescription = strings.copyIdDesc, tint = colors.accentTeal, modifier = Modifier.size(18.dp))
                }
                IconButton(
                  onClick = onOpenQrModal,
                  modifier = Modifier.size(40.dp).testTag("gate_qr_button"),
                ) {
                  Icon(Icons.Rounded.QrCode2, contentDescription = strings.showQrDesc, tint = colors.accentSky, modifier = Modifier.size(20.dp))
                }
              }
            }
          }
        }

        Surface(
          modifier = Modifier.fillMaxWidth(),
          shape = MaterialTheme.shapes.large,
          color = colors.card,
          border = BorderStroke(1.dp, colors.border),
          shadowElevation = if (colors.isDark) 0.dp else 2.dp,
        ) {
          Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
          ) {
            OutlinedTextField(
              value = displayName,
              onValueChange = onDisplayNameChange,
              label = { Text(strings.displayNameLabel) },
              placeholder = { Text(strings.displayNamePlaceholder) },
              leadingIcon = {
                Icon(Icons.Rounded.Person, contentDescription = null, tint = colors.accentTeal)
              },
              singleLine = true,
              keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
              colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = colors.accentTeal,
                unfocusedBorderColor = colors.border,
                focusedContainerColor = colors.cardElevated.copy(alpha = 0.65f),
                unfocusedContainerColor = colors.cardElevated.copy(alpha = 0.4f),
              ),
              modifier = Modifier
                .fillMaxWidth()
                .testTag("display_name_input"),
            )

            OutlinedTextField(
              value = alias,
              onValueChange = onAliasChange,
              label = { Text(strings.aliasLabel) },
              placeholder = { Text(strings.aliasPlaceholder) },
              leadingIcon = {
                Icon(Icons.Rounded.AlternateEmail, contentDescription = null, tint = colors.accentLavender)
              },
              singleLine = true,
              keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
              colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = colors.accentLavender,
                unfocusedBorderColor = colors.border,
                focusedContainerColor = colors.cardElevated.copy(alpha = 0.65f),
                unfocusedContainerColor = colors.cardElevated.copy(alpha = 0.4f),
              ),
              modifier = Modifier
                .fillMaxWidth()
                .testTag("alias_input"),
            )

            OutlinedTextField(
              value = subscriberCode,
              onValueChange = onSubscriberCodeChange,
              label = { Text(strings.subscriberCodeLabel) },
              placeholder = { Text(strings.subscriberCodePlaceholder) },
              leadingIcon = {
                Icon(Icons.Rounded.Key, contentDescription = null, tint = colors.accentSky)
              },
              textStyle = MaterialTheme.typography.bodyLarge.copy(
                fontFamily = JetBrainsMonoFamily,
                fontWeight = FontWeight.Medium,
              ),
              singleLine = true,
              keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
              colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = colors.accentSky,
                unfocusedBorderColor = colors.border,
                focusedContainerColor = colors.cardElevated.copy(alpha = 0.65f),
                unfocusedContainerColor = colors.cardElevated.copy(alpha = 0.4f),
              ),
              modifier = Modifier
                .fillMaxWidth()
                .testTag("subscriber_code_input"),
            )

            OutlinedTextField(
              value = cellKey,
              onValueChange = onCellKeyChange,
              label = { Text(strings.cellKeyLabel) },
              placeholder = { Text(strings.cellKeyPlaceholder) },
              leadingIcon = {
                Icon(Icons.Rounded.Hub, contentDescription = null, tint = colors.accentTeal)
              },
              singleLine = true,
              keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
              keyboardActions = KeyboardActions(onDone = { if (!isUnlocking) onUnlockClick() }),
              colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = colors.accentTeal,
                unfocusedBorderColor = colors.border,
                focusedContainerColor = colors.cardElevated.copy(alpha = 0.65f),
                unfocusedContainerColor = colors.cardElevated.copy(alpha = 0.4f),
              ),
              modifier = Modifier
                .fillMaxWidth()
                .testTag("cell_key_input"),
            )

            if (enabledCodes.isNotEmpty()) {
              Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                  text = strings.savedCodesHint,
                  style = MaterialTheme.typography.labelMedium,
                  color = colors.textSecondary,
                )
                FlowRow(
                  horizontalArrangement = Arrangement.spacedBy(8.dp),
                  verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                  enabledCodes.take(5).forEach { item ->
                    val isSelected = subscriberCode.trim().equals(item.code, ignoreCase = true)
                    Surface(
                      shape = RoundedCornerShape(50),
                      color = when {
                        isSelected -> colors.accentTealSurface
                        item.isVip -> colors.accentLavenderSurface
                        else -> colors.cardElevated
                      },
                      border = BorderStroke(
                        width = 1.dp,
                        color = when {
                          isSelected -> colors.accentTeal
                          item.isVip -> colors.accentLavender.copy(alpha = 0.55f)
                          else -> colors.border
                        },
                      ),
                      modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .clickable { onSubscriberCodeChange(item.code) }
                        .testTag("quick_code_${item.code}"),
                    ) {
                      Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                      ) {
                        Icon(
                          imageVector = if (item.isVip) Icons.Rounded.Star else Icons.Rounded.Badge,
                          contentDescription = null,
                          tint = if (item.isVip) colors.accentLavender else colors.accentTeal,
                          modifier = Modifier.size(14.dp),
                        )
                        Text(
                          text = item.code,
                          fontFamily = JetBrainsMonoFamily,
                          style = MaterialTheme.typography.labelMedium,
                          color = colors.textPrimary,
                        )
                      }
                    }
                  }
                }
              }
            }

            AnimatedVisibility(visible = !gateError.isNullOrBlank()) {
              Surface(
                shape = MaterialTheme.shapes.small,
                color = colors.statusErrorBg,
                border = BorderStroke(1.dp, colors.statusError.copy(alpha = 0.4f)),
                modifier = Modifier.fillMaxWidth(),
              ) {
                Text(
                  text = gateError.orEmpty(),
                  style = MaterialTheme.typography.bodySmall,
                  color = colors.statusError,
                  modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                )
              }
            }

            Button(
              onClick = onUnlockClick,
              enabled = !isUnlocking,
              colors = ButtonDefaults.buttonColors(
                containerColor = colors.accentTeal,
                contentColor = colors.onAccent,
                disabledContainerColor = colors.accentTeal.copy(alpha = 0.65f),
                disabledContentColor = colors.onAccent.copy(alpha = 0.85f),
              ),
              shape = MaterialTheme.shapes.medium,
              modifier = Modifier
                .fillMaxWidth()
                .height(52.dp)
                .testTag("unlock_room_button"),
            ) {
              if (isUnlocking) {
                CircularProgressIndicator(
                  color = colors.onAccent,
                  strokeWidth = 2.5.dp,
                  modifier = Modifier
                    .size(20.dp)
                    .testTag("unlock_room_loading"),
                )
                Spacer(modifier = Modifier.width(10.dp))
                Text(
                  text = strings.extra.unlockingWorkspaceLabel,
                  style = MaterialTheme.typography.labelLarge,
                  fontWeight = FontWeight.Bold,
                )
              } else {
                Icon(Icons.Rounded.LockOpen, contentDescription = null, modifier = Modifier.size(20.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text(strings.enterWorkspaceBtn, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
              }
            }

            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              OutlinedButton(
                onClick = onOpenSubscribersModal,
                border = BorderStroke(1.dp, colors.border),
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier
                  .weight(1f)
                  .height(48.dp)
                  .testTag("open_subscribers_button"),
              ) {
                Icon(Icons.Rounded.Group, contentDescription = null, tint = colors.accentSky, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text(strings.subscribersBtn(authorizedSubscribers.size), maxLines = 1, overflow = TextOverflow.Ellipsis)
              }
              OutlinedButton(
                onClick = onImportBackupClick,
                border = BorderStroke(1.dp, colors.border),
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier
                  .weight(1f)
                  .height(48.dp)
                  .testTag("gate_import_backup_button"),
              ) {
                Icon(Icons.Rounded.UploadFile, contentDescription = null, tint = colors.accentTeal, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text(strings.restoreJsonBtn, maxLines = 1, overflow = TextOverflow.Ellipsis)
              }
            }
          }
        }

        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
          Icon(
            imageVector = Icons.AutoMirrored.Rounded.Login,
            contentDescription = null,
            tint = colors.textSecondary,
            modifier = Modifier.size(15.dp),
          )
          Text(
            text = strings.gateFooterNote,
            style = MaterialTheme.typography.bodySmall,
            color = colors.textSecondary,
          )
        }
      }
    }
  }
}
