package com.example.mssgr

import android.graphics.Bitmap
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import com.example.mssgr.ui.theme.MssgrTheme
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import java.util.UUID

class ChatAppearanceTest {
    @get:Rule val compose = createComposeRule()
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val store = ChatAppearanceStore(context)
    private val account = UUID.randomUUID().toString()

    @Test fun appearanceIsLocalToChatAndAccount() = runBlocking {
        val human = humanStyle(account, "same")
        val ai = ollamaStyle(account, "same")
        val archive = archiveStyle(account, "export", "same")
        val keys = listOf(human, ai, archive)
        try {
            val photo = Bitmap.createBitmap(64, 32, Bitmap.Config.ARGB_8888)
            store.save(human, ChatAppearance(Wallpaper.PHOTO, photo = photo), true)
            store.save(ai, ChatAppearance(Wallpaper.STARS, largeText = true), false)
            store.save(archive, ChatAppearance(Wallpaper.CITY, dim = true), false)
            val fresh = ChatAppearanceStore(context)
            assertEquals(64, fresh.load(human).photo?.width)
            assertEquals(Wallpaper.STARS, fresh.load(ai).wallpaper)
            assertTrue(fresh.load(ai).largeText)
            assertTrue(fresh.load(archive).dim)
            assertEquals(ChatAppearance(), fresh.load(humanStyle("other-$account", "same")))
            assertEquals(ChatAppearance(), fresh.load(archiveStyle(account, "different", "same")))
            store.clear(keys)
            keys.forEach { assertEquals(ChatAppearance(), fresh.load(it)) }
        } finally {
            store.clear(keys)
        }
    }

    @Test fun loginAndRegistrationKeepValidationAndTypedNickname() {
        compose.setContent {
            MssgrTheme {
                LoginScreen({ _, _, _ -> error("Unexpected submission") }, false, null)
            }
        }
        compose.onNodeWithText("Войти").assertIsNotEnabled()
        compose.onAllNodes(hasSetTextAction())[0].performTextInput("nickname")
        compose.onNodeWithText("Создать аккаунт").performScrollTo().performTouchInput { click() }
        compose.onNodeWithText("nickname").assertExists()
        compose.onAllNodes(hasSetTextAction()).assertCountEquals(3)
        compose.onNodeWithText("Зарегистрироваться").assertIsNotEnabled()
    }

    private fun openSettings() {
        val settings = hasContentDescription("Настройки чата") and isEnabled()
        compose.waitUntil(5000) { compose.onAllNodes(settings).fetchSemanticsNodes().isNotEmpty() }
        compose.onNode(settings).performTouchInput { click() }
    }

    @Test fun bookmarkOpensSameChatFromSavedAndAiTabs() {
        val aiChat = LocalAiChat(title = "Вера", model = "ollama", messages = listOf(
            LocalAiMessage("assistant", "Давай начнём новую историю!")
        ))
        val older = List(80) { index ->
            LocalAiChat(title = "Chat $index", model = "ollama", updatedAt = aiChat.updatedAt - (index + 1) * 1000L)
        }
        LocalAiStore(context, account).save(listOf(aiChat) + older)
        val app = context.applicationContext as App
        val ai = LocalAiViewModel(app, account)
        val archive = CharacterExportViewModel(app, account)
        val people = ChatViewModel()
        var opened = ""
        compose.setContent {
            MssgrTheme(darkTheme = false) {
                Box(Modifier.requiredWidth(360.dp)) {
                    var tab by remember { mutableStateOf(ChatTab.ALL) }
                    ConversationsScreen(
                        myLogin = account, tab = tab, listState = rememberLazyListState(),
                        onSelectTab = { tab = it }, onLogout = {}, onStartChat = {}, onStartSsh = {},
                        onOpenCharacterArchive = {}, onOpenCharacterChat = { _, _ -> },
                        onOpenLocalAi = {}, onOpenLocalAiChat = { opened = it },
                        viewModel = people, aiViewModel = ai, characterViewModel = archive
                    )
                }
            }
        }
        compose.waitUntil(5000) { compose.onAllNodesWithText("Вера").fetchSemanticsNodes().isNotEmpty() }
        val list = compose.onNode(hasScrollToIndexAction())
        list.performScrollToIndex(80)
        compose.onNodeWithText("Chat 79").assertIsDisplayed()
        list.performScrollToIndex(0)
        compose.onNode(hasContentDescription("Действия с чатом") and hasAnyAncestor(hasText("Вера")),
            useUnmergedTree = false).performTouchInput { click() }
        compose.onNodeWithText("Сохранить").performTouchInput { click() }
        compose.onNodeWithText("Сохранённые").performTouchInput { click() }
        compose.waitUntil(5000) { compose.onAllNodesWithContentDescription("Сохранено").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Вера").performTouchInput { click() }
        compose.runOnIdle { assertEquals(aiChat.id, opened); opened = "" }
        compose.onNodeWithText("Чаты с ИИ").performTouchInput { click() }
        compose.onNodeWithText("Персонажи Ollama").assertIsDisplayed()
        compose.onNodeWithText("Вера").performTouchInput { click() }
        compose.runOnIdle { assertEquals(aiChat.id, opened) }
    }

    @Test fun previewCanBeCancelledAndAppliedWithoutLosingDraft() {
        val key = humanStyle(account, "friend")
        try {
            compose.setContent {
                MssgrTheme(darkTheme = false) {
                    Box(Modifier.requiredWidth(340.dp)) {
                        LandscapeScaffold("Алексей", "Личный чат", onBack = {}, chatKey = key) { padding ->
                            Column(Modifier.fillMaxSize().padding(padding), verticalArrangement = Arrangement.Bottom) {
                                MessageBubble(ChatMessage("friend", "me", "Привет! Ты сегодня свободен?", 1234))
                                MessageBubble(ChatMessage("me", "friend", "Да, давай встретимся в парке.", 1345, true))
                                var draft by remember { mutableStateOf("До встречи!") }
                                MessageComposer(draft, { draft = it }, true) {}
                            }
                        }
                    }
                }
            }
            openSettings()
            compose.onNodeWithText("Закат").performScrollTo().performTouchInput { click() }
            compose.onNodeWithText("Отмена").performTouchInput { click() }
            openSettings()
            compose.onNodeWithText("Лес").assertIsSelected()
            compose.onNodeWithText("Сумерки").performScrollTo().performTouchInput { click() }
            compose.onNodeWithText("Крупный текст").performScrollTo().performTouchInput { click() }
            compose.onNodeWithText("Применить").performTouchInput { click() }
            compose.waitUntil(5000) { compose.onAllNodesWithText("Применить").fetchSemanticsNodes().isEmpty() }
            compose.onNodeWithText("До встречи!").assertIsDisplayed()
            assertEquals(ChatAppearance(Wallpaper.STARS, largeText = true), runBlocking { store.load(key) })
        } finally {
            runBlocking { store.clear(listOf(key)) }
        }
    }

    @OptIn(ExperimentalTestApi::class)
    @Test fun sendByTouchImeAndEnterRespectsDisabledState() {
        val sent = mutableListOf<String>()
        var available by mutableStateOf(false)
        compose.setContent {
            MssgrTheme(darkTheme = true) {
                var draft by remember { mutableStateOf("") }
                MessageComposer(draft, { draft = it }, available) {
                    sent += draft
                    draft = ""
                }
            }
        }
        val field = compose.onNode(hasSetTextAction())
        val button = compose.onNodeWithContentDescription("Отправить")
        field.performTextInput("Один")
        field.performImeAction()
        button.assertIsNotEnabled()
        compose.runOnIdle { available = true }
        button.performTouchInput { click() }
        field.performTextInput("Два")
        field.performImeAction()
        field.performTextInput("Три")
        field.performKeyInput { pressKey(Key.Enter) }
        field.performTextInput("   ")
        button.assertIsNotEnabled()
        compose.runOnIdle { assertEquals(listOf("Один", "Два", "Три"), sent) }
    }
}
