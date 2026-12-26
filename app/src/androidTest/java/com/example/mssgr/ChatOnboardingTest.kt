package com.example.mssgr

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.InputModeManager
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Density
import com.example.mssgr.ui.theme.MssgrTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class ChatOnboardingTest {
    @get:Rule val compose = createComposeRule()

    private fun tap(text: String) {
        compose.onNodeWithText(text).performTouchInput { click() }
    }

    private fun next() {
        compose.onNodeWithContentDescription("Далее").performTouchInput { click() }
    }

    @Test fun touchSelectionClearBackAndRestoreOnNarrowScreen() {
        val restore = StateRestorationTester(compose)
        var opened: ChatDestination? = null
        restore.setContent {
            MssgrTheme(darkTheme = false) {
                Box(Modifier.requiredWidth(320.dp)) {
                    ChatOnboarding({}, { opened = it })
                }
            }
        }
        tap("Начать")
        compose.onNodeWithContentDescription("Далее").assertIsNotEnabled()
        compose.onNodeWithText("С другом").performTouchInput { down(center); cancel() }.assertIsNotSelected()
        tap("С другом")
        compose.onNodeWithContentDescription("Совпадений: 1").assertExists()
        compose.onNodeWithContentDescription("Очистить ответ").performTouchInput { click() }
        compose.onNodeWithContentDescription("Совпадений: 0").assertExists()
        tap("С новым персонажем")
        next()
        tap("Придумать историю")
        restore.emulateSavedInstanceStateRestore()
        compose.onNodeWithText("Придумать историю").assertIsSelected()
        compose.onNodeWithContentDescription("Совпадений: 2").assertExists()
        next()
        tap("Пропустить")
        compose.mainClock.advanceTimeBy(800)
        compose.onNodeWithText("Совпадения по ответам").assertIsDisplayed()
        compose.onNodeWithContentDescription("Назад").performTouchInput { click() }
        tap("Сервер Ollama")
        next()
        tap("К персонажам")
        compose.runOnIdle { assertEquals(ChatDestination.OLLAMA, opened) }
    }

    @OptIn(ExperimentalTestApi::class, androidx.compose.ui.ExperimentalComposeUiApi::class)
    @Test fun keyboardSelectionAndEscapeWithReducedMotion() {
        var closed = false
        lateinit var input: InputModeManager
        compose.setContent {
            MssgrTheme(darkTheme = true) {
                input = LocalInputModeManager.current
                ChatOnboarding({ closed = true }, {}, reducedMotion = true)
            }
        }
        // Synthetic key events bypass Android's switch out of touch mode.
        compose.runOnIdle { input.requestInputMode(InputMode.Keyboard) }
        compose.waitUntil { input.inputMode == InputMode.Keyboard }
        fun press(key: Key) = compose.onRoot().performKeyInput { pressKey(key) }
        compose.onNodeWithText("Начать").assertIsFocused()
        press(Key.Enter)
        compose.onNodeWithText("С другом").assertIsFocused()
        press(Key.Tab)
        press(Key.Enter)
        compose.onNodeWithText("С новым персонажем").assertIsSelected()
        press(Key.Tab)
        press(Key.Tab)
        press(Key.Tab)
        compose.onNodeWithContentDescription("Далее").assertIsFocused()
        press(Key.Enter)
        compose.onNodeWithText("Перечитать переписку").assertIsFocused()
        press(Key.Escape)
        compose.runOnIdle { assertEquals(true, closed) }
    }

    @Test fun closeDuringResultTransitionCancelsPendingPresentation() {
        var showing by mutableStateOf(true)
        compose.setContent {
            MssgrTheme {
                if (showing) CompositionLocalProvider(LocalDensity provides Density(1f)) {
                    ChatOnboarding({ showing = false }, { error("Unexpected navigation") })
                }
            }
        }
        compose.onNodeWithText("Начать").performClick()
        compose.onNodeWithText("С другом").performClick()
        compose.onNodeWithContentDescription("Далее").performClick()
        compose.onNodeWithText("Пропустить").performClick()
        compose.onNodeWithText("3 из 3").assertExists()
        compose.mainClock.autoAdvance = false
        compose.onNodeWithText("Пропустить").performClick()
        compose.mainClock.advanceTimeBy(64)
        compose.onNodeWithText("Начать чат").assertIsEnabled()
        compose.onNodeWithContentDescription("Закрыть").performClick()
        compose.mainClock.advanceTimeBy(1200)
        compose.mainClock.autoAdvance = true
        compose.onNodeWithText("Ваш результат").assertDoesNotExist()
        compose.runOnIdle { assertEquals(false, showing) }
    }

    @Test fun tieUsesFirstAnswerAndRepeatedSelectionDoesNotDoubleCount() {
        var opened: ChatDestination? = null
        compose.setContent {
            MssgrTheme {
                ChatOnboarding({}, { opened = it }, reducedMotion = true)
            }
        }
        tap("Начать")
        tap("С персонажем из старого чата")
        next()
        tap("Созвониться")
        tap("Созвониться")
        next()
        tap("Сервер Ollama")
        compose.onNodeWithContentDescription("Совпадений: 1").assertExists()
        next()
        compose.onNodeWithText("При равном счёте выбираем по первому ответу.").assertExists()
        tap("Открыть архив")
        compose.runOnIdle { assertEquals(ChatDestination.ARCHIVE, opened) }
    }

    @Test fun skipAllShowsImmediateResultAndClosesWithoutOpeningAChat() {
        var closed = false
        compose.setContent {
            MssgrTheme {
                ChatOnboarding({ closed = true }, { error("Unexpected navigation") }, reducedMotion = true)
            }
        }
        tap("Начать")
        repeat(3) { tap("Пропустить") }
        compose.onNodeWithContentDescription("Подбираем чат").assertDoesNotExist()
        tap("К чатам")
        compose.runOnIdle { assertEquals(true, closed) }
    }
}
