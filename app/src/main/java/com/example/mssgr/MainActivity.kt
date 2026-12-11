package com.example.mssgr

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import com.example.mssgr.ui.theme.MssgrTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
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
    var currentScreen by remember { mutableStateOf<Screen>(Screen.Login) }
    var myLogin by remember { mutableStateOf("") }
    val viewModel: ChatViewModel = androidx.lifecycle.viewmodel.compose.viewModel()

    when (val screen = currentScreen) {
        Screen.Login -> {
            LoginScreen { login ->
                myLogin = login
                val serverUrl = "wss://gotten-skylight-fraying.ngrok-free.dev"
                viewModel.connect(login, serverUrl)
                currentScreen = Screen.Conversations
            }
        }
        Screen.Conversations -> {
            ConversationsScreen(
                myLogin = myLogin,
                onStartChat = { other -> currentScreen = Screen.Chat(other) },
                onStartSsh = { params -> currentScreen = Screen.SshTerminal(params) },
                onOpenCharacterArchive = { currentScreen = Screen.CharacterArchive }
            )
        }
        is Screen.Chat -> {
            ChatScreen(
                myLogin = myLogin,
                otherLogin = screen.otherLogin,
                onBack = { currentScreen = Screen.Conversations },
                onCall = { currentScreen = Screen.Call(screen.otherLogin) }
            )
        }
        is Screen.Call -> {
            CallScreen(
                myLogin = myLogin,
                otherLogin = screen.otherLogin,
                onEndCall = { currentScreen = Screen.Chat(screen.otherLogin) },
                viewModel = viewModel
            )
        }
        is Screen.SshTerminal -> {
            SshTerminalScreen(
                params = screen.params,
                onBack = { currentScreen = Screen.Conversations }
            )
        }
        Screen.CharacterArchive -> {
            CharacterExportScreen(onBack = { currentScreen = Screen.Conversations })
        }
    }
}

sealed class Screen {
    object Login : Screen()
    object Conversations : Screen()
    data class Chat(val otherLogin: String) : Screen()
    data class Call(val otherLogin: String) : Screen()
    data class SshTerminal(val params: SshConnectionParams) : Screen()
    object CharacterArchive : Screen()
}
