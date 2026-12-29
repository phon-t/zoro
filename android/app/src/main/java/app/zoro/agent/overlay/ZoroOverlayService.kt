package app.zoro.agent.overlay

import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.PixelFormat
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.view.Gravity
import android.view.WindowManager
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.ComposeView
import androidx.core.app.NotificationCompat
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import app.zoro.agent.MainActivity
import app.zoro.agent.R
import app.zoro.agent.ZoroApplication
import app.zoro.agent.actuator.ScreenCaptureManager
import app.zoro.agent.agent.TaskPhase
import app.zoro.agent.ui.theme.ZoroTheme
import app.zoro.agent.voice.VoiceInputManager
import app.zoro.agent.voice.VoiceState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * Foreground service hosting:
 * 1) Floating Zoro chicken icon (drag + snap to edge + remembers position + single/double/long tap).
 * 2) Expandable overlay chat bar + inline safety confirm/ask/handoff cards.
 * 3) Non-touchable full-screen annotation layer for tap targets (auto-expires in 24s).
 * 4) Optional MediaProjection screen capture session.
 */
class ZoroOverlayService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var wm: WindowManager
    private lateinit var lifecycleHost: OverlayLifecycleOwner
    private lateinit var voiceManager: VoiceInputManager

    private val expanded = MutableStateFlow(false)
    private var bubbleView: ComposeView? = null
    private var bubbleParams: WindowManager.LayoutParams? = null
    private var chatContainer: OutsideTouchFrame? = null
    private var annotationView: ComposeView? = null

    private var currentX = 0
    private var currentY = 360

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        wm = getSystemService(WINDOW_SERVICE) as WindowManager
        lifecycleHost = OverlayLifecycleOwner().apply { create() }
        voiceManager = VoiceInputManager(this)
        isRunning = true

        startAsForeground(hasMediaProjection = false)

        if (!Settings.canDrawOverlays(this)) {
            stopSelf()
            return
        }

        val app = ZoroApplication.instance
        scope.launch {
            val saved = app.prefs.currentSettings()
            currentX = saved.floatingIconX
            currentY = saved.floatingIconY
            attachAnnotationWindow()
            attachBubbleWindow()
        }

        // Auto-expand overlay chat bar when Zoro needs input OR finishes a task so you can
        // immediately give the next instruction right over the current app without switching back!
        var lastFinishedTaskId: String? = null
        scope.launch {
            app.controller.state.collect { st ->
                val needsPanel = st.phase == TaskPhase.WAITING_CONFIRM ||
                    st.phase == TaskPhase.WAITING_ANSWER ||
                    st.phase == TaskPhase.HANDOFF ||
                    st.phase == TaskPhase.USER_DRIVING
                val justFinished = (st.phase == TaskPhase.DONE || st.phase == TaskPhase.FAILED) &&
                    st.taskId.isNotEmpty() && st.taskId != lastFinishedTaskId
                if (justFinished) lastFinishedTaskId = st.taskId

                if ((needsPanel || justFinished) && !expanded.value) {
                    setExpanded(true)
                }
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_START_PROJECTION -> {
                val resultCode = intent.getIntExtra(EXTRA_RESULT_CODE, -1)
                @Suppress("DEPRECATION")
                val data = intent.getParcelableExtra<Intent>(EXTRA_RESULT_DATA)
                if (data != null) {
                    startAsForeground(hasMediaProjection = true)
                    ScreenCaptureManager.startProjection(this, resultCode, data)
                }
            }
            ACTION_RESET_POSITION -> {
                currentX = 0
                currentY = 360
                updateBubblePosition(persist = true)
            }
        }
        return START_STICKY
    }

    private fun startAsForeground(hasMediaProjection: Boolean) {
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val stopIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, ZoroOverlayService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE
        )

        val notification: Notification = NotificationCompat.Builder(this, ZoroApplication.CHANNEL_OVERLAY)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle("Zoro is ready")
            .setContentText("Tap the floating chicken to give a task, or double-tap to open Zoro.")
            .setContentIntent(openIntent)
            .addAction(0, "Hide overlay", stopIntent)
            .setOngoing(true)
            .setSilent(true)
            .build()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val type = if (hasMediaProjection) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE or ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
            } else {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            }
            startForeground(NOTIFICATION_ID, notification, type)
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && hasMediaProjection) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun attachBubbleWindow() {
        val app = ZoroApplication.instance
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = currentX
            y = currentY
        }

        val view = ComposeView(this).apply {
            attachTreeOwners(this)
            setContent {
                val settings by app.prefs.settingsFlow.collectAsState(initial = app.dataDefault())
                val task by app.controller.state.collectAsState()
                val voice by voiceManager.state.collectAsState()
                ZoroTheme(themeMode = settings.themeMode, accentStyle = settings.accentStyle) {
                    FloatingBubble(
                        state = task,
                        sizeDp = settings.floatingIconSizeDp,
                        idleOpacity = settings.floatingIconIdleOpacity,
                        listening = voice is VoiceState.Listening || voice is VoiceState.Partial,
                        onTap = { setExpanded(!expanded.value) },
                        onDoubleTap = {
                            setExpanded(false)
                            startActivity(
                                Intent(this@ZoroOverlayService, MainActivity::class.java).apply {
                                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                                }
                            )
                        },
                        onLongPress = {
                            setExpanded(true)
                            voiceManager.start { spoken -> app.controller.submit(spoken) }
                        },
                        onDrag = { dx, dy ->
                            currentX += dx.roundToInt()
                            currentY += dy.roundToInt()
                            updateBubblePosition(persist = false)
                        },
                        onDragEnd = {
                            snapBubbleToEdge()
                            updateBubblePosition(persist = true)
                        },
                        onStop = { app.controller.stop() }
                    )
                }
            }
        }

        bubbleParams = params
        bubbleView = view
        runCatching { wm.addView(view, params) }
    }

    private fun attachAnnotationWindow() {
        val app = ZoroApplication.instance
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        )
        val view = ComposeView(this).apply {
            attachTreeOwners(this)
            setContent {
                val settings by app.prefs.settingsFlow.collectAsState(initial = app.dataDefault())
                val task by app.controller.state.collectAsState()
                ZoroTheme(themeMode = settings.themeMode, accentStyle = settings.accentStyle) {
                    AnnotationLayer(task.tapPulses, task.annotations)
                }
            }
        }
        annotationView = view
        runCatching { wm.addView(view, params) }
    }

    private fun setExpanded(show: Boolean) {
        expanded.value = show
        if (show) {
            if (chatContainer != null) return
            val app = ZoroApplication.instance
            val params = WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
                PixelFormat.TRANSLUCENT
            ).apply {
                gravity = Gravity.BOTTOM
                softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
            }

            val container = OutsideTouchFrame(this) { setExpanded(false) }
            val compose = ComposeView(this).apply {
                attachTreeOwners(this)
                setContent {
                    val settings by app.prefs.settingsFlow.collectAsState(initial = app.dataDefault())
                    val task by app.controller.state.collectAsState()
                    val voice by voiceManager.state.collectAsState()
                    ZoroTheme(themeMode = settings.themeMode, accentStyle = settings.accentStyle) {
                        OverlayChatBar(
                            state = task,
                            voice = voice,
                            suggestAllowForTask = settings.allowForTaskDefault,
                            onSend = { cmd -> app.controller.submit(cmd) },
                            onMic = { voiceManager.start { spoken -> app.controller.submit(spoken) } },
                            onStop = { app.controller.stop() },
                            onResume = { app.controller.resume() },
                            onConfirm = { choice -> app.controller.answerConfirm(choice) },
                            onAnswer = { ans -> app.controller.answerQuestion(ans) },
                            onRetry = { app.controller.retry() },
                            onCollapse = { setExpanded(false) },
                            onDismissAnnotation = { app.controller.dismissAnnotation(it) },
                            onClearAnnotations = { app.controller.clearAnnotations() }
                        )
                    }
                }
            }
            container.addView(compose)
            chatContainer = container
            runCatching { wm.addView(container, params) }
        } else {
            chatContainer?.let { runCatching { wm.removeView(it) } }
            chatContainer = null
        }
    }

    private fun snapBubbleToEdge() {
        val dm = resources.displayMetrics
        val margin = (8 * dm.density).roundToInt()
        val bubblePx = (64 * dm.density).roundToInt()
        currentX = if (currentX + bubblePx / 2 < dm.widthPixels / 2) margin else (dm.widthPixels - bubblePx - margin).coerceAtLeast(margin)
        currentY = currentY.coerceIn(margin * 4, (dm.heightPixels - bubblePx - margin * 6).coerceAtLeast(margin * 4))
    }

    private fun updateBubblePosition(persist: Boolean) {
        val view = bubbleView ?: return
        val params = bubbleParams ?: return
        params.x = currentX
        params.y = currentY
        runCatching { wm.updateViewLayout(view, params) }
        if (persist) {
            scope.launch { ZoroApplication.instance.prefs.saveFloatingIconPosition(currentX, currentY) }
        }
    }

    private fun attachTreeOwners(view: ComposeView) {
        view.setViewTreeLifecycleOwner(lifecycleHost)
        view.setViewTreeViewModelStoreOwner(lifecycleHost)
        view.setViewTreeSavedStateRegistryOwner(lifecycleHost)
    }

    private fun ZoroApplication.dataDefault() = app.zoro.agent.data.ZoroSettings()

    override fun onDestroy() {
        isRunning = false
        voiceManager.stop()
        setExpanded(false)
        bubbleView?.let { runCatching { wm.removeView(it) } }
        annotationView?.let { runCatching { wm.removeView(it) } }
        ScreenCaptureManager.stopProjection()
        lifecycleHost.destroy()
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        const val NOTIFICATION_ID = 4041
        const val ACTION_STOP = "app.zoro.agent.OVERLAY_STOP"
        const val ACTION_START_PROJECTION = "app.zoro.agent.START_PROJECTION"
        const val ACTION_RESET_POSITION = "app.zoro.agent.RESET_POSITION"
        const val EXTRA_RESULT_CODE = "result_code"
        const val EXTRA_RESULT_DATA = "result_data"

        @Volatile
        var isRunning: Boolean = false
            private set

        fun start(context: Context) {
            val intent = Intent(context, ZoroOverlayService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun stop(context: Context) {
            context.startService(Intent(context, ZoroOverlayService::class.java).setAction(ACTION_STOP))
        }
    }
}
