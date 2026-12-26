package com.example.mssgr

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.runtime.*
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.InputModeManager
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import com.example.mssgr.ui.theme.MssgrTheme
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class CallPulseTest {
    @get:Rule val compose = createComposeRule()

    private var state by mutableStateOf<CallState>(CallState.WaitingForOther)
    private var reconnecting by mutableStateOf(false)
    private var shown by mutableStateOf(true)
    private var exits = 0
    private var minimizes = 0
    private var speaker by mutableStateOf(false)
    private var muted by mutableStateOf(false)
    private var shares = 0
    private var previews = 0
    private lateinit var input: InputModeManager

    private fun show(still: Boolean = false, wide: Boolean = false) {
        compose.setContent {
            MssgrTheme {
                input = LocalInputModeManager.current
                val size = if (wide) Modifier.requiredSize(560.dp, 280.dp)
                    else Modifier.requiredSize(320.dp, 560.dp)
                if (shown) Box(size) {
                    CallPulse(
                        local = "Лена", remote = "Александр", state = state, reconnecting = reconnecting,
                        muted = muted, speaker = speaker, sharing = false, shareError = null,
                        onMinimize = { minimizes++ },
                        onHangUp = { exits++; shown = false },
                        onSpeaker = { speaker = !speaker }, onMute = { muted = !muted },
                        onShare = { shares++ }, onView = { previews++ }, reducedMotion = still
                    )
                }
            }
        }
    }

    private fun node(label: String) = compose.onNodeWithContentDescription(label)
    private fun tap(label: String) = node(label).performTouchInput { click() }
    private fun center(name: String) = node(name).fetchSemanticsNode().boundsInRoot.center

    @Test fun cancellingTouchDoesNotHangUpAndControlsFollowConnection() {
        show()
        compose.onNodeWithText("Вызов…").assertIsDisplayed()
        node("Александр").assertDoesNotExist()
        node("Включить громкую связь").assertDoesNotExist()
        node("Завершить звонок").performTouchInput { down(center); cancel() }
        compose.runOnIdle { assertEquals(0, exits); state = CallState.Connecting }
        compose.onNodeWithText("Подключение…").assertIsDisplayed()
        val end = center("Завершить звонок")
        compose.runOnIdle { state = CallState.Connected }
        compose.mainClock.advanceTimeBy(900)
        assertTrue(center("Лена").y < center("Александр").y)
        assertEquals(end, center("Завершить звонок"))
        tap("Выключить микрофон")
        node("Включить микрофон").assertIsDisplayed()
        tap("Демонстрация экрана")
        tap("Посмотреть экран собеседника")
        tap("Завершить звонок")
        compose.runOnIdle {
            assertEquals(1, shares)
            assertEquals(1, previews)
            assertEquals(1, exits)
            assertEquals(0, minimizes)
        }
    }

    @Test fun recoveryReversesSplitAndHangupCancelsReveal() {
        show()
        val origin = center("Лена")
        compose.mainClock.autoAdvance = false
        compose.runOnIdle { state = CallState.Connected }
        compose.mainClock.advanceTimeBy(96)
        assertTrue(center("Лена").y < origin.y)
        node("Посмотреть экран собеседника").assertDoesNotExist()
        compose.runOnIdle { reconnecting = true }
        compose.mainClock.advanceTimeBy(1200)
        compose.onNodeWithText("Восстановление соединения…").assertIsDisplayed()
        assertEquals(origin, center("Лена"))
        node("Александр").assertDoesNotExist()
        compose.runOnIdle { reconnecting = false }
        compose.mainClock.advanceTimeBy(96)
        tap("Завершить звонок")
        compose.mainClock.advanceTimeBy(1500)
        compose.mainClock.autoAdvance = true
        node("Лена").assertDoesNotExist()
        compose.runOnIdle { assertEquals(1, exits) }
    }

    @OptIn(ExperimentalTestApi::class, ExperimentalComposeUiApi::class)
    @Test fun keyboardAndReducedMotionOnWideLayout() {
        show(still = true, wide = true)
        compose.runOnIdle { input.requestInputMode(InputMode.Keyboard) }
        compose.waitUntil(5000) { input.inputMode == InputMode.Keyboard }
        fun press(key: Key) = compose.onRoot().performKeyInput { pressKey(key) }
        node("Свернуть экран звонка").assertIsFocused()
        compose.mainClock.autoAdvance = false
        compose.runOnIdle { state = CallState.Connected }
        compose.mainClock.advanceTimeBy(32)
        val local = center("Лена")
        assertTrue(local.x < center("Александр").x)
        node("Посмотреть экран собеседника").assertIsDisplayed()
        compose.mainClock.advanceTimeBy(400)
        assertEquals(local, center("Лена"))
        compose.mainClock.autoAdvance = true
        press(Key.Tab)
        node("Включить громкую связь").assertIsFocused()
        press(Key.Enter)
        node("Выключить громкую связь").assertIsDisplayed()
        press(Key.Escape)
        compose.runOnIdle { assertEquals(1, minimizes); assertEquals(0, exits) }
    }
}
