package com.example

import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.core.app.RemoteInput
import androidx.test.core.app.ApplicationProvider
import com.example.model.AppLanguage
import com.example.model.AppThemeMode
import com.example.model.AttachmentInfo
import com.example.model.BlockedPeer
import com.example.model.ChatMessage
import com.example.model.ConversationThread
import com.example.model.ConversationType
import com.example.model.MirsalUiState
import com.example.model.NotificationSettingsState
import com.example.model.PresenceStatus
import com.example.notifications.CallNotificationActionReceiver
import com.example.notifications.DeviceNotificationAdapter
import com.example.ui.components.ChatWorkspacePanel
import com.example.ui.screens.SubscriberGateScreen
import com.example.ui.theme.LocalStrings
import com.example.ui.theme.MirsalTheme
import com.example.ui.theme.stringsFor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class UxFeaturesTest {

  @get:Rule
  val composeRule = createComposeRule()

  @Test
  fun `incoming message notification includes RemoteInput quick reply action`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val shadowApp = Shadows.shadowOf(context.applicationContext as android.app.Application)
    shadowApp.grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)

    val adapter = DeviceNotificationAdapter(context)
    adapter.notifyIncomingMessage(
      senderName = "سارة",
      groupTitle = null,
      preview = "مرحباً بك",
      conversationId = "conv_quick_reply_1",
      settings = NotificationSettingsState(messageAlertsEnabled = true, vibrationEnabled = false),
      isAppInForeground = false,
      language = AppLanguage.ARABIC,
    )

    val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
    val shadowNm = Shadows.shadowOf(nm)
    val posted = shadowNm.allNotifications.firstOrNull()
    assertNotNull("Expected message notification to be posted", posted)

    val actions = posted!!.actions
    assertNotNull("Expected notification action for quick reply", actions)
    assertTrue("Expected at least 1 action on message notification", actions.isNotEmpty())
    val replyAction = actions.first()
    assertEquals("رد", replyAction.title.toString())
    val remoteInputs = replyAction.remoteInputs
    assertNotNull("Expected RemoteInput attached to reply action", remoteInputs)
    assertEquals(DeviceNotificationAdapter.KEY_QUICK_REPLY_TEXT, remoteInputs!!.first().resultKey)

    // Verify PendingIntent targets CallNotificationActionReceiver with ACTION_QUICK_REPLY
    val shadowPi = Shadows.shadowOf(replyAction.actionIntent)
    val savedIntent = shadowPi.savedIntent
    assertEquals(CallNotificationActionReceiver.ACTION_QUICK_REPLY, savedIntent.action)
    assertEquals("conv_quick_reply_1", savedIntent.getStringExtra(DeviceNotificationAdapter.EXTRA_CONVERSATION_ID))
  }

  @Test
  fun `remote input bundle extracts quick reply text cleanly`() {
    val intent = Intent(CallNotificationActionReceiver.ACTION_QUICK_REPLY).apply {
      putExtra(DeviceNotificationAdapter.EXTRA_CONVERSATION_ID, "conv_123")
    }
    val resultsBundle = Bundle().apply {
      putCharSequence(DeviceNotificationAdapter.KEY_QUICK_REPLY_TEXT, "تم الاستلام!")
    }
    RemoteInput.addResultsToIntent(
      arrayOf(RemoteInput.Builder(DeviceNotificationAdapter.KEY_QUICK_REPLY_TEXT).build()),
      intent,
      resultsBundle,
    )
    val extracted = RemoteInput.getResultsFromIntent(intent)
      ?.getCharSequence(DeviceNotificationAdapter.KEY_QUICK_REPLY_TEXT)
      ?.toString()
    assertEquals("تم الاستلام!", extracted)
  }

  @Test
  fun `tapping contact name in chat header opens Contact Profile sheet with actions and shared media`() {
    val peerId = "a1b2c3d4e5f60718293a4b5c6d7e8f9012345678"
    val conv = ConversationThread(
      id = "dm_$peerId",
      type = ConversationType.DIRECT,
      title = "أحمد علي",
      peerId = peerId,
      alias = "ahmed.p2p",
      presence = PresenceStatus.ONLINE,
    )
    val mediaMessage = ChatMessage(
      id = "msg_media_1",
      conversationId = conv.id,
      senderId = peerId,
      senderName = "أحمد علي",
      text = "photo_trip.jpg",
      timestampMillis = 1_700_000_000_000L,
      isLocal = false,
      attachment = AttachmentInfo(
        id = "att_1",
        fileName = "photo_trip.jpg",
        mimeType = "image/jpeg",
        sizeBytes = 24_576L,
        localPathOrUri = "",
        isDownloaded = false,
      ),
    )
    val textMessage = ChatMessage(
      id = "msg_txt_1",
      conversationId = conv.id,
      senderId = peerId,
      senderName = "أحمد علي",
      text = "السلام عليكم",
      timestampMillis = 1_700_000_010_000L,
      isLocal = false,
    )

    var blockedPeerCalled = ""
    var callStarted = false
    var uiState by mutableStateOf(
      MirsalUiState(
        appLanguage = AppLanguage.ARABIC,
        activeConversationId = conv.id,
        conversations = listOf(conv),
      )
    )

    composeRule.setContent {
      CompositionLocalProvider(LocalStrings provides stringsFor(AppLanguage.ARABIC)) {
        MirsalTheme(darkTheme = true) {
          ChatWorkspacePanel(
            uiState = uiState,
            activeConversation = conv,
            messages = listOf(mediaMessage, textMessage),
            showBackButton = true,
            onBackToSidebar = {},
            onStartAudioCall = { callStarted = true },
            onStartVideoCall = {},
            onOpenConnectionSheet = {},
            onToggleDetailsDrawer = {},
            onDraftChange = {},
            onSendMessage = {},
            onAttachFileClick = {},
            onStartVoiceRecording = {},
            onStopAndSendVoiceNote = {},
            onCancelVoiceRecording = {},
            onReplyToMessage = {},
            onCancelReply = {},
            onToggleReaction = { _, _ -> },
            onBlockPeer = { id, name ->
              blockedPeerCalled = id
              uiState = uiState.copy(blockedPeers = listOf(BlockedPeer(id, name)))
            },
            onUnblockPeer = { id ->
              uiState = uiState.copy(blockedPeers = uiState.blockedPeers.filterNot { it.peerId == id })
            },
            onTogglePlayAttachment = {},
          )
        }
      }
    }

    // Swipe-to-reply wrapper exists for messages
    composeRule.onNodeWithTag("swipe_reply_box_msg_txt_1").assertIsDisplayed()

    // Tap person's name in chat header
    composeRule.onNodeWithTag("chat_header_profile_button").performClick()

    // Contact Profile sheet opens with name, Peer ID, action buttons, and shared media
    composeRule.onNodeWithTag("contact_profile_sheet").assertIsDisplayed()
    composeRule.onNodeWithTag("contact_profile_peer_id").assertIsDisplayed()
    composeRule.onNodeWithText(peerId).assertIsDisplayed()
    composeRule.onNodeWithTag("contact_profile_send_message").assertIsDisplayed()
    composeRule.onNodeWithTag("contact_profile_make_call").assertIsDisplayed()
    composeRule.onNodeWithTag("contact_profile_block_button").assertIsDisplayed()
    composeRule.onNodeWithText("photo_trip.jpg").assertIsDisplayed()

    // Test block confirmation flow
    composeRule.onNodeWithTag("contact_profile_block_button").performClick()
    composeRule.onNodeWithTag("contact_profile_confirm_block").performClick()
    assertEquals(peerId, blockedPeerCalled)

    // Test call action
    composeRule.onNodeWithTag("contact_profile_make_call").performClick()
    assertTrue(callStarted)
  }

  @Test
  fun `subscriber gate button disables and shows loading indicator while unlocking`() {
    var clickCount = 0
    composeRule.setContent {
      CompositionLocalProvider(LocalStrings provides stringsFor(AppLanguage.ARABIC)) {
        MirsalTheme(darkTheme = true) {
          SubscriberGateScreen(
            displayName = "طارق",
            alias = "",
            subscriberCode = "SUB-101",
            cellKey = "",
            myPeerId = "",
            gateError = null,
            localLanIp = "192.168.1.5",
            authorizedSubscribers = emptyList(),
            appLanguage = AppLanguage.ARABIC,
            themeMode = AppThemeMode.DARK,
            isUnlocking = true,
            onDisplayNameChange = {},
            onAliasChange = {},
            onSubscriberCodeChange = {},
            onCellKeyChange = {},
            onUnlockClick = { clickCount++ },
            onOpenSubscribersModal = {},
            onOpenQrModal = {},
            onImportBackupClick = {},
            onSetAppLanguage = {},
            onSetThemeMode = {},
          )
        }
      }
    }

    composeRule.onNodeWithTag("unlock_room_button").performScrollTo().assertIsDisplayed().assertIsNotEnabled()
    composeRule.onNodeWithTag("unlock_room_loading").assertIsDisplayed()
    assertEquals(0, clickCount)
  }
}
