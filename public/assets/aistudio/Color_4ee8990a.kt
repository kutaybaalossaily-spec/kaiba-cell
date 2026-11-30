package com.example.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color

// Base Night Tokens (kept for call stage & backwards compatibility)
val SlateNight = Color(0xFF0B111E)
val SlateSurface = Color(0xFF111A2C)
val SlateCard = Color(0xFF172238)
val SlateCardElevated = Color(0xFF1E2C46)
val SlateBorder = Color(0xFF2B3B59)
val SlateDivider = Color(0xFF22304A)

val TextPrimary = Color(0xFFF1F5F9)
val TextSecondary = Color(0xFF94A3B8)
val TextMuted = Color(0xFF64748B)

val TealGlow = Color(0xFF2DD4BF)
val TealDark = Color(0xFF0F766E)
val TealSurface = Color(0xFF133339)

val SkySignal = Color(0xFF38BDF8)
val SkySurface = Color(0xFF122C42)

val LavenderVip = Color(0xFFA78BFA)
val LavenderSurface = Color(0xFF251F42)

val StatusConnected = Color(0xFF34D399)
val StatusConnectedBg = Color(0xFF11332B)

val StatusWarning = Color(0xFFFBBF24)
val StatusWarningBg = Color(0xFF332811)

val StatusError = Color(0xFFF87171)
val StatusErrorBg = Color(0xFF3B181C)

// Day / Light WhatsApp & Telegram Inspired Tokens
val LightCanvas = Color(0xFFF0F2F5)
val LightChatCanvas = Color(0xFFEFEAE2)
val LightSurface = Color(0xFFFFFFFF)
val LightCard = Color(0xFFFFFFFF)
val LightCardElevated = Color(0xFFF7F8FA)
val LightBorder = Color(0xFFDCE3EC)
val LightDivider = Color(0xFFE6EBF1)

val LightTextPrimary = Color(0xFF111B21)
val LightTextSecondary = Color(0xFF54656F)
val LightTextMuted = Color(0xFF667781)

val LightTealPrimary = Color(0xFF008069)
val LightTealSurface = Color(0xFFD1FAE5)
val LightOutgoingBubble = Color(0xFFD9FDD3)
val LightOutgoingBubbleBorder = Color(0xFFB7E4B0)
val LightIncomingBubble = Color(0xFFFFFFFF)
val LightIncomingBubbleBorder = Color(0xFFE2E8F0)

val LightSkyPrimary = Color(0xFF0284C7)
val LightSkySurface = Color(0xFFE0F2FE)
val LightLavenderPrimary = Color(0xFF7C3AED)
val LightLavenderSurface = Color(0xFFEDE9FE)

val LightStatusConnected = Color(0xFF15803D)
val LightStatusConnectedBg = Color(0xFFDCFCE7)
val LightStatusWarning = Color(0xFFB45309)
val LightStatusWarningBg = Color(0xFFFEF3C7)
val LightStatusError = Color(0xFFDC2626)
val LightStatusErrorBg = Color(0xFFFEE2E2)
val LightUnreadGreen = Color(0xFF25D366)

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
  canvas = SlateNight,
  chatCanvas = Color(0xFF0D1524),
  surface = SlateSurface,
  card = SlateCard,
  cardElevated = SlateCardElevated,
  border = SlateBorder,
  divider = SlateDivider,
  textPrimary = TextPrimary,
  textSecondary = TextSecondary,
  textMuted = TextMuted,
  accentTeal = TealGlow,
  accentTealSurface = TealSurface,
  onAccent = SlateNight,
  accentSky = SkySignal,
  accentSkySurface = SkySurface,
  accentLavender = LavenderVip,
  accentLavenderSurface = LavenderSurface,
  outgoingBubble = TealSurface,
  outgoingBubbleBorder = TealGlow.copy(alpha = 0.42f),
  incomingBubble = SlateCard,
  incomingBubbleBorder = SlateBorder,
  quoteSurface = SlateNight.copy(alpha = 0.55f),
  statusConnected = StatusConnected,
  statusConnectedBg = StatusConnectedBg,
  statusWarning = StatusWarning,
  statusWarningBg = StatusWarningBg,
  statusError = StatusError,
  statusErrorBg = StatusErrorBg,
  readTick = SkySignal,
  sentTick = TealGlow.copy(alpha = 0.85f),
  unreadBadgeBg = TealGlow,
  unreadBadgeText = SlateNight,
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
  readTick = LightSkyPrimary,
  sentTick = LightTextSecondary,
  unreadBadgeBg = LightUnreadGreen,
  unreadBadgeText = Color.White,
)
