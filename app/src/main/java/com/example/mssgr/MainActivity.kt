package com.example.mssgr

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import com.example.mssgr.ui.theme.MssgrTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MssgrTheme {
                Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    ChatApp()
                }
            }
        }
    }
}

@Composable
fun ChatApp() {
    // Состояние навигации
    var currentScreen by remember { mutableStateOf<Screen>(Screen.Login) }
    var myLogin by remember { mutableStateOf("") }
    var otherLogin by remember { mutableStateOf("") }

    // Общая ViewModel для сохранения WebSocket-соединения
    val viewModel: ChatViewModel = androidx.lifecycle.viewmodel.compose.viewModel()

    when (currentScreen) {
        Screen.Login -> {
            LoginScreen { login ->
                myLogin = login
                // Укажите реальный адрес вашего сервера
                val serverUrl = "wss://9fb489f06a369f8b-188-232-4-33.serveousercontent.com" // замените на ваш
                viewModel.connect(login, serverUrl)
                currentScreen = Screen.Conversations
            }
        }
        Screen.Conversations -> {
            ConversationsScreen(
                myLogin = myLogin,
                onStartChat = { other ->
                    otherLogin = other
                    currentScreen = Screen.Chat
                }
            )
        }
        Screen.Chat -> {
            ChatScreen(
                myLogin = myLogin,
                otherLogin = otherLogin,
                onBack = { currentScreen = Screen.Conversations }
            )
        }
    }
}

sealed class Screen {
    object Login : Screen()
    object Conversations : Screen()
    object Chat : Screen()
}