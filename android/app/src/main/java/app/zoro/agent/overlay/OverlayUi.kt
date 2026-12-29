package app.zoro.agent.overlay

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.zoro.agent.agent.ScreenAnnotation
import app.zoro.agent.agent.TapPulse
import app.zoro.agent.agent.TaskPhase
import app.zoro.agent.agent.TaskUiState
import app.zoro.agent.ui.components.ConfirmCard
import app.zoro.agent.ui.components.HandoffCard
import app.zoro.agent.ui.components.MascotPose
import app.zoro.agent.ui.components.QuestionCard
import app.zoro.agent.ui.components.StepTimerPill
import app.zoro.agent.ui.components.ZoroMascot
import app.zoro.agent.ui.components.mascotPose
import app.zoro.agent.voice.VoiceState
import uniffi.zoro_core.ConfirmChoice

/**
 * Flicker-free floating side-profile chicken bubble.
 * No AnimatedVisibility width expansion inside WRAP_CONTENT WindowManager (fixes Stop button flicker!).
 */
@Composable
fun FloatingBubble(
    state: TaskUiState,
    sizeDp: Int,
    idleOpacity: Float,
    listening: Boolean,
    onTap: () -> Unit,
    onDoubleTap: () -> Unit,
    onLongPress: () -> Unit,
    onDrag: (Float, Float) -> Unit,
    onDragEnd: () -> Unit,
    onStop: () -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    val active = state.isActive || listening

    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.alpha(if (active) 1f else idleOpacity)
    ) {
        Surface(
            shape = CircleShape,
            color = Color.Transparent,
            shadowElevation = if (active) 5.dp else 2.dp,
            modifier = Modifier
                .size(sizeDp.coerceAtLeast(48).dp)
                .semantics { contentDescription = "Zoro. Tap to chat, double tap to open app, long press to talk." }
                .pointerInput(Unit) {
                    detectTapGestures(
                        onTap = { onTap() },
                        onDoubleTap = { onDoubleTap() },
                        onLongPress = { onLongPress() }
                    )
                }
                .pointerInput(Unit) {
                    detectDragGestures(
                        onDragEnd = onDragEnd,
                        onDragCancel = onDragEnd
                    ) { change, drag ->
                        change.consume()
                        onDrag(drag.x, drag.y)
                    }
                }
        ) {
            Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                ZoroMascot(
                    pose = if (listening) MascotPose.THINKING else state.mascotPose(),
                    size = (sizeDp - 4).coerceAtLeast(44).dp,
                    badgeCircle = true
                )
                if (active) {
                    val sweep = (60f + state.steps.size * 36f).coerceAtMost(330f)
                    val ringColor = if (listening) scheme.error else scheme.primary
                    Canvas(Modifier.fillMaxSize()) {
                        drawArc(
                            color = ringColor,
                            startAngle = -90f,
                            sweepAngle = sweep,
                            useCenter = false,
                            style = Stroke(2.6.dp.toPx(), cap = StrokeCap.Round),
                            topLeft = Offset(2.dp.toPx(), 2.dp.toPx()),
                            size = Size(size.width - 4.dp.toPx(), size.height - 4.dp.toPx())
                        )
                    }
                }
            }
        }

        // Instant clean Stop pill without animated window-resize flicker
        if (state.isActive) {
            Surface(
                onClick = onStop,
                shape = CircleShape,
                color = scheme.errorContainer,
                contentColor = scheme.onErrorContainer,
                shadowElevation = 3.dp,
                modifier = Modifier
                    .padding(start = 6.dp)
                    .heightIn(min = 42.dp)
                    .semantics { contentDescription = "Stop task" }
            ) {
                Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                    Text("Stop", style = MaterialTheme.typography.labelLarge)
                }
            }
        }
    }
}

/**
 * Persistent continuous overlay chat bar over other apps:
 * - Shows recent conversation context + live status
 * - Always lets you type follow-up instructions OR steer Zoro mid-task without leaving the current app!
 */
@Composable
fun OverlayChatBar(
    state: TaskUiState,
    voice: VoiceState,
    suggestAllowForTask: Boolean,
    onSend: (String) -> Unit,
    onMic: () -> Unit,
    onStop: () -> Unit,
    onResume: () -> Unit,
    onConfirm: (ConfirmChoice) -> Unit,
    onAnswer: (String) -> Unit,
    onRetry: () -> Unit,
    onCollapse: () -> Unit,
    onDismissAnnotation: (String) -> Unit,
    onClearAnnotations: () -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    var text by remember { mutableStateOf("") }

    Column(
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 10.dp)
            .pointerInput(Unit) {
                detectDragGestures { change, drag ->
                    if (drag.y > 20f) {
                        change.consume()
                        onCollapse()
                    }
                }
            }
    ) {
        state.pendingConfirm?.let { ConfirmCard(it, suggestAllowForTask, onConfirm) }
        state.pendingQuestion?.let { QuestionCard(it, onAnswer) }
        if (state.phase == TaskPhase.HANDOFF || state.phase == TaskPhase.USER_DRIVING) {
            HandoffCard(state.handoffMessage ?: state.statusLine, state.phase == TaskPhase.USER_DRIVING, onResume, onStop)
        }
        if (state.annotations.isNotEmpty()) {
            AnnotationNotes(state.annotations, onDismissAnnotation, onClearAnnotations)
        }

        Surface(
            shape = RoundedCornerShape(24.dp),
            color = scheme.surfaceContainerHigh,
            shadowElevation = 6.dp,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                val status = when (voice) {
                    is VoiceState.Listening -> "Listening…"
                    is VoiceState.Partial -> voice.text
                    is VoiceState.Unavailable -> voice.message
                    else -> state.statusLine.ifBlank {
                        state.messages.lastOrNull()?.text ?: "Watching screen — tell me what to do."
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    ZoroMascot(state.mascotPose(), size = 28.dp)
                    Spacer(Modifier.width(10.dp))
                    Text(
                        status,
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.onSurface,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    if (state.taskId.isNotEmpty()) {
                        Spacer(Modifier.width(6.dp))
                        StepTimerPill(state)
                    }
                }

                if (state.isActive) {
                    LinearProgressIndicator(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 8.dp)
                            .clip(CircleShape)
                    )
                }

                if (state.phase == TaskPhase.STALLED || (state.phase == TaskPhase.FAILED && state.canSwitchProvider)) {
                    TextButton(onClick = onRetry) { Text("Retry") }
                }

                // Always allow typing a follow-up OR mid-task steering instruction right here!
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextField(
                        value = text,
                        onValueChange = { text = it },
                        placeholder = {
                            Text(
                                if (state.isActive) "Steer Zoro mid-task…" else "Next instruction…",
                                style = MaterialTheme.typography.bodyMedium,
                                color = scheme.onSurfaceVariant
                            )
                        },
                        textStyle = MaterialTheme.typography.bodyMedium,
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                        keyboardActions = KeyboardActions(onSend = {
                            if (text.isNotBlank()) {
                                val cmd = text
                                text = ""
                                onSend(cmd)
                            }
                        }),
                        colors = TextFieldDefaults.colors(
                            focusedContainerColor = Color.Transparent,
                            unfocusedContainerColor = Color.Transparent,
                            focusedIndicatorColor = Color.Transparent,
                            unfocusedIndicatorColor = Color.Transparent
                        ),
                        modifier = Modifier.weight(1f)
                    )
                    if (state.isActive) {
                        IconButton(onClick = onStop, modifier = Modifier.size(44.dp)) {
                            Icon(Icons.Outlined.Stop, contentDescription = "Stop", tint = scheme.error)
                        }
                    } else {
                        IconButton(onClick = onMic, modifier = Modifier.size(44.dp)) {
                            Icon(Icons.Outlined.Mic, contentDescription = "Voice", tint = scheme.onSurfaceVariant)
                        }
                    }
                    IconButton(
                        onClick = {
                            if (text.isNotBlank()) {
                                val cmd = text
                                text = ""
                                onSend(cmd)
                            }
                        },
                        modifier = Modifier.size(44.dp)
                    ) {
                        Icon(
                            Icons.AutoMirrored.Outlined.Send,
                            contentDescription = "Send",
                            tint = if (text.isNotBlank()) scheme.primary else scheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun AnnotationNotes(notes: List<ScreenAnnotation>, onDismiss: (String) -> Unit, onClearAll: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = scheme.surfaceContainerHigh,
        shadowElevation = 4.dp,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Notes", style = MaterialTheme.typography.labelMedium, color = scheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                TextButton(onClick = onClearAll) { Text("Clear") }
            }
            notes.forEach { n ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(n.label, style = MaterialTheme.typography.bodySmall, color = scheme.onSurface, modifier = Modifier.weight(1f))
                    IconButton(onClick = { onDismiss(n.id) }, modifier = Modifier.size(40.dp)) {
                        Icon(Icons.Outlined.Close, contentDescription = "Dismiss", tint = scheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

/**
 * Subtle, tiny 11dp tap pulse that vanishes in 650ms — never leaves giant lingering circles!
 */
@Composable
fun AnnotationLayer(tapPulses: List<TapPulse>, annotations: List<ScreenAnnotation>) {
    val primary = MaterialTheme.colorScheme.primary
    Canvas(Modifier.fillMaxSize()) {
        tapPulses.forEach { p ->
            val c = Offset(p.x.toFloat(), p.y.toFloat())
            drawCircle(primary.copy(alpha = 0.22f), radius = 12.dp.toPx(), center = c)
            drawCircle(primary.copy(alpha = 0.85f), radius = 12.dp.toPx(), center = c, style = Stroke(1.8.dp.toPx()))
            drawCircle(primary, radius = 3.dp.toPx(), center = c)
        }
        annotations.forEach { a ->
            val c = Offset(a.x.toFloat(), a.y.toFloat())
            drawCircle(primary.copy(alpha = 0.16f), radius = 16.dp.toPx(), center = c)
            drawCircle(primary, radius = 16.dp.toPx(), center = c, style = Stroke(1.8.dp.toPx()))
        }
    }
}
