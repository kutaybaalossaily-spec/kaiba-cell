package com.example.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color

// Core Kaiba Cell Visual Identity Tokens
val BrandBackground = Color(0xFF0B1018)
val BrandCard = Color(0xFF151D29)
val BrandPrimary = Color(0xFF19B8FF)
val BrandAccept = Color(0xFF20C997)
val BrandDecline = Color(0xFFF04452)
val BrandTextPrimary = Color(0xFFFFFFFF)
val BrandTextSecondary = Color(0xFFAAB5C5)

// Base Night Tokens aligned with Brand Identity
val SlateNight = BrandBackground
val SlateSurface = Color(0xFF101722)
val SlateCard = BrandCard
val SlateCardElevated = Color(0xFF1B2636)
val SlateBorder = Color(0xFF243247)
val SlateDivider = Color(0xFF1D283A)

val TextPrimary = BrandTextPrimary
val TextSecondary = BrandTextSecondary
val TextMuted = Color(0xFF7B889B)

val TealGlow = BrandPrimary
val TealDark = Color(0xFF0E8AC2)
val TealSurface = Color(0xFF11293B)

val SkySignal = Color(0xFF56CCFF)
val SkySurface = Color(0xFF122638)

val LavenderVip = Color(0xFFA78BFA)
val LavenderSurface = Color(0xFF251F42)

val StatusConnected = BrandAccept
val StatusConnectedBg = Color(0xFF0F2D27)

val StatusWarning = Color(0xFFFBBF24)
val StatusWarningBg = Color(0xFF332811)

val StatusError = BrandDecline
val StatusErrorBg = Color(0xFF33151B)

// Day / Light Material 3 Clean Messaging Tokens
val LightCanvas = Color(0xFFF3F6FA)
val LightChatCanvas = Color(0xFFECE7DF)
val LightSurface = Color(0xFFFFFFFF)
val LightCard = Color(0xFFFFFFFF)
val LightCardElevated = Color(0xFFF6F8FB)
val LightBorder = Color(0xFFDCE3EE)
val LightDivider = Color(0xFFE7ECF3)

val LightTextPrimary = Color(0xFF0B1018)
val LightTextSecondary = Color(0xFF4E5D73)
val LightTextMuted = Color(0xFF64748B)

val LightTealPrimary = Color(0xFF0088CC)
val LightTealSurface = Color(0xFFDDF3FF)
val LightOutgoingBubble = Color(0xFFD9F3FF)
val LightOutgoingBubbleBorder = Color(0xFFA6E0FF)
val LightIncomingBubble = Color(0xFFFFFFFF)
val LightIncomingBubbleBorder = Color(0xFFE2E8F0)

val LightSkyPrimary = BrandPrimary
val LightSkySurface = Color(0xFFE0F4FF)
val LightLavenderPrimary = Color(0xFF7C3AED)
val LightLavenderSurface = Color(0xFFEDE9FE)

val LightStatusConnected = BrandAccept
val LightStatusConnectedBg = Color(0xFFD9F7EE)
val LightStatusWarning = Color(0xFFB45309)
val LightStatusWarningBg = Color(0xFFFEF3C7)
val LightStatusError = BrandDecline
val LightStatusErrorBg = Color(0xFFFEE2E5)
val LightUnreadGreen = BrandAccept

@Immutable
data class MirsalColors(
  val isDark: Boolean,
  val canvas: Color,
  val chatCanvas: Color,
  val surface: Color,
  val card: Color,
  val cardElevated: Color,
  val border: Color,
  val divider: Color,
  val textPrimary: Color,
  val textSecondary: Color,
  val textMuted: Color,
  val accentTeal: Color,
  val accentTealSurface: Color,
  val onAccent: Color,
  val accentSky: Color,
  val accentSkySurface: Color,
  val accentLavender: Color,
  val accentLavenderSurface: Color,
  val outgoingBubble: Color,
  val outgoingBubbleBorder: Color,
  val incomingBubble: Color,
  val incomingBubbleBorder: Color,
  val quoteSurface: Color,
  val statusConnected: Color,
  val statusConnectedBg: Color,
  val statusWarning: Color,
  val statusWarningBg: Color,
  val statusError: Color,
  val statusErrorBg: Color,
  val readTick: Color,
  val sentTick: Color,
  val unreadBadgeBg: Color,
  val unreadBadgeText: Color,
)

val DarkMirsalColors = MirsalColors(
  isDark = true,
  canvas = BrandBackground,
  chatCanvas = Color(0xFF0D131D),
  surface = BrandCard,
  card = BrandCard,
  cardElevated = SlateCardElevated,
  border = SlateBorder,
  divider = SlateDivider,
  textPrimary = BrandTextPrimary,
  textSecondary = BrandTextSecondary,
  textMuted = TextMuted,
  accentTeal = BrandPrimary,
  accentTealSurface = TealSurface,
  onAccent = BrandBackground,
  accentSky = SkySignal,
  accentSkySurface = SkySurface,
  accentLavender = LavenderVip,
  accentLavenderSurface = LavenderSurface,
  outgoingBubble = TealSurface,
  outgoingBubbleBorder = BrandPrimary.copy(alpha = 0.42f),
  incomingBubble = BrandCard,
  incomingBubbleBorder = SlateBorder,
  quoteSurface = BrandBackground.copy(alpha = 0.6f),
  statusConnected = BrandAccept,
  statusConnectedBg = StatusConnectedBg,
  statusWarning = StatusWarning,
  statusWarningBg = StatusWarningBg,
  statusError = BrandDecline,
  statusErrorBg = StatusErrorBg,
  readTick = BrandPrimary,
  sentTick = BrandAccept.copy(alpha = 0.9f),
  unreadBadgeBg = BrandAccept,
  unreadBadgeText = BrandBackground,
)

val LightMirsalColors = MirsalColors(
  isDark = false,
  canvas = LightCanvas,
  chatCanvas = LightChatCanvas,
  surface = LightSurface,
  card = LightCard,
  cardElevated = LightCardElevated,
  border = LightBorder,
  divider = LightDivider,
  textPrimary = LightTextPrimary,
  textSecondary = LightTextSecondary,
  textMuted = LightTextMuted,
  accentTeal = LightTealPrimary,
  accentTealSurface = LightTealSurface,
  onAccent = Color.White,
  accentSky = LightSkyPrimary,
  accentSkySurface = LightSkySurface,
  accentLavender = LightLavenderPrimary,
  accentLavenderSurface = LightLavenderSurface,
  outgoingBubble = LightOutgoingBubble,
  outgoingBubbleBorder = LightOutgoingBubbleBorder,
  incomingBubble = LightIncomingBubble,
  incomingBubbleBorder = LightIncomingBubbleBorder,
  quoteSurface = Color(0xFFE2E8F0).copy(alpha = 0.65f),
  statusConnected = LightStatusConnected,
  statusConnectedBg = LightStatusConnectedBg,
  statusWarning = LightStatusWarning,
  statusWarningBg = LightStatusWarningBg,
  statusError = LightStatusError,
  statusErrorBg = LightStatusErrorBg,
  readTick = BrandPrimary,
  sentTick = LightTextSecondary,
  unreadBadgeBg = LightUnreadGreen,
  unreadBadgeText = Color.White,
)
