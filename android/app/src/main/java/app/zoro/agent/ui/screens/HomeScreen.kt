package app.zoro.agent.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.zoro.agent.agent.TaskPhase
import app.zoro.agent.agent.TaskUiState
import app.zoro.agent.data.ZoroSettings
import app.zoro.agent.ui.components.ConfirmCard
import app.zoro.agent.ui.components.HandoffCard
import app.zoro.agent.ui.components.M3SurfaceCard
import app.zoro.agent.ui.components.MascotPose
import app.zoro.agent.ui.components.QuestionCard
import app.zoro.agent.ui.components.StatusPill
import app.zoro.agent.ui.components.StepTimerPill
import app.zoro.agent.ui.components.ZoroMascot
import app.zoro.agent.ui.components.ZoroOutlineButton
import app.zoro.agent.ui.components.ZoroPrimaryButton
import app.zoro.agent.ui.components.ZoroSuggestionChip
import app.zoro.agent.ui.components.mascotPose
import app.zoro.agent.ui.theme.LocalZoroSemanticColors
import app.zoro.agent.voice.VoiceState
import uniffi.zoro_core.ConfirmChoice
import uniffi.zoro_core.CrashReport

/**
 * Clean, distraction-free Material 3 front screen:
 * - Zero bottom nav tabs, zero background doodles/jellyfish
 * - Top-left Zoro chicken icon opens the side drawer (History, Settings, Float over apps)
 * - Top-right compact endpoint pill opens the model switcher bottom sheet
 * - Full continuous multi-turn chat stream with live mid-task steering
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    settings: ZoroSettings,
    taskState: TaskUiState,
    hasApiKeyFor: (String) -> Boolean,
    voiceState: VoiceState,
    uncleanCrash: CrashReport?,
    onOpenMenu: () -> Unit,
    onSubmitInstruction: (String) -> Unit,
    onVoiceTap: () -> Unit,
    onSwitchProvider: (String) -> Unit,
    onAddCustomModel: () -> Unit,
    onStopTask: () -> Unit,
    onResumeTask: () -> Unit,
    onConfirm: (ConfirmChoice) -> Unit,
    onAnswer: (String) -> Unit,
    onRetry: (String?) -> Unit,
    onResetChat: () -> Unit,
    onDismissCrashBanner: () -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    val semantic = LocalZoroSemanticColors.current
    var input by remember { mutableStateOf("") }
    var endpointSheetOpen by remember { mutableStateOf(false) }
    var stepsExpanded by remember { mutableStateOf(false) }
    val scrollState = rememberScrollState()

    val activeProvider = settings.providers.firstOrNull { it.id == settings.activeProviderId }
        ?: settings.providers.first()
    val hasConversation = taskState.messages.isNotEmpty() || taskState.taskId.isNotEmpty()

    LaunchedEffect(taskState.messages.size, taskState.statusLine) {
        if (hasConversation) {
            scrollState.animateScrollTo(scrollState.maxValue)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(scheme.surface)
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding()
    ) {
        // Minimal top bar: Zoro menu trigger (left) + tiny endpoint chip (right)
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp)
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .clickable(onClick = onOpenMenu)
                    .semantics { contentDescription = "Open menu" }
            ) {
                ZoroMascot(taskState.mascotPose(), size = 32.dp)
            }

            Spacer(Modifier.weight(1f))

            Surface(
                onClick = { endpointSheetOpen = true },
                shape = CircleShape,
                color = scheme.surfaceContainerLow,
                border = BorderStroke(1.dp, scheme.outlineVariant.copy(alpha = 0.65f))
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .padding(start = 10.dp, end = 6.dp, top = 5.dp, bottom = 5.dp)
                        .widthIn(max = 170.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(6.dp)
                            .clip(CircleShape)
                            .background(if (hasApiKeyFor(activeProvider.id)) semantic.success else scheme.outline)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = activeProvider.compactTitle(),
                        style = MaterialTheme.typography.labelMedium,
                        color = scheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.width(2.dp))
                    Icon(
                        Icons.Outlined.KeyboardArrowDown,
                        contentDescription = "Select model",
                        tint = scheme.onSurfaceVariant,
                        modifier = Modifier.size(14.dp)
                    )
                }
            }
        }

        if (!hasConversation) {
            // Pure, uncluttered centered empty canvas
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                if (uncleanCrash != null) {
                    M3SurfaceCard(padding = 12.dp, modifier = Modifier.fillMaxWidth()) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                "Recovered from an unexpected stop (${uncleanCrash.lastBreadcrumbs.size} logs).",
                                style = MaterialTheme.typography.bodySmall,
                                color = scheme.onSurfaceVariant,
                                modifier = Modifier.weight(1f)
                            )
                            TextButton(onClick = onDismissCrashBanner) { Text("Dismiss") }
                        }
                    }
                    Spacer(Modifier.height(20.dp))
                }

                ZoroMascot(MascotPose.IDLE, size = 56.dp)
                Spacer(Modifier.height(14.dp))
                Text(
                    text = "What should I do?",
                    style = MaterialTheme.typography.headlineMedium,
                    color = scheme.onSurface
                )
                Spacer(Modifier.height(20.dp))

                val row1 = listOf("Open YouTube", "Set a timer for 5m")
                val row2 = listOf("Play lofi on YouTube", "Turn on flashlight")
                Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        row1.forEach { p -> ZoroSuggestionChip(p, onClick = { onSubmitInstruction(p) }, modifier = Modifier.weight(1f)) }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        row2.forEach { p -> ZoroSuggestionChip(p, onClick = { onSubmitInstruction(p) }, modifier = Modifier.weight(1f)) }
                    }
                }
            }
        } else {
            // Continuous multi-turn conversation stream
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(scrollState)
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                taskState.messages.forEach { msg ->
                    if (msg.isUser) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                            Surface(
                                shape = RoundedCornerShape(18.dp, 18.dp, 4.dp, 18.dp),
                                color = scheme.primaryContainer,
                                modifier = Modifier.widthIn(max = 285.dp)
                            ) {
                                Text(
                                    text = msg.text,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = scheme.onPrimaryContainer,
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp)
                                )
                            }
                        }
                    } else {
                        Row(
                            verticalAlignment = Alignment.Top,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            ZoroMascot(MascotPose.IDLE, size = 26.dp)
                            Spacer(Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = msg.text,
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = scheme.onSurface
                                )
                                if (msg.verified == true) {
                                    Spacer(Modifier.height(4.dp))
                                    StatusPill("Verified", semantic.successContainer, semantic.success)
                                }
                            }
                        }
                    }
                }

                // Live active progress indicator
                if (taskState.isActive) {
                    M3SurfaceCard(padding = 14.dp, modifier = Modifier.fillMaxWidth()) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            ZoroMascot(taskState.mascotPose(), size = 26.dp)
                            Spacer(Modifier.width(10.dp))
                            Text(
                                text = taskState.statusLine.ifBlank { "Working…" },
                                style = MaterialTheme.typography.bodyMedium,
                                color = scheme.onSurface,
                                modifier = Modifier.weight(1f)
                            )
                            StepTimerPill(taskState)
                        }
                        LinearProgressIndicator(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 10.dp)
                                .clip(CircleShape)
                        )
                    }
                }

                taskState.pendingConfirm?.let { ConfirmCard(it, settings.allowForTaskDefault, onConfirm) }
                taskState.pendingQuestion?.let { QuestionCard(it, onAnswer) }
                if (taskState.phase == TaskPhase.HANDOFF || taskState.phase == TaskPhase.USER_DRIVING) {
                    HandoffCard(taskState.handoffMessage ?: taskState.statusLine, taskState.phase == TaskPhase.USER_DRIVING, onResumeTask, onStopTask)
                }

                if (taskState.phase == TaskPhase.STALLED || taskState.phase == TaskPhase.FAILED) {
                    M3SurfaceCard(emphasized = true, padding = 14.dp) {
                        Text(taskState.error ?: taskState.finalSummary, style = MaterialTheme.typography.bodySmall, color = scheme.error)
                        Spacer(Modifier.height(10.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            ZoroPrimaryButton("Retry", onClick = { onRetry(null) }, modifier = Modifier.weight(1f))
                            if (taskState.canSwitchProvider) {
                                ZoroOutlineButton("Switch model", onClick = { endpointSheetOpen = true }, modifier = Modifier.weight(1f))
                            }
                        }
                    }
                }

                if (taskState.steps.isNotEmpty()) {
                    M3SurfaceCard(padding = 12.dp) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth().clickable { stepsExpanded = !stepsExpanded }
                        ) {
                            Text("Steps (${taskState.steps.size})", style = MaterialTheme.typography.labelLarge, color = scheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                            Icon(if (stepsExpanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, contentDescription = "Toggle steps", tint = scheme.onSurfaceVariant)
                        }
                        AnimatedVisibility(visible = stepsExpanded) {
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(top = 8.dp)) {
                                taskState.steps.forEach { st ->
                                    Text("${st.index}. ${st.summary} — ${st.evidence}", style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
                                }
                            }
                        }
                    }
                }

                if (!taskState.isActive && taskState.messages.isNotEmpty()) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        TextButton(onClick = onResetChat) { Text("New chat") }
                    }
                }
            }
        }

        // Docked Material 3 Composer (always supports follow-ups & mid-task steering)
        Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
            if (voiceState is VoiceState.Unavailable) {
                Text(
                    voiceState.message,
                    style = MaterialTheme.typography.bodySmall,
                    color = semantic.warning,
                    modifier = Modifier.padding(start = 10.dp, bottom = 6.dp)
                )
            }
            Surface(
                shape = RoundedCornerShape(24.dp),
                color = scheme.surfaceContainerHigh,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(start = 10.dp, end = 4.dp, top = 2.dp, bottom = 2.dp)
                ) {
                    TextField(
                        value = input,
                        onValueChange = { input = it },
                        placeholder = {
                            Text(
                                when {
                                    voiceState is VoiceState.Listening -> "Listening…"
                                    voiceState is VoiceState.Partial -> voiceState.text
                                    taskState.isActive -> "Guide Zoro mid-task…"
                                    else -> "Message Zoro…"
                                },
                                style = MaterialTheme.typography.bodyLarge,
                                color = scheme.onSurfaceVariant
                            )
                        },
                        textStyle = MaterialTheme.typography.bodyLarge,
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                        keyboardActions = KeyboardActions(onSend = {
                            if (input.isNotBlank()) {
                                val cmd = input
                                input = ""
                                onSubmitInstruction(cmd)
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
                    if (taskState.isActive) {
                        IconButton(onClick = onStopTask, modifier = Modifier.size(44.dp)) {
                            Icon(Icons.Outlined.Stop, contentDescription = "Stop", tint = scheme.error)
                        }
                    } else {
                        IconButton(onClick = onVoiceTap, modifier = Modifier.size(44.dp)) {
                            Icon(
                                Icons.Outlined.Mic,
                                contentDescription = "Voice input",
                                tint = if (voiceState is VoiceState.Listening) scheme.error else scheme.onSurfaceVariant
                            )
                        }
                    }
                    IconButton(
                        onClick = {
                            if (input.isNotBlank()) {
                                val cmd = input
                                input = ""
                                onSubmitInstruction(cmd)
                            }
                        },
                        modifier = Modifier.size(44.dp)
                    ) {
                        Icon(
                            Icons.AutoMirrored.Outlined.Send,
                            contentDescription = "Send",
                            tint = if (input.isNotBlank()) scheme.primary else scheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }

    if (endpointSheetOpen) {
        ModalBottomSheet(
            onDismissRequest = { endpointSheetOpen = false },
            containerColor = scheme.surfaceContainerLow
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Text("Models & endpoints", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                    TextButton(
                        onClick = {
                            endpointSheetOpen = false
                            onAddCustomModel()
                        }
                    ) {
                        Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Add custom")
                    }
                }
                HorizontalDivider(color = scheme.outlineVariant)
                Spacer(Modifier.height(4.dp))
                settings.providers.forEach { p ->
                    val isSelected = p.id == activeProvider.id
                    val keyed = hasApiKeyFor(p.id)
                    Surface(
                        onClick = {
                            endpointSheetOpen = false
                            onSwitchProvider(p.id)
                        },
                        shape = RoundedCornerShape(14.dp),
                        color = if (isSelected) scheme.secondaryContainer else Color.Transparent,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 12.dp)
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(p.compactTitle(), style = MaterialTheme.typography.titleSmall, color = scheme.onSurface)
                                Text(
                                    "${p.model} · ${if (keyed) "Ready" else "No key"}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = scheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            if (isSelected) {
                                Icon(Icons.Outlined.Check, contentDescription = "Active", tint = scheme.primary, modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))
            }
        }
    }
}
