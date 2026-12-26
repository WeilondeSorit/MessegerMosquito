package com.example.mssgr

import android.app.Activity
import android.content.ActivityNotFoundException
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

internal val mint = Color(0xFF8DE0A6)
internal val ink = Color(0xFF09241E)

@Composable
internal fun landscapeButtonColors() = ButtonDefaults.buttonColors(
    containerColor = mint, contentColor = ink,
    disabledContainerColor = ink, disabledContentColor = mint.copy(alpha = .7f)
)

@Composable
internal fun LightSystemIcons() {
    val window = (LocalContext.current as? Activity)?.window ?: return
    val view = LocalView.current
    DisposableEffect(window, view) {
        val controller = WindowCompat.getInsetsController(window, view)
        val darkStatus = controller.isAppearanceLightStatusBars
        val darkNavigation = controller.isAppearanceLightNavigationBars
        controller.isAppearanceLightStatusBars = false
        controller.isAppearanceLightNavigationBars = false
        onDispose {
            controller.isAppearanceLightStatusBars = darkStatus
            controller.isAppearanceLightNavigationBars = darkNavigation
        }
    }
}

internal val LocalLargeMessages = compositionLocalOf { false }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun LandscapeScaffold(
    title: String,
    subtitle: String? = null,
    onBack: (() -> Unit)? = null,
    wallpaper: Wallpaper = Wallpaper.FOREST,
    chatKey: String? = null,
    actions: @Composable RowScope.() -> Unit = {},
    bottomBar: @Composable () -> Unit = {},
    content: @Composable (PaddingValues) -> Unit
) {
    LightSystemIcons()
    val context = LocalContext.current
    val store = remember(context) { ChatAppearanceStore(context) }
    var saved by remember(chatKey) { mutableStateOf<ChatAppearance?>(null) }
    var settings by rememberSaveable(chatKey) { mutableStateOf(false) }
    LaunchedEffect(chatKey) {
        if (chatKey != null) saved = store.load(chatKey)
    }
    val style = saved ?: ChatAppearance(wallpaper)
    Box(Modifier.fillMaxSize().background(ink)) {
        Crossfade(style, label = "Обои") { Background(it) }
        CompositionLocalProvider(LocalLargeMessages provides style.largeText) {
            Scaffold(
                containerColor = Color.Transparent,
                contentColor = Color.White,
                topBar = {
                    TopAppBar(
                        title = {
                            Column {
                                Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                if (!subtitle.isNullOrBlank()) Text(subtitle, style = MaterialTheme.typography.labelMedium,
                                    color = mint, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        },
                        navigationIcon = {
                            if (onBack != null) IconButton(onClick = onBack) {
                                Icon(Icons.AutoMirrored.Filled.ArrowBack, "Назад")
                            }
                        },
                        actions = {
                            actions()
                            if (chatKey != null) IconButton(onClick = { settings = true }, enabled = saved != null) {
                                Icon(Icons.Default.Wallpaper, "Настройки чата")
                            }
                        },
                        colors = TopAppBarDefaults.topAppBarColors(
                            containerColor = Color.Transparent,
                            navigationIconContentColor = Color.White,
                            titleContentColor = Color.White,
                            actionIconContentColor = Color.White
                        )
                    )
                },
                bottomBar = bottomBar,
                content = content
            )
        }
    }
    if (chatKey != null && settings && saved != null) {
        key(chatKey) {
            ChatSettings(style, onDismiss = { settings = false }) { updated ->
                store.save(chatKey, updated, updated.photo !== style.photo)
                saved = updated
                settings = false
            }
        }
    }
}

@Composable
private fun Background(style: ChatAppearance) {
    Box(Modifier.fillMaxSize().background(ink)) {
        val scene = style.wallpaper.scene
        when {
            scene != null -> GuideLandscape(scene, static = true)
            style.photo != null -> Image(style.photo.asImageBitmap(), null, Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop)
        }
        Box(Modifier.matchParentSize().background(Color.Black.copy(
            alpha = if (style.dim) .65f else if (style.photo != null) .38f else .1f
        )))
        if (style.photo != null) {
            Box(Modifier.fillMaxWidth().height(152.dp).background(androidx.compose.ui.graphics.Brush.verticalGradient(
                listOf(Color.Black.copy(alpha = .7f), Color.Transparent))))
        }
    }
}

@Composable
private fun ChatSettings(
    original: ChatAppearance,
    onDismiss: () -> Unit,
    onSave: suspend (ChatAppearance) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var draft by remember { mutableStateOf(original) }
    var saving by remember { mutableStateOf(false) }
    var reading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) scope.launch {
            reading = true
            error = null
            try {
                draft = draft.copy(wallpaper = Wallpaper.PHOTO, photo = readWallpaper(context, uri))
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                error = "Не удалось открыть фото. Выберите другое изображение."
            } finally {
                reading = false
            }
        }
    }
    AlertDialog(
        onDismissRequest = { if (!saving) onDismiss() },
        title = { Text("Настройки чата") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(Modifier.fillMaxWidth().height(152.dp).clip(RoundedCornerShape(20.dp))) {
                    Background(draft)
                    Column(Modifier.align(Alignment.BottomCenter).padding(10.dp)) {
                        ChatBubble("Привет!", false, large = draft.largeText)
                        ChatBubble("Как дела?", true, large = draft.largeText)
                    }
                }
                Text("Обои", style = MaterialTheme.typography.titleMedium)
                Column(Modifier.selectableGroup()) {
                    Wallpaper.entries.chunked(2).forEach { pair ->
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            pair.forEach { option ->
                                val selected = draft.wallpaper == option
                                Row(Modifier.weight(1f).heightIn(min = 52.dp).clip(RoundedCornerShape(14.dp))
                                    .background(if (selected) MaterialTheme.colorScheme.primaryContainer
                                        else MaterialTheme.colorScheme.surface)
                                    .selectable(selected, enabled = !reading && !saving, role = Role.RadioButton,
                                        onClick = {
                                            error = null
                                            if (option == Wallpaper.PHOTO) {
                                                try {
                                                    picker.launch("image/*")
                                                } catch (_: ActivityNotFoundException) {
                                                    error = "На устройстве нет приложения для выбора фото."
                                                }
                                            } else draft = draft.copy(wallpaper = option, photo = null)
                                        }).padding(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Box(Modifier.size(30.dp).clip(RoundedCornerShape(10.dp)).background(ink),
                                        contentAlignment = Alignment.Center) {
                                        option.scene?.let { GuideLandscape(it, static = true) }
                                        if (selected || option == Wallpaper.PHOTO) {
                                            Icon(if (selected) Icons.Default.Check else Icons.Default.AddPhotoAlternate,
                                                null, tint = Color.White, modifier = Modifier.size(20.dp))
                                        }
                                    }
                                    Text(option.title, Modifier.padding(start = 6.dp),
                                        style = MaterialTheme.typography.labelMedium)
                                }
                            }
                        }
                        Spacer(Modifier.height(6.dp))
                    }
                }
                StyleOption("Затемнить обои", draft.dim, !saving) { draft = draft.copy(dim = it) }
                StyleOption("Крупный текст", draft.largeText, !saving) { draft = draft.copy(largeText = it) }
                if (reading || saving) LinearProgressIndicator(Modifier.fillMaxWidth())
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            Button(enabled = !reading && !saving, onClick = {
                saving = true
                scope.launch {
                    try {
                        onSave(draft)
                    } catch (_: java.io.IOException) {
                        error = "Не удалось сохранить обои."
                    } finally {
                        saving = false
                    }
                }
            }) { Text("Применить") }
        },
        dismissButton = { TextButton(enabled = !saving, onClick = onDismiss) { Text("Отмена") } }
    )
}

@Composable
private fun StyleOption(label: String, checked: Boolean, enabled: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().toggleable(checked, enabled, Role.Switch, onChange),
        verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f))
        Switch(checked, onCheckedChange = null, enabled = enabled)
    }
}
