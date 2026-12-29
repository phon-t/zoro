package app.zoro.agent.actuator

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Bitmap
import android.graphics.Path
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.util.DisplayMetrics
import android.view.Display
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import uniffi.zoro_core.GlobalActionKind
import uniffi.zoro_core.ScreenRect
import uniffi.zoro_core.ScreenSnapshot
import uniffi.zoro_core.UiNode
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Full-control Android AccessibilityService actuator for Zoro.
 * - Extracts visible on-screen UI tree (synthesizing labels onto clickable cards).
 * - Dispatches exact screen-pixel taps, swipes, typing (ignoring EditText hint text!),
 *   backspace, field clear, IME Enter/Search submit, and global actions.
 * - Detects active user interaction ("you're driving" pause guard) with own-action grace window.
 */
class ZoroAccessibilityService : AccessibilityService() {

    private var currentPackage: String = ""
    private var currentActivity: String = ""
    private var cachedNodes: List<UiNode> = emptyList()
    private var lastTreeTimestampMs: Long = 0L
    private val isDispatchingOwnAction = AtomicBoolean(false)
    @Volatile
    private var lastOwnActionMs: Long = 0L
    private val screenshotExecutor = Executors.newSingleThreadExecutor()

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        _connected.value = true
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        event ?: return
        val pkg = event.packageName?.toString().orEmpty()
        if (pkg.isNotBlank() && pkg != packageName) {
            currentPackage = pkg
        }
        if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            event.className?.toString()?.let { currentActivity = it }
            lastTreeTimestampMs = 0L
        }

        val isUserInteraction = pkg != packageName && (
            event.eventType == AccessibilityEvent.TYPE_VIEW_CLICKED ||
                event.eventType == AccessibilityEvent.TYPE_VIEW_SCROLLED
            )
        val withinOwnActionGrace = isDispatchingOwnAction.get() ||
            System.currentTimeMillis() - lastOwnActionMs < OWN_ACTION_GRACE_MS

        if (isUserInteraction && !withinOwnActionGrace) {
            onUserTouchDetected?.invoke()
        }
    }

    override fun onInterrupt() = Unit

    override fun onDestroy() {
        if (instance === this) instance = null
        _connected.value = false
        screenshotExecutor.shutdownNow()
        super.onDestroy()
    }

    suspend fun captureScreenSnapshot(
        includeScreenshot: Boolean = false,
        forceRefresh: Boolean = false
    ): ScreenSnapshot {
        val (width, height) = screenDimensions()
        val now = System.currentTimeMillis()
        val nodes = if (!forceRefresh && cachedNodes.isNotEmpty() && now - lastTreeTimestampMs < 250L) {
            cachedNodes
        } else {
            val extracted = extractUiTree(width, height)
            cachedNodes = extracted
            lastTreeTimestampMs = now
            extracted
        }

        var b64: String? = null
        var hash: String? = null
        if (includeScreenshot) {
            val frame = ScreenCaptureManager.captureLatestFrame()
                ?: takeAccessibilityScreenshotCompat()
            if (frame != null) {
                b64 = frame.base64Jpeg
                hash = frame.sha256Hash
            }
        }

        return ScreenSnapshot(
            packageName = currentPackage.ifBlank { rootInActiveWindow?.packageName?.toString().orEmpty() },
            activityName = currentActivity,
            screenWidth = width,
            screenHeight = height,
            timestampMs = now.toULong(),
            nodes = nodes,
            screenshotBase64 = b64,
            screenshotHash = hash
        )
    }

    private fun extractUiTree(screenW: Int, screenH: Int): List<UiNode> {
        val root = rootInActiveWindow ?: return emptyList()
        val out = ArrayList<UiNode>(80)
        var counter = 0

        fun collectChildLabel(n: AccessibilityNodeInfo, depth: Int = 0): String {
            if (depth > 3) return ""
            val parts = mutableListOf<String>()
            for (i in 0 until n.childCount) {
                val child = n.getChild(i) ?: continue
                val t = child.text?.toString()?.trim().orEmpty()
                val d = child.contentDescription?.toString()?.trim().orEmpty()
                val isHint = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && child.isShowingHintText
                if (t.isNotEmpty() && !isHint) parts.add(t)
                else if (d.isNotEmpty()) parts.add(d)
                else if (parts.size < 2) {
                    val nested = collectChildLabel(child, depth + 1)
                    if (nested.isNotEmpty()) parts.add(nested)
                }
                if (parts.size >= 2) break
            }
            return parts.joinToString(" · ").take(70)
        }

        fun traverse(node: AccessibilityNodeInfo?, depth: Int) {
            if (node == null || depth > 22 || out.size >= 140) return
            if (!node.isVisibleToUser) return

            val rect = Rect()
            node.getBoundsInScreen(rect)
            val onScreen = rect.width() > 4 && rect.height() > 4 &&
                rect.right > 0 && rect.bottom > 0 &&
                rect.left < screenW && rect.top < screenH

            if (onScreen) {
                val isHint = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && node.isShowingHintText
                val rawText = if (isHint) "" else node.text?.toString()?.trim().orEmpty()
                val hintText = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) node.hintText?.toString()?.trim().orEmpty() else ""
                val desc = node.contentDescription?.toString()?.trim().orEmpty()
                val viewId = node.viewIdResourceName?.substringAfterLast('/').orEmpty()

                val text = when {
                    rawText.isNotEmpty() -> rawText
                    node.isEditable && hintText.isNotEmpty() -> "field: $hintText"
                    node.isClickable && desc.isEmpty() -> collectChildLabel(node)
                    else -> ""
                }

                val meaningful = text.isNotEmpty() || desc.isNotEmpty() || node.isEditable ||
                    (node.isClickable && viewId.isNotEmpty())

                if (meaningful) {
                    val clampedL = rect.left.coerceIn(0, screenW)
                    val clampedT = rect.top.coerceIn(0, screenH)
                    val clampedR = rect.right.coerceIn(clampedL, screenW)
                    val clampedB = rect.bottom.coerceIn(clampedT, screenH)
                    if (clampedR - clampedL > 4 && clampedB - clampedT > 4) {
                        counter++
                        out.add(
                            UiNode(
                                id = "n$counter",
                                className = node.className?.toString().orEmpty(),
                                text = text,
                                contentDescription = desc,
                                viewId = viewId,
                                bounds = ScreenRect(clampedL, clampedT, clampedR, clampedB),
                                clickable = node.isClickable,
                                editable = node.isEditable,
                                scrollable = node.isScrollable,
                                focused = node.isFocused
                            )
                        )
                    }
                }
            }

            for (i in 0 until node.childCount) {
                traverse(node.getChild(i), depth + 1)
            }
        }

        traverse(root, 0)
        // Sort visually top-to-bottom, left-to-right so top search bars & main results always appear first
        out.sortWith(compareBy<UiNode> { it.bounds.top / 40 }.thenBy { it.bounds.left })
        return out
    }

    suspend fun performTap(x: Int, y: Int, durationMs: Long = 65L): Boolean {
        val (w, h) = screenDimensions()
        val cx = x.coerceIn(4, (w - 4).coerceAtLeast(4))
        val cy = y.coerceIn(4, (h - 4).coerceAtLeast(4))
        val path = Path().apply { moveTo(cx.toFloat(), cy.toFloat()) }
        return dispatchSingleStroke(path, durationMs)
    }

    suspend fun performLongPress(x: Int, y: Int): Boolean {
        val (w, h) = screenDimensions()
        val cx = x.coerceIn(4, (w - 4).coerceAtLeast(4))
        val cy = y.coerceIn(4, (h - 4).coerceAtLeast(4))
        val path = Path().apply { moveTo(cx.toFloat(), cy.toFloat()) }
        return dispatchSingleStroke(path, 650L)
    }

    suspend fun performSwipe(
        startX: Int,
        startY: Int,
        endX: Int,
        endY: Int,
        durationMs: Long = 320L
    ): Boolean {
        val (w, h) = screenDimensions()
        val path = Path().apply {
            moveTo(startX.coerceIn(4, w - 4).toFloat(), startY.coerceIn(4, h - 4).toFloat())
            lineTo(endX.coerceIn(4, w - 4).toFloat(), endY.coerceIn(4, h - 4).toFloat())
        }
        return dispatchSingleStroke(path, durationMs.coerceIn(140L, 1200L))
    }

    private suspend fun dispatchSingleStroke(path: Path, durationMs: Long): Boolean {
        val stroke = GestureDescription.StrokeDescription(path, 0L, durationMs)
        val gesture = GestureDescription.Builder().addStroke(stroke).build()
        val deferred = CompletableDeferred<Boolean>()
        isDispatchingOwnAction.set(true)
        lastTreeTimestampMs = 0L

        val accepted = dispatchGesture(
            gesture,
            object : GestureResultCallback() {
                override fun onCompleted(gestureDescription: GestureDescription?) {
                    markOwnActionFinished()
                    deferred.complete(true)
                }

                override fun onCancelled(gestureDescription: GestureDescription?) {
                    markOwnActionFinished()
                    deferred.complete(false)
                }
            },
            null
        )

        if (!accepted) {
            markOwnActionFinished()
            return false
        }
        return deferred.await()
    }

    /**
     * Types text cleanly without EVER concatenating onto EditText hint text (fixes "Search or ask YouTubelofi"!),
     * focuses the target node if specified, and optionally triggers IME Enter / Search submit!
     */
    suspend fun performTypeText(
        text: String,
        targetNodeId: String? = null,
        clearFirst: Boolean = true,
        submit: Boolean = false
    ): Boolean {
        // If a target_node_id is given and not yet focused, tap its center first to focus it
        if (!targetNodeId.isNullOrBlank()) {
            val target = cachedNodes.firstOrNull { it.id == targetNodeId }
            if (target != null && !target.focused) {
                performTap(
                    (target.bounds.left + target.bounds.right) / 2,
                    (target.bounds.top + target.bounds.bottom) / 2
                )
                delay(280)
            }
        }

        val focused = findFocusedOrEditableNode() ?: return false
        isDispatchingOwnAction.set(true)
        lastTreeTimestampMs = 0L
        return try {
            val existingRealText = readRealTextIgnoringHint(focused)
            val finalValue = if (clearFirst || existingRealText.isEmpty()) text else "$existingRealText$text"
            val args = Bundle().apply {
                putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, finalValue)
            }
            val typed = focused.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
            if (typed && submit) {
                delay(220)
                triggerImeEnter(focused)
            }
            typed
        } finally {
            markOwnActionFinished()
        }
    }

    fun performBackspace(count: Int = 1): Boolean {
        val focused = findFocusedOrEditableNode() ?: return false
        isDispatchingOwnAction.set(true)
        lastTreeTimestampMs = 0L
        return try {
            val current = readRealTextIgnoringHint(focused)
            if (current.isEmpty()) return true
            val next = current.dropLast(count.coerceAtLeast(1))
            val args = Bundle().apply {
                putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, next)
            }
            focused.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
        } finally {
            markOwnActionFinished()
        }
    }

    suspend fun performClearField(targetNodeId: String? = null): Boolean {
        return performTypeText(text = "", targetNodeId = targetNodeId, clearFirst = true, submit = false)
    }

    fun performPressEnter(): Boolean {
        val focused = findFocusedOrEditableNode() ?: return false
        isDispatchingOwnAction.set(true)
        lastTreeTimestampMs = 0L
        return try {
            triggerImeEnter(focused)
        } finally {
            markOwnActionFinished()
        }
    }

    private fun triggerImeEnter(node: AccessibilityNodeInfo): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            if (node.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.id)) {
                return true
            }
        }
        // Fallback: click a visible Search/Submit/Go/Send button if IME_ENTER wasn't supported
        val root = rootInActiveWindow ?: return false
        val submitBtn = findClickableByText(root, listOf("search", "go", "send", "submit", "ask"))
        return submitBtn?.performAction(AccessibilityNodeInfo.ACTION_CLICK) ?: false
    }

    private fun findClickableByText(node: AccessibilityNodeInfo?, labels: List<String>): AccessibilityNodeInfo? {
        if (node == null) return null
        val t = node.text?.toString()?.trim()?.lowercase().orEmpty()
        val d = node.contentDescription?.toString()?.trim()?.lowercase().orEmpty()
        if (node.isClickable && (labels.any { t == it || d == it })) return node
        for (i in 0 until node.childCount) {
            val hit = findClickableByText(node.getChild(i), labels)
            if (hit != null) return hit
        }
        return null
    }

    private fun readRealTextIgnoringHint(node: AccessibilityNodeInfo): String {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && node.isShowingHintText) return ""
        val raw = node.text?.toString().orEmpty()
        val hint = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) node.hintText?.toString().orEmpty() else ""
        if (hint.isNotEmpty() && raw == hint) return ""
        // Extra OEM guard: many apps (like YouTube Search) put placeholder text like "Search YouTube"
        val lower = raw.trim().lowercase()
        if (lower.startsWith("search ") || lower == "search" || lower.startsWith("type a message")) return ""
        return raw
    }

    private fun findFocusedOrEditableNode(): AccessibilityNodeInfo? {
        val root = rootInActiveWindow ?: return null
        return root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
            ?: findFirstEditable(root)
    }

    private fun findFirstEditable(node: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
        if (node == null) return null
        if (node.isEditable && node.isVisibleToUser) return node
        for (i in 0 until node.childCount) {
            val found = findFirstEditable(node.getChild(i))
            if (found != null) return found
        }
        return null
    }

    fun markOwnActionFinished() {
        isDispatchingOwnAction.set(false)
        lastOwnActionMs = System.currentTimeMillis()
    }

    fun performZoroGlobalAction(kind: GlobalActionKind): Boolean {
        lastTreeTimestampMs = 0L
        markOwnActionFinished()
        val code = when (kind) {
            GlobalActionKind.HOME -> GLOBAL_ACTION_HOME
            GlobalActionKind.BACK -> GLOBAL_ACTION_BACK
            GlobalActionKind.RECENTS -> GLOBAL_ACTION_RECENTS
            GlobalActionKind.NOTIFICATIONS -> GLOBAL_ACTION_NOTIFICATIONS
            GlobalActionKind.QUICK_SETTINGS -> GLOBAL_ACTION_QUICK_SETTINGS
            GlobalActionKind.SCREENSHOT -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) GLOBAL_ACTION_TAKE_SCREENSHOT else return false
            }
        }
        return performGlobalAction(code)
    }

    private suspend fun takeAccessibilityScreenshotCompat(): EncodedFrame? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return null
        val deferred = CompletableDeferred<EncodedFrame?>()
        takeScreenshot(
            Display.DEFAULT_DISPLAY,
            screenshotExecutor,
            object : TakeScreenshotCallback {
                override fun onSuccess(screenshot: ScreenshotResult) {
                    val hw = Bitmap.wrapHardwareBuffer(screenshot.hardwareBuffer, screenshot.colorSpace)
                    val encoded = hw?.copy(Bitmap.Config.ARGB_8888, false)?.let { bmp ->
                        val res = ScreenCaptureManager.encodeDownscaledBitmap(bmp)
                        bmp.recycle()
                        res
                    }
                    hw?.recycle()
                    screenshot.hardwareBuffer.close()
                    deferred.complete(encoded)
                }

                override fun onFailure(errorCode: Int) {
                    deferred.complete(null)
                }
            }
        )
        return deferred.await()
    }

    private fun screenDimensions(): Pair<Int, Int> {
        val wm = getSystemService(WINDOW_SERVICE) as WindowManager
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val bounds = wm.currentWindowMetrics.bounds
            bounds.width() to bounds.height()
        } else {
            val dm = DisplayMetrics()
            @Suppress("DEPRECATION")
            wm.defaultDisplay.getRealMetrics(dm)
            dm.widthPixels to dm.heightPixels
        }
    }

    companion object {
        @Volatile
        var instance: ZoroAccessibilityService? = null
            private set

        @Volatile
        var onUserTouchDetected: (() -> Unit)? = null

        private const val OWN_ACTION_GRACE_MS = 1200L

        private val _connected = MutableStateFlow(false)
        val connected: StateFlow<Boolean> = _connected
    }
}
