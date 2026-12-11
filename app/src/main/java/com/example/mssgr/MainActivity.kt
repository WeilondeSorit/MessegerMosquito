package com.example.mssgr

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import com.example.mssgr.ui.theme.MssgrTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

private const val API_BASE_URL = "https://gotten-skylight-fraying.ngrok-free.dev"
private const val WEB_SOCKET_URL = "wss://gotten-skylight-fraying.ngrok-free.dev/ws"
private const val TOKEN_REFRESH_INTERVAL_MS = 10 * 60 * 1000L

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
    val scope = rememberCoroutineScope()
    val chatViewModel: ChatViewModel = androidx.lifecycle.viewmodel.compose.viewModel()
    val authRepository = remember { AuthRepository(context.applicationContext) }

    var session by remember { mutableStateOf<AuthTokens?>(null) }
    var restoringSession by remember { mutableStateOf(true) }
    var authenticating by remember { mutableStateOf(false) }
    var authenticationError by remember { mutableStateOf<String?>(null) }
    val navigationStack = remember { mutableStateListOf<Screen>() }
    val currentScreen = navigationStack.lastOrNull() ?: Screen.Login

    LaunchedEffect(Unit) {
        val restored = authRepository.refreshSession(API_BASE_URL)
        if (restored != null) {
            session = restored
            chatViewModel.connect(restored.username, WEB_SOCKET_URL, restored.accessToken)
            navigationStack.add(Screen.Conversations)
        }
        restoringSession = false
    }

    // Rotate refresh tokens well before the 15-minute JWT expiry. The server stores only
    // the hash of each refresh token and invalidates the previous one atomically.
    LaunchedEffect(session?.refreshToken) {
        if (session == null) return@LaunchedEffect
        while (isActive) {
            delay(TOKEN_REFRESH_INTERVAL_MS)
            val refreshed = authRepository.refreshSession(API_BASE_URL)
            if (refreshed != null) {
                session = refreshed
                chatViewModel.updateAccessToken(refreshed.accessToken)
            } else if (!authRepository.hasSavedSession()) {
                session = null
                navigationStack.clear()
                authenticationError = "Сессия истекла. Войдите снова."
                break
            }
            // On temporary network failures the cached refresh token remains in storage;
            // the next loop retries rather than discarding the user's session.
        }
    }

    fun submitAuthentication(username: String, password: String, register: Boolean) {
        scope.launch {
            authenticating = true
            authenticationError = null
            try {
                val authenticated = authRepository.authenticate(
                    apiBaseUrl = API_BASE_URL,
                    username = username,
                    password = password,
                    register = register
                )
                session = authenticated
                chatViewModel.connect(authenticated.username, WEB_SOCKET_URL, authenticated.accessToken)
                navigationStack.clear()
                navigationStack.add(Screen.Conversations)
            } catch (exception: Exception) {
                authenticationError = exception.message ?: "Не удалось выполнить авторизацию."
            } finally {
                authenticating = false
            }
        }
    }

    fun navigateTo(screen: Screen) {
        navigationStack.add(screen)
    }

    fun navigateBack() {
        if (navigationStack.size > 1) {
            if (navigationStack.lastOrNull() is Screen.Call) {
                chatViewModel.leaveCall()
            }
            navigationStack.removeAt(navigationStack.lastIndex)
        } else if (navigationStack.lastOrNull() == Screen.Conversations) {
            // Conversations is the authenticated root. Back exits the activity; it never
            // pushes or reveals the login screen again.
            (context as? ComponentActivity)?.finish()
        }
    }

    BackHandler(enabled = currentScreen != Screen.Login) {
        navigateBack()
    }

    if (restoringSession) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
        }
        return
    }

    when (val screen = currentScreen) {
        Screen.Login -> LoginScreen(
            onSubmit = ::submitAuthentication,
            loading = authenticating,
            error = authenticationError
        )
        Screen.Conversations -> ConversationsScreen(
            myLogin = session?.username.orEmpty(),
            onStartChat = { navigateTo(Screen.Chat(it)) },
            onStartSsh = { navigateTo(Screen.SshTerminal(it)) },
            onOpenCharacterArchive = { navigateTo(Screen.CharacterArchive) }
        )
        is Screen.Chat -> ChatScreen(
            myLogin = session?.username.orEmpty(),
            otherLogin = screen.otherLogin,
            onBack = ::navigateBack,
            onCall = { navigateTo(Screen.Call(screen.otherLogin)) },
            viewModel = chatViewModel
        )
        is Screen.Call -> CallScreen(
            myLogin = session?.username.orEmpty(),
            otherLogin = screen.otherLogin,
            onEndCall = ::navigateBack,
            viewModel = chatViewModel
        )
        is Screen.SshTerminal -> SshTerminalScreen(
            params = screen.params,
            onBack = ::navigateBack
        )
        Screen.CharacterArchive -> CharacterExportScreen(
            onBack = ::navigateBack
        )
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
