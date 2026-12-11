package com.example.mssgr

import android.content.Context
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.mssgr.ui.theme.MssgrTheme

private const val SERVER_URL = "wss://gotten-skylight-fraying.ngrok-free.dev"
private const val SESSION_PREFERENCES = "mssgr_session"
private const val SESSION_LOGIN_KEY = "saved_login"

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            MssgrTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    ChatApp()
                }
            }
        }
    }
}

@Composable
fun ChatApp() {
    val context = LocalContext.current
    val sessionPreferences = remember(context) {
        context.getSharedPreferences(SESSION_PREFERENCES, Context.MODE_PRIVATE)
    }
    val savedLogin = remember(sessionPreferences) {
        sessionPreferences.getString(SESSION_LOGIN_KEY, null)
            ?.takeIf { it.isNotBlank() }
    }

    var currentScreen by remember {
        mutableStateOf<Screen>(
            if (savedLogin == null) Screen.Login else Screen.Conversations
        )
    }
    var myLogin by remember { mutableStateOf(savedLogin.orEmpty()) }
    val backStack = remember(savedLogin) {
        mutableStateListOf<Screen>().apply {
            // Treat the login screen as the previous destination even when a saved
            // session lets us skip rendering it on startup.
            if (savedLogin != null) add(Screen.Login)
        }
    }
    var connectionLogin by remember { mutableStateOf(savedLogin.orEmpty()) }
    val chatViewModel: ChatViewModel = viewModel()

    fun navigateTo(destination: Screen) {
        backStack.add(currentScreen)
        currentScreen = destination
    }

    fun navigateBack() {
        if (backStack.isNotEmpty()) {
            currentScreen = backStack.removeAt(backStack.lastIndex)
        }
    }

    // A restored session reconnects automatically. The existing WebSocket handshake
    // still sends only the username, exactly as it did before this UI change.
    LaunchedEffect(savedLogin) {
        if (savedLogin != null) {
            chatViewModel.connect(savedLogin, SERVER_URL)
            connectionLogin = savedLogin
        }
    }

    // Back returns to the screen that opened the current one. On an active call,
    // release call resources before leaving the call screen.
    BackHandler(enabled = backStack.isNotEmpty()) {
        if (currentScreen is Screen.Call) {
            chatViewModel.leaveCall()
        }
        navigateBack()
    }

    when (val screen = currentScreen) {
        Screen.Login -> {
            LoginScreen { login ->
                val normalizedLogin = login.trim()
                if (normalizedLogin.isNotEmpty()) {
                    // Save the username before connecting. If the connection fails,
                    // ChatViewModel keeps retrying and the next app launch reconnects too.
                    sessionPreferences.edit()
                        .putString(SESSION_LOGIN_KEY, normalizedLogin)
                        .apply()

                    myLogin = normalizedLogin
                    val connectionHasFailed =
                        chatViewModel.connectionState.value is ConnectionState.Error
                    if (normalizedLogin != connectionLogin || connectionHasFailed) {
                        chatViewModel.connect(normalizedLogin, SERVER_URL)
                        connectionLogin = normalizedLogin
                    }
                    navigateTo(Screen.Conversations)
                }
            }
        }

        Screen.Conversations -> {
            ConversationsScreen(
                myLogin = myLogin,
                onStartChat = { other -> navigateTo(Screen.Chat(other)) },
                onStartSsh = { params -> navigateTo(Screen.SshTerminal(params)) },
                onOpenCharacterArchive = { navigateTo(Screen.CharacterArchive) }
            )
        }

        is Screen.Chat -> {
            ChatScreen(
                myLogin = myLogin,
                otherLogin = screen.otherLogin,
                onBack = ::navigateBack,
                onCall = { navigateTo(Screen.Call(screen.otherLogin)) }
            )
        }

        is Screen.Call -> {
            CallScreen(
                myLogin = myLogin,
                otherLogin = screen.otherLogin,
                onEndCall = ::navigateBack,
                viewModel = chatViewModel
            )
        }

        is Screen.SshTerminal -> {
            SshTerminalScreen(
                params = screen.params,
                onBack = ::navigateBack
            )
        }

        Screen.CharacterArchive -> {
            CharacterExportScreen(onBack = ::navigateBack)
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
