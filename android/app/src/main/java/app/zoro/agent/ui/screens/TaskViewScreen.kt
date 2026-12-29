package app.zoro.agent.ui.screens

import android.graphics.BitmapFactory
import android.util.Base64
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import app.zoro.agent.agent.LiveStep
import app.zoro.agent.agent.TaskPhase
import app.zoro.agent.agent.TaskUiState
import app.zoro.agent.data.ProviderUiConfig
import app.zoro.agent.ui.components.ConfirmCard
import app.zoro.agent.ui.components.HandoffCard
import app.zoro.agent.ui.components.M3SurfaceCard
import app.zoro.agent.ui.components.QuestionCard
import app.zoro.agent.ui.components.StatusPill
import app.zoro.agent.ui.components.StepTimerPill
import app.zoro.agent.ui.components.ZoroMascot
import app.zoro.agent.ui.components.ZoroOutlineButton
import app.zoro.agent.ui.components.ZoroPrimaryButton
import app.zoro.agent.ui.components.mascotPose
import app.zoro.agent.ui.theme.LocalZoroSemanticColors
import uniffi.zoro_core.ConfirmChoice

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TaskViewScreen(
    state: TaskUiState,
    providers: List<ProviderUiConfig>,
    activeProviderId: String,
    suggestAllowForTask: Boolean,
    onBack: () -> Unit,
    onStop: () -> Unit,
    onResume: () -> Unit,
    onConfirm: (ConfirmChoice) -> Unit,
    onAnswer: (String) -> Unit,
    onRetry: (String?) -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    val semantic = LocalZoroSemanticColors.current
    var timelineExpanded by remember { mutableStateOf(false) }

    Scaffold(
        containerColor = scheme.surface,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = scheme.surface),
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back")
                    }
                },
                title = { Text("Task") },
                actions = {
                    if (state.taskId.isNotEmpty()) {
                        StepTimerPill(state, modifier = Modifier.padding(end = 12.dp))
                    }
                }
            )
        },
        bottomBar = {
            if (state.isActive) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(horizontal = 16.dp, vertical = 12.dp)
                ) {
                    if (state.phase == TaskPhase.HANDOFF || state.phase == TaskPhase.USER_DRIVING) {
                        ZoroPrimaryButton("Resume", onClick = onResume, modifier = Modifier.weight(1f))
                    }
                    ZoroOutlineButton("Stop task", onClick = onStop, danger = true, modifier = Modifier.weight(1f))
                }
            }
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            M3SurfaceCard(emphasized = true, padding = 20.dp) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    ZoroMascot(state.mascotPose(), size = 52.dp)
                    Spacer(Modifier.width(14.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(state.instruction.ifBlank { "No active task" }, style = MaterialTheme.typography.titleMedium, color = scheme.onSurface)
                        Spacer(Modifier.height(4.dp))
                        Text(state.statusLine.ifBlank { "Idle" }, style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant)
                    }
                }
                if (state.isActive) {
                    LinearProgressIndicator(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 14.dp)
                            .clip(CircleShape)
                    )
                }
                state.answeredBy?.let { fallbackLabel ->
                    Spacer(Modifier.height(10.dp))
                    StatusPill(fallbackLabel, scheme.secondaryContainer, scheme.onSecondaryContainer)
                }
                if (state.phase == TaskPhase.DONE) {
                    Spacer(Modifier.height(12.dp))
                    val (badgeText, bg, fg) = when (state.finalVerified) {
                        true -> Triple("Verified on screen", semantic.successContainer, semantic.success)
                        false -> Triple("Unverified", semantic.warningContainer, semantic.warning)
                        null -> Triple("Completed", scheme.surfaceContainerHighest, scheme.onSurfaceVariant)
                    }
                    StatusPill(badgeText, bg, fg)
                }
            }

            state.pendingConfirm?.let { confirm ->
                ConfirmCard(confirm = confirm, suggestAllowForTask = suggestAllowForTask, onChoice = onConfirm)
            }

            state.pendingQuestion?.let { question ->
                QuestionCard(question = question, onAnswer = onAnswer)
            }

            if (state.phase == TaskPhase.HANDOFF || state.phase == TaskPhase.USER_DRIVING) {
                HandoffCard(
                    message = state.handoffMessage ?: state.statusLine,
                    driving = state.phase == TaskPhase.USER_DRIVING,
                    onResume = onResume,
                    onStop = onStop
                )
            }

            if (state.phase == TaskPhase.STALLED || state.phase == TaskPhase.FAILED) {
                M3SurfaceCard(emphasized = true) {
                    Text(
                        if (state.phase == TaskPhase.STALLED) "Taking too long" else "Couldn't finish",
                        style = MaterialTheme.typography.titleMedium,
                        color = scheme.error
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(state.error ?: state.finalSummary, style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant)
                    Spacer(Modifier.height(14.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ZoroPrimaryButton("Retry", onClick = { onRetry(null) }, modifier = Modifier.weight(1f))
                        if (state.canSwitchProvider) {
                            val nextProvider = providers.firstOrNull { it.id != activeProviderId }
                            if (nextProvider != null) {
                                ZoroOutlineButton(
                                    "Switch to ${nextProvider.label}",
                                    onClick = { onRetry(nextProvider.id) },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }
                }
            }

            if (state.steps.isNotEmpty()) {
                M3SurfaceCard(padding = 16.dp) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { timelineExpanded = !timelineExpanded }
                            .padding(vertical = 4.dp)
                    ) {
                        Text("Steps (${state.steps.size})", style = MaterialTheme.typography.titleSmall, color = scheme.onSurface, modifier = Modifier.weight(1f))
                        Icon(
                            if (timelineExpanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                            contentDescription = if (timelineExpanded) "Collapse steps" else "Expand steps",
                            tint = scheme.onSurfaceVariant
                        )
                    }
                    AnimatedVisibility(visible = timelineExpanded) {
                        Column(
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.padding(top = 12.dp)
                        ) {
                            state.steps.forEach { step -> StepRow(step) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StepRow(step: LiveStep) {
    val scheme = MaterialTheme.colorScheme
    val semantic = LocalZoroSemanticColors.current
    Row(
        verticalAlignment = Alignment.Top,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(scheme.surfaceContainerHighest)
            .padding(12.dp)
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("#${step.index} ${step.actionKind}", style = MaterialTheme.typography.labelSmall, color = scheme.onSurfaceVariant)
                val badge = when (step.verified) {
                    true -> "verified"
                    false -> "no change"
                    null -> "unchecked"
                }
                Text(badge, style = MaterialTheme.typography.labelSmall, color = if (step.verified == true) semantic.success else scheme.onSurfaceVariant)
            }
            Spacer(Modifier.height(4.dp))
            Text(step.summary, style = MaterialTheme.typography.bodyMedium, color = scheme.onSurface)
            if (step.evidence.isNotBlank()) {
                Spacer(Modifier.height(2.dp))
                Text(step.evidence, style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
            }
        }
        step.thumbnailBase64?.let { b64 ->
            val bitmap = remember(b64) {
                runCatching {
                    val bytes = Base64.decode(b64, Base64.DEFAULT)
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
                }.getOrNull()
            }
            if (bitmap != null) {
                Spacer(Modifier.width(10.dp))
                Image(
                    bitmap = bitmap,
                    contentDescription = "Step ${step.index} thumbnail",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(width = 48.dp, height = 84.dp)
                        .clip(RoundedCornerShape(10.dp))
                )
            }
        }
    }
}
