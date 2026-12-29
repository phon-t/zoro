package app.zoro.agent.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.BugReport
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.RecordVoiceOver
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.zoro.agent.BuildConfig
import app.zoro.agent.actuator.PermissionStatusSnapshot
import app.zoro.agent.agent.AgentController.Companion.toCore
import app.zoro.agent.data.ProviderUiConfig
import app.zoro.agent.data.ZoroSettings
import app.zoro.agent.ui.components.M3SurfaceCard
import app.zoro.agent.ui.components.StatusPill
import app.zoro.agent.ui.components.ZoroOutlineButton
import app.zoro.agent.ui.components.ZoroPrimaryButton
import app.zoro.agent.ui.components.ZoroTonalButton
import app.zoro.agent.ui.theme.AccentStyle
import app.zoro.agent.ui.theme.LocalZoroSemanticColors
import app.zoro.agent.ui.theme.ThemeMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import uniffi.zoro_core.MemoryNote
import uniffi.zoro_core.ZoroException
import uniffi.zoro_core.testProviderConnection
import kotlin.math.roundToInt

enum class SettingsSection(val title: String) {
    ROOT("Settings"),
    MODELS("Models & endpoints"),
    FLOATING("Floating chicken"),
    SAFETY("Safety & permissions"),
    VOICE_MEMORY("Voice & memory"),
    APPEARANCE("Appearance"),
    DIAGNOSTICS("Diagnostics & privacy")
}

/**
 * Cleanly organized Material 3 Settings using proper Scaffold (zero TopAppBar clipping!)
 * with categorized sub-screens and full multi-custom-model CRUD + live connection testing.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    initialSection: SettingsSection = SettingsSection.ROOT,
    settings: ZoroSettings,
    permissions: PermissionStatusSnapshot,
    overlayActive: Boolean,
    memoryNotes: List<MemoryNote>,
    hasApiKeyFor: (String) -> Boolean,
    getApiKeyFor: (String) -> String,
    onBack: () -> Unit,
    onSelectActiveProvider: (String) -> Unit,
    onSaveEndpoint: (ProviderUiConfig, String?) -> Unit,
    onDeleteEndpoint: (String) -> Unit,
    onToggleOverlay: () -> Unit,
    onSetAllowForTaskDefault: (Boolean) -> Unit,
    onSetFloatingAppearance: (sizeDp: Int, idleOpacity: Float) -> Unit,
    onResetFloatingPosition: () -> Unit,
    onSetSpokenReplies: (Boolean) -> Unit,
    onSetCleanStart: (Boolean) -> Unit,
    onSaveMemoryNote: (key: String, value: String) -> Unit,
    onDeleteMemoryNote: (id: String) -> Unit,
    onSetThemeMode: (ThemeMode) -> Unit,
    onSetAccentStyle: (AccentStyle) -> Unit,
    onOpenAccessibilitySettings: () -> Unit,
    onOpenOverlaySettings: () -> Unit,
    onGrantScreenshot: () -> Unit,
    onExportDiagnostics: () -> Unit,
    onClearAllData: () -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    var section by remember(initialSection) { mutableStateOf(initialSection) }

    Scaffold(
        containerColor = scheme.surface,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = scheme.surface),
                navigationIcon = {
                    IconButton(
                        onClick = {
                            if (section == SettingsSection.ROOT) onBack() else section = SettingsSection.ROOT
                        }
                    ) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back")
                    }
                },
                title = { Text(section.title, style = MaterialTheme.typography.titleLarge) }
            )
        }
    ) { padding ->
        AnimatedContent(
            targetState = section,
            transitionSpec = {
                val forward = targetState != SettingsSection.ROOT
                if (forward) {
                    (slideInHorizontally(tween(220)) { it / 6 } + fadeIn(tween(180))) togetherWith
                        (slideOutHorizontally(tween(180)) { -it / 10 } + fadeOut(tween(140)))
                } else {
                    (slideInHorizontally(tween(220)) { -it / 6 } + fadeIn(tween(180))) togetherWith
                        (slideOutHorizontally(tween(180)) { it / 6 } + fadeOut(tween(140)))
                }
            },
            label = "settings_section",
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) { currentSection ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                when (currentSection) {
                    SettingsSection.ROOT -> SettingsRootMenu(
                        settings = settings,
                        permissions = permissions,
                        overlayActive = overlayActive,
                        memoryCount = memoryNotes.size,
                        onSelect = { section = it }
                    )

                    SettingsSection.MODELS -> ModelsAndEndpointsSection(
                        settings = settings,
                        hasApiKeyFor = hasApiKeyFor,
                        getApiKeyFor = getApiKeyFor,
                        onSelectActive = onSelectActiveProvider,
                        onSaveEndpoint = onSaveEndpoint,
                        onDeleteEndpoint = onDeleteEndpoint
                    )

                    SettingsSection.FLOATING -> FloatingChickenSection(
                        settings = settings,
                        overlayActive = overlayActive,
                        onToggleOverlay = onToggleOverlay,
                        onSetAppearance = onSetFloatingAppearance,
                        onResetPosition = onResetFloatingPosition
                    )

                    SettingsSection.SAFETY -> SafetyPermissionsSection(
                        settings = settings,
                        permissions = permissions,
                        onSetAllowForTaskDefault = onSetAllowForTaskDefault,
                        onOpenAccessibility = onOpenAccessibilitySettings,
                        onOpenOverlay = onOpenOverlaySettings,
                        onGrantScreenshot = onGrantScreenshot
                    )

                    SettingsSection.VOICE_MEMORY -> VoiceMemorySection(
                        settings = settings,
                        memoryNotes = memoryNotes,
                        onSetSpokenReplies = onSetSpokenReplies,
                        onSetCleanStart = onSetCleanStart,
                        onSaveMemoryNote = onSaveMemoryNote,
                        onDeleteMemoryNote = onDeleteMemoryNote
                    )

                    SettingsSection.APPEARANCE -> AppearanceSection(
                        settings = settings,
                        onSetThemeMode = onSetThemeMode,
                        onSetAccentStyle = onSetAccentStyle
                    )

                    SettingsSection.DIAGNOSTICS -> DiagnosticsPrivacySection(
                        permissions = permissions,
                        onExportDiagnostics = onExportDiagnostics,
                        onClearAllData = onClearAllData
                    )
                }
                Spacer(Modifier.height(16.dp))
            }
        }
    }
}

@Composable
private fun SettingsRootMenu(
    settings: ZoroSettings,
    permissions: PermissionStatusSnapshot,
    overlayActive: Boolean,
    memoryCount: Int,
    onSelect: (SettingsSection) -> Unit
) {
    val active = settings.providers.firstOrNull { it.id == settings.activeProviderId } ?: settings.providers.first()
    M3SurfaceCard(padding = 6.dp) {
        SettingsMenuRow(
            icon = Icons.Outlined.Tune,
            title = "Models & endpoints",
            subtitle = "${active.compactTitle()} · ${settings.providers.size} saved",
            onClick = { onSelect(SettingsSection.MODELS) }
        )
        MenuDivider()
        SettingsMenuRow(
            icon = Icons.Outlined.Layers,
            title = "Floating chicken",
            subtitle = "${if (overlayActive) "Active" else "Off"} · ${settings.floatingIconSizeDp} dp",
            onClick = { onSelect(SettingsSection.FLOATING) }
        )
        MenuDivider()
        SettingsMenuRow(
            icon = Icons.Outlined.Shield,
            title = "Safety & permissions",
            subtitle = "${permissions.grantedCount()}/5 permissions granted",
            onClick = { onSelect(SettingsSection.SAFETY) }
        )
        MenuDivider()
        SettingsMenuRow(
            icon = Icons.Outlined.RecordVoiceOver,
            title = "Voice & memory",
            subtitle = "$memoryCount notes · Spoken ${if (settings.spokenRepliesEnabled) "on" else "off"}",
            onClick = { onSelect(SettingsSection.VOICE_MEMORY) }
        )
        MenuDivider()
        SettingsMenuRow(
            icon = Icons.Outlined.Palette,
            title = "Appearance",
            subtitle = "${settings.themeMode.label} · ${settings.accentStyle.label}",
            onClick = { onSelect(SettingsSection.APPEARANCE) }
        )
        MenuDivider()
        SettingsMenuRow(
            icon = Icons.Outlined.BugReport,
            title = "Diagnostics & privacy",
            subtitle = "v${BuildConfig.VERSION_NAME} · Redacted log export",
            onClick = { onSelect(SettingsSection.DIAGNOSTICS) }
        )
    }
}

@Composable
private fun SettingsMenuRow(icon: ImageVector, title: String, subtitle: String, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 14.dp)
    ) {
        Icon(icon, contentDescription = null, tint = scheme.primary, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall, color = scheme.onSurface)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, contentDescription = null, tint = scheme.onSurfaceVariant)
    }
}

@Composable
private fun MenuDivider() {
    HorizontalDivider(
        modifier = Modifier.padding(horizontal = 14.dp),
        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)
    )
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun ModelsAndEndpointsSection(
    settings: ZoroSettings,
    hasApiKeyFor: (String) -> Boolean,
    getApiKeyFor: (String) -> String,
    onSelectActive: (String) -> Unit,
    onSaveEndpoint: (ProviderUiConfig, String?) -> Unit,
    onDeleteEndpoint: (String) -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    val semantic = LocalZoroSemanticColors.current
    var editingEndpoint by remember { mutableStateOf<ProviderUiConfig?>(null) }

    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Text(
            "Saved models (${settings.providers.size})",
            style = MaterialTheme.typography.titleSmall,
            color = scheme.onSurfaceVariant,
            modifier = Modifier.weight(1f)
        )
        ZoroPrimaryButton(
            text = "Add model",
            onClick = {
                editingEndpoint = ProviderUiConfig(
                    id = "",
                    preset = "Custom",
                    label = "",
                    baseUrl = "",
                    model = "",
                    visionEnabled = true
                )
            }
        )
    }

    settings.providers.forEach { p ->
        val isActive = p.id == settings.activeProviderId
        val hasKey = hasApiKeyFor(p.id)
        M3SurfaceCard(
            emphasized = isActive,
            padding = 14.dp,
            onClick = { onSelectActive(p.id) }
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(p.compactTitle(), style = MaterialTheme.typography.titleSmall, color = scheme.onSurface)
                        if (isActive) {
                            StatusPill("Active", scheme.primaryContainer, scheme.onPrimaryContainer)
                        }
                    }
                    Spacer(Modifier.height(3.dp))
                    Text(
                        p.model.ifBlank { "No model set" },
                        style = MaterialTheme.typography.labelSmall,
                        color = scheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        p.baseUrl.ifBlank { "Base URL missing" },
                        style = MaterialTheme.typography.bodySmall,
                        color = if (p.baseUrl.isBlank()) scheme.error else scheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.height(6.dp))
                    StatusPill(
                        if (hasKey) "Key saved" else "No API key",
                        if (hasKey) semantic.successContainer else scheme.surfaceContainerHighest,
                        if (hasKey) semantic.success else scheme.onSurfaceVariant
                    )
                }
                IconButton(onClick = { editingEndpoint = p }, modifier = Modifier.size(44.dp)) {
                    Icon(Icons.Outlined.Edit, contentDescription = "Edit model", tint = scheme.onSurfaceVariant)
                }
                if (settings.providers.size > 1) {
                    IconButton(onClick = { onDeleteEndpoint(p.id) }, modifier = Modifier.size(44.dp)) {
                        Icon(Icons.Outlined.DeleteOutline, contentDescription = "Delete model", tint = scheme.error)
                    }
                }
            }
        }
    }

    // Atomic Add / Edit Endpoint Modal Sheet (saves URL + Model + Label + Vision + Key in ONE tap + Test button!)
    editingEndpoint?.let { target ->
        EndpointEditorSheet(
            initial = target,
            existingKeyPresent = target.id.isNotBlank() && hasApiKeyFor(target.id),
            existingKey = if (target.id.isNotBlank()) getApiKeyFor(target.id) else "",
            onDismiss = { editingEndpoint = null },
            onSave = { updated, newKey ->
                onSaveEndpoint(updated, newKey)
                editingEndpoint = null
            }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun EndpointEditorSheet(
    initial: ProviderUiConfig,
    existingKeyPresent: Boolean,
    existingKey: String,
    onDismiss: () -> Unit,
    onSave: (ProviderUiConfig, String?) -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    val semantic = LocalZoroSemanticColors.current
    val scope = rememberCoroutineScope()

    var preset by remember(initial) { mutableStateOf(initial.preset) }
    var label by remember(initial) { mutableStateOf(initial.label) }
    var baseUrl by remember(initial) { mutableStateOf(initial.baseUrl) }
    var model by remember(initial) { mutableStateOf(initial.model) }
    var vision by remember(initial) { mutableStateOf(initial.visionEnabled) }
    var keyDraft by remember(initial) { mutableStateOf("") }
    var testStatus by remember(initial) { mutableStateOf<Pair<Boolean, String>?>(null) }
    var testing by remember(initial) { mutableStateOf(false) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = scheme.surfaceContainerLow
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                if (initial.id.isBlank()) "Add custom model" else "Edit ${initial.compactTitle()}",
                style = MaterialTheme.typography.titleLarge
            )

            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(
                    "Custom" to "",
                    "OpenAi" to "https://api.openai.com/v1",
                    "Anthropic" to "https://api.anthropic.com/v1",
                    "Gemini" to "https://generativelanguage.googleapis.com/v1beta/openai",
                    "OpenRouter" to "https://openrouter.ai/api/v1"
                ).forEach { (presetKey, defaultUrl) ->
                    FilterChip(
                        selected = preset == presetKey,
                        onClick = {
                            preset = presetKey
                            if (defaultUrl.isNotBlank() && baseUrl.isBlank()) baseUrl = defaultUrl
                        },
                        label = { Text(if (presetKey == "OpenAi") "OpenAI" else presetKey) }
                    )
                }
            }

            OutlinedTextField(
                value = label,
                onValueChange = { label = it },
                label = { Text("Display name (e.g. DeepSeek Flash)") },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = baseUrl,
                onValueChange = { baseUrl = it },
                label = { Text("Base URL (e.g. https://api.example.com/v1)") },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = model,
                onValueChange = { model = it },
                label = { Text("Model ID (e.g. your-model-id)") },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = keyDraft,
                onValueChange = { keyDraft = it },
                label = { Text(if (existingKeyPresent) "API key (leave blank to keep saved key)" else "API key (stored in Keystore)") },
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth()
            )

            ToggleRow(
                title = "Vision screen frames",
                subtitle = "Attach downscaled screen image when UI tree isn't enough",
                checked = vision,
                onCheckedChange = { vision = it }
            )

            testStatus?.let { (ok, msg) ->
                StatusPill(
                    text = msg,
                    backgroundColor = if (ok) semantic.successContainer else scheme.errorContainer,
                    contentColor = if (ok) semantic.success else scheme.onErrorContainer
                )
            }

            val canSave = baseUrl.isNotBlank() && model.isNotBlank()
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                ZoroOutlineButton(
                    text = if (testing) "Testing…" else "Test",
                    enabled = canSave && !testing && (keyDraft.isNotBlank() || existingKey.isNotBlank()),
                    onClick = {
                        testing = true
                        testStatus = null
                        val cfg = ProviderUiConfig(
                            id = initial.id.ifBlank { "test" },
                            preset = preset,
                            label = label.ifBlank { model },
                            baseUrl = baseUrl.trim(),
                            model = model.trim(),
                            visionEnabled = vision
                        ).toCore()
                        val effectiveKey = keyDraft.ifBlank { existingKey }
                        scope.launch(Dispatchers.IO) {
                            val res = runCatching { testProviderConnection(cfg, effectiveKey) }
                            withContext(Dispatchers.Main) {
                                testing = false
                                testStatus = res.fold(
                                    onSuccess = { true to "Connected: $it" },
                                    onFailure = { e ->
                                        val msg = when (e) {
                                            is ZoroException.Provider -> e.msg
                                            is ZoroException.InvalidInput -> e.msg
                                            else -> e.message ?: "Connection failed"
                                        }.removePrefix("msg=").trim()
                                        false to msg
                                    }
                                )
                            }
                        }
                    },
                    modifier = Modifier.weight(1f)
                )
                ZoroPrimaryButton(
                    text = "Save & use",
                    enabled = canSave,
                    onClick = {
                        onSave(
                            initial.copy(
                                preset = preset,
                                label = label.trim().ifBlank { model.trim() },
                                baseUrl = baseUrl.trim(),
                                model = model.trim(),
                                visionEnabled = vision
                            ),
                            keyDraft.ifBlank { null }
                        )
                    },
                    modifier = Modifier.weight(1.4f)
                )
            }
            Spacer(Modifier.height(14.dp))
        }
    }
}

@Composable
private fun FloatingChickenSection(
    settings: ZoroSettings,
    overlayActive: Boolean,
    onToggleOverlay: () -> Unit,
    onSetAppearance: (Int, Float) -> Unit,
    onResetPosition: () -> Unit
) {
    var sizeSlider by remember(settings.floatingIconSizeDp) { mutableFloatStateOf(settings.floatingIconSizeDp.toFloat()) }
    var opacitySlider by remember(settings.floatingIconIdleOpacity) { mutableFloatStateOf(settings.floatingIconIdleOpacity) }

    M3SurfaceCard {
        ToggleRow(
            title = "Float over other apps",
            subtitle = "Single tap: chat · Double tap: open Zoro · Long press: voice",
            checked = overlayActive,
            onCheckedChange = { onToggleOverlay() }
        )
        HorizontalDivider(modifier = Modifier.padding(vertical = 12.dp), color = MaterialTheme.colorScheme.outlineVariant)
        Text("Icon size: ${sizeSlider.roundToInt()} dp", style = MaterialTheme.typography.titleSmall)
        Slider(
            value = sizeSlider,
            onValueChange = { sizeSlider = it },
            onValueChangeFinished = { onSetAppearance(sizeSlider.roundToInt(), opacitySlider) },
            valueRange = 48f..72f
        )
        Text("Idle opacity: ${(opacitySlider * 100).roundToInt()}%", style = MaterialTheme.typography.titleSmall)
        Slider(
            value = opacitySlider,
            onValueChange = { opacitySlider = it },
            onValueChangeFinished = { onSetAppearance(sizeSlider.roundToInt(), opacitySlider) },
            valueRange = 0.35f..1.0f
        )
        Spacer(Modifier.height(8.dp))
        ZoroTonalButton("Reset icon position", onClick = onResetPosition, modifier = Modifier.fillMaxWidth())
    }
}

@Composable
private fun SafetyPermissionsSection(
    settings: ZoroSettings,
    permissions: PermissionStatusSnapshot,
    onSetAllowForTaskDefault: (Boolean) -> Unit,
    onOpenAccessibility: () -> Unit,
    onOpenOverlay: () -> Unit,
    onGrantScreenshot: () -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    val semantic = LocalZoroSemanticColors.current

    M3SurfaceCard {
        Text(
            "Delete, factory reset, uninstall, purchases, sending messages/emails, public posts, and deep links ALWAYS ask your confirmation first.",
            style = MaterialTheme.typography.bodySmall,
            color = scheme.onSurfaceVariant
        )
        Spacer(Modifier.height(10.dp))
        ToggleRow(
            title = "Highlight \"Allow for this task\"",
            subtitle = "Deny always cancels and locks that category for the task",
            checked = settings.allowForTaskDefault,
            onCheckedChange = onSetAllowForTaskDefault
        )
    }

    M3SurfaceCard {
        PermStatusRow("Accessibility Service", permissions.accessibilityGranted, semantic.success, semantic.successContainer, onOpenAccessibility)
        MenuDivider()
        PermStatusRow("Floating Overlay", permissions.overlayGranted, semantic.success, semantic.successContainer, onOpenOverlay)
        MenuDivider()
        PermStatusRow("Screen Capture", permissions.screenshotReady, semantic.success, semantic.successContainer, onGrantScreenshot)
    }
}

@Composable
private fun PermStatusRow(
    title: String,
    granted: Boolean,
    okColor: androidx.compose.ui.graphics.Color,
    okBg: androidx.compose.ui.graphics.Color,
    onGrant: () -> Unit
) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
        Text(title, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
        if (granted) {
            StatusPill("Granted", okBg, okColor)
        } else {
            ZoroTonalButton("Grant", onClick = onGrant)
        }
    }
}

@Composable
private fun VoiceMemorySection(
    settings: ZoroSettings,
    memoryNotes: List<MemoryNote>,
    onSetSpokenReplies: (Boolean) -> Unit,
    onSetCleanStart: (Boolean) -> Unit,
    onSaveMemoryNote: (String, String) -> Unit,
    onDeleteMemoryNote: (String) -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    var noteKey by remember { mutableStateOf("") }
    var noteValue by remember { mutableStateOf("") }

    M3SurfaceCard {
        ToggleRow(
            title = "Spoken replies",
            subtitle = "Read Zoro's final 1-sentence answer aloud",
            checked = settings.spokenRepliesEnabled,
            onCheckedChange = onSetSpokenReplies
        )
        HorizontalDivider(modifier = Modifier.padding(vertical = 10.dp), color = scheme.outlineVariant)
        ToggleRow(
            title = "Clean-start mode",
            subtitle = "Ignore saved memory notes when starting a task",
            checked = settings.cleanStartEnabled,
            onCheckedChange = onSetCleanStart
        )
    }

    M3SurfaceCard {
        Text("Memory notes", style = MaterialTheme.typography.titleSmall)
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = noteKey,
                onValueChange = { noteKey = it },
                label = { Text("Label") },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.weight(1f)
            )
            OutlinedTextField(
                value = noteValue,
                onValueChange = { noteValue = it },
                label = { Text("Value") },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.weight(1.4f)
            )
        }
        Spacer(Modifier.height(8.dp))
        ZoroTonalButton(
            text = "Add note",
            enabled = noteKey.isNotBlank() && noteValue.isNotBlank(),
            onClick = {
                onSaveMemoryNote(noteKey.trim(), noteValue.trim())
                noteKey = ""
                noteValue = ""
            },
            modifier = Modifier.fillMaxWidth()
        )
        memoryNotes.forEach { note ->
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(note.key, style = MaterialTheme.typography.titleSmall)
                    Text(note.value, style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
                }
                IconButton(onClick = { onDeleteMemoryNote(note.id) }, modifier = Modifier.size(44.dp)) {
                    Icon(Icons.Outlined.DeleteOutline, contentDescription = "Delete", tint = scheme.error)
                }
            }
        }
    }
}

@Composable
private fun AppearanceSection(
    settings: ZoroSettings,
    onSetThemeMode: (ThemeMode) -> Unit,
    onSetAccentStyle: (AccentStyle) -> Unit
) {
    val semantic = LocalZoroSemanticColors.current
    M3SurfaceCard {
        Text("Theme", style = MaterialTheme.typography.titleSmall)
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ThemeMode.entries.forEach { mode ->
                FilterChip(
                    selected = settings.themeMode == mode,
                    onClick = { onSetThemeMode(mode) },
                    label = { Text(mode.label) }
                )
            }
        }
        Spacer(Modifier.height(14.dp))
        Text("Accent & motion motif", style = MaterialTheme.typography.titleSmall)
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AccentStyle.entries.forEach { accent ->
                val swatch = if (semantic.isDark) accent.swatchDark else accent.swatchLight
                FilterChip(
                    selected = settings.accentStyle == accent,
                    onClick = { onSetAccentStyle(accent) },
                    leadingIcon = { Box(Modifier.size(10.dp).clip(CircleShape).background(swatch)) },
                    label = { Text(accent.label) }
                )
            }
        }
    }
}

@Composable
private fun DiagnosticsPrivacySection(
    permissions: PermissionStatusSnapshot,
    onExportDiagnostics: () -> Unit,
    onClearAllData: () -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    M3SurfaceCard {
        Text(
            "Zoro ${BuildConfig.VERSION_NAME} · core ${uniffi.zoro_core.zoroCoreVersion()}",
            style = MaterialTheme.typography.labelSmall,
            color = scheme.onSurfaceVariant
        )
        Spacer(Modifier.height(6.dp))
        Text(permissions.summaryString(), style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
        Spacer(Modifier.height(12.dp))
        ZoroPrimaryButton("Export redacted logs", onClick = onExportDiagnostics, modifier = Modifier.fillMaxWidth())
        HorizontalDivider(modifier = Modifier.padding(vertical = 14.dp), color = scheme.outlineVariant)
        Text(
            "What leaves your phone: ONLY your instructions and (when vision is enabled during a task) downscaled frames sent directly to the provider you chose. Zero default analytics; keys stay in Android Keystore and are redacted from all exports.",
            style = MaterialTheme.typography.bodySmall,
            color = scheme.onSurfaceVariant
        )
        Spacer(Modifier.height(12.dp))
        ZoroOutlineButton("Clear all local data & keys", onClick = onClearAllData, danger = true, modifier = Modifier.fillMaxWidth())
    }
}

@Composable
private fun ToggleRow(title: String, subtitle: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall, color = scheme.onSurface)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
        }
        Spacer(Modifier.width(12.dp))
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
