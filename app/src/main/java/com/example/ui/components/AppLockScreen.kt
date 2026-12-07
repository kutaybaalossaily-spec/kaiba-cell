package com.example.ui.components

import android.content.Context
import android.content.pm.PackageManager
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricPrompt
import android.os.Build
import android.os.CancellationSignal
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.example.ui.theme.LocalStrings
import com.example.ui.theme.MirsalTheme
import kotlinx.coroutines.launch

@Composable
fun AppLockScreen(
  hasPinConfigured: Boolean,
  onVerifyPin: suspend (String) -> Boolean,
  onUnlocked: () -> Unit,
) {
  val colors = MirsalTheme.colors
  val strings = LocalStrings.current
  val context = LocalContext.current
  val scope = rememberCoroutineScope()

  var pinInput by rememberSaveable { mutableStateOf("") }
  var pinVisible by rememberSaveable { mutableStateOf(false) }
  var errorText by rememberSaveable { mutableStateOf<String?>(null) }
  var isVerifying by remember { mutableStateOf(false) }
  val canUseBiometrics = remember(context) { isBiometricUnlockSupported(context) }
  var activeCancelSignal by remember { mutableStateOf<CancellationSignal?>(null) }

  val triggerBiometricPrompt: () -> Unit = remember(context, strings, onUnlocked) {
    {
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && canUseBiometrics) {
        activeCancelSignal?.cancel()
        val cancelSignal = CancellationSignal()
        activeCancelSignal = cancelSignal
        val executor = ContextCompat.getMainExecutor(context)
        runCatching {
          val prompt = BiometricPrompt.Builder(context)
            .setTitle(strings.extra.appLockBiometricPromptTitle)
            .setSubtitle(strings.extra.appLockBiometricPromptSubtitle)
            .setNegativeButton(
              if (hasPinConfigured) strings.extra.appLockUsePinBtn else strings.cancelBtn,
              executor,
            ) { _, _ -> }
            .build()
          prompt.authenticate(
            cancelSignal,
            executor,
            object : BiometricPrompt.AuthenticationCallback() {
              override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult?) {
                onUnlocked()
              }

              override fun onAuthenticationError(errorCode: Int, errString: CharSequence?) {
                if (errorCode != BiometricPrompt.BIOMETRIC_ERROR_USER_CANCELED &&
                  errorCode != BiometricPrompt.BIOMETRIC_ERROR_CANCELED &&
                  !errString.isNullOrBlank()
                ) {
                  errorText = errString.toString()
                }
              }
            },
          )
        }
      }
    }
  }

  DisposableEffect(Unit) {
    onDispose {
      activeCancelSignal?.cancel()
      activeCancelSignal = null
    }
  }

  LaunchedEffect(canUseBiometrics) {
    if (canUseBiometrics) {
      triggerBiometricPrompt()
    }
  }

  val submitPin: () -> Unit = {
    if (!isVerifying && pinInput.isNotBlank()) {
      isVerifying = true
      errorText = null
      scope.launch {
        val ok = runCatching { onVerifyPin(pinInput) }.getOrDefault(false)
        isVerifying = false
        if (ok) {
          onUnlocked()
        } else {
          errorText = strings.extra.appLockWrongPinError
        }
      }
    }
  }

  Box(
    modifier = Modifier
      .fillMaxSize()
      .background(colors.canvas)
      .safeDrawingPadding()
      .padding(24.dp),
    contentAlignment = Alignment.Center,
  ) {
    Surface(
      shape = RoundedCornerShape(24.dp),
      color = colors.surface,
      border = BorderStroke(1.dp, colors.border),
      tonalElevation = 3.dp,
      modifier = Modifier
        .fillMaxWidth()
        .widthIn(max = 420.dp),
    ) {
      Column(
        modifier = Modifier.padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp),
      ) {
        Surface(
          shape = CircleShape,
          color = colors.accentTealSurface,
          border = BorderStroke(1.dp, colors.accentTeal.copy(alpha = 0.45f)),
          modifier = Modifier.size(72.dp),
        ) {
          Box(contentAlignment = Alignment.Center) {
            Icon(
              imageVector = Icons.Rounded.Lock,
              contentDescription = strings.extra.appLockScreenTitle,
              tint = colors.accentTeal,
              modifier = Modifier.size(34.dp),
            )
          }
        }

        Column(
          horizontalAlignment = Alignment.CenterHorizontally,
          verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
          Text(
            text = strings.extra.appLockScreenTitle,
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
            color = colors.textPrimary,
            textAlign = TextAlign.Center,
          )
          Text(
            text = strings.extra.appLockScreenSubtitle,
            style = MaterialTheme.typography.bodySmall,
            color = colors.textSecondary,
            textAlign = TextAlign.Center,
          )
        }

        if (hasPinConfigured) {
          OutlinedTextField(
            value = pinInput,
            onValueChange = { next ->
              if (next.length <= 12 && next.all { it.isDigit() }) {
                pinInput = next
                errorText = null
              }
            },
            label = { Text(strings.extra.appLockEnterPinLabel) },
            singleLine = true,
            visualTransformation = if (pinVisible) VisualTransformation.None else PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(
              keyboardType = KeyboardType.NumberPassword,
              imeAction = ImeAction.Done,
            ),
            keyboardActions = KeyboardActions(onDone = { submitPin() }),
            trailingIcon = {
              IconButton(
                onClick = { pinVisible = !pinVisible },
                modifier = Modifier.size(48.dp),
              ) {
                Icon(
                  imageVector = if (pinVisible) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                  contentDescription = null,
                  tint = colors.textSecondary,
                )
              }
            },
            colors = OutlinedTextFieldDefaults.colors(
              focusedBorderColor = colors.accentTeal,
              unfocusedBorderColor = colors.border,
            ),
            modifier = Modifier
              .fillMaxWidth()
              .testTag("app_lock_pin_input"),
          )

          if (!errorText.isNullOrBlank()) {
            Text(
              text = errorText.orEmpty(),
              style = MaterialTheme.typography.bodySmall,
              color = colors.statusError,
              textAlign = TextAlign.Center,
              modifier = Modifier.testTag("app_lock_error_text"),
            )
          }

          Button(
            onClick = submitPin,
            enabled = pinInput.length >= 4 && !isVerifying,
            colors = ButtonDefaults.buttonColors(
              containerColor = colors.accentTeal,
              contentColor = colors.onAccent,
            ),
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier
              .fillMaxWidth()
              .height(48.dp)
              .testTag("app_lock_unlock_button"),
          ) {
            Text(
              text = strings.extra.appLockUnlockBtn,
              fontWeight = FontWeight.Bold,
            )
          }
        } else if (!canUseBiometrics) {
          // Safety escape hatch if App Lock was enabled somehow with neither PIN nor biometrics
          Button(
            onClick = onUnlocked,
            colors = ButtonDefaults.buttonColors(
              containerColor = colors.accentTeal,
              contentColor = colors.onAccent,
            ),
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier
              .fillMaxWidth()
              .height(48.dp)
              .testTag("app_lock_unlock_button"),
          ) {
            Text(text = strings.extra.appLockUnlockBtn, fontWeight = FontWeight.Bold)
          }
        }

        if (canUseBiometrics) {
          OutlinedButton(
            onClick = triggerBiometricPrompt,
            border = BorderStroke(1.dp, colors.accentSky.copy(alpha = 0.55f)),
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier
              .fillMaxWidth()
              .height(48.dp)
              .testTag("app_lock_biometric_button"),
          ) {
            Icon(
              imageVector = Icons.Rounded.Fingerprint,
              contentDescription = null,
              tint = colors.accentSky,
              modifier = Modifier.size(20.dp),
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
              text = strings.extra.appLockBiometricUnlockBtn,
              color = colors.accentSky,
              fontWeight = FontWeight.Bold,
            )
          }
        }
      }
    }
  }
}

internal fun isBiometricUnlockSupported(context: Context): Boolean {
  if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return false
  if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
    val bm = context.getSystemService(BiometricManager::class.java) ?: return false
    val status = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
      bm.canAuthenticate(
        BiometricManager.Authenticators.BIOMETRIC_STRONG or
          BiometricManager.Authenticators.BIOMETRIC_WEAK
      )
    } else {
      @Suppress("DEPRECATION")
      bm.canAuthenticate()
    }
    return status == BiometricManager.BIOMETRIC_SUCCESS
  }
  return context.packageManager.hasSystemFeature(PackageManager.FEATURE_FINGERPRINT)
}
