package com.example.mssgr

import android.content.Intent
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.mssgr.ui.theme.MssgrTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableSharedFlow

private val API_BASE_URL = BuildConfig.API_URL
private val WEB_SOCKET_URL = API_BASE_URL.replaceFirst("http", "ws") + "ws"
private const val TOKEN_REFRESH_INTERVAL_MS = 10 * 60 * 1000L

class MainActivity : ComponentActivity() {
    internal val callNavigationRequests = MutableSharedFlow<String>(replay = 1, extraBufferCapacity = 1)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        publishCallNavigationRequest(intent)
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

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        publishCallNavigationRequest(intent)
    }

    private fun publishCallNavigationRequest(intent: Intent?) {
        if (intent?.action != CallForegroundService.ACTION_SHOW_CALL) return
        val partner = intent.getStringExtra(CallForegroundService.EXTRA_PARTNER).orEmpty()
        if (partner.isNotBlank()) callNavigationRequests.tryEmit(partner)
    }

    override fun onDestroy() {
        if (isFinishing && !isChangingConfigurations) {
            val appViewModel = ViewModelProvider(
                application as App,
                ViewModelProvider.NewInstanceFactory()
            )[ChatViewModel::class.java]
            // A call keeps the app-scoped ViewModel and socket alive after the task is
            // removed. Without an active call, close the socket when the app is exited.
            if (appViewModel.calls.activeCallPartner.value == null) {
                appViewModel.disconnect()
            }
        }
        super.onDestroy()
    }
}

@androidx.compose.runtime.Composable
fun ChatApp() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    // A process-scoped owner keeps the WebRTC session alive if Android recreates
    // MainActivity while the foreground call service is still running.
    val chatViewModel: ChatViewModel = viewModel(
        viewModelStoreOwner = context.applicationContext as App,
        factory = ViewModelProvider.NewInstanceFactory()
    )
    val authRepository = chatViewModel.authRepository

    var session by remember { mutableStateOf<AuthTokens?>(null) }
    var restoringSession by remember { mutableStateOf(true) }
    var authenticating by remember { mutableStateOf(false) }
    var authenticationError by remember { mutableStateOf<String?>(null) }
    val navigationStack = remember { mutableStateListOf<Screen>() }
    var pendingCallPartner by remember { mutableStateOf<String?>(null) }
    var tab by androidx.compose.runtime.saveable.rememberSaveable(session?.username) { mutableStateOf(ChatTab.ALL) }
    val currentScreen = navigationStack.lastOrNull() ?: Screen.Login

    LaunchedEffect(Unit) {
        val activity = context as? MainActivity ?: return@LaunchedEffect
        activity.callNavigationRequests.collect { partner ->
            pendingCallPartner = partner
        }
    }

    LaunchedEffect(pendingCallPartner, restoringSession, session) {
        val partner = pendingCallPartner ?: return@LaunchedEffect
        if (restoringSession || session == null) return@LaunchedEffect
        if (partner != chatViewModel.calls.activeCallPartner.value) {
            pendingCallPartner = null
            return@LaunchedEffect
        }
        if (navigationStack.none { it == Screen.Conversations }) {
            navigationStack.add(Screen.Conversations)
        }
        if (navigationStack.lastOrNull() != Screen.Call(partner)) {
            navigationStack.add(Screen.Call(partner))
        }
        pendingCallPartner = null
    }

    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) {
            authRepository.savedLogin()?.let { accountSuffix(context, it) }
        }
        val restored = authRepository.refreshSession(API_BASE_URL)
        if (restored != null) {
            session = restored
            chatViewModel.connect(restored.username, API_BASE_URL, WEB_SOCKET_URL, restored.accessToken)
            navigationStack.add(Screen.Conversations)
            chatViewModel.calls.activeCallPartner.value?.let { partner ->
                navigationStack.add(Screen.Call(partner))
            }
        }
        if (restored == null) chatViewModel.endSession()
        restoringSession = false
    }

    LaunchedEffect(session?.refreshToken) {
        if (session == null) return@LaunchedEffect
        while (isActive) {
            val accessExpired = session?.expiresAt?.let { it <= System.currentTimeMillis() / 1000L } == true
            val serverDisconnected = chatViewModel.connectionState.value !is ConnectionState.Connected
            val refreshDelay = when {
                accessExpired -> 15_000L
                serverDisconnected -> 60_000L
                else -> TOKEN_REFRESH_INTERVAL_MS
            }
            delay(refreshDelay)
            val refreshed = authRepository.refreshSession(API_BASE_URL)
            if (refreshed != null) {
                session = refreshed
                chatViewModel.updateAccessToken(refreshed.accessToken)
            } else if (!authRepository.hasSavedSession()) {
                chatViewModel.endSession()
                session = null
                navigationStack.clear()
                authenticationError = "Сессия истекла. Войдите снова."
                break
            }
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
                chatViewModel.connect(
                    authenticated.username,
                    API_BASE_URL,
                    WEB_SOCKET_URL,
                    authenticated.accessToken
                )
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
            // Going back only hides the call UI. The foreground service and WebRTC
            // session continue until the user explicitly presses Hang up.
            navigationStack.removeAt(navigationStack.lastIndex)
        } else if (navigationStack.lastOrNull() == Screen.Conversations) {
            (context as? ComponentActivity)?.finish()
        }
    }

    fun endCurrentCall() {
        chatViewModel.calls.leaveCall()
        if (navigationStack.lastOrNull() is Screen.Call && navigationStack.size > 1) {
            navigationStack.removeAt(navigationStack.lastIndex)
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

    val login = session?.username
    if (login == null) {
        LoginScreen(
            onSubmit = ::submitAuthentication,
            loading = authenticating,
            error = authenticationError
        )
        return
    }

    val app = context.applicationContext as App
    val suffix = remember(login) { accountSuffix(app, login) }
    val ai = viewModel<LocalAiViewModel>(key = "ai$suffix") { LocalAiViewModel(app, suffix) }
    val archive = viewModel<CharacterExportViewModel>(key = "archive$suffix") { CharacterExportViewModel(app, suffix) }
    val recentChatCache = rememberRecentChatCache(login)
    val lists = ChatTab.entries.associateWith {
        androidx.compose.foundation.lazy.rememberLazyListState()
    }
    when (val screen = currentScreen) {
        Screen.Login -> Unit
        Screen.Conversations -> ConversationsScreen(
            cache = recentChatCache,
            aiViewModel = ai,
            characterViewModel = archive,
            myLogin = session?.username.orEmpty(),
            tab = tab,
            listState = lists.getValue(tab),
            onSelectTab = { tab = it },
            onLogout = {
                authRepository.logoutLocal()
                chatViewModel.endSession()
                navigationStack.clear()
                session = null
            },
            onStartChat = { navigateTo(Screen.Chat(it)) },
            onStartSsh = { navigateTo(Screen.SshTerminal(it)) },
            onOpenCharacterArchive = { navigateTo(Screen.CharacterArchive) },
            onOpenCharacterChat = { exportId, chatId -> navigateTo(Screen.CharacterArchiveChat(exportId, chatId)) },
            onOpenLocalAi = { navigateTo(Screen.LocalAiHome) },
            onOpenLocalAiChat = { navigateTo(Screen.LocalAiChat(it)) },
            // Use the same application-scoped instance that owns the server connection.
            // Otherwise ConversationsScreen creates a second ViewModel that never connects.
            viewModel = chatViewModel
        )
        is Screen.Chat -> ChatScreen(
            myLogin = session?.username.orEmpty(),
            otherLogin = screen.otherLogin,
            onBack = ::navigateBack,
            onCall = {
                if (navigationStack.lastOrNull() == screen) {
                    navigateTo(Screen.Call(chatViewModel.calls.activeCallPartner.value ?: screen.otherLogin))
                }
            },
            viewModel = chatViewModel
        )
        is Screen.Call -> CallScreen(
            myLogin = session?.username.orEmpty(),
            otherLogin = screen.otherLogin,
            onBack = ::navigateBack,
            onEndCall = ::endCurrentCall,
            calls = chatViewModel.calls
        )
        is Screen.SshTerminal -> SshTerminalScreen(
            params = screen.params,
            onBack = ::navigateBack
        )
        Screen.CharacterArchive -> CharacterExportScreen(
            viewModel = archive,
            aiViewModel = ai,
            onBack = ::navigateBack,
            onOpenAiChat = { navigateTo(Screen.LocalAiChat(it)) }
        )
        is Screen.CharacterArchiveChat -> CharacterExportScreen(
            viewModel = archive,
            aiViewModel = ai,
            onBack = ::navigateBack,
            initialExportId = screen.exportId,
            initialChatId = screen.chatId,
            onOpenAiChat = { navigateTo(Screen.LocalAiChat(it)) }
        )
        Screen.LocalAiHome -> LocalAiHomeScreen(
            vm = ai,
            onBack = ::navigateBack,
            onOpenChat = { navigateTo(Screen.LocalAiChat(it)) }
        )
        is Screen.LocalAiChat -> LocalAiChatScreen(
            vm = ai,
            chatId = screen.id,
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
    data class CharacterArchiveChat(val exportId: String, val chatId: String) : Screen()
    object LocalAiHome : Screen()
    data class LocalAiChat(val id: String) : Screen()
}
