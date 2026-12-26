package com.example.mssgr

import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.key.*
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt

@Composable
internal fun CallPulse(
    local: String,
    remote: String,
    state: CallState,
    reconnecting: Boolean,
    muted: Boolean,
    speaker: Boolean,
    sharing: Boolean,
    shareError: String?,
    onMinimize: () -> Unit,
    onHangUp: () -> Unit,
    onSpeaker: () -> Unit,
    onMute: () -> Unit,
    onShare: () -> Unit,
    onView: () -> Unit,
    reducedMotion: Boolean = false
) {
    LightSystemIcons()
    val scale = rememberCoroutineScope().coroutineContext[MotionDurationScale]
    val still = reducedMotion || scale?.scaleFactor == 0f
    val connected = state == CallState.Connected
    val status = when {
        reconnecting -> "Восстановление соединения…"
        connected -> "Соединение установлено"
        state == CallState.WaitingForOther -> "Вызов…"
        state == CallState.Connecting -> "Подключение…"
        else -> "Подготовка звонка…"
    }
    val minimize = remember { FocusRequester() }
    val input = LocalInputModeManager.current.inputMode
    LaunchedEffect(input) {
        if (input == InputMode.Keyboard) minimize.requestFocus()
    }

    Column(
        Modifier.fillMaxSize()
            .background(Brush.verticalGradient(listOf(ink, Color(0xFF087F57), Color(0xFF065841), ink)))
            .safeDrawingPadding()
            .onPreviewKeyEvent {
                if (it.key != Key.Escape) false else {
                    if (it.type == KeyEventType.KeyUp) onMinimize()
                    true
                }
            },
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp)) {
            IconButton(onClick = onMinimize, modifier = Modifier.focusRequester(minimize)) {
                Icon(Icons.Default.KeyboardArrowDown, "Свернуть экран звонка", tint = Color.White)
            }
            Column(Modifier.align(Alignment.Center).padding(horizontal = 48.dp),
                horizontalAlignment = Alignment.CenterHorizontally) {
                Text(remote, color = Color.White, style = MaterialTheme.typography.titleLarge,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(status, Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    color = Color.White, style = MaterialTheme.typography.bodyMedium)
            }
        }
        // Keep the stage and the hang-up target in place while the peer joins.
        Box(Modifier.weight(1f).fillMaxWidth()) {
            Participants(local, remote, connected && !reconnecting, still)
        }
        if (connected && !shareError.isNullOrBlank()) {
            Surface(shape = MaterialTheme.shapes.medium, modifier = Modifier.padding(horizontal = 14.dp)) {
                Text(shareError, Modifier.heightIn(max = 72.dp).verticalScroll(rememberScrollState()).padding(10.dp),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error)
            }
        }
        Row(
            Modifier.widthIn(max = 420.dp).fillMaxWidth().padding(vertical = 14.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            CallControl(connected, still, 0, speaker, if (speaker) Icons.Default.VolumeUp else Icons.Default.VolumeDown,
                if (speaker) "Выключить громкую связь" else "Включить громкую связь", onSpeaker)
            CallControl(connected, still, 1, muted, if (muted) Icons.Default.MicOff else Icons.Default.Mic,
                if (muted) "Включить микрофон" else "Выключить микрофон", onMute)
            FilledIconButton(
                onClick = onHangUp,
                modifier = Modifier.size(64.dp),
                colors = IconButtonDefaults.filledIconButtonColors(
                    containerColor = Color(0xFFBE273E), contentColor = Color.White
                )
            ) {
                Icon(Icons.Default.CallEnd, "Завершить звонок", Modifier.size(30.dp))
            }
            CallControl(connected, still, 2, sharing, if (sharing) Icons.Default.StopScreenShare else Icons.Default.ScreenShare,
                if (sharing) "Остановить демонстрацию экрана" else "Демонстрация экрана", onShare)
            CallControl(connected, still, 3, false, Icons.Default.Cast, "Посмотреть экран собеседника", onView)
        }
    }
}

@Composable
private fun CallControl(
    connected: Boolean,
    still: Boolean,
    order: Int,
    active: Boolean,
    icon: ImageVector,
    label: String,
    onClick: () -> Unit
) {
    // An empty slot has no focus target or pointer handler, including during stagger delays.
    val reveal by animateFloatAsState(
        if (connected) 1f else 0f,
        if (still || !connected) snap() else tween(220, delayMillis = 35 * order),
        label = "Call control"
    )
    Box(Modifier.size(48.dp)) {
        if (connected && (still || reveal > 0f)) {
            FilledIconButton(
                onClick = onClick,
                modifier = Modifier.fillMaxSize().graphicsLayer {
                    alpha = if (still) 1f else reveal
                    translationY = if (still) 0f else 16.dp.toPx() * (1f - reveal)
                },
                colors = IconButtonDefaults.filledIconButtonColors(
                    containerColor = if (active) mint else Color.White.copy(alpha = .16f),
                    contentColor = if (active) ink else Color.White
                )
            ) { Icon(icon, label) }
        }
    }
}

@Composable
private fun Participants(local: String, remote: String, together: Boolean, still: Boolean) {
    val split by animateFloatAsState(
        if (together) 1f else 0f,
        if (still) snap() else spring(dampingRatio = .72f, stiffness = 195f),
        label = "Call connection"
    )
    val phase = if (still) null else rememberInfiniteTransition(label = "Call pulse").animateFloat(
        0f, 1f, infiniteRepeatable(tween(1900, easing = LinearEasing)), label = "Ripple"
    )
    val entrance = remember { Animatable(if (together || still) 1f else 0f) }
    LaunchedEffect(still) {
        if (still) entrance.snapTo(1f) else entrance.animateTo(1f, spring(.75f, 245f))
    }
    BoxWithConstraints(Modifier.fillMaxSize().clipToBounds(), contentAlignment = Alignment.Center) {
        val horizontal = maxWidth > maxHeight
        val diameter = minOf(112.dp, minOf(maxWidth, maxHeight) * .30f, maxOf(maxHeight, maxWidth) * .28f)
        val travel = minOf(148.dp, (if (horizontal) maxWidth else maxHeight) * .225f)
        val progress = when {
            !still -> split
            together -> 1f
            else -> 0f
        }
        val offset = travel * progress
        Participant(
            local, Color(0xFFCFBDFF), phase, 0f, still,
            Modifier.offset(x = if (horizontal) -offset else 0.dp, y = if (horizontal) 0.dp else -offset)
                .size(diameter).graphicsLayer {
                    // The halo extends beyond the badge. An offscreen alpha layer would crop it.
                    compositingStrategy = CompositingStrategy.ModulateAlpha
                    val amount = if (still) 1f else entrance.value
                    scaleX = amount
                    scaleY = amount
                    alpha = amount.coerceIn(0f, 1f)
                }
        )
        if (progress > 0f) {
            Participant(
                remote, Color(0xFFFFDC86), phase, .28f, still,
                Modifier.offset {
                    val rise = diameter.toPx() * .85f * (1f - progress)
                    IntOffset(
                        if (horizontal) travel.roundToPx() else 0,
                        (rise + if (horizontal) 0f else travel.toPx()).roundToInt()
                    )
                }.size(diameter).graphicsLayer {
                    compositingStrategy = CompositingStrategy.ModulateAlpha
                    scaleX = .65f + .35f * progress
                    scaleY = scaleX
                    alpha = progress.coerceIn(0f, 1f)
                }
            )
        }
    }
}

@Composable
private fun Participant(
    login: String,
    accent: Color,
    phase: State<Float>?,
    delay: Float,
    still: Boolean,
    modifier: Modifier
) {
    Box(modifier.clearAndSetSemantics { contentDescription = login }, contentAlignment = Alignment.Center) {
        // Draw outside the badge; only the stage clips the waves. No frame-by-frame layout.
        Canvas(Modifier.matchParentSize()) {
            val radius = size.minDimension / 2f
            if (still) {
                drawCircle(mint.copy(alpha = .2f), radius * 1.25f)
            } else {
                repeat(2) { wave ->
                    val t = ((phase?.value ?: 0f) + wave * .5f + delay) % 1f
                    drawCircle(mint.copy(alpha = .22f * (1f - t)), radius * (1f + 1.75f * t))
                }
            }
        }
        BoxWithConstraints(
            Modifier.fillMaxSize().background(Color.White, CircleShape).padding(5.dp)
                .background(Brush.linearGradient(listOf(accent, Color.White.copy(alpha = .45f))), CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Text(login.trim().take(1).uppercase(), color = ink, fontWeight = FontWeight.Bold,
                fontSize = (maxWidth.value * .46f).sp, maxLines = 1)
        }
    }
}
