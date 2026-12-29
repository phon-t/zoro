package app.zoro.agent.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import app.zoro.agent.agent.PendingConfirm
import app.zoro.agent.agent.PendingQuestion
import app.zoro.agent.agent.TaskPhase
import app.zoro.agent.agent.TaskUiState
import kotlinx.coroutines.delay
import uniffi.zoro_core.ConfirmChoice
import uniffi.zoro_core.SafetyCategory

fun SafetyCategory.humanLabel(): String = when (this) {
    SafetyCategory.SAFE -> "Safe action"
    SafetyCategory.DELETE_OR_RESET -> "Delete or reset"
    SafetyCategory.FINANCIAL_OR_PURCHASE -> "Payment or purchase"
    SafetyCategory.SEND_MESSAGE_OR_EMAIL -> "Message or call"
    SafetyCategory.PUBLIC_POST -> "Public post"
    SafetyCategory.UNINSTALL_OR_SYSTEM -> "System change"
    SafetyCategory.SHELL_OR_DEEP_LINK -> "External link"
}

/** Calm, polished Material 3 safety confirmation card (no screaming red banners or terminal boxes). */
@Composable
fun ConfirmCard(
    confirm: PendingConfirm,
    suggestAllowForTask: Boolean,
    onChoice: (ConfirmChoice) -> Unit,
    modifier: Modifier = Modifier
) {
    val scheme = MaterialTheme.colorScheme
    val haptics = LocalHapticFeedback.current
    LaunchedEffect(confirm) { haptics.performHapticFeedback(HapticFeedbackType.LongPress) }

    M3SurfaceCard(modifier = modifier.fillMaxWidth(), emphasized = true, padding = 18.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                Icons.Outlined.Shield,
                contentDescription = null,
                tint = scheme.error,
                modifier = Modifier.size(16.dp)
            )
            Spacer(Modifier.width(6.dp))
            Text(
                confirm.category.humanLabel(),
                style = MaterialTheme.typography.labelMedium,
                color = scheme.error
            )
        }
        Spacer(Modifier.height(8.dp))
        Text(confirm.summary, style = MaterialTheme.typography.titleMedium, color = scheme.onSurface)
        Spacer(Modifier.height(8.dp))
        Text(
            confirm.exactTarget,
            style = MaterialTheme.typography.bodyMedium,
            color = scheme.onSurface,
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(scheme.surfaceContainerLow)
                .padding(horizontal = 12.dp, vertical = 10.dp)
        )
        Spacer(Modifier.height(8.dp))
        Text(confirm.riskReason, style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
        Spacer(Modifier.height(14.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            ZoroOutlineButton("Deny", onClick = { onChoice(ConfirmChoice.DENY) }, danger = true, modifier = Modifier.weight(1f))
            if (suggestAllowForTask) {
                ZoroTonalButton("Allow once", onClick = { onChoice(ConfirmChoice.ALLOW_ONCE) }, modifier = Modifier.weight(1f))
            } else {
                ZoroPrimaryButton("Allow", onClick = { onChoice(ConfirmChoice.ALLOW_ONCE) }, modifier = Modifier.weight(1f))
            }
        }
        Spacer(Modifier.height(4.dp))
        if (suggestAllowForTask) {
            ZoroPrimaryButton("Allow for this task", onClick = { onChoice(ConfirmChoice.ALLOW_FOR_TASK) }, modifier = Modifier.fillMaxWidth())
        } else {
            TextButton(
                onClick = { onChoice(ConfirmChoice.ALLOW_FOR_TASK) },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Allow for this task", style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun QuestionCard(question: PendingQuestion, onAnswer: (String) -> Unit, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    M3SurfaceCard(modifier = modifier.fillMaxWidth(), emphasized = true) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            ZoroMascot(MascotPose.THINKING, size = 32.dp)
            Spacer(Modifier.width(10.dp))
            Text(question.question, style = MaterialTheme.typography.bodyMedium, color = scheme.onSurface)
        }
        Spacer(Modifier.height(10.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            question.options.ifEmpty { listOf("Yes", "No") }.forEach { opt ->
                ZoroSuggestionChip(opt, onClick = { onAnswer(opt) })
            }
        }
    }
}

@Composable
fun HandoffCard(message: String, driving: Boolean, onResume: () -> Unit, onStop: () -> Unit, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    M3SurfaceCard(modifier = modifier.fillMaxWidth(), emphasized = true) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            ZoroMascot(if (driving) MascotPose.SLEEPING else MascotPose.IDLE, size = 36.dp)
            Spacer(Modifier.width(10.dp))
            Column {
                Text(if (driving) "You're driving" else "Your turn", style = MaterialTheme.typography.titleSmall, color = scheme.onSurface)
                Text(message, style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
            }
        }
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ZoroPrimaryButton("Resume", onClick = onResume, modifier = Modifier.weight(1f))
            ZoroOutlineButton("Stop", onClick = onStop, modifier = Modifier.weight(1f))
        }
    }
}

@Composable
fun StepTimerPill(state: TaskUiState, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(state.isActive, state.taskId) {
        while (state.isActive) {
            now = System.currentTimeMillis()
            delay(500)
        }
    }
    val end = if (state.isActive) now else state.finishedAtMs.takeIf { it > 0 } ?: now
    val secs = ((end - state.startedAtMs).coerceAtLeast(0) / 1000).toInt()
    val label = "%d:%02d · %d step%s".format(secs / 60, secs % 60, state.steps.size, if (state.steps.size == 1) "" else "s")
    StatusPill(label, scheme.surfaceContainerHighest, scheme.onSurfaceVariant, modifier)
}

fun TaskUiState.mascotPose(): MascotPose = when (phase) {
    TaskPhase.IDLE -> MascotPose.IDLE
    TaskPhase.RUNNING, TaskPhase.WAITING_ANSWER, TaskPhase.WAITING_CONFIRM -> MascotPose.THINKING
    TaskPhase.HANDOFF -> MascotPose.IDLE
    TaskPhase.USER_DRIVING -> MascotPose.SLEEPING
    TaskPhase.DONE -> if (finalVerified == false) MascotPose.SORRY else MascotPose.HAPPY
    TaskPhase.FAILED, TaskPhase.STALLED -> MascotPose.SORRY
    TaskPhase.CANCELLED -> MascotPose.IDLE
}
