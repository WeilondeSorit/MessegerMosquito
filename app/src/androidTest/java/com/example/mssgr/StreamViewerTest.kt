package com.example.mssgr

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class StreamViewerTest {
    @get:Rule val compose = createComposeRule()

    @Test fun expandAndReturnKeepsCallActive() {
        var returns = 0
        var hangups = 0
        compose.setContent {
            var expanded by remember { mutableStateOf(false) }
            MaterialTheme {
                if (expanded) {
                    FullScreenStream(null, null, onReturn = { returns++ }, onEndCall = { hangups++ })
                } else {
                    RemoteScreenViewerDialog("test", null, null, onExpand = { expanded = true }, onDismiss = {})
                }
            }
        }

        compose.onNodeWithContentDescription("На весь экран").performClick()
        compose.onNodeWithText("Завершить звонок").assertIsDisplayed()
        compose.onNodeWithText("<").assertIsDisplayed().performClick()
        compose.runOnIdle {
            assertEquals(1, returns)
            assertEquals(0, hangups)
        }
    }

    @Test fun hangUpDoesNotTriggerBackNavigation() {
        var returns = 0
        var hangups = 0
        compose.setContent {
            FullScreenStream(null, null, onReturn = { returns++ }, onEndCall = { hangups++ })
        }
        compose.onNodeWithText("Завершить звонок").performClick()
        compose.runOnIdle {
            assertEquals(0, returns)
            assertEquals(1, hangups)
        }
    }
}
