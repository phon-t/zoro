package app.zoro.agent.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.unit.dp
import app.zoro.agent.ui.components.M3SurfaceCard
import app.zoro.agent.ui.components.MascotPose
import app.zoro.agent.ui.components.StatusPill
import app.zoro.agent.ui.components.ZoroMascot
import app.zoro.agent.ui.components.ZoroPrimaryButton
import app.zoro.agent.ui.components.ZoroTonalButton
import app.zoro.agent.ui.theme.LocalZoroSemanticColors
import uniffi.zoro_core.TaskRecord

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HistoryScreen(
    tasks: List<TaskRecord>,
    onBack: () -> Unit,
    onDeleteTask: (String) -> Unit,
    onRunAgain: (String) -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    val semantic = LocalZoroSemanticColors.current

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
                title = { Text("History", style = MaterialTheme.typography.titleLarge) }
            )
        }
    ) { padding ->
        if (tasks.isEmpty()) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .padding(horizontal = 28.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                ZoroMascot(MascotPose.SLEEPING, size = 60.dp)
                Spacer(Modifier.height(14.dp))
                Text("No tasks yet", style = MaterialTheme.typography.headlineSmall, color = scheme.onSurface)
                Spacer(Modifier.height(4.dp))
                Text(
                    "Completed tasks and step replays appear here.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = scheme.onSurfaceVariant
                )
                Spacer(Modifier.height(18.dp))
                ZoroPrimaryButton("Start a task", onClick = onBack)
            }
        } else {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                tasks.forEach { task ->
                    var expanded by remember(task.id) { mutableStateOf(false) }
                    M3SurfaceCard(padding = 14.dp) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { expanded = !expanded }
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(task.instruction, style = MaterialTheme.typography.titleSmall, color = scheme.onSurface)
                                Spacer(Modifier.height(2.dp))
                                Text(task.finalSummary, style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
                            }
                            StatusPill(
                                task.status,
                                if (task.status == "done") semantic.successContainer else scheme.surfaceContainerHighest,
                                if (task.status == "done") semantic.success else scheme.onSurfaceVariant
                            )
                            IconButton(onClick = { onDeleteTask(task.id) }, modifier = Modifier.size(44.dp)) {
                                Icon(Icons.Outlined.DeleteOutline, contentDescription = "Delete task", tint = scheme.onSurfaceVariant)
                            }
                        }
                        AnimatedVisibility(visible = expanded) {
                            Column(
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                                modifier = Modifier.padding(top = 10.dp)
                            ) {
                                if (task.steps.isEmpty()) {
                                    Text("Instant or single-turn task.", style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
                                } else {
                                    task.steps.forEach { st ->
                                        Text(
                                            "${st.index}. [${st.actionKind}] ${st.summary} — ${st.evidence}",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = scheme.onSurfaceVariant
                                        )
                                    }
                                }
                                Spacer(Modifier.height(4.dp))
                                ZoroTonalButton("Run again", onClick = { onRunAgain(task.instruction) })
                            }
                        }
                    }
                }
            }
        }
    }
}
