package app.zoro.agent.ui.screens

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.zoro.agent.actuator.PermissionStatusSnapshot
import app.zoro.agent.agent.PendingConfirm
import app.zoro.agent.data.ProviderUiConfig
import app.zoro.agent.ui.components.ConfirmCard
import app.zoro.agent.ui.components.M3SurfaceCard
import app.zoro.agent.ui.components.MascotPose
import app.zoro.agent.ui.components.StatusPill
import app.zoro.agent.ui.components.ZoroMascot
import app.zoro.agent.ui.components.ZoroOutlineButton
import app.zoro.agent.ui.components.ZoroPrimaryButton
import app.zoro.agent.ui.components.ZoroTonalButton
import app.zoro.agent.ui.theme.LocalZoroSemanticColors
import kotlinx.coroutines.launch
import uniffi.zoro_core.ConfirmChoice
import uniffi.zoro_core.SafetyCategory

/**
 * Clean, balanced Material 3 onboarding — zero background jellyfish/doodles, centered calm spacing.
 */
@Composable
fun OnboardingScreen(
    permissions: PermissionStatusSnapshot,
    providers: List<ProviderUiConfig>,
    activeProviderId: String,
    onGrantAccessibility: () -> Unit,
    onGrantOverlay: () -> Unit,
    onGrantScreenshot: () -> Unit,
    onGrantNotifications: () -> Unit,
    onGrantMic: () -> Unit,
    onSaveEndpoint: (ProviderUiConfig, String) -> Unit,
    onTryFirstTask: (String) -> Unit,
    onFinish: () -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    val pagerState = rememberPagerState(pageCount = { 5 })
    val scope = rememberCoroutineScope()

    Scaffold(
        containerColor = scheme.surface,
        topBar = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 10.dp)
            ) {
                ZoroMascot(MascotPose.IDLE, size = 30.dp)
                Spacer(Modifier.width(10.dp))
                Text("Zoro", style = MaterialTheme.typography.titleLarge, color = scheme.onSurface)
                Spacer(Modifier.weight(1f))
                TextButton(onClick = onFinish) { Text("Skip") }
            }
        },
        bottomBar = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 14.dp)
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    repeat(5) { idx ->
                        val active = idx == pagerState.currentPage
                        val dotColor by animateColorAsState(
                            if (active) scheme.primary else scheme.outlineVariant,
                            label = "dot"
                        )
                        Box(
                            modifier = Modifier
                                .height(6.dp)
                                .width(if (active) 20.dp else 6.dp)
                                .clip(CircleShape)
                                .background(dotColor)
                        )
                    }
                }
                Spacer(Modifier.weight(1f))
                if (pagerState.currentPage < 4) {
                    ZoroPrimaryButton(
                        text = "Next",
                        onClick = { scope.launch { pagerState.animateScrollToPage(pagerState.currentPage + 1) } }
                    )
                } else {
                    ZoroPrimaryButton(text = "Enter Zoro", onClick = onFinish)
                }
            }
        }
    ) { padding ->
        HorizontalPager(
            state = pagerState,
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 24.dp)
        ) { page ->
            when (page) {
                0 -> IntroPage()
                1 -> ControlDemoPage()
                2 -> PermissionsPage(
                    permissions = permissions,
                    onGrantAccessibility = onGrantAccessibility,
                    onGrantOverlay = onGrantOverlay,
                    onGrantScreenshot = onGrantScreenshot,
                    onGrantNotifications = onGrantNotifications,
                    onGrantMic = onGrantMic
                )
                3 -> QuickEndpointPage(
                    providers = providers,
                    activeProviderId = activeProviderId,
                    onSaveEndpoint = onSaveEndpoint
                )
                4 -> FirstTaskPage(
                    onTryTask = {
                        onFinish()
                        onTryFirstTask("Open YouTube")
                    },
                    onJustOpenHome = onFinish
                )
            }
        }
    }
}

@Composable
private fun IntroPage() {
    val scheme = MaterialTheme.colorScheme
    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        ZoroMascot(MascotPose.IDLE, size = 76.dp)
        Spacer(Modifier.height(24.dp))
        Text(
            "Use your phone by just asking.",
            style = MaterialTheme.typography.displaySmall,
            color = scheme.onSurface,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(10.dp))
        Text(
            "Open apps, search, type, or run multi-step tasks while you watch — and talk to Zoro anytime over any app.",
            style = MaterialTheme.typography.bodyMedium,
            color = scheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
    }
}

@Composable
private fun ControlDemoPage() {
    val scheme = MaterialTheme.colorScheme
    var demoResult by remember { mutableStateOf<String?>(null) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.Center
    ) {
        Text("You stay in control.", style = MaterialTheme.typography.headlineMedium, color = scheme.onSurface)
        Spacer(Modifier.height(6.dp))
        Text(
            "Deleting, messaging, paying, or posting publicly always pauses for your confirmation.",
            style = MaterialTheme.typography.bodyMedium,
            color = scheme.onSurfaceVariant
        )
        Spacer(Modifier.height(16.dp))
        ConfirmCard(
            confirm = PendingConfirm(
                category = SafetyCategory.SEND_MESSAGE_OR_EMAIL,
                summary = "Send message to Mom",
                exactTarget = "Mom · \"I'm running 10 mins late\"",
                riskReason = "Deny cancels and locks this category for the task."
            ),
            suggestAllowForTask = false,
            onChoice = { choice ->
                demoResult = when (choice) {
                    ConfirmChoice.DENY -> "Blocked — locked for this task."
                    ConfirmChoice.ALLOW_ONCE -> "Allowed once — only this message."
                    ConfirmChoice.ALLOW_FOR_TASK -> "Allowed for this task only."
                }
            }
        )
        demoResult?.let {
            Spacer(Modifier.height(10.dp))
            StatusPill(it, scheme.secondaryContainer, scheme.onSecondaryContainer)
        }
    }
}

@Composable
private fun PermissionsPage(
    permissions: PermissionStatusSnapshot,
    onGrantAccessibility: () -> Unit,
    onGrantOverlay: () -> Unit,
    onGrantScreenshot: () -> Unit,
    onGrantNotifications: () -> Unit,
    onGrantMic: () -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Spacer(Modifier.height(4.dp))
        Text("Permissions", style = MaterialTheme.typography.headlineMedium, color = scheme.onSurface)
        Text(
            "Grant only what you need. Screenshots stay on-device except frames sent to your chosen provider during an active task.",
            style = MaterialTheme.typography.bodySmall,
            color = scheme.onSurfaceVariant
        )
        Spacer(Modifier.height(4.dp))
        PermissionRow("Accessibility Service", "Reads on-screen buttons and taps, swipes, or types during tasks.", permissions.accessibilityGranted, onGrantAccessibility)
        PermissionRow("Floating Overlay", "Keeps the small chicken over other apps so you can chat or stop anytime.", permissions.overlayGranted, onGrantOverlay)
        PermissionRow("Screen Capture (optional)", "Lets vision models read canvas or image screens.", permissions.screenshotReady, onGrantScreenshot)
        PermissionRow(
            "Notifications & Mic (optional)",
            "Keeps the overlay alive and enables long-press voice input.",
            permissions.notificationsGranted && permissions.microphoneGranted,
            { if (!permissions.notificationsGranted) onGrantNotifications() else onGrantMic() }
        )
    }
}

@Composable
private fun PermissionRow(title: String, why: String, granted: Boolean, onGrant: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val semantic = LocalZoroSemanticColors.current
    M3SurfaceCard(padding = 14.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleSmall, color = scheme.onSurface)
                Spacer(Modifier.height(2.dp))
                Text(why, style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
            }
            Spacer(Modifier.width(12.dp))
            if (granted) {
                StatusPill("Granted", semantic.successContainer, semantic.success)
            } else {
                ZoroTonalButton("Grant", onClick = onGrant)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun QuickEndpointPage(
    providers: List<ProviderUiConfig>,
    activeProviderId: String,
    onSaveEndpoint: (ProviderUiConfig, String) -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    var mode by remember { mutableStateOf("preset") }
    var selectedPresetId by remember { mutableStateOf(activeProviderId) }
    var customName by remember { mutableStateOf("") }
    var customUrl by remember { mutableStateOf("") }
    var customModel by remember { mutableStateOf("") }
    var keyInput by remember { mutableStateOf("") }
    var savedBanner by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Spacer(Modifier.height(4.dp))
        Text("Connect a model", style = MaterialTheme.typography.headlineMedium, color = scheme.onSurface)
        Text(
            "Keys stay encrypted in Android Keystore. You can add unlimited custom models anytime, or skip for offline commands.",
            style = MaterialTheme.typography.bodySmall,
            color = scheme.onSurfaceVariant
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            providers.take(4).forEach { p ->
                FilterChip(
                    selected = mode == "preset" && p.id == selectedPresetId,
                    onClick = { mode = "preset"; selectedPresetId = p.id; savedBanner = false },
                    label = { Text(p.label) }
                )
            }
            FilterChip(
                selected = mode == "custom",
                onClick = { mode = "custom"; savedBanner = false },
                label = { Text("Custom") }
            )
        }
        if (mode == "custom") {
            OutlinedTextField(value = customName, onValueChange = { customName = it; savedBanner = false }, label = { Text("Name") }, singleLine = true, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth())
            OutlinedTextField(value = customUrl, onValueChange = { customUrl = it; savedBanner = false }, label = { Text("Base URL") }, singleLine = true, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth())
            OutlinedTextField(value = customModel, onValueChange = { customModel = it; savedBanner = false }, label = { Text("Model ID") }, singleLine = true, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth())
        }
        OutlinedTextField(
            value = keyInput,
            onValueChange = { keyInput = it; savedBanner = false },
            label = { Text("API key") },
            singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth()
        )
        val canSave = keyInput.isNotBlank() && (mode == "preset" || (customUrl.isNotBlank() && customModel.isNotBlank()))
        ZoroPrimaryButton(
            text = if (savedBanner) "Saved & active" else "Save",
            enabled = canSave,
            onClick = {
                if (mode == "custom") {
                    onSaveEndpoint(
                        ProviderUiConfig(id = "", preset = "Custom", label = customName.ifBlank { customModel }, baseUrl = customUrl.trim(), model = customModel.trim(), visionEnabled = true),
                        keyInput
                    )
                } else {
                    val target = providers.firstOrNull { it.id == selectedPresetId } ?: providers.first()
                    onSaveEndpoint(target, keyInput)
                }
                savedBanner = true
            },
            modifier = Modifier.fillMaxWidth()
        )
    }
}

@Composable
private fun FirstTaskPage(onTryTask: () -> Unit, onJustOpenHome: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        ZoroMascot(MascotPose.HAPPY, size = 68.dp)
        Spacer(Modifier.height(20.dp))
        Text("Ready when you are.", style = MaterialTheme.typography.displaySmall, color = scheme.onSurface, textAlign = TextAlign.Center)
        Spacer(Modifier.height(8.dp))
        Text(
            "Try an instant offline command right now — works in under a second with no API key.",
            style = MaterialTheme.typography.bodyMedium,
            color = scheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(24.dp))
        ZoroPrimaryButton(text = "Try \"Open YouTube\"", onClick = onTryTask, modifier = Modifier.fillMaxWidth())
        Spacer(Modifier.height(10.dp))
        ZoroOutlineButton(text = "Open Zoro", onClick = onJustOpenHome, modifier = Modifier.fillMaxWidth())
    }
}
