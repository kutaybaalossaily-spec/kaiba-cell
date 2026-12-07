package com.example

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ApplicationProvider
import com.example.crypto.DecentralizedIdentityCrypto
import com.example.data.WorkspaceRepository
import com.example.data.WorkspaceSnapshot
import com.example.model.AppLanguage
import com.example.model.ChatMessage
import com.example.model.ConversationThread
import com.example.model.ConversationType
import com.example.model.MirsalUiState
import com.example.model.PresenceStatus
import com.example.model.SwarmMember
import com.example.service.KaibaCellEngine
import com.example.ui.components.ChatWorkspacePanel
import com.example.ui.components.CreateSwarmModal
import com.example.ui.components.DetailsDrawerPanel
import com.example.ui.theme.LocalStrings
import com.example.ui.theme.MirsalTheme
import com.example.ui.theme.stringsFor
import com.example.webrtc.WebRtcEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SwarmFeaturesTest {

  @get:Rule
  val composeRule = createComposeRule()

  @Test
  fun `workspace repository encodes and decodes group avatarUri and mentionedPeerIds`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val repo = WorkspaceRepository(context)
    val group = ConversationThread(
      id = "swarm_avatar_test",
      type = ConversationType.SWARM_GROUP,
      title = "فريق المطورين",
      avatarUri = "/data/user/0/com.example/files/group_avatars/team.jpg",
      members = listOf(
        SwarmMember(
          peerId = "a1b2c3d4e5f60718293a4b5c6d7e8f9012345678",
          displayName = "كريم",
          isAdmin = true,
          presence = PresenceStatus.ONLINE,
        ),
        SwarmMember(
          peerId = "b1c2d3e4f5061728394a5b6c7d8e9f0123456789",
          displayName = "ليلى",
          isAdmin = false,
          presence = PresenceStatus.ONLINE,
        ),
      ),
    )
    val msg = ChatMessage(
      id = "msg_mention_1",
      conversationId = group.id,
      senderId = "b1c2d3e4f5061728394a5b6c7d8e9f0123456789",
      senderName = "ليلى",
      text = "مرحباً @كريم راجع التحديث",
      timestampMillis = 1_700_000_000_000L,
      isLocal = false,
      mentionedPeerIds = listOf("a1b2c3d4e5f60718293a4b5c6d7e8f9012345678"),
    )

    val snapshot = WorkspaceSnapshot(
      conversations = listOf(group),
      messagesByConversation = mapOf(group.id to listOf(msg)),
      pendingRequests = emptyList(),
    )
    val encoded = repo.encodeWorkspace(snapshot)
    val decoded = repo.decodeWorkspace(encoded)

    assertEquals(1, decoded.conversations.size)
    assertEquals(group.avatarUri, decoded.conversations.first().avatarUri)
    val decodedMsg = decoded.messagesByConversation[group.id]?.firstOrNull()
    assertNotNull(decodedMsg)
    assertEquals(listOf("a1b2c3d4e5f60718293a4b5c6d7e8f9012345678"), decodedMsg?.mentionedPeerIds)
  }

  @Test
  fun `typing at symbol in Swarm opens mention dropdown inserts mention and highlights bubble`() {
    val myPeerId = "1111111111111111111111111111111111111111"
    val targetPeerId = "2222222222222222222222222222222222222222"
    val conv = ConversationThread(
      id = "swarm_mentions_1",
      type = ConversationType.SWARM_GROUP,
      title = "مجموعة الهندسة",
      members = listOf(
        SwarmMember(peerId = myPeerId, displayName = "أحمد", isAdmin = true, presence = PresenceStatus.ONLINE),
        SwarmMember(peerId = targetPeerId, displayName = "خالد", isAdmin = false, presence = PresenceStatus.ONLINE),
      ),
    )
    val mentionMsgForMe = ChatMessage(
      id = "msg_for_me",
      conversationId = conv.id,
      senderId = targetPeerId,
      senderName = "خالد",
      text = "أهلاً @أحمد هل انتهيت؟",
      timestampMillis = 1_700_000_020_000L,
      isLocal = false,
      mentionedPeerIds = listOf(myPeerId),
    )

    var selectedTargetPeerId = ""
    var selectedTargetName = ""
    var uiState by mutableStateOf(
      MirsalUiState(
        appLanguage = AppLanguage.ARABIC,
        myPeerId = myPeerId,
        displayName = "أحمد",
        activeConversationId = conv.id,
        conversations = listOf(conv),
        draftMessage = "",
      )
    )

    composeRule.setContent {
      CompositionLocalProvider(LocalStrings provides stringsFor(AppLanguage.ARABIC)) {
        MirsalTheme(darkTheme = true) {
          ChatWorkspacePanel(
            uiState = uiState,
            activeConversation = conv,
            messages = listOf(mentionMsgForMe),
            showBackButton = true,
            onBackToSidebar = {},
            onStartAudioCall = {},
            onStartVideoCall = {},
            onOpenConnectionSheet = {},
            onToggleDetailsDrawer = {},
            onDraftChange = { uiState = uiState.copy(draftMessage = it) },
            onSendMessage = {},
            onAttachFileClick = {},
            onStartVoiceRecording = {},
            onStopAndSendVoiceNote = {},
            onCancelVoiceRecording = {},
            onReplyToMessage = {},
            onCancelReply = {},
            onToggleReaction = { _, _ -> },
            onTogglePlayAttachment = {},
            onMentionMemberSelected = { id, name ->
              selectedTargetPeerId = id
              selectedTargetName = name
            },
          )
        }
      }
    }

    // Message mentioning current user renders with mention highlight wrapper
    composeRule.onNodeWithTag("mention_highlight_bubble_msg_for_me").assertIsDisplayed()

    // Type '@' in the group message composer
    composeRule.onNodeWithTag("chat_message_input").performTextReplacement("@")

    // Mention suggestions list appears with group member 'خالد'
    composeRule.onNodeWithTag("mention_suggestions_list").assertIsDisplayed()
    composeRule.onNodeWithTag("mention_suggestion_$targetPeerId").assertIsDisplayed().performClick()

    assertTrue(uiState.draftMessage.contains("@خالد "))
    assertEquals(targetPeerId, selectedTargetPeerId)
    assertEquals("خالد", selectedTargetName)

    // Verify WebRTC mention DataChannel control payload shape
    val json = WebRtcEngine.buildMentionControlJson(
      conversationId = conv.id,
      targetPeerId = targetPeerId,
      senderId = myPeerId,
      senderName = "أحمد",
      messageId = "msg_1",
    )
    assertEquals("ctrl", json.getString("kind"))
    assertEquals("mention", json.getString("action"))
    assertEquals(targetPeerId, json.getString("targetPeerId"))
  }

  @Test
  fun `group details generates invite link and deep link intent filter opens and joins swarm`() {
    val myPeerId = "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"
    val conv = ConversationThread(
      id = "swarm_123",
      type = ConversationType.SWARM_GROUP,
      title = "خلية الابتكار",
      cellKey = "CELL-99",
      members = listOf(
        SwarmMember(peerId = myPeerId, displayName = "سامي", isAdmin = true, presence = PresenceStatus.ONLINE),
      ),
    )

    composeRule.setContent {
      CompositionLocalProvider(LocalStrings provides stringsFor(AppLanguage.ARABIC)) {
        MirsalTheme(darkTheme = true) {
          DetailsDrawerPanel(
            conversation = conv,
            messages = emptyList(),
            contacts = emptyList(),
            myPeerId = myPeerId,
            onAddMemberToSwarm = { _, _ -> },
            onToggleMemberAdmin = {},
            onRemoveMemberFromSwarm = {},
            onBuildSwarmInviteLink = {
              DecentralizedIdentityCrypto.buildSwarmInviteLink(
                groupId = it.id,
                title = it.title,
                cellKey = it.cellKey,
                adminPeerId = myPeerId,
                adminName = "سامي",
              )
            },
            onToggleMute = {},
            onClearMessages = {},
            onLeaveOrDeleteConversation = {},
            onOpenQr = {},
            onClose = {},
          )
        }
      }
    }

    composeRule.onNodeWithTag("swarm_change_avatar_button").performScrollTo().assertIsDisplayed()
    composeRule.onNodeWithTag("create_swarm_invite_link_button").performScrollTo().assertIsDisplayed().performClick()
    composeRule.onNodeWithTag("swarm_invite_link_text").performScrollTo().assertIsDisplayed()
    composeRule.onNodeWithTag("copy_swarm_invite_link_button").performScrollTo().assertIsDisplayed()

    val builtLink = DecentralizedIdentityCrypto.buildSwarmInviteLink(
      groupId = "swarm_123",
      title = "خلية الابتكار",
      cellKey = "CELL-99",
      adminPeerId = myPeerId,
      adminName = "سامي",
    )
    assertTrue(builtLink.startsWith("kaibacell://join?id=swarm_123"))

    val decoded = DecentralizedIdentityCrypto.decodeSwarmInviteLink(builtLink)
    assertTrue(decoded.isSuccess)
    assertEquals("swarm_123", decoded.getOrThrow().groupId)
    assertEquals("خلية الابتكار", decoded.getOrThrow().title)

    // Verify AndroidManifest resolves kaibacell://join?id=swarm_123 to MainActivity
    val context = ApplicationProvider.getApplicationContext<Context>()
    val resolveIntent = Intent(Intent.ACTION_VIEW, Uri.parse("kaibacell://join?id=swarm_123")).apply {
      setPackage(context.packageName)
    }
    val resolved = context.packageManager.queryIntentActivities(resolveIntent, PackageManager.MATCH_DEFAULT_ONLY)
    assertTrue(
      "Expected MainActivity intent filter to resolve kaibacell://join deep links",
      resolved.any { it.activityInfo.name == MainActivity::class.java.name },
    )

    // Verify KaibaCellEngine automatically joins and selects the group from the invite deep link
    val engine = KaibaCellEngine.getInstance(context)
    var joinError: String? = "unset"
    engine.joinSwarmFromInviteLink(builtLink) { err -> joinError = err }
    assertEquals(null, joinError)
    assertEquals("swarm_123", engine.uiState.value.activeConversationId)
    val joinedConv = engine.uiState.value.conversations.firstOrNull { it.id == "swarm_123" }
    assertNotNull(joinedConv)
    assertEquals(ConversationType.SWARM_GROUP, joinedConv?.type)
  }

  @Test
  fun `create swarm modal displays group avatar picker button`() {
    composeRule.setContent {
      CompositionLocalProvider(LocalStrings provides stringsFor(AppLanguage.ARABIC)) {
        MirsalTheme(darkTheme = true) {
          CreateSwarmModal(
            contacts = emptyList(),
            onCreateSwarm = { _, _, _, _ -> },
            onDismiss = {},
          )
        }
      }
    }

    composeRule.onNodeWithTag("create_swarm_avatar_picker").assertIsDisplayed()
    composeRule.onNodeWithTag("create_swarm_avatar_button").assertIsDisplayed()
    composeRule.onNodeWithText("اختيار صورة للمجموعة").assertIsDisplayed()
  }
}
