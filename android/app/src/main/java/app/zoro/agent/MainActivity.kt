package app.zoro.agent

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AddComment
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.NavigationDrawerItemDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import app.zoro.agent.actuator.PermissionHelper
import app.zoro.agent.actuator.ZoroAccessibilityService
import app.zoro.agent.data.ZoroSettings
import app.zoro.agent.overlay.ZoroOverlayService
import app.zoro.agent.ui.components.MascotPose
import app.zoro.agent.ui.components.ZoroMascot
import app.zoro.agent.ui.screens.HistoryScreen
import app.zoro.agent.ui.screens.HomeScreen
import app.zoro.agent.ui.screens.OnboardingScreen
import app.zoro.agent.ui.screens.SettingsScreen
import app.zoro.agent.ui.screens.SettingsSection
import app.zoro.agent.ui.theme.ZoroTheme
import app.zoro.agent.voice.VoiceInputManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import uniffi.zoro_core.MemoryNote
import uniffi.zoro_core.TaskRecord
import java.util.UUID

class MainActivity : ComponentActivity() {

    private lateinit var voiceManager: VoiceInputManager

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        voiceManager = VoiceInputManager(this)

        setContent {
            ZoroAppRoot(activity = this, voiceManager = voiceManager)
        }
    }

    override fun onDestroy() {
        voiceManager.stop()
        if (isFinishing) {
            runCatching { ZoroApplication.instance.engine.endAppSessionCleanly() }
        }
        super.onDestroy()
    }
}

@Composable
private fun ZoroAppRoot(activity: MainActivity, voiceManager: VoiceInputManager) {
    val app = ZoroApplication.instance
    val settings by app.prefs.settingsFlow.collectAsState(initial = ZoroSettings())
    val taskState by app.controller.state.collectAsState()
    val voiceState by voiceManager.state.collectAsState()
    val crashReport by app.lastCrash.collectAsState()
    val accConnected by ZoroAccessibilityService.connected.collectAsState()
    val scope = rememberCoroutineScope()

    var permissions by remember { mutableStateOf(PermissionHelper.checkStatus(activity)) }
    var overlayActive by remember { mutableStateOf(ZoroOverlayService.isRunning) }
    var memoryNotes by remember { mutableStateOf<List<MemoryNote>>(emptyList()) }
    var taskHistory by remember { mutableStateOf<List<TaskRecord>>(emptyList()) }
    var settingsStartSection by remember { mutableStateOf(SettingsSection.ROOT) }

    fun refreshStore() {
        scope.launch(Dispatchers.IO) {
            val notes = runCatching { app.engine.listMemoryNotes() }.getOrDefault(emptyList())
            val hist = runCatching { app.engine.listTaskHistory() }.getOrDefault(emptyList())
            withContext(Dispatchers.Main) {
                memoryNotes = notes
                taskHistory = hist
            }
        }
    }

    // Recompute permission snapshot live whenever AccessibilityService binds/unbinds
    LaunchedEffect(accConnected) {
        permissions = PermissionHelper.checkStatus(activity)
    }
    LaunchedEffect(taskState.phase) { refreshStore() }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                permissions = PermissionHelper.checkStatus(activity)
                overlayActive = ZoroOverlayService.isRunning
                refreshStore()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val notificationLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        permissions = PermissionHelper.checkStatus(activity)
    }
    val micLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        permissions = PermissionHelper.checkStatus(activity)
        if (granted) voiceManager.start { spoken -> app.controller.submit(spoken) }
    }
    val projectionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        if (res.resultCode == Activity.RESULT_OK && res.data != null) {
            val intent = Intent(activity, ZoroOverlayService::class.java).apply {
                action = ZoroOverlayService.ACTION_START_PROJECTION
                putExtra(ZoroOverlayService.EXTRA_RESULT_CODE, res.resultCode)
                putExtra(ZoroOverlayService.EXTRA_RESULT_DATA, res.data)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) activity.startForegroundService(intent) else activity.startService(intent)
            permissions = PermissionHelper.checkStatus(activity)
        }
    }

    fun toggleFloatingOverlay() {
        if (!PermissionHelper.checkStatus(activity).overlayGranted) {
            Toast.makeText(activity, "Allow Draw Over Other Apps so Zoro can float.", Toast.LENGTH_LONG).show()
            activity.startActivity(PermissionHelper.overlaySettingsIntent(activity))
        } else if (overlayActive) {
            ZoroOverlayService.stop(activity)
            overlayActive = false
            scope.launch { app.prefs.setFloatingIconEnabled(false) }
        } else {
            ZoroOverlayService.start(activity)
            overlayActive = true
            scope.launch { app.prefs.setFloatingIconEnabled(true) }
        }
    }

    ZoroTheme(themeMode = settings.themeMode, accentStyle = settings.accentStyle) {
        val navController = rememberNavController()
        val backStack by navController.currentBackStackEntryAsState()
        val currentRoute = backStack?.destination?.route
        val drawerState = rememberDrawerState(initialValue = DrawerValue.Closed)
        val startRoute = if (settings.onboardingCompleted) "home" else "onboarding"

        ModalNavigationDrawer(
            drawerState = drawerState,
            gesturesEnabled = currentRoute == "home",
            drawerContent = {
                ModalDrawerSheet(
                    drawerContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier.width(292.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 20.dp)
                    ) {
                        ZoroMascot(MascotPose.IDLE, size = 36.dp)
                        Spacer(Modifier.width(12.dp))
                        Column {
                            Text("Zoro", style = MaterialTheme.typography.titleLarge)
                            Text("Mobile agent", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }

                    NavigationDrawerItem(
                        icon = { Icon(Icons.Outlined.AddComment, contentDescription = null) },
                        label = { Text("New task") },
                        selected = false,
                        onClick = {
                            app.controller.resetToIdle()
                            scope.launch { drawerState.close() }
                        },
                        modifier = Modifier.padding(NavigationDrawerItemDefaults.ItemPadding)
                    )
                    NavigationDrawerItem(
                        icon = { Icon(Icons.Outlined.Layers, contentDescription = null) },
                        label = { Text(if (overlayActive) "Hide floating chicken" else "Float over apps") },
                        selected = overlayActive,
                        onClick = {
                            toggleFloatingOverlay()
                            scope.launch { drawerState.close() }
                        },
                        modifier = Modifier.padding(NavigationDrawerItemDefaults.ItemPadding)
                    )

                    HorizontalDivider(modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp))

                    NavigationDrawerItem(
                        icon = { Icon(Icons.Outlined.History, contentDescription = null) },
                        label = { Text("History (${taskHistory.size})") },
                        selected = currentRoute == "history",
                        onClick = {
                            scope.launch {
                                drawerState.close()
                                navController.navigate("history") { launchSingleTop = true }
                            }
                        },
                        modifier = Modifier.padding(NavigationDrawerItemDefaults.ItemPadding)
                    )
                    NavigationDrawerItem(
                        icon = { Icon(Icons.Outlined.Settings, contentDescription = null) },
                        label = { Text("Settings") },
                        selected = currentRoute == "settings",
                        onClick = {
                            settingsStartSection = SettingsSection.ROOT
                            scope.launch {
                                drawerState.close()
                                navController.navigate("settings") { launchSingleTop = true }
                            }
                        },
                        modifier = Modifier.padding(NavigationDrawerItemDefaults.ItemPadding)
                    )

                    if (taskHistory.isNotEmpty()) {
                        HorizontalDivider(modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp))
                        Text(
                            "Recent",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 24.dp, vertical = 4.dp)
                        )
                        taskHistory.take(4).forEach { rec ->
                            NavigationDrawerItem(
                                label = { Text(rec.instruction, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                selected = false,
                                onClick = {
                                    scope.launch {
                                        drawerState.close()
                                        app.controller.submit(rec.instruction)
                                    }
                                },
                                modifier = Modifier.padding(NavigationDrawerItemDefaults.ItemPadding)
                            )
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                }
            }
        ) {
            NavHost(
                navController = navController,
                startDestination = startRoute,
                enterTransition = { slideInHorizontally(tween(220)) { it / 6 } + fadeIn(tween(180)) },
                exitTransition = { slideOutHorizontally(tween(180)) { -it / 10 } + fadeOut(tween(140)) },
                popEnterTransition = { slideInHorizontally(tween(220)) { -it / 6 } + fadeIn(tween(180)) },
                popExitTransition = { slideOutHorizontally(tween(180)) { it / 6 } + fadeOut(tween(140)) }
            ) {
                composable("onboarding") {
                    OnboardingScreen(
                        permissions = permissions,
                        providers = settings.providers,
                        activeProviderId = settings.activeProviderId,
                        onGrantAccessibility = { activity.startActivity(PermissionHelper.accessibilitySettingsIntent()) },
                        onGrantOverlay = { activity.startActivity(PermissionHelper.overlaySettingsIntent(activity)) },
                        onGrantScreenshot = {
                            val mgr = activity.getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
                            projectionLauncher.launch(mgr.createScreenCaptureIntent())
                        },
                        onGrantNotifications = {
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                            }
                        },
                        onGrantMic = { micLauncher.launch(Manifest.permission.RECORD_AUDIO) },
                        onSaveEndpoint = { cfg, key ->
                            scope.launch { app.prefs.saveProviderEndpoint(cfg, key, makeActive = true) }
                        },
                        onTryFirstTask = { cmd -> app.controller.submit(cmd) },
                        onFinish = {
                            scope.launch { app.prefs.setOnboardingCompleted(true) }
                            navController.navigate("home") { popUpTo("onboarding") { inclusive = true } }
                        }
                    )
                }

                composable("home") {
                    HomeScreen(
                        settings = settings,
                        taskState = taskState,
                        hasApiKeyFor = { id -> app.prefs.getApiKey(id).isNotBlank() },
                        voiceState = voiceState,
                        uncleanCrash = crashReport,
                        onOpenMenu = { scope.launch { drawerState.open() } },
                        onSubmitInstruction = { cmd -> app.controller.submit(cmd) },
                        onVoiceTap = {
                            if (!PermissionHelper.isMicrophoneGranted(activity)) {
                                micLauncher.launch(Manifest.permission.RECORD_AUDIO)
                            } else {
                                voiceManager.start { spoken -> app.controller.submit(spoken) }
                            }
                        },
                        onSwitchProvider = { id -> scope.launch { app.prefs.setActiveProvider(id) } },
                        onAddCustomModel = {
                            settingsStartSection = SettingsSection.MODELS
                            navController.navigate("settings") { launchSingleTop = true }
                        },
                        onStopTask = { app.controller.stop() },
                        onResumeTask = { app.controller.resume() },
                        onConfirm = { choice -> app.controller.answerConfirm(choice) },
                        onAnswer = { ans -> app.controller.answerQuestion(ans) },
                        onRetry = { switchTo -> app.controller.retry(switchTo) },
                        onResetChat = { app.controller.resetToIdle() },
                        onDismissCrashBanner = { app.acknowledgeCrash() }
                    )
                }

                composable("history") {
                    HistoryScreen(
                        tasks = taskHistory,
                        onBack = { navController.popBackStack() },
                        onDeleteTask = { id ->
                            scope.launch(Dispatchers.IO) {
                                val updated = runCatching { app.engine.deleteTask(id) }.getOrDefault(emptyList())
                                withContext(Dispatchers.Main) { taskHistory = updated }
                            }
                        },
                        onRunAgain = { cmd ->
                            navController.popBackStack()
                            app.controller.submit(cmd)
                        }
                    )
                }

                composable("settings") {
                    SettingsScreen(
                        initialSection = settingsStartSection,
                        settings = settings,
                        permissions = permissions,
                        overlayActive = overlayActive,
                        memoryNotes = memoryNotes,
                        hasApiKeyFor = { id -> app.prefs.getApiKey(id).isNotBlank() },
                        getApiKeyFor = { id -> app.prefs.getApiKey(id) },
                        onBack = { navController.popBackStack() },
                        onSelectActiveProvider = { id -> scope.launch { app.prefs.setActiveProvider(id) } },
                        onSaveEndpoint = { cfg, key ->
                            scope.launch { app.prefs.saveProviderEndpoint(cfg, key, makeActive = true) }
                        },
                        onDeleteEndpoint = { id ->
                            scope.launch { app.prefs.deleteProviderEndpoint(id) }
                        },
                        onToggleOverlay = { toggleFloatingOverlay() },
                        onSetAllowForTaskDefault = { enabled -> scope.launch { app.prefs.setAllowForTaskDefault(enabled) } },
                        onSetFloatingAppearance = { sz, op -> scope.launch { app.prefs.setFloatingIconAppearance(sz, op) } },
                        onResetFloatingPosition = {
                            scope.launch { app.prefs.resetFloatingIconPosition() }
                            if (ZoroOverlayService.isRunning) {
                                activity.startService(
                                    Intent(activity, ZoroOverlayService::class.java).setAction(ZoroOverlayService.ACTION_RESET_POSITION)
                                )
                            }
                        },
                        onSetSpokenReplies = { enabled -> scope.launch { app.prefs.setSpokenReplies(enabled) } },
                        onSetCleanStart = { enabled -> scope.launch { app.prefs.setCleanStart(enabled) } },
                        onSaveMemoryNote = { key, value ->
                            scope.launch(Dispatchers.IO) {
                                val updated = runCatching {
                                    app.engine.saveMemoryNote(
                                        MemoryNote(
                                            id = UUID.randomUUID().toString(),
                                            key = key,
                                            value = value,
                                            updatedAtMs = System.currentTimeMillis().toULong()
                                        )
                                    )
                                }.getOrDefault(memoryNotes)
                                withContext(Dispatchers.Main) { memoryNotes = updated }
                            }
                        },
                        onDeleteMemoryNote = { id ->
                            scope.launch(Dispatchers.IO) {
                                val updated = runCatching { app.engine.removeMemoryNote(id) }.getOrDefault(emptyList())
                                withContext(Dispatchers.Main) { memoryNotes = updated }
                            }
                        },
                        onSetThemeMode = { mode -> scope.launch { app.prefs.setThemeMode(mode) } },
                        onSetAccentStyle = { accent -> scope.launch { app.prefs.setAccentStyle(accent) } },
                        onOpenAccessibilitySettings = { activity.startActivity(PermissionHelper.accessibilitySettingsIntent()) },
                        onOpenOverlaySettings = { activity.startActivity(PermissionHelper.overlaySettingsIntent(activity)) },
                        onGrantScreenshot = {
                            val mgr = activity.getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
                            projectionLauncher.launch(mgr.createScreenCaptureIntent())
                        },
                        onExportDiagnostics = {
                            scope.launch(Dispatchers.IO) {
                                val bundle = runCatching {
                                    app.engine.exportDiagnostics(BuildConfig.VERSION_NAME, permissions.summaryString())
                                }.getOrElse { "{\"error\":\"${it.message}\"}" }
                                withContext(Dispatchers.Main) {
                                    val share = Intent(Intent.ACTION_SEND).apply {
                                        type = "application/json"
                                        putExtra(Intent.EXTRA_SUBJECT, "Zoro Diagnostics (redacted)")
                                        putExtra(Intent.EXTRA_TEXT, bundle)
                                    }
                                    activity.startActivity(Intent.createChooser(share, "Export redacted diagnostics"))
                                }
                            }
                        },
                        onClearAllData = {
                            scope.launch(Dispatchers.IO) {
                                app.prefs.clearAllSettingsAndKeys()
                                runCatching { app.engine.clearAllUserData() }
                                withContext(Dispatchers.Main) {
                                    memoryNotes = emptyList()
                                    taskHistory = emptyList()
                                    Toast.makeText(activity, "All local data and keys cleared.", Toast.LENGTH_SHORT).show()
                                }
                            }
                        }
                    )
                }
            }
        }
    }
}
