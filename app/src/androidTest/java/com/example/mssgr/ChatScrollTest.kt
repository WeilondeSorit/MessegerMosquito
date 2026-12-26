package com.example.mssgr

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import org.junit.Rule
import org.junit.Test

class ChatScrollTest {
    @get:Rule val compose = createComposeRule()

    @Test fun followsNewMessagesAndKeepsAnchorWhenHistoryLoads() {
        var rows by mutableStateOf((1..80).toList())
        var height by mutableStateOf(350.dp)
        compose.setContent {
            val state = rememberLazyListState()
            ChatScroll("test", state, rows.size, rows.last(), -1, onSave = {})
            LazyColumn(Modifier.height(height).testTag("timeline"), state = state, reverseLayout = true) {
                items(rows.asReversed(), key = { it }) {
                    Text("row $it", Modifier.height(60.dp))
                }
            }
        }
        compose.onNodeWithText("row 80").assertIsDisplayed()
        compose.runOnIdle { height = 150.dp }
        compose.onNodeWithText("row 80").assertIsDisplayed()
        compose.onNodeWithTag("timeline").performScrollToIndex(30)
        compose.onNodeWithText("row 50").assertIsDisplayed()
        compose.runOnIdle { rows = (-10..0).toList() + rows }
        compose.onNodeWithText("row 50").assertIsDisplayed()
        compose.runOnIdle { rows = rows + 81 }
        compose.onNodeWithText("row 81").assertIsDisplayed()
    }
}
