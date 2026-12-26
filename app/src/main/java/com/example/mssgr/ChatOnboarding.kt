package com.example.mssgr

import androidx.activity.compose.BackHandler
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.key.*
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import com.example.mssgr.ui.theme.NeumorphicShapes
import kotlin.math.roundToInt
import kotlinx.coroutines.delay

internal enum class ChatDestination(val label: String, val action: String, val icon: ImageVector) {
    PERSON("Друзья", "Начать чат", Icons.Default.Forum),
    OLLAMA("Ollama", "К персонажам", Icons.Default.SmartToy),
    ARCHIVE("Архив", "Открыть архив", Icons.Default.Inventory2)
}

private data class Reply(val label: String, val detail: String)
private data class Question(val prompt: String, val replies: Map<ChatDestination, Reply>)

private val questions = listOf(
    Question("С кем хотите поговорить?", linkedMapOf(
        ChatDestination.PERSON to Reply("С другом", "Для нового диалога понадобится никнейм друга в Mosquito."),
        ChatDestination.OLLAMA to Reply("С новым персонажем", "Вы сможете выбрать модель Ollama и задать характер собеседника."),
        ChatDestination.ARCHIVE to Reply("С персонажем из старого чата", "В архив можно загрузить переписку из Character.AI.")
    )),
    Question("Что хочется сделать в первую очередь?", linkedMapOf(
        ChatDestination.ARCHIVE to Reply("Перечитать переписку", "После импорта история доступна даже без сети."),
        ChatDestination.PERSON to Reply("Созвониться", "В личном чате есть голосовые и видеозвонки."),
        ChatDestination.OLLAMA to Reply("Придумать историю", "Опишите место действия и роли в инструкции для модели.")
    )),
    Question("А что уже есть под рукой?", linkedMapOf(
        ChatDestination.OLLAMA to Reply("Сервер Ollama", "Для ответов нужен доступ к серверу с установленной моделью."),
        ChatDestination.ARCHIVE to Reply("Файл message.json", "Выберите файл экспорта в архиве Character.AI."),
        ChatDestination.PERSON to Reply("Никнейм друга", "Введите его в окне «Новый чат» после подбора.")
    ))
)

private class ChatMatch(answers: Array<String>) {
    val scores: Map<ChatDestination, Int> = ChatDestination.entries.associateWith { mode -> answers.count { it == mode.name } }
    // A tie goes to the first preference the user expressed.
    val best: ChatDestination? = answers.mapNotNull { name -> ChatDestination.entries.find { it.name == name } }
        .maxByOrNull { scores.getValue(it) }
    val count: Int = scores[best] ?: 0
}

private const val INTRO = -1
private val resultsStep = questions.size

@Composable
internal fun ChatOnboarding(
    onClose: () -> Unit,
    onOpen: (ChatDestination) -> Unit,
    reducedMotion: Boolean = false
) {
    LightSystemIcons()
    val scale = rememberCoroutineScope().coroutineContext[MotionDurationScale]
    val static = reducedMotion || scale?.scaleFactor == 0f
    var step by rememberSaveable { mutableIntStateOf(INTRO) }
    var answers by rememberSaveable { mutableStateOf(Array(questions.size) { "" }) }
    val page = step
    val question = questions.getOrNull(page)
    val selected = answers.getOrNull(page).orEmpty()
    val match = remember(answers) { ChatMatch(answers) }
    var direction by remember { mutableIntStateOf(0) }

    fun answer(name: String) {
        if (page != step) return
        val updated = answers.copyOf().also { it[page] = name }
        direction = ChatMatch(updated).count - match.count
        answers = updated
    }
    fun move(target: Int) {
        if (step != page) return
        direction = 0
        if (target < INTRO) onClose() else step = target
    }
    BackHandler { move(page - 1) }
    val focus = remember(page) { FocusRequester() }
    val mode = LocalInputModeManager.current.inputMode
    LaunchedEffect(page, mode) {
        if (mode == InputMode.Keyboard) focus.requestFocus()
    }

    Box(Modifier.fillMaxSize().background(ink).onPreviewKeyEvent {
        if (it.key != Key.Escape) false else {
            if (it.type == KeyEventType.KeyUp) onClose()
            true
        }
    }, contentAlignment = Alignment.Center) {
        val scene = if (question == null) INTRO else page
        if (static) GuideLandscape(scene, true)
        else Crossfade(scene, animationSpec = tween(440), label = "Landscape") {
            GuideLandscape(it, false)
        }
        Column(Modifier.windowInsetsPadding(WindowInsets.safeDrawing).widthIn(max = 540.dp)
            .fillMaxSize().padding(horizontal = 16.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { move(page - 1) }) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, "Назад", tint = Color.White)
                }
                Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                    if (question != null) MatchCounter(match.count, direction, static)
                    else Text(if (page == INTRO) "Mosquito" else "Ваш результат",
                        color = Color.White, style = MaterialTheme.typography.titleLarge)
                }
                IconButton(onClick = onClose) { Icon(Icons.Default.Cancel, "Закрыть", tint = Color.White) }
            }
            key(page) {
                GuideContent(page, question, selected, static, focus, match, ::answer)
                GuideControls(
                    page = page,
                    selected = selected.isNotEmpty(),
                    best = match.best,
                    focus = focus,
                    onClear = {
                        if (mode == InputMode.Keyboard) focus.requestFocus()
                        answer("")
                    },
                    onSkip = {
                        answer("")
                        move(page + 1)
                    },
                    onContinue = {
                        when {
                            page != resultsStep -> move(page + 1)
                            match.best == null -> onClose()
                            else -> onOpen(match.best)
                        }
                    }
                )
                Spacer(Modifier.height(12.dp))
            }
        }
    }
}

@Composable
private fun ColumnScope.GuideContent(
    page: Int,
    question: Question?,
    selected: String,
    static: Boolean,
    focus: FocusRequester,
    match: ChatMatch,
    onAnswer: (String) -> Unit
) {
    var loading by rememberSaveable { mutableStateOf(page == resultsStep && !static) }
    if (loading) {
        LaunchedEffect(static) {
            if (!static) delay(550)
            loading = false
        }
    }
    if (loading && !static) {
        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(color = mint, modifier = Modifier.semantics {
                contentDescription = "Подбираем чат"
            })
        }
    } else {
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())
            .padding(vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.Bottom)) {
            when {
                page == INTRO -> {
                    Bubble("Привет! Я помогу выбрать первый чат в Mosquito.", static)
                    Bubble("Ответьте на три вопроса. Вверху увидите, сколько ответов совпало с одним вариантом.", static, 1)
                    Bubble("Любой вопрос можно пропустить.", static, 2)
                }
                question != null -> {
                    Bubble(question.prompt, static)
                    ReplyCard(question, selected, static, focus, onAnswer)
                }
                else -> MatchResults(match.scores, match.best, static)
            }
        }
    }
}

@Composable
private fun ColumnScope.GuideControls(
    page: Int,
    selected: Boolean,
    best: ChatDestination?,
    focus: FocusRequester,
    onClear: () -> Unit,
    onSkip: () -> Unit,
    onContinue: () -> Unit
) {
    val isQuestion = page in questions.indices
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center) {
        if (isQuestion) {
            Box(Modifier.weight(1f)) {
                if (selected) IconButton(onClick = onClear) {
                    Icon(Icons.Default.DeleteOutline, "Очистить ответ", tint = Color.White)
                }
            }
        }
        val label = when {
            page == resultsStep -> best?.action ?: "К чатам"
            page == INTRO -> "Начать"
            else -> "Далее"
        }
        Button(
            onClick = onContinue,
            enabled = !isQuestion || selected,
            modifier = (if (!isQuestion) Modifier.focusRequester(focus) else Modifier)
                .heightIn(min = 48.dp).widthIn(min = 112.dp),
            colors = ButtonDefaults.buttonColors(containerColor = mint, contentColor = ink,
                disabledContainerColor = Color.White.copy(alpha = .18f),
                disabledContentColor = Color.White.copy(alpha = .58f))
        ) {
            if (!isQuestion) Text(label)
            else Icon(Icons.AutoMirrored.Filled.ArrowForward, label)
        }
        if (isQuestion) {
            Box(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) {
                TextButton(onClick = onSkip, contentPadding = PaddingValues(0.dp)) {
                    Text("Пропустить", color = Color.White)
                }
            }
        }
    }
    if (isQuestion) {
        Text("${page + 1} из ${questions.size}", color = Color.White,
            style = MaterialTheme.typography.labelMedium,
            modifier = Modifier.align(Alignment.CenterHorizontally).padding(top = 4.dp)
                .semantics { progressBarRangeInfo = ProgressBarRangeInfo(
                    (page + 1).toFloat(), 0f..questions.size.toFloat()) })
    }
}

@Composable
private fun MatchCounter(count: Int, direction: Int, static: Boolean) {
    val value by animateFloatAsState(count.toFloat(), if (static) snap() else tween(360), label = "Matches")
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.clearAndSetSemantics {
        contentDescription = "Совпадений: $count"
        liveRegion = LiveRegionMode.Polite
    }) {
        Box(contentAlignment = Alignment.Center) {
            Text(if (static) "$count" else value.roundToInt().toString(),
                style = MaterialTheme.typography.headlineLarge, color = Color.White)
            if (direction != 0) Icon(if (direction > 0) Icons.Default.ArrowDropUp else Icons.Default.ArrowDropDown,
                null, Modifier.offset(x = 24.dp), tint = if (direction > 0) mint else Color(0xFFFFB792))
        }
        Text("Совпадения", color = Color.White, style = MaterialTheme.typography.labelSmall)
    }
}

@Composable
private fun entrance(static: Boolean, order: Int): Modifier {
    if (static) return Modifier
    val progress = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        delay(order * 110L)
        progress.animateTo(1f, spring(dampingRatio = .76f, stiffness = 270f))
    }
    return Modifier.graphicsLayer {
        alpha = progress.value.coerceIn(0f, 1f)
        translationY = 44.dp.toPx() * (1f - progress.value)
    }
}

@Composable
private fun Bubble(message: String, static: Boolean, order: Int = 0) {
    Surface(entrance(static, order).widthIn(max = 340.dp),
        shape = RoundedCornerShape(20.dp, 20.dp, 20.dp, 3.dp)) {
        Text(message, Modifier.padding(18.dp).semantics { heading() }, style = MaterialTheme.typography.titleMedium)
    }
}

@Composable
private fun ReplyCard(question: Question, selected: String, static: Boolean,
                      focus: FocusRequester, onAnswer: (String) -> Unit) {
    Surface(entrance(static, 1).padding(start = 16.dp),
        shape = RoundedCornerShape(NeumorphicShapes.large, NeumorphicShapes.large, 3.dp, NeumorphicShapes.large)) {
        Column(Modifier.selectableGroup().padding(vertical = 6.dp)) {
            question.replies.entries.forEachIndexed { index, (mode, reply) ->
                val checked = mode.name == selected
                val initial = if (selected.isEmpty()) index == 0 else checked
                val color = MaterialTheme.colorScheme.primary
                Row(Modifier.fillMaxWidth()
                    .then(if (initial) Modifier.focusRequester(focus) else Modifier)
                    .selectable(checked, role = Role.RadioButton, onClick = { onAnswer(mode.name) })
                    .background(if (checked) color.copy(alpha = .09f) else Color.Transparent)
                    .then(if (static) Modifier else Modifier.animateContentSize())
                    .padding(14.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Icon(mode.icon, null, tint = color)
                    Column(Modifier.weight(1f)) {
                        Text(reply.label, style = MaterialTheme.typography.bodyLarge)
                        if (checked) Text(reply.detail, Modifier.padding(top = 6.dp),
                            color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
                    }
                    Icon(if (checked) Icons.Default.CheckCircle else Icons.Default.RadioButtonUnchecked,
                        null, tint = if (checked) color else MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
private fun MatchResults(scores: Map<ChatDestination, Int>, best: ChatDestination?, static: Boolean) {
    val message = when (best) {
        ChatDestination.PERSON -> "Начните с личного чата. Введите никнейм друга и отправьте приветствие."
        ChatDestination.OLLAMA -> "Создайте персонажа в Ollama. Выберите модель и опишите, как он будет общаться."
        ChatDestination.ARCHIVE -> "Откройте архив Character.AI и импортируйте файл message.json."
        null -> "Все вопросы пропущены. Подбор можно запустить снова в настройках."
    }
    Box(Modifier.semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }) { Bubble(message, static) }
    if (best == null) return
    Surface(entrance(static, 1), shape = RoundedCornerShape(NeumorphicShapes.large)) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Совпадения по ответам", style = MaterialTheme.typography.titleMedium)
            Row(Modifier.fillMaxWidth()) {
                scores.entries.forEachIndexed { index, (mode, score) ->
                    val growth = remember { Animatable(if (static) 1f else 0f) }
                    LaunchedEffect(static) {
                        if (!static) growth.animateTo(1f, tween(480, delayMillis = 140 + 90 * index))
                    }
                    Column(Modifier.weight(1f).semantics(mergeDescendants = true) {},
                        horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("$score", style = MaterialTheme.typography.titleLarge)
                        Box(Modifier.height(96.dp).padding(vertical = 8.dp), contentAlignment = Alignment.BottomCenter) {
                            Box(Modifier.width(32.dp).fillMaxHeight(score.toFloat() / questions.size)
                                .graphicsLayer {
                                    transformOrigin = TransformOrigin(.5f, 1f)
                                    scaleY = if (static) 1f else growth.value
                                }.background(if (mode == best) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.onSurfaceVariant, RoundedCornerShape(6.dp)))
                        }
                        Text(mode.label, style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
            if (scores.values.count { it == scores[best] } > 1) {
                Text("При равном счёте выбираем по первому ответу.", style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}
